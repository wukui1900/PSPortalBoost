package dev.portalboost

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** In-process log + status shared between ProxyService and MainActivity. */
object LogBus {
    enum class Boost { PENDING, APPLIED, NOT_APPLIED }

    data class Status(
        val running: Boolean = false,
        val profile: String = Settings.DEFAULT_PROFILE,
        val hotspotSsid: String? = null,
        val hotspotPass: String? = null,
        val proxyAddr: String? = null,
        val ps5ProxyAddr: String? = null,
        val mbps: Double = 0.0,
        val ping: String? = null,
        /** Round-trip ping per hop in ms; null until there is a reply. */
        val portalMs: Double? = null,
        val ps5Ms: Double? = null,
        /** Video packets lost between the PS5 and the phone over the last second, in percent; null without video. */
        val lossPct: Double? = null,
        /** Home Wi-Fi and Portal network frequencies in MHz; -1 when unknown. */
        val homeFreq: Int = -1,
        val groupFreq: Int = -1,
        val ps5Ip: String? = null,
        val ps5Name: String? = null,
        val ps5Found: Boolean = false,
        val portalSeen: Boolean = false,
        val boost: Boost = Boost.PENDING,
    )

    private val main = Handler(Looper.getMainLooper())
    private val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)
    private val lines = ArrayDeque<String>()
    private const val PREVIEW_LINES = 10
    private var file: File? = null
    private val listeners = mutableListOf<() -> Unit>()

    @Volatile var status = Status()
        private set

    fun log(msg: String) {
        android.util.Log.i("PortalBoost", msg)
        synchronized(lines) {
            val timestamp = fmt.format(Date())
            val entry = msg.lineSequence().map { "$timestamp $it" }.toList()
            entry.forEach(::remember)
            file?.let { path -> fileIo { path.appendText(entry.joinToString("\n", postfix = "\n")) } }
        }
        notifyListeners()
    }

    fun update(f: (Status) -> Status) {
        synchronized(this) { status = f(status) }
        notifyListeners()
    }

    fun init(context: Context) = synchronized(lines) {
        if (file == null) {
            val path = File(context.noBackupFilesDir, "portal-boost.log")
            if (path.isFile) fileIo { path.useLines { entries -> entries.forEach(::remember) } }
            file = path
        }
    }

    fun preview(): String = synchronized(lines) { lines.joinToString("\n") }

    fun readFile(): String = synchronized(lines) { file?.takeIf { it.isFile }?.readText().orEmpty() }

    fun beginSession() {
        synchronized(lines) {
            file?.let { path -> fileIo { path.writeText("") } }
            lines.clear()
        }
        notifyListeners()
    }

    private fun remember(line: String) {
        if (lines.size == PREVIEW_LINES) lines.removeFirst()
        lines.addLast(line)
    }

    private inline fun fileIo(block: () -> Unit) {
        try { block() } catch (e: IOException) { android.util.Log.w("PortalBoost", "Cannot write or load session log", e) }
    }

    fun addListener(l: () -> Unit) { main.post { listeners.add(l); l() } }
    fun removeListener(l: () -> Unit) { main.post { listeners.remove(l) } }

    private fun notifyListeners() { main.post { listeners.toList().forEach { it() } } }
}
