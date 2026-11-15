package dev.portalboost

import android.net.Network
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

data class UpstreamHttpProxy private constructor(val host: String, val port: Int) {
    companion object {
        fun parse(hostText: String, portText: String): UpstreamHttpProxy? {
            val host = hostText.trim().removeSurrounding("[", "]")
            if (host.isEmpty() || host.length > 253) return null
            val authority = if (':' in host) "[$host]" else host
            if (runCatching { URI("http://$authority").host }.getOrNull() != authority) return null
            val port = portText.trim().toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            return UpstreamHttpProxy(host, port)
        }
    }
}

/**
 * Minimal HTTP proxy (CONNECT + plain HTTP) for the Portal's internet traffic.
 * The isolated hotspot has no internet, but the Portal refuses Remote Play
 * without it; pointing the Portal's "Proxy Server" setting here gives it
 * PSN access while the PS5's LAN address stays unreachable.
 *
 * Only clients outside the home Wi-Fi subnet are served, so this is not an
 * open proxy on the home network.
 */
class HttpProxy(
    private val port: Int,
    private val upstream: Network?,
    private val isHomeClient: (InetAddress) -> Boolean,
    private val ps5: InetAddress,
    private val log: (String) -> Unit,
    /** When enabled, use Android's current VPN for internet requests; PS5 stays on the LAN. */
    private val vpnActive: (() -> Boolean)? = null,
    private val manualProxy: UpstreamHttpProxy? = null,
    private val allowPs5Vpn: Boolean = false,
) {
    @Volatile private var running = true
    private lateinit var srv: ServerSocket
    private val open = ConcurrentHashMap.newKeySet<Socket>()

    val localPort get() = srv.localPort

    fun start() {
        srv = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(port)) }
        thread(name = "http-proxy", isDaemon = true) {
            while (running) {
                val c = try { srv.accept() } catch (e: SocketException) { return@thread }
                val fromHome = isHomeClient(c.inetAddress)
                val fromPs5 = fromHome && allowPs5Vpn && c.inetAddress == ps5
                if (fromHome && !fromPs5) {
                    log("HTTP proxy: ignored connection from home LAN")
                    runCatching { c.close() }
                    continue
                }
                open.add(c)
                thread(isDaemon = true) { handle(c, fromPs5) }
            }
        }
    }

    fun stop() {
        running = false
        runCatching { srv.close() }
        open.forEach { runCatching { it.close() } }
        open.clear()
    }

    private fun handle(c: Socket, fromPs5: Boolean) {
        val clientLabel = if (fromPs5) "PS5 HTTP proxy" else "HTTP proxy"
        var up: Socket? = null
        var stage = "read request"
        var destination = ""
        var tunnelStarted = false
        try {
            c.soTimeout = 30_000
            val inp = c.getInputStream()
            val head = readHead(inp)
            if (head == null) {
                log("HTTP proxy: connection closed without a complete request header")
                return
            }
            val lines = head.split("\r\n")
            val parts = lines[0].split(" ")
            if (parts.size < 3) {
                log("HTTP proxy: invalid request line")
                return
            }
            val (method, target, version) = Triple(parts[0], parts[1], parts[2])

            val connect = method.equals("CONNECT", ignoreCase = true)
            val uri = URI(if (connect) "http://$target" else target)
            require(uri.scheme.equals("http", ignoreCase = true) && uri.rawUserInfo == null && uri.rawFragment == null)
            if (connect) require(uri.rawPath.isEmpty() && uri.rawQuery == null)
            val host = requireNotNull(uri.host).removeSurrounding("[", "]")
            val hostPort = if (uri.port != -1) uri.port else if (connect) 443 else 80
            require(hostPort in 1..65535)
            val manual = manualProxy.takeUnless { fromPs5 || host == ps5.hostAddress }
            val forwardHead = if (connect) null else {
                val path = uri.rawPath.ifEmpty { "/" } + (uri.rawQuery?.let { "?$it" } ?: "")
                val requestTarget = if (manual != null) target else path
                val headers = lines.drop(1).filter {
                    it.isNotEmpty() && !it.startsWith("Proxy-Connection:", true) &&
                        !it.startsWith("Connection:", true) && !it.startsWith("Proxy-Authorization:", true)
                }
                (listOf("$method $requestTarget $version") + headers + listOf("Connection: close", "", ""))
                    .joinToString("\r\n").toByteArray(Charsets.ISO_8859_1)
            }

            // Log only method and endpoint, never paths, headers or tunnel contents.
            destination = "$host:$hostPort"
            val useVpn = fromPs5 || (manual == null && vpnActive != null && host != ps5.hostAddress)
            val route = when {
                manual != null -> "manual HTTP proxy"
                useVpn -> "phone VPN"
                else -> "home Wi-Fi"
            }
            val kind = if (connect) "CONNECT" else "HTTP"
            log("$clientLabel: $kind $destination via $route")
            stage = "VPN availability"
            if (useVpn && vpnActive?.invoke() != true) {
                throw IllegalStateException("Android VPN is not active for this app")
            }
            val connectHost = manual?.host ?: host
            val connectPort = manual?.port ?: hostPort
            val network = if (useVpn || (manual != null && isLoopbackHost(connectHost))) null else upstream
            stage = "DNS"
            val addr = network?.getByName(connectHost) ?: InetAddress.getByName(connectHost)
            if (manual != null && connectPort == localPort) {
                require(!addr.isLoopbackAddress && !addr.isAnyLocalAddress && NetworkInterface.getByInetAddress(addr) == null)
            }
            stage = "TCP connect"
            up = Socket()
            open.add(up)
            network?.bindSocket(up)
            up.connect(InetSocketAddress(addr, connectPort), 10_000)
            if (manual != null && connect) {
                stage = "upstream CONNECT"
                val authority = "${uri.host}:$hostPort"
                up.soTimeout = 10_000
                up.getOutputStream().write("CONNECT $authority HTTP/1.1\r\nHost: $authority\r\n\r\n".toByteArray())
                val response = readHead(up.getInputStream())?.substringBefore("\r\n")
                val status = response?.takeIf { it.startsWith("HTTP/1.") }?.split(' ', limit = 3)?.getOrNull(1)?.toIntOrNull()
                check(status != null && status in 200..299)
                up.soTimeout = 0
            }
            log("$clientLabel: TCP connected to $destination via $route")
            c.soTimeout = 0
            stage = "relay"
            if (forwardHead == null) {
                c.getOutputStream().write("HTTP/1.1 200 Connection established\r\n\r\n".toByteArray())
            } else {
                up.getOutputStream().write(forwardHead)
            }
            tunnelStarted = true
            val u = up
            thread(isDaemon = true) { pump(c, u) }
            pump(u, c)
        } catch (e: Exception) {
            if (running) log("$clientLabel: $stage failed $destination (${e.javaClass.simpleName})")
            if (!tunnelStarted) runCatching {
                c.getOutputStream().write("HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\n\r\n".toByteArray())
            }
        } finally {
            runCatching { c.close() }; open.remove(c)
            up?.let { runCatching { it.close() }; open.remove(it) }
        }
    }

    private fun isLoopbackHost(host: String): Boolean =
        host.equals("localhost", true) || ((host.startsWith("127.") || ':' in host) &&
            runCatching { InetAddress.getByName(host).isLoopbackAddress }.getOrDefault(false))

    /** Reads the request head up to CRLFCRLF (max 16 KB). */
    private fun readHead(inp: InputStream): String? {
        val out = ByteArrayOutputStream()
        var match = 0
        val end = byteArrayOf(13, 10, 13, 10)
        while (out.size() < 16384) {
            val b = inp.read()
            if (b < 0) return null
            out.write(b)
            match = if (b.toByte() == end[match]) match + 1 else if (b == 13) 1 else 0
            if (match == 4) return out.toString("ISO-8859-1").removeSuffix("\r\n\r\n")
        }
        return null
    }

    private fun pump(src: Socket, dst: Socket) {
        val buf = ByteArray(32768)
        try {
            val i = src.getInputStream(); val o = dst.getOutputStream()
            while (true) {
                val n = i.read(buf)
                if (n < 0) break
                o.write(buf, 0, n)
            }
        } catch (_: Exception) {
        } finally {
            runCatching { dst.shutdownOutput() }
            runCatching { src.close() }; runCatching { dst.close() }
        }
    }
}
