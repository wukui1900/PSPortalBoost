package dev.portalboost

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import java.util.Locale

/** Saved choices shared by the UI and the service. */
object Settings {
    const val DEFAULT_PROFILE = "45"
    const val DEFAULT_RELAY_SSID = "DIRECT-PB-PortalBoost"
    private val directPrefix = Regex("^DIRECT-[A-Za-z0-9]{2}")
    const val MANUAL_PROXY = "manualInternetProxy"
    const val PS5_VPN_PROXY = "ps5VpnProxy"
    const val PROXY_HOST = "internetProxyHost"
    const val PROXY_PORT = "internetProxyPort"
    const val LANGUAGE = "uiLanguage"
    fun prefs(c: Context): SharedPreferences = c.getSharedPreferences("cfg", Context.MODE_PRIVATE)

    fun manualProxy(p: SharedPreferences): UpstreamHttpProxy? =
        UpstreamHttpProxy.parse(p.getString(PROXY_HOST, "").orEmpty(), p.getString(PROXY_PORT, "").orEmpty())

    fun language(p: SharedPreferences) = if (p.getString(LANGUAGE, "en") == "zh-CN") "zh-CN" else "en"

    fun localized(c: Context): Context = c.createConfigurationContext(Configuration(c.resources.configuration).apply {
        setLocale(Locale.forLanguageTag(language(prefs(c))))
    })

    fun relaySsid(p: SharedPreferences): String = p.getString("p2pSsid", null) ?: DEFAULT_RELAY_SSID

    fun normalizeRelaySsid(input: String): String? {
        val name = input.trim()
        if (name.isEmpty() || name.any { it.isISOControl() }) return null
        val ssid = if (directPrefix.containsMatchIn(name)) name else "DIRECT-PB-$name"
        return ssid.takeIf { it.toByteArray(Charsets.UTF_8).size <= 32 }
    }

    fun validRelayPassphrase(pass: String) = pass.length in 8..63 && pass.all { it in ' '..'~' }

    fun saveRelayNetwork(p: SharedPreferences, ssid: String, pass: String) {
        p.edit().putString("p2pSsid", ssid).putString("p2pPass", pass).apply()
    }

    /** The fixed Wi-Fi Direct passphrase, created on first use so the Portal only has to join once. */
    fun passphrase(c: Context): String {
        val p = prefs(c)
        return p.getString("p2pPass", null) ?: (1..10)
            .map { "abcdefghjkmnpqrstuvwxyz23456789".random() }.joinToString("")
            .also { p.edit().putString("p2pPass", it).apply() }
    }
}
