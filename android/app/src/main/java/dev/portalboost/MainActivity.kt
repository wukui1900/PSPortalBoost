package dev.portalboost

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.text.method.PasswordTransformationMethod
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import java.io.IOException
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private enum class Tone { WAIT, BUSY, OK, WARN }
    private enum class Phase { IDLE, STARTING, WAITING, LIVE }

    private class Health(val title: TextView, val detail: TextView, val icons: Map<Tone, View>)
    private class CopyRow(val key: String, val value: TextView, val copyIcon: View, val copied: View, val text: () -> String)

    companion object {
        private val MAIN_PROFILES = listOf("45", "55", "65", "100", "off")
        private val NOTES = mapOf(
            "45" to R.string.note_45,
            "55" to R.string.note_55,
            "65" to R.string.note_65,
            "100" to R.string.note_100,
            "off" to R.string.note_off,
        )
    }

    private lateinit var pal: Palette
    private lateinit var prefs: SharedPreferences
    private lateinit var localized: android.content.Context
    private fun tr(id: Int, vararg args: Any): String =
        if (args.isEmpty()) localized.getString(id) else localized.getString(id, *args)
    private val ui = Handler(Looper.getMainLooper())
    private val refresh: () -> Unit = { render() }

    private var tab = "home"
    private lateinit var content: FrameLayout
    private val pages = mutableMapOf<String, ScrollView>()
    private val tabViews = mutableMapOf<String, Pair<ImageView, TextView>>()

    private lateinit var ring: PowerRing
    private lateinit var statusLine: TextView
    private lateinit var quality: Segmented
    private lateinit var qualityFoot: TextView
    private val health = mutableListOf<Health>()
    private val copyRows = mutableListOf<CopyRow>()
    private lateinit var eye: ImageView
    private lateinit var relayName: EditText
    private lateinit var relayPassword: EditText
    private lateinit var saveRelay: View
    private var relayFieldsLocked = false
    private lateinit var ps5Detail: TextView
    private lateinit var ps5Ip: EditText
    private lateinit var logView: TextView

    private var searching = false
    private var findOnly = false
    private var searchToken = 0
    private var searchFailed = false
    private var copied: String? = null
    private var showPw = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LogBus.init(this)
        pal = Palette((resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES)
        prefs = Settings.prefs(this)
        window.statusBarColor = pal.bg
        window.navigationBarColor = pal.bar
        if (!pal.dark) {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        }
        buildInterface("home")
    }

    private fun buildInterface(initialTab: String) {
        localized = Settings.localized(this)
        pages.clear()
        tabViews.clear()
        copyRows.clear()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pal.bg)
            isFocusableInTouchMode = true
        }
        content = FrameLayout(this)
        pages["home"] = page(buildHome())
        pages["adv"] = page(buildAdvanced())
        pages.values.forEach { content.addView(it, MATCH_PARENT, MATCH_PARENT) }
        root.addView(content, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        root.addView(View(this).apply { setBackgroundColor(pal.sep) }, MATCH_PARENT, 1)
        root.addView(buildTabBar(), MATCH_PARENT, dp(62))
        setContentView(root)

        showTab(initialTab)
    }

    override fun onStart() { super.onStart(); LogBus.addListener(refresh) }
    override fun onStop() { LogBus.removeListener(refresh); super.onStop() }

    // ---------------------------------------------------------------- building blocks

    private fun page(child: View) = ScrollView(this).apply {
        isVerticalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        addView(child)
    }

    private fun column() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), 0, dp(16), dp(32))
    }

    private fun text(size: Float, color: Int, weight: Int = 400, mono: Boolean = false) = TextView(this).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        setTextColor(color)
        typeface = face(weight, mono)
        includeFontPadding = false
    }

    private fun largeTitle(title: String, logo: Boolean) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(4), dp(28), dp(4), dp(6))
        if (logo) {
            addView(ImageView(context).apply {
                setImageDrawable(tinted(R.drawable.ic_bolt, pal.tint)); adjustViewBounds = true; contentDescription = null
            }, LinearLayout.LayoutParams(WRAP_CONTENT, dp(24)).apply { marginEnd = dp(10) })
        }
        addView(text(32f, pal.label, 700).apply { this.text = title; letterSpacing = -0.02f })
    }

    private fun header(title: String, top: Int = 30) = text(13f, pal.label2, 500).apply {
        text = title.uppercase()
        letterSpacing = 0.02f
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(top); bottomMargin = dp(7) }
        setPadding(dp(16), 0, dp(16), 0)
    }

    private fun footer(t: String) = text(13f, pal.label2).apply {
        text = t
        setLineSpacing(0f, 1.15f)
        setPadding(dp(16), dp(8), dp(16), 0)
    }

    private fun group() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(pal.grouped, dpf(12f))
        clipToOutline = true
    }

    /** Adds [rows] to a grouped list with hairlines starting at [inset], like iOS. */
    private fun LinearLayout.rows(inset: Int, vararg rows: View) = apply {
        rows.forEachIndexed { i, r ->
            if (i > 0) addView(View(context).apply { setBackgroundColor(pal.sep) },
                LinearLayout.LayoutParams(MATCH_PARENT, 1).apply { marginStart = inset })
            addView(r, MATCH_PARENT, WRAP_CONTENT)
        }
    }

    private fun tile(color: Int, icon: Int, box: Int = 30, glyph: Int = 18, radius: Float = 8f) = FrameLayout(this).apply {
        background = rounded(color, dpf(radius))
        val glyphColor = if (color == Palette.YELLOW) 0xFF1A1A1A.toInt() else Color.WHITE
        addView(ImageView(context).apply { setImageDrawable(tinted(icon, glyphColor)) },
            FrameLayout.LayoutParams(dp(glyph), dp(glyph), Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams(dp(box), dp(box))
    }

    private fun rowShell(onClick: (() -> Unit)? = null) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(52)
        setPadding(dp(16), dp(9), dp(16), dp(9))
        if (onClick != null) { foreground = ripple(pal.pressed); setOnClickListener { onClick() } }
    }

    private fun textStack(title: String, detail: String?, titleFirst: Boolean = true): Triple<LinearLayout, TextView, TextView> {
        val t = text(16f, pal.label).apply { this.text = title }
        val d = text(13f, pal.label2).apply { this.text = detail ?: ""; visibility = if (detail == null) View.GONE else View.VISIBLE }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            if (titleFirst) { addView(t); addView(d, lp(top = 3)) } else { addView(d); addView(t, lp(top = 3)) }
        }
        return Triple(box, t, d)
    }

    private fun lp(top: Int = 0) = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(top) }
    private fun weight1() = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)

    /** A plain "label ............ value" row. */
    private fun valueRow(label: String, value: String): Pair<View, TextView> {
        val v = text(16f, pal.label2).apply { text = value }
        val row = rowShell().apply {
            addView(text(16f, pal.label).apply { text = label }, weight1())
            addView(v)
        }
        return row to v
    }

    /** A row whose value is copied on tap; shows tr(R.string.copied) for a moment. */
    private fun copyRow(key: String, label: String, value: () -> String): View {
        val (stack, valueView, _) = textStack("", label, titleFirst = false)
        valueView.typeface = face(500, mono = true)
        valueView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        val icon = ImageView(this).apply { setImageDrawable(tinted(R.drawable.ic_copy, pal.tint)) }
        val done = text(14f, pal.green, 500).apply { text = tr(R.string.copied); visibility = View.GONE }
        val trail = FrameLayout(this).apply {
            addView(icon, FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER_VERTICAL or Gravity.END))
            addView(done, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER_VERTICAL or Gravity.END))
        }
        val row = rowShell { copy(key, label, value()) }.apply {
            addView(stack, weight1())
            addView(trail, LinearLayout.LayoutParams(dp(56), WRAP_CONTENT))
            contentDescription = tr(R.string.copy_access, label)
        }
        copyRows += CopyRow(key, valueView, icon, done, value)
        return row
    }

    private fun healthRow(color: Int, icon: Int): Pair<View, Health> {
        val (stack, t, d) = textStack("", "")
        val icons = mapOf(
            Tone.OK to ImageView(this).apply { setImageResource(R.drawable.ic_ok) },
            Tone.WARN to ImageView(this).apply { setImageResource(R.drawable.ic_warn) },
            Tone.BUSY to ProgressBar(this, null, android.R.attr.progressBarStyleSmall).apply {
                indeterminateTintList = ColorStateList.valueOf(pal.label2)
            },
            Tone.WAIT to text(17f, pal.label3).apply { text = "–" },
        )
        val trail = FrameLayout(this)
        icons.forEach { (tone, v) ->
            val s = if (tone == Tone.WAIT) WRAP_CONTENT else dp(if (tone == Tone.BUSY) 18 else 22)
            trail.addView(v, FrameLayout.LayoutParams(s, s, Gravity.CENTER))
        }
        val row = rowShell().apply {
            addView(tile(color, icon))
            addView(stack, weight1().apply { marginStart = dp(12) })
            addView(trail, LinearLayout.LayoutParams(dp(24), dp(24)))
        }
        return row to Health(t, d, icons)
    }

    private fun actionRow(label: String, onClick: () -> Unit) = rowShell(onClick).apply {
        addView(text(16f, pal.tint).apply { text = label })
    }

    // ---------------------------------------------------------------- Boost (home)

    private fun buildHome(): View = column().apply {
        addView(largeTitle("Portal Boost", logo = true))

        ring = PowerRing(localized, pal).apply { setOnClickListener { toggle() } }
        addView(ring, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
            gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(22)
        })
        statusLine = text(15f, pal.label2).apply { gravity = Gravity.CENTER }
        addView(statusLine, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(14) })

        addView(header(tr(R.string.quality), top = 26))
        quality = Segmented(localized, pal, MAIN_PROFILES.map { if (it == "off") tr(R.string.off) else it }) {
            setProfile(MAIN_PROFILES[it])
        }
        addView(quality, MATCH_PARENT, WRAP_CONTENT)
        qualityFoot = footer("")
        addView(qualityFoot)

        addView(header(tr(R.string.connection)))
        val rows = listOf(
            healthRow(Palette.TEAL, R.drawable.ic_wifi),
            healthRow(Palette.BLUE, R.drawable.ic_gamepad),
            healthRow(Palette.YELLOW, R.drawable.ic_handheld),
            healthRow(Palette.RED, R.drawable.ic_bolt),
        )
        health.clear(); health += rows.map { it.second }
        addView(group().rows(dp(58), *rows.map { it.first }.toTypedArray()))

        addView(header(tr(R.string.portal_wifi)))
        relayFieldsLocked = false
        relayName = relayInput(tr(R.string.network), Settings.relaySsid(prefs))
        relayPassword = relayInput(tr(R.string.password), Settings.passphrase(this@MainActivity), password = true)
        eye = relayIcon(R.drawable.ic_eye, tr(R.string.show_password)) { showPw = !showPw; render() }
        saveRelay = actionRow(tr(R.string.save_relay_wifi)) { saveRelayNetwork(confirm = true) }
        addView(group().rows(
            dp(16),
            relayInputRow(tr(R.string.network), relayName, "ssid"),
            relayInputRow(tr(R.string.password), relayPassword, "pw", eye),
            copyRow("proxy", tr(R.string.proxy_manual)) { LogBus.status.proxyAddr ?: tr(R.string.after_start) },
            saveRelay,
        ))
        addView(footer(tr(R.string.home_wifi_help)))
        addView(footer(tr(R.string.edit_relay_help)))
    }

    private fun relayInput(label: String, value: String, password: Boolean = false) = EditText(this).apply {
        id = View.generateViewId()
        setSingleLine()
        inputType = InputType.TYPE_CLASS_TEXT or
            (if (password) InputType.TYPE_TEXT_VARIATION_PASSWORD else InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        background = null
        minimumHeight = 0
        includeFontPadding = false
        setPadding(0, dp(2), 0, dp(2))
        setTextColor(pal.label)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        hint = label
        setText(value)
    }

    private fun relayIcon(drawable: Int, label: String, action: () -> Unit) = ImageView(this).apply {
        layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        setPadding(dp(13), dp(13), dp(13), dp(13))
        setImageDrawable(tinted(drawable, pal.tint))
        foreground = ripple(pal.pressed)
        contentDescription = label
        isFocusable = true
        setOnClickListener { action() }
    }

    private fun relayInputRow(label: String, input: EditText, key: String, extra: View? = null) = rowShell().apply {
        setPadding(dp(16), dp(2), dp(8), dp(2))
        addView(LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL
            addView(text(13f, pal.label2).apply {
                text = label
                labelFor = input.id
                setOnClickListener {
                    if (input.isEnabled && input.requestFocus()) {
                        getSystemService(InputMethodManager::class.java).showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
                    }
                }
            }, MATCH_PARENT, WRAP_CONTENT)
            addView(input, MATCH_PARENT, WRAP_CONTENT)
        }, weight1())
        if (extra != null) addView(extra)
        addView(relayIcon(R.drawable.ic_copy, tr(R.string.copy_access, label)) { copy(key, label, input.text.toString()) })
    }

    // ---------------------------------------------------------------- Advanced

    private fun buildAdvanced(): View = column().apply {
        addView(largeTitle(tr(R.string.advanced), logo = false))

        addView(header(tr(R.string.language)))
        val (languageRow, languageValue) = valueRow(tr(R.string.language), "")
        languageValue.text = tr(if (Settings.language(prefs) == "zh-CN") R.string.language_zh else R.string.language_en)
        languageRow.setOnClickListener { chooseLanguage() }
        addView(group().rows(dp(16), languageRow))

        addView(header(tr(R.string.internet_proxy)))
        val useManualProxy = prefs.getBoolean(Settings.MANUAL_PROXY, false)
        fun proxyField(label: String, key: String, type: Int) = EditText(this@MainActivity).apply {
            hint = label
            contentDescription = label
            setSingleLine(true)
            inputType = type
            setTextColor(pal.label)
            setText(prefs.getString(key, ""))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    prefs.edit().putString(key, s.toString()).apply()
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }
        val fields = column().apply {
            setPadding(dp(16), 0, dp(16), dp(12))
            addView(proxyField(tr(R.string.manual_host), Settings.PROXY_HOST,
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI))
            addView(proxyField(tr(R.string.manual_port), Settings.PROXY_PORT, InputType.TYPE_CLASS_NUMBER))
            visibility = if (useManualProxy) View.VISIBLE else View.GONE
        }
        val modes = android.widget.RadioGroup(this@MainActivity).apply {
            setPadding(dp(16), dp(8), dp(16), dp(8))
            fun option(label: String) = android.widget.RadioButton(this@MainActivity).apply {
                id = View.generateViewId()
                text = label
                setTextColor(pal.label)
                minimumHeight = dp(48)
            }
            val vpn = option(tr(R.string.follow_vpn))
            val manual = option(tr(R.string.manual_proxy))
            addView(vpn)
            addView(manual)
            check(if (useManualProxy) manual.id else vpn.id)
            setOnCheckedChangeListener { _, id ->
                val selected = id == manual.id
                prefs.edit().putBoolean(Settings.MANUAL_PROXY, selected).apply()
                fields.visibility = if (selected) View.VISIBLE else View.GONE
            }
        }
        addView(group().rows(dp(16), column().apply { setPadding(0, 0, 0, 0); addView(modes); addView(fields) }))
        addView(footer(tr(R.string.internet_help)))

        addView(group().rows(dp(16), android.widget.Switch(this@MainActivity).apply {
            text = tr(R.string.ps5_vpn_proxy)
            setTextColor(pal.label)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            isChecked = prefs.getBoolean(Settings.PS5_VPN_PROXY, false)
            setOnCheckedChangeListener { _, enabled ->
                prefs.edit().putBoolean(Settings.PS5_VPN_PROXY, enabled).apply()
            }
        }, copyRow("ps5Proxy", tr(R.string.ps5_proxy_address)) {
            LogBus.status.ps5ProxyAddr ?: tr(R.string.ps5_proxy_unavailable)
        }))
        addView(footer(tr(R.string.ps5_proxy_help)))

        addView(header("PS5"))
        val (ps5Stack, _, d) = textStack("PS5", "")
        ps5Detail = d
        ps5Ip = EditText(context).apply {
            background = null
            setPadding(0, 0, 0, 0)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(pal.label)
            setHintTextColor(pal.label3)
            hint = tr(R.string.found_auto)
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            isSingleLine = true
            setText(prefs.getString("ps5", ""))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    val address = s.toString().trim()
                    if (address != prefs.getString("ps5", "").orEmpty()) {
                        prefs.edit().putString("ps5", address).remove("ps5Name").apply()
                        render()
                    }
                }
            })
        }
        addView(group().rows(
            dp(16),
            rowShell().apply { addView(ps5Stack, weight1()) },
            rowShell().apply {
                addView(text(16f, pal.label).apply { text = tr(R.string.address) })
                addView(ps5Ip, weight1().apply { marginStart = dp(12) })
            },
            actionRow(tr(R.string.find_ps5)) { findNow() },
        ))
        addView(footer(tr(R.string.ps5_help)))

        addView(header(tr(R.string.log)))
        logView = text(11.5f, pal.label2, 500, mono = true).apply {
            setBackgroundColor(pal.log)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setLineSpacing(0f, 1.3f)
            setTextIsSelectable(true)
        }
        addView(group().rows(0, logView, actionRow(tr(R.string.open_log)) { openLogFile() }))

        val version = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: ""
        addView(text(13f, pal.label3).apply { text = "Portal Boost $version"; gravity = Gravity.CENTER },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(24) })
    }

    // ---------------------------------------------------------------- tab bar

    private fun buildTabBar() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        setBackgroundColor(pal.bar)
        listOf(Triple("home", tr(R.string.boost), R.drawable.ic_bolt), Triple("adv", tr(R.string.advanced), R.drawable.ic_sliders))
            .forEach { (key, label, icon) ->
                val iv = ImageView(context).apply { setImageDrawable(getDrawable(icon)!!.mutate()) }
                val tv = text(10.5f, pal.label3, 500).apply { text = label }
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    foreground = ripple(pal.pressed)
                    addView(iv, LinearLayout.LayoutParams(dp(24), dp(24)))
                    addView(tv, lp(top = 4))
                    setOnClickListener { showTab(key) }
                }, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
                tabViews[key] = iv to tv
            }
    }

    private fun chooseLanguage() {
        val languages = arrayOf("en", "zh-CN")
        val selected = languages.indexOf(Settings.language(prefs))
        android.app.AlertDialog.Builder(this)
            .setTitle(tr(R.string.language))
            .setSingleChoiceItems(arrayOf(tr(R.string.language_en), tr(R.string.language_zh)), selected) { dialog, index ->
                dialog.dismiss()
                if (index != selected) {
                    prefs.edit().putString(Settings.LANGUAGE, languages[index]).apply()
                    buildInterface("adv")
                }
            }
            .show()
    }

    private fun showTab(t: String) {
        tab = t
        pages.forEach { (k, v) -> v.visibility = if (k == t) View.VISIBLE else View.GONE }
        tabViews.forEach { (k, v) ->
            val c = if (k == t) pal.tint else if (pal.dark) pal.label3 else pal.label2
            v.first.drawable.setTint(c); v.second.setTextColor(c)
            v.first.parent.let { (it as View).contentDescription = if (k == t) tr(R.string.selected, v.second.text) else v.second.text }
        }
        render()
    }

    // ---------------------------------------------------------------- state → screen

    private fun currentProfile(): String =
        prefs.getString("profile", null)?.takeIf { it in MAIN_PROFILES } ?: Settings.DEFAULT_PROFILE

    private fun render() {
        if (!::logView.isInitialized) return
        val s = LogBus.status
        val profile = if (s.running) s.profile else currentProfile()
        val phase = when {
            s.running && s.portalSeen -> Phase.LIVE
            s.running && s.proxyAddr != null -> Phase.WAITING
            s.running || (searching && !findOnly) -> Phase.STARTING
            else -> Phase.IDLE
        }
        val locked = s.running || (searching && !findOnly)
        // Android only honours the low-latency Wi-Fi lock while the app is visible with the screen on.
        if (s.running) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val dfs = s.running && s.homeFreq in 5260..5720
        val mismatch = s.running && s.groupFreq > 0 && s.homeFreq > 0 && s.groupFreq != s.homeFreq
        val latency = if (s.portalMs != null && s.ps5Ms != null) Math.round(s.portalMs + s.ps5Ms) else null

        // Ring + status line
        when (phase) {
            Phase.IDLE -> ring.set(PowerRing.Mode.IDLE, 0f, "", "", tr(R.string.start))
            Phase.STARTING -> ring.set(PowerRing.Mode.BUSY, 0f, "", tr(R.string.tap_cancel), tr(R.string.starting))
            Phase.WAITING -> ring.set(PowerRing.Mode.BUSY, 0f, "", tr(R.string.tap_stop), tr(R.string.waiting))
            Phase.LIVE -> ring.set(PowerRing.Mode.LIVE, (s.mbps / 100.0).toFloat(), "%.0f".format(s.mbps), "Mbps", "")
        }
        val warn = dfs || mismatch || (phase == Phase.IDLE && searchFailed)
        statusLine.setTextColor(if (warn) pal.orange else pal.label2)
        statusLine.text = when {
            dfs || mismatch -> tr(R.string.router_attention)
            phase == Phase.IDLE && searchFailed -> tr(R.string.ps5_missing)
            phase == Phase.IDLE -> tr(R.string.ready)
            phase == Phase.STARTING && !s.running -> tr(R.string.looking_ps5)
            phase == Phase.STARTING -> tr(R.string.creating_network)
            phase == Phase.WAITING -> tr(R.string.waiting_portal)
            latency != null -> tr(R.string.live_latency, latency)
            profile == "off" -> tr(R.string.live_stock)
            else -> tr(R.string.live_profile, profile)
        }

        // Quality
        quality.select(MAIN_PROFILES.indexOf(profile))
        quality.locked = locked
        if (locked) {
            qualityFoot.text = tr(R.string.quality_locked_full)
            qualityFoot.setCompoundDrawablesRelativeWithIntrinsicBounds(tinted(R.drawable.ic_lock, pal.label2).apply { setBounds(0, 0, dp(14), dp(14)) }, null, null, null)
            qualityFoot.compoundDrawablePadding = dp(6)
        } else {
            qualityFoot.text = NOTES[profile]?.let { tr(it) }.orEmpty()
            qualityFoot.setCompoundDrawablesRelative(null, null, null, null)
        }

        // Connection checks
        val savedName = prefs.getString("ps5Name", null)
        setHealth(0, tr(R.string.router_channel), when {
            !s.running -> Tone.WAIT to tr(R.string.checked_on_start)
            dfs -> Tone.WARN to tr(R.string.dfs_warning, channel(s.homeFreq))
            mismatch -> Tone.WARN to tr(R.string.channel_mismatch, channel(s.groupFreq))
            s.homeFreq <= 0 -> Tone.BUSY to tr(R.string.reading_wifi)
            else -> Tone.OK to "${channel(s.homeFreq).replaceFirstChar { it.uppercase() }} · ${band(s.homeFreq)}"
        })
        setHealth(1, if (s.running) s.ps5Name ?: "PS5" else savedName ?: "PS5", when {
            searching -> Tone.BUSY to tr(R.string.searching_home)
            searchFailed && !s.running -> Tone.WARN to tr(R.string.ps5_manual_needed)
            s.running && s.ps5Found -> Tone.OK to tr(R.string.found_at, s.ps5Ip.orEmpty())
            s.running -> Tone.BUSY to tr(R.string.waiting_ps5, s.ps5Ip.orEmpty())
            else -> Tone.WAIT to tr(R.string.auto_on_start)
        })
        setHealth(2, "Portal", when {
            s.portalSeen -> Tone.OK to tr(R.string.connected)
            s.running && s.hotspotSsid != null -> Tone.BUSY to tr(R.string.start_remote_play)
            else -> Tone.WAIT to tr(R.string.not_connected)
        })
        setHealth(3, tr(R.string.boost), when {
            profile == "off" -> Tone.WAIT to tr(R.string.stock_status)
            s.boost == LogBus.Boost.APPLIED -> Tone.OK to tr(R.string.boost_applied, profile)
            s.boost == LogBus.Boost.NOT_APPLIED -> Tone.WARN to tr(R.string.boost_not_applied)
            else -> Tone.WAIT to tr(R.string.applies_on_start)
        })

        // Copy rows
        copyRows.forEach { r ->
            val v = r.text()
            r.value.text = if (r.key == "proxy") v.replace(":", " : ") else v
            r.copyIcon.visibility = if (copied == r.key) View.GONE else View.VISIBLE
            r.copied.visibility = if (copied == r.key) View.VISIBLE else View.GONE
        }
        eye.setImageDrawable(tinted(if (showPw) R.drawable.ic_eye_off else R.drawable.ic_eye, pal.label2))
        eye.contentDescription = if (showPw) tr(R.string.hide_password) else tr(R.string.show_password)
        val passwordMask = if (showPw) null else PasswordTransformationMethod.getInstance()
        if (relayPassword.transformationMethod != passwordMask) {
            val cursor = relayPassword.selectionEnd.coerceIn(0, relayPassword.length())
            relayPassword.transformationMethod = passwordMask
            relayPassword.setSelection(cursor)
        }
        if (locked || relayFieldsLocked) {
            val name = s.hotspotSsid ?: Settings.relaySsid(prefs)
            val password = s.hotspotPass ?: Settings.passphrase(this)
            if (relayName.text.toString() != name) relayName.setText(name)
            if (relayPassword.text.toString() != password) relayPassword.setText(password)
        }
        relayFieldsLocked = locked
        relayName.isEnabled = !locked
        relayPassword.isEnabled = !locked
        saveRelay.visibility = if (locked) View.GONE else View.VISIBLE

        // Advanced
        val ip = s.ps5Ip ?: prefs.getString("ps5", "")?.takeIf { it.isNotEmpty() }
        ps5Detail.text = when {
            searching -> tr(R.string.searching)
            ip != null -> listOfNotNull(if (s.running) s.ps5Name else savedName, ip).joinToString(" · ")
            else -> tr(R.string.not_found_yet)
        }
        if (prefs.getString("ps5", "") != ps5Ip.text.toString() && !ps5Ip.hasFocus()) ps5Ip.setText(prefs.getString("ps5", ""))
        ps5Ip.isEnabled = !locked
        if (tab == "adv") logView.text = LogBus.preview().ifEmpty { tr(R.string.empty_log) }
    }

    private fun setHealth(i: Int, title: String, state: Pair<Tone, String>) {
        val h = health[i]
        h.title.text = title
        h.detail.text = state.second
        h.detail.setTextColor(if (state.first == Tone.WARN) pal.orange else pal.label2)
        h.icons.forEach { (tone, v) -> v.visibility = if (tone == state.first) View.VISIBLE else View.GONE }
    }

    private fun channel(f: Int) = when {
        f in 2412..2484 -> tr(R.string.channel_number, (f - 2407) / 5)
        f in 4900..5900 -> tr(R.string.channel_number, (f - 5000) / 5)
        f > 5900 -> tr(R.string.channel_six)
        else -> tr(R.string.channel_unknown)
    }

    private fun band(f: Int) = if (f < 3000) "2.4 GHz" else if (f < 5900) "5 GHz" else "6 GHz"

    // ---------------------------------------------------------------- actions

    private fun saveRelayNetwork(confirm: Boolean = false): Boolean {
        val ssid = Settings.normalizeRelaySsid(relayName.text.toString())
        val pass = relayPassword.text.toString()
        if (ssid == null) {
            relayName.requestFocus()
            relayName.error = tr(R.string.invalid_relay_ssid)
            return false
        }
        if (!Settings.validRelayPassphrase(pass)) {
            relayPassword.requestFocus()
            relayPassword.error = tr(R.string.invalid_relay_password)
            return false
        }
        if (ssid != Settings.relaySsid(prefs) || pass != Settings.passphrase(this)) {
            Settings.saveRelayNetwork(prefs, ssid, pass)
        }
        if (relayName.text.toString() != ssid) relayName.setText(ssid)
        if (confirm || relayName.hasFocus() || relayPassword.hasFocus()) {
            relayName.clearFocus()
            relayPassword.clearFocus()
            getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(relayName.windowToken, 0)
            showPw = false
            render()
        }
        if (confirm) android.widget.Toast.makeText(this, tr(R.string.relay_saved), android.widget.Toast.LENGTH_SHORT).show()
        return true
    }

    private fun openLogFile() {
        thread(name = "read-relay-log") {
            val contents = try { LogBus.readFile() } catch (_: IOException) { null }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val viewer = ScrollView(localized).apply {
                    addView(text(12f, pal.label, mono = true).apply {
                        setPadding(dp(24), dp(12), dp(24), dp(12))
                        setTextIsSelectable(true)
                        text = contents?.ifEmpty { tr(R.string.empty_log) } ?: tr(R.string.log_read_failed)
                    })
                }
                AlertDialog.Builder(this).setTitle("portal-boost.log").setView(viewer)
                    .setPositiveButton(tr(R.string.close_dialog), null).show()
            }
        }
    }

    private fun setProfile(p: String) {
        if (LogBus.status.running || (searching && !findOnly)) return
        prefs.edit().putString("profile", p).apply()
        render()
    }

    private fun copy(key: String, label: String, value: String) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, value))
        copied = key
        render()
        ui.removeCallbacksAndMessages("copied")
        ui.postAtTime({ copied = null; render() }, "copied", android.os.SystemClock.uptimeMillis() + 1500)
    }

    private fun toggle() {
        if (LogBus.status.running) {
            startService(Intent(this, ProxyService::class.java).setAction(ProxyService.ACTION_STOP))
            return
        }
        if (searching) { searchToken++; searching = false; render(); return }
        if (!saveRelayNetwork()) return
        val missing = neededPermissions().filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) { requestPermissions(missing.toTypedArray(), 1); return }
        locateThen(launch = true)
    }

    private fun findNow() {
        if (LogBus.status.running || searching) return
        locateThen(launch = false)
    }

    /** Finds the PS5 off the UI thread (saved address first, then broadcast), then optionally starts boosting. */
    private fun locateThen(launch: Boolean) {
        if (launch && prefs.getBoolean(Settings.MANUAL_PROXY, false) && Settings.manualProxy(prefs) == null) {
            showTab("adv")
            pages["adv"]?.scrollTo(0, 0)
            android.widget.Toast.makeText(this, tr(R.string.invalid_manual_proxy),
                android.widget.Toast.LENGTH_LONG).show()
            return
        }
        if (launch) LogBus.beginSession()
        searching = true; findOnly = !launch; searchFailed = false
        render()
        val token = ++searchToken
        val saved = prefs.getString("ps5", "")
        thread(name = "find-ps5") {
            val found = Ps5Finder.locate(this, saved)
            runOnUiThread {
                if (token != searchToken) return@runOnUiThread
                searching = false
                if (found == null) {
                    searchFailed = true
                    LogBus.log("no PS5 answered. Is it on (or in rest mode with network enabled) and on the same Wi-Fi?")
                    render(); return@runOnUiThread
                }
                prefs.edit().putString("ps5", found.ip).putString("ps5Name", found.name).apply()
                if (!ps5Ip.hasFocus()) ps5Ip.setText(found.ip)
                if (launch) start(found) else render()
            }
        }
    }

    private fun start(ps5: Ps5Finder.Found) {
        startForegroundService(
            Intent(this, ProxyService::class.java).setAction(ProxyService.ACTION_START)
                .putExtra(ProxyService.EXTRA_PS5, ps5.ip)
                .putExtra(ProxyService.EXTRA_PS5_NAME, ps5.name)
                .putExtra(ProxyService.EXTRA_PROFILE, currentProfile()),
        )
    }

    private fun neededPermissions(): List<String> = buildList {
        if (Build.VERSION.SDK_INT >= 33) {
            add(Manifest.permission.POST_NOTIFICATIONS)
            add(Manifest.permission.NEARBY_WIFI_DEVICES)
        } else {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        val denied = permissions.filterIndexed { i, p ->
            grantResults[i] != PackageManager.PERMISSION_GRANTED && p != Manifest.permission.POST_NOTIFICATIONS
        }
        if (denied.isNotEmpty()) {
            searchFailed = false
            statusLine.text = tr(R.string.nearby_permission)
            statusLine.setTextColor(pal.orange)
            return
        }
        locateThen(launch = true)
    }
}
