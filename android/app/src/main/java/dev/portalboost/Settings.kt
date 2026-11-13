package dev.portalboost

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import java.util.Locale

/** Saved choices shared by the UI and the service. */
object Settings {
    const val DEFAULT_PROFILE = "45"
    const val FORCE_HOTSPOT = "forceHotspot"
    const val MANUAL_PROXY = "manualInternetProxy"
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

    /** The fixed Wi-Fi Direct passphrase, created on first use so the Portal only has to join once. */
    fun passphrase(c: Context): String {
        val p = prefs(c)
        return p.getString("p2pPass", null) ?: (1..10)
            .map { "abcdefghjkmnpqrstuvwxyz23456789".random() }.joinToString("")
            .also { p.edit().putString("p2pPass", it).apply() }
    }
}
