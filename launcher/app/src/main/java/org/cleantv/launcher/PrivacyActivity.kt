@file:Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
package org.cleantv.launcher

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Typeface
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.concurrent.Executors
import kotlin.math.min
import kotlin.math.roundToInt

class PrivacyActivity : Activity() {
    private val colors by lazy {
        val style = HomeSettings(getSharedPreferences("home", MODE_PRIVATE)::getInt)
        Palette(style.mode, style.swatch)
    }
    private val worker = Executors.newSingleThreadExecutor()
    private val scale by lazy {
        resources.displayMetrics.let { min(it.widthPixels / 960f, it.heightPixels / 540f) }
    }
    private fun px(v: Int) = (v * scale).roundToInt().coerceAtLeast(1)
    private fun str(id: Int) = getString(id)
    private fun col() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private enum class Page { RULES, APPS, SETTINGS }
    private var page = Page.RULES
    private var applications = emptyList<PrivacyApp>()
    private val selected = linkedSetOf<String>()
    private var pending: Set<String>? = null
    private var loading = false
    private var dialog: AlertDialog? = null
    private lateinit var list: LinearLayout
    private val items = mutableListOf<View>()
    private var message: String? = null
    private val observer: () -> Unit = {
        if (page == Page.RULES && !isFinishing && !isDestroyed) {
            message = null
            drawPage()
        }
    }

    override fun onCreate(saved: Bundle?) {
        if (!colors.light) setTheme(R.style.Night)
        super.onCreate(saved)
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
        pending = saved?.getStringArrayList("pending")?.toSet()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        pending?.let { outState.putStringArrayList("pending", ArrayList(it)) }
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        PrivacyShield.refresh()
        PrivacyShield.changed = observer
        drawPage()
    }

    override fun onPause() {
        if (PrivacyShield.changed === observer) PrivacyShield.changed = null
        super.onPause()
    }

    override fun onDestroy() {
        worker.shutdownNow()
        dialog?.dismiss()
        super.onDestroy()
    }

    override fun onBackPressed() {
        if (page == Page.RULES) return super.onBackPressed()
        page = Page.RULES
        message = null
        drawPage()
    }

    private fun label(msg: String, size: Int, strong: Boolean = false, bright: Boolean = false) =
        TextView(this).apply {
            text = msg
            setTextSize(TypedValue.COMPLEX_UNIT_PX, px(size).toFloat())
            includeFontPadding = false
            setLineSpacing(px(2).toFloat(), 1f)
            setTextColor(if (bright) colors.accent else if (strong) colors.text else colors.quiet)
            if (strong) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }

    private fun note(msg: String, bright: Boolean = false) {
        list.addView(label(msg, 14, bright = bright).apply {
            setPadding(px(2), px(6), px(2), px(13))
        })
    }

