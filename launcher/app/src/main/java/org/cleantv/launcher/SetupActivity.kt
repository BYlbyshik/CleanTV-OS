@file:Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
package org.cleantv.launcher

import android.app.Activity
import android.app.AlertDialog
import android.app.role.RoleManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.*
import java.io.IOException
import java.text.DateFormat
import java.util.Date
import kotlin.math.min
import kotlin.math.roundToInt

/** A remote-first, local assistant. All privileged tasks use the same serial worker. */
class SetupActivity : Activity() {
    private val store by lazy { SetupStore(applicationContext) }
    private val palette by lazy {
        val style = HomeSettings(getSharedPreferences("home", MODE_PRIVATE)::getInt)
        Palette(style.mode, style.swatch)
    }
    private val titles = listOf(R.string.as_home, R.string.as_tuning, R.string.as_care)
    private var page = 0
    private var picking = false
    private var busy = false
    @Volatile private var focused = false
    private var alert: AlertDialog? = null
    private lateinit var aside: TextView
    private lateinit var body: LinearLayout
    private lateinit var current: View
    private val actions = mutableListOf<View>()
    private var scale = 1f
    private fun px(v: Int) = (v * scale).roundToInt()
    private fun str(id: Int) = getString(id)

    override fun onCreate(state: Bundle?) {
        if (!palette.light) setTheme(R.style.Night)
        super.onCreate(state)
        page = state?.getInt("page", 0)?.coerceIn(0, 2) ?: 0
        resources.displayMetrics.let { scale = min(it.widthPixels / 960f, it.heightPixels / 540f) }
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
    }

    override fun onResume() {
        super.onResume()
        focused = hasWindowFocus()
        if (!::aside.isInitialized || (!busy && !picking && alert == null)) render()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        focused = hasFocus
    }

    override fun onPause() {
        focused = false
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("page", page)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        alert?.dismiss()
        super.onDestroy()
    }

    override fun onBackPressed() {
        if (picking) {
            picking = false
            render()
        } else super.onBackPressed()
    }

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun label(msg: String, size: Int, color: Int = palette.text, strong: Boolean = false) =
        TextView(this).apply {
            text = msg
            setTextSize(TypedValue.COMPLEX_UNIT_PX, px(size).toFloat())
            setTextColor(color)
            if (strong) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            includeFontPadding = false
            gravity = Gravity.CENTER_VERTICAL
        }

    private fun row(name: String, value: String, active: Boolean, run: () -> Unit): LinearLayout {
        val title = label(name, 16, strong = true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val tail = label(value, 15, palette.accent, true)
        val line = LinearLayout(this).apply {
            id = View.generateViewId()
            if (Build.VERSION.SDK_INT >= 26) setDefaultFocusHighlightEnabled(false)
            isFocusable = true
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(16), 0, px(16), 0)
            addView(title, LinearLayout.LayoutParams(0, -1, 1f))
            addView(tail)
            setOnClickListener { if (!busy) run() }
        }
        fun paint(focus: Boolean) {
            title.setTextColor(if (focus) palette.onAccent else if (active) palette.accent else palette.text)
            tail.setTextColor(if (focus) palette.onAccent else palette.accent)
            line.background = shape(when {
                focus -> palette.accent
                active -> palette.picked
                else -> palette.surface
            }, px(13))
        }
        line.setOnFocusChangeListener { _, focus -> paint(focus) }
        paint(false)
        return line
    }

    private fun action(name: String, value: String = "›", marked: Boolean = false, run: () -> Unit) {
        val view = row(name, value, marked, run)
        view.nextFocusLeftId = current.id
        body.addView(view, LinearLayout.LayoutParams(-1, px(47)).apply { bottomMargin = px(7) })
        actions += view
    }

    private fun note(msg: String, highlighted: Boolean = false) {
        body.addView(label(msg, 14, if (highlighted) palette.accent else palette.quiet).apply {
            setLineSpacing(px(2).toFloat(), 1f)
            setPadding(px(2), px(4), px(2), px(13))
        })
    }