    private fun action(name: String, info: String? = null, mark: String = "›", click: () -> Unit) {
        val title = label(name, 16, true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        val sub = info?.let { label(it, 12).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END } }
        val text = col().apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(title)
            if (sub != null) addView(sub)
        }
        val indicator = label(mark, 17, strong = true, bright = true)
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(15), 0, px(15), 0)
            isFocusable = true
            if (Build.VERSION.SDK_INT >= 26) setDefaultFocusHighlightEnabled(false)
            addView(text, LinearLayout.LayoutParams(0, -1, 1f))
            addView(indicator)
            background = shape(colors.surface, px(12))
            setOnFocusChangeListener { _, active ->
                background = shape(if (active) colors.accent else colors.surface, px(12))
                title.setTextColor(if (active) colors.onAccent else colors.text)
                sub?.setTextColor(if (active) colors.onAccent else colors.quiet)
                indicator.setTextColor(if (active) colors.onAccent else colors.accent)
            }
            setOnClickListener {
                if (pending == null && !loading && !PrivacyShield.state.updating) click()
            }
        }
        list.addView(row, LinearLayout.LayoutParams(-1, px(if (sub != null) 57 else 46)).apply {
            bottomMargin = px(7)
        })
        items += row
    }

    private fun drawPage(focus: Int = 0) {
        val state = PrivacyShield.state
        val frame = LinearLayout(this).apply {
            setPadding(px(44), px(36), px(44), px(36))
            background = Landscape(colors, scene = if (colors.beige) 4 else 3)
        }
        val status = col().apply {
            setPadding(px(22), px(24), px(22), px(20))
            background = shape(colors.surface, px(24))
            addView(ImageView(this@PrivacyActivity).apply {
                setImageResource(R.drawable.shield)
                setColorFilter(if (state.active) colors.accent else colors.quiet)
            }, px(43), px(43))
            addView(label(str(R.string.shield_name), 22, true).apply { setPadding(0, px(15), 0, px(11)) })
            addView(label(str(if (state.active) R.string.shield_on else R.string.shield_off), 16, true, true))
            if (state.active) {
                val facts = mutableListOf(if (state.exceptions.isEmpty()) str(R.string.shield_strict)
                    else getString(R.string.shield_count, state.exceptions.size))
                if (state.always) facts += str(R.string.shield_always)
                if (state.locked) facts += str(R.string.shield_lock)
                addView(label(facts.joinToString("\n"), 14).apply { setPadding(0, px(6), 0, 0) })
            }
            addView(label(str(R.string.shield_explain), 14).apply { setPadding(0, px(19), 0, 0) })
            addView(label(str(R.string.shield_limits), 14).apply { setPadding(0, px(15), 0, 0) })
        }
        frame.addView(status, LinearLayout.LayoutParams(px(344), -1).apply { marginEnd = px(32) })
        val right = col()
        val title = when (page) {
            Page.RULES -> R.string.shield_title
            Page.APPS -> R.string.shield_select
            Page.SETTINGS -> R.string.shield_system
        }
        right.addView(label(str(title), 25, true).apply { setPadding(0, px(5), 0, px(17)) })
        list = col()
        val scroll = ScrollView(this).apply { isFocusable = false; addView(list) }
        right.addView(scroll, -1, -1)
        frame.addView(right, LinearLayout.LayoutParams(0, -1, 1f))
        items.clear()
        if (loading || state.updating || pending != null) note(str(R.string.shield_wait), true)
        message?.let { note(it, true) }
        when (page) {
            Page.RULES -> rules(state)
            Page.APPS -> apps()
            Page.SETTINGS -> settings()
        }
        setContentView(frame)
        val target = items.getOrNull(focus) ?: items.first()
        target.isFocusableInTouchMode = true
        target.requestFocus()
        scroll.post { if (target.bottom > scroll.height) scroll.scrollTo(0, target.top - px(64)) }
    }

    private fun rules(state: ShieldStatus) {
        if (state.error) note(str(if (state.active) R.string.shield_partial else R.string.shield_failed), true)
        if (!state.active || state.exceptions.isNotEmpty() || PrivacyShield.saved(this).isNotEmpty()) {
            action(str(if (state.active) R.string.shield_clear else R.string.shield_block)) {
                confirm(emptySet())
            }
        }
        action(str(R.string.shield_choose)) { loadApps() }
        if (state.active) {
            if (state.always || state.locked) note(str(R.string.shield_stop_os))
            else action(str(R.string.shield_stop)) {
                ask(str(R.string.shield_stop), str(R.string.shield_confirm_stop), R.string.shield_stop) {
                    PrivacyShield.stop(this)
                }
            }
        }
        settingsLink(R.string.shield_vpn, "android.settings.VPN_SETTINGS")
        action(str(R.string.shield_system)) { page = Page.SETTINGS; message = null; drawPage() }
        if (state.active && state.exceptions.isNotEmpty()) {
            note(state.exceptions.joinToString("\n"), true)
        }
        if (!state.active) note(str(R.string.shield_warning))
        else note(str(R.string.shield_care))
        note(str(R.string.shield_vpn_help))
    }

    private fun settingsLink(title: Int, vararg names: String) {
        val options = names.mapNotNull { name ->
            val intent = Intent(name)
            val activity = packageManager.resolveActivity(intent,
                android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo ?: return@mapNotNull null
            if (!canOpenPublicActivity(activity, true)) return@mapNotNull null
            intent.setClassName(activity.packageName, activity.name)
        }
        if (options.isEmpty()) return
        action(str(title)) {
            for (option in options) {
                if (runCatching { startActivity(option) }.isSuccess) return@action
            }
            message = str(R.string.shield_unavailable)
            drawPage()
        }
    }

    private fun settings() {
        settingsLink(R.string.shield_network, Settings.ACTION_WIRELESS_SETTINGS, Settings.ACTION_WIFI_SETTINGS)
        settingsLink(R.string.shield_privacy, Settings.ACTION_PRIVACY_SETTINGS, Settings.ACTION_SECURITY_SETTINGS)
        settingsLink(R.string.shield_location, Settings.ACTION_LOCATION_SOURCE_SETTINGS)
        settingsLink(R.string.shield_usage, Settings.ACTION_USAGE_ACCESS_SETTINGS)
        settingsLink(R.string.shield_general, Settings.ACTION_SETTINGS)
        action(str(R.string.shield_back)) { onBackPressed() }
        note(str(R.string.shield_offline))
    }

    private fun loadApps() {
        loading = true
        drawPage()
        worker.execute {
            val result = runCatching { applicationContext.privacyApps() }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                loading = false
                page = Page.APPS
                applications = result.getOrDefault(emptyList())
                selected.clear()
                selected.addAll(IsolationPolicy.allowed(PrivacyShield.saved(this), applications).map { it.token })
                message = if (result.isFailure) str(R.string.shield_unavailable) else null
                drawPage(if (applications.isEmpty()) 0 else 1)
            }
        }
    }

    private fun apps() {
        if (applications.isEmpty()) {
            note(str(R.string.shield_none))
            action(str(R.string.shield_back)) { onBackPressed() }
            return
        }
        note(str(R.string.shield_select_note))
        fun applyButton() = action(str(R.string.shield_apply),
            getString(R.string.shield_chosen, selected.size, IsolationPolicy.MAX_EXCEPTIONS), "✓") {
            confirm(selected.toSet())
        }
        applyButton()
        applications.forEachIndexed { index, app ->
            action(app.title, app.id, if (app.token in selected) "✓" else "+") {
                message = null
                if (!selected.remove(app.token)) {
                    if (selected.size < IsolationPolicy.MAX_EXCEPTIONS) selected.add(app.token)
                    else message = str(R.string.shield_max)
                }
                drawPage(index + 1)
            }
        }
        if (applications.size > 4) applyButton()
        note(str(R.string.shield_choose_hint))
    }

    private fun ask(title: String, msg: String, positive: Int, yes: () -> Unit) {
        dialog = AlertDialog.Builder(this).setTitle(title).setMessage(msg)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(positive) { _, _ -> yes() }
            .setOnDismissListener { dialog = null }.show()
    }

    private fun confirm(tokens: Set<String>) {
        val title = if (tokens.isEmpty()) str(R.string.shield_strict) else str(R.string.shield_identifier)
        val names = applications.filter { it.token in tokens }.joinToString("\n") { it.id }
        val summary = if (names.isEmpty()) "" else "\n\n" + str(R.string.shield_select_note) + "\n" + names
        ask(title, str(R.string.shield_warning) + summary, R.string.shield_apply) {
            pending = tokens
            page = Page.RULES
            try {
                val approval = VpnService.prepare(this)
                if (approval != null) startActivityForResult(approval, 10) else submit(true)
            } catch (_: RuntimeException) {
                submit(false)
            }
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 10) submit(resultCode == RESULT_OK)
    }

    private fun submit(approved: Boolean) {
        val policy = pending ?: return
        pending = null
        message = when {
            !approved -> str(R.string.shield_denied)
            runCatching { PrivacyShield.enable(this, policy) }.isFailure -> str(R.string.shield_failed)
            else -> null
        }
        drawPage()
    }
}