    private fun render(message: String? = null, focus: Int = 0) {
        val frame = LinearLayout(this).apply {
            background = Landscape(palette, scene = if (palette.beige) 4 else 3)
            setPadding(px(44), px(33), px(44), px(32))
        }
        val menu = column()
        frame.addView(menu, LinearLayout.LayoutParams(px(283), -1).apply { marginEnd = px(38) })
        menu.addView(label(str(R.string.as_brand), 17, palette.accent, true))
        menu.addView(label(str(R.string.as_title), 29, strong = true).apply {
            setPadding(0, px(4), 0, px(27))
        })
        val tabs = titles.mapIndexed { i, title ->
            val item = row(str(title), if (i == page) "●" else "", i == page) {
                page = i
                picking = false
                render()
            }
            menu.addView(item, LinearLayout.LayoutParams(-1, px(46)).apply { bottomMargin = px(7) })
            item
        }
        current = tabs[page]
        menu.addView(Space(this), LinearLayout.LayoutParams(-1, 0, 1f))
        aside = label(message ?: status(), 14, palette.text).apply {
            setPadding(px(14), px(12), px(14), px(12))
            background = shape(palette.surface, px(14))
        }
        menu.addView(aside, -1, -2)
        val right = column()
        right.addView(label(str(if (picking) R.string.as_limit else titles[page]), 23, strong = true)
            .apply { setPadding(0, px(6), 0, px(16)) })
        body = column()
        val scroll = ScrollView(this).apply {
            isFocusable = false
            isVerticalScrollBarEnabled = false
            addView(body)
        }
        right.addView(scroll, -1, -1)
        frame.addView(right, LinearLayout.LayoutParams(0, -1, 1f))
        actions.clear()
        when (page) {
            0 -> startup()
            1 -> animations()
            else -> if (picking) choose() else backgroundApps()
        }
        tabs.forEachIndexed { index, tab ->
            tab.setOnKeyListener { _, key, event ->
                if (key != KeyEvent.KEYCODE_DPAD_RIGHT) false
                else {
                    if (event.action == KeyEvent.ACTION_DOWN && !busy) {
                        page = index
                        picking = false
                        render()
                    }
                    true
                }
            }
        }
        setContentView(frame)
        val target = actions.getOrNull(focus) ?: actions.first()
        target.isFocusableInTouchMode = true
        target.requestFocus()
        scroll.post { if (target.top > scroll.height - target.height) scroll.scrollTo(0, target.top - px(64)) }
    }

    private fun status(): String {
        if (page == 2) return str(when {
            store.auto -> R.string.as_care_on
            store.prefs.getBoolean("paused", false) -> R.string.as_paused
            else -> R.string.as_care_off
        })
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val ours = packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName == packageName
        return str(if (ours) R.string.as_ready else R.string.as_unassigned) + "\n\n" + str(R.string.as_address)
    }

    private fun open(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: RuntimeException) {
            aside.text = str(R.string.as_unavailable)
        }
    }

    private fun requestHome() {
        if (Build.VERSION.SDK_INT >= 29) {
            val roles = getSystemService(RoleManager::class.java)
            if (roles != null && roles.isRoleAvailable(RoleManager.ROLE_HOME) &&
                !roles.isRoleHeld(RoleManager.ROLE_HOME)) {
                try {
                    // The permission controller needs a calling activity to identify the applicant.
                    startActivityForResult(roles.createRequestRoleIntent(RoleManager.ROLE_HOME), 1)
                    return
                } catch (_: RuntimeException) {
                    // Some TV builds expose the role but omit its request activity.
                }
            }
        }
        open(Intent(Settings.ACTION_HOME_SETTINGS))
    }

    private fun startup() {
        note(str(R.string.as_startup))
        action(str(R.string.as_assign)) { requestHome() }
        note(str(R.string.as_about))
        action(str(R.string.as_connect), "127.0.0.1:" + store.port) {
            task({ LocalAdb.session(store.port) { true } }) { render(str(R.string.as_ok), 1) }
        }
        action(str(R.string.as_dev)) { open(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) }
        action(str(R.string.as_port), store.port.toString()) { prompt(false) }
        if (Build.VERSION.SDK_INT >= 30) {
            action(str(R.string.as_pair)) { prompt(true) }
        }
        note(str(R.string.as_hide))
    }

    private fun show(builder: AlertDialog.Builder) {
        alert = builder.setOnDismissListener { alert = null }.show()
    }

    private fun prompt(pair: Boolean) {
        val fields = column().apply { setPadding(px(20), px(8), px(20), px(4)) }
        fun input(title: Int, secret: Boolean) = EditText(this).apply {
            isSaveEnabled = false
            if (Build.VERSION.SDK_INT >= 26) importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            setHint(title)
            inputType = InputType.TYPE_CLASS_NUMBER or (if (secret) InputType.TYPE_NUMBER_VARIATION_PASSWORD else 0)
            filters = arrayOf(InputFilter.LengthFilter(if (secret) 6 else 5))
            fields.addView(this)
        }
        val port = input(if (pair) R.string.as_pair_port else R.string.as_port, false)
        val code = if (pair) input(R.string.as_code, true) else null
        if (!pair) {
            port.setText(String.format(java.util.Locale.ROOT, "%d", store.port))
            port.selectAll()
        }
        val dialog = AlertDialog.Builder(this).setTitle(if (pair) R.string.as_pair else R.string.as_port)
            .setView(fields).setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(if (pair) R.string.as_pair else R.string.as_save) { _, _ ->
                val n = port.text.toString().toIntOrNull()
                if (n == null || n !in 1024..65535 || (pair && code?.length() != 6)) {
                    aside.text = str(R.string.as_invalid)
                } else if (code != null) {
                    val bytes = ByteArray(6) { code.text[it].code.toByte() }
                    code.text.clear()
                    task({ LocalAdb.pair(n, bytes) }, R.string.as_pair_err) {
                        render(str(R.string.as_pair_done), 3)
                    }
                } else {
                    store.port = n
                    render(focus = 1)
                }
            }
        if (pair) dialog.setMessage(R.string.as_pair_explain)
        show(dialog)
    }

    private fun animations() {
        val backup = store.backup
        if (backup != null) {
            note(str(R.string.as_backup))
            action(str(R.string.as_restore)) { review(backup, true) }
            return
        }
        note(str(R.string.as_anim_note))
        fun preset(label: Int, scale: String, key: String) {
            action(str(label), scale) {
                task({ LocalAdb.session(store.port) { SelfTune.plan(key, it) } }) {
                    if (it.intended.isEmpty()) render(str(R.string.as_nochange)) else review(it, false)
                }
            }
        }
        preset(R.string.as_safe, "0.75×", "safe")
        preset(R.string.as_balanced, "0.5×", "balanced")
        preset(R.string.as_maximum, "0×", "maximum")
    }

    private fun review(plan: SelfTune.Plan, restore: Boolean) {
        val labels = listOf(R.string.as_window, R.string.as_transition, R.string.as_duration)
        fun fmt(scale: String?) = if (scale == "null") str(R.string.as_default_value) else "$scale×"
        val changes = SelfTune.keys.mapIndexedNotNull { index, key ->
            val target = plan.intended[key] ?: return@mapIndexedNotNull null
            val old = fmt(plan.before[key])
            val new = fmt(target)
            str(labels[index]) + "     " + if (restore) "$new  →  $old" else "$old  →  $new"
        }
        show(AlertDialog.Builder(this).setTitle(R.string.as_preview).setMessage(changes.joinToString("\n"))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(if (restore) R.string.as_undo else R.string.as_apply) { _, _ ->
                task({ LocalAdb.session(store.port) { store.tune(plan, restore, it) } }) {
                    render(getString(R.string.as_done, it))
                }
            })
    }

    private fun choose() {
        note(str(R.string.as_list_note))
        val apps = candidates()
        val selected = store.selected
        val names = apps.keys + selected
        if (names.isEmpty()) note(str(R.string.as_empty))
        names.forEachIndexed { index, name ->
            val active = name in selected
            action(apps[name]?.title ?: name, if (active) "✓" else "+", active) {
                if (!active && selected.size >= 8) aside.text = str(R.string.as_limit)
                else {
                    store.selected = if (active) selected - name else selected + name
                    render(focus = index)
                }
            }
        }
        action(str(R.string.as_done_btn)) { picking = false; render() }
    }

    private fun counts(a: Int, b: Int, c: Int) = getString(R.string.as_summary, a, b, c)
    private fun backgroundApps() {
        val chosen = store.selected
        if (PrivacyShield.state.active) note(str(R.string.shield_care), true)
        note(str(R.string.as_care_note))
        action(str(R.string.as_pick), chosen.size.toString() + " / 8") { picking = true; render() }
        if (chosen.isNotEmpty()) {
            action(str(if (store.auto) R.string.as_disable else R.string.as_enable), if (store.auto) "✓" else "›") {
                if (store.auto) {
                    store.auto = false
                    render(focus = 1)
                } else {
                    show(AlertDialog.Builder(this).setTitle(R.string.as_enable).setMessage(R.string.as_care_confirm)
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(R.string.as_start) { _, _ ->
                            task({ LocalAdb.session(store.port) { true } }) {
                                store.auto = true
                                store.prefs.edit().remove("paused").apply()
                                render(focus = 1)
                            }
                        })
                }
            }
            action(str(R.string.as_minutes), getString(R.string.as_mins, store.interval)) {
                store.interval = when (store.interval) { 10 -> 30; 30 -> 60; else -> 10 }
                render(focus = 2)
            }
            action(str(R.string.as_manual)) {
                val eligible = chosen.intersect(candidates().keys)
                if (eligible.isEmpty()) aside.text = str(R.string.as_empty)
                else task({
                    LocalAdb.session(store.port) { shell ->
                        CarePolicy.run(eligible) { cmd ->
                            if (!focused && cmd.startsWith("am kill ")) throw IOException("Lost focus")
                            shell(cmd)
                        }.also { store.record(it) }
                    }
                }) { report ->
                    render(focus = 3)
                    val details = report.released.map { it + "  ·  " + str(R.string.as_released) } +
                        report.stillRunning.map { it + "  ·  " + str(R.string.as_running) } +
                        report.skipped.map { (name, reason) -> "$name  ·  $reason" }
                    show(AlertDialog.Builder(this).setTitle(R.string.as_report)
                        .setMessage(details.joinToString("\n\n")).setPositiveButton(android.R.string.ok, null))
                }
            }
        }
        val p = store.prefs
        val last = p.getLong("last", 0)
        if (last > 0) {
            note(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(last)) + "\n" +
                counts(p.getInt("released", 0), p.getInt("running", 0), p.getInt("skipped", 0)), true)
        }
    }

    private fun <T> task(work: () -> T, error: Int = R.string.as_error, success: (T) -> Unit) {
        if (busy) return
        busy = true
        aside.text = str(R.string.as_working)
        fun finishTask(result: () -> Unit) = runOnUiThread {
            if (!isDestroyed && !isFinishing) {
                busy = false
                result()
            }
        }
        AutoCare.worker.execute {
            try {
                val value = work()
                finishTask { success(value) }
            } catch (e: SelfTune.Failure) {
                finishTask { render(e.message ?: str(error)) }
            } catch (_: Exception) {
                finishTask { render(str(error)) }
            } catch (_: LinkageError) {
                finishTask { render(str(error)) }
            }
        }
    }
}
