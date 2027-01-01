@file:Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
package org.cleantv.launcher

import android.app.Activity
import android.app.AlertDialog
import android.app.role.RoleManager
import android.content.Intent
import android.net.Uri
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
import org.cleantv.launcher.SetupPlan.Step
import org.cleantv.launcher.SetupPlan.Result

/** A remote-first, local assistant. All privileged tasks use the same serial worker. */
class SetupActivity : Activity() {
    private val store by lazy { SetupStore(applicationContext) }
    private val palette by lazy {
        val style = HomeSettings(getSharedPreferences("home", MODE_PRIVATE)::getInt)
        Palette(style.mode, style.swatch)
    }
    private val titles = listOf(R.string.as_home, R.string.as_tuning, R.string.as_care)
    private var checkingHome = false
    private var checkingGrant = false
    private var grantForKey: String? = null
    private var page = 0
    private var picking = false
    private var review: ProcessReview.Snapshot? = null
    private val deviceSetup by lazy { DeviceSetup(applicationContext, store) }
    private var preview: SetupPlan? = null
    private val included = linkedSetOf<Step>()
    private var outcome: Map<Step, Result>? = null
    private var applying = false
    @Volatile private var abandoned = false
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
        HomeShortcut.sync(this)
        if (!::aside.isInitialized || (!busy && !picking && alert == null)) {
            render()
            if (checkingHome) {
                checkingHome = false
                val ours = resolvedHome().ours && resolvedHome(0).ours && homeRoleHeld() != false
                TvDiagnostics.event(this, if (ours) "home_assigned" else "home_other")
                if (!ours && homeRoleHeld() != true) aside.append("\n\n" + str(R.string.return_alternatives))
            }
            if (checkingGrant) {
                checkingGrant = false
                val target = grantForKey
                grantForKey = null
                if (BootHome.permissionNeeded(this)) aside.text = str(R.string.boot_needs)
                else if (target == null) confirmBoot()
                else if (HomeReturn.target(this)?.id == target) configureKey(HomeReturn.target(this))
                else aside.text = str(R.string.home_conflict)
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        focused = hasFocus
        if (applying && !hasFocus) abandoned = true
    }

    override fun onPause() {
        focused = false
        if (applying) abandoned = true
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
        if (applying) {
            abandoned = true
            aside.text = str(R.string.plan_stopping)
        } else if (preview != null) {
            closePlan()
            render()
        } else if (picking || review != null) {
            review = null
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
                closePlan()
                page = i
                picking = false
                review = null
                render()
            }
            menu.addView(item, LinearLayout.LayoutParams(-1, px(46)).apply { bottomMargin = px(7) })
            item
        }
        current = tabs[page]
        val diagnostics = row(str(R.string.diag_title), "›", false) {
            open(Intent(this, DiagnosticsActivity::class.java))
        }
        menu.addView(diagnostics, LinearLayout.LayoutParams(-1, px(46)))
        menu.addView(Space(this), LinearLayout.LayoutParams(-1, 0, 1f))
        aside = label(message ?: planHint() ?: status(), 14, palette.text).apply {
            setPadding(px(14), px(12), px(14), px(12))
            background = shape(palette.surface, px(14))
        }
        menu.addView(aside, -1, -2)
        val right = column()
        right.addView(label(str(when {
            outcome != null -> R.string.as_report
            preview != null -> R.string.as_preview
            picking -> R.string.as_limit
            review != null -> R.string.scan_title
            else -> titles[page]
        }), 23, strong = true)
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
            0 -> preview?.let { planRows(it) } ?: startup()
            1 -> animations()
            else -> if (picking) choose() else review?.let { processRows(it) } ?: backgroundApps()
        }
        tabs.forEachIndexed { index, tab ->
            tab.setOnKeyListener { _, key, event ->
                if (key != KeyEvent.KEYCODE_DPAD_RIGHT) false
                else {
                    if (event.action == KeyEvent.ACTION_DOWN && !busy) {
                        closePlan()
                        page = index
                        picking = false
                        review = null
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
        val home = resolvedHome()
        val role = homeRoleHeld()
        val target = HomeReturn.target(this, home)
        val title = when {
            FastHome.active(this, target) -> str(R.string.fast_hint)
            home.ours && !resolvedHome(0).ours -> str(R.string.boot_mismatch)
            HomeReturn.active(this, target) -> str(R.string.return_active)
            HomeShortcut.ready(this, target) -> str(R.string.shortcut_test)
            role != null && role != home.ours -> str(R.string.return_conflict)
            home.ours -> str(R.string.as_ready)
            home.label != null -> getString(R.string.home_current, home.label)
            else -> str(R.string.as_unassigned)
        }
        return Build.MODEL.take(32) + "  ·  Android " + Build.VERSION.RELEASE + "\n\n" + title
    }

    private fun open(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: RuntimeException) {
            aside.text = str(R.string.as_unavailable)
        }
    }

    private fun launchSettings(request: Intent, forRole: Boolean = false): Boolean {
        val screen = systemScreen(request) ?: return false
        return try {
            if (forRole) startActivityForResult(screen, 1) else startActivity(screen)
            true
        } catch (_: RuntimeException) { false }
    }

    private fun manualSettings(explain: Int) {
        show(AlertDialog.Builder(this).setTitle(R.string.tv_menu)
            .setMessage(explain)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.tv_menu) { _, _ ->
                if (!launchSettings(Intent(Settings.ACTION_SETTINGS))) aside.text = str(explain)
            })
    }

    private fun requestHome() {
        checkingHome = true
        TvDiagnostics.event(this, "role_picker")
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                val roles = getSystemService(RoleManager::class.java)
                if (roles != null && roles.isRoleAvailable(RoleManager.ROLE_HOME) &&
                    !roles.isRoleHeld(RoleManager.ROLE_HOME)) {
                    if (launchSettings(roles.createRequestRoleIntent(RoleManager.ROLE_HOME), true)) return
                }
            }
        } catch (_: RuntimeException) {
            // Some TVs advertise the role but omit the prompt.
        }
        if (launchSettings(Intent(Settings.ACTION_HOME_SETTINGS))) return
        if (Build.VERSION.SDK_INT >= 24 && launchSettings(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))) return
        checkingHome = false
        manualSettings(R.string.manual_default)
    }

    private fun configureKey(target: ReturnTarget?) {
        val enabled = HomeShortcut.approved(this) != null
        if (!enabled && target == null) return
        val needs = !enabled && BootHome.permissionNeeded(this)
        val message = if (enabled) str(R.string.shortcut_off_hint) else
            getString(R.string.shortcut_consent, target!!.label) +
                if (needs) "\n\n" + str(R.string.shortcut_grant) else ""
        show(AlertDialog.Builder(this).setTitle(R.string.shortcut_title)
            .setMessage(message)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(when {
                enabled -> R.string.shortcut_off
                needs -> R.string.boot_grant_settings
                else -> R.string.shortcut_on
            }) { _, _ ->
                if (needs) {
                    grantForKey = target?.id
                    overlaySettings(true)
                } else {
                    val ok = HomeShortcut.select(this, if (enabled) null else target)
                    render(when {
                        !ok -> str(R.string.shortcut_failed)
                        enabled -> null
                        else -> str(R.string.shortcut_test)
                    })
                }
            })
    }

    private fun configureReturn(target: ReturnTarget?) {
        val saved = HomeReturn.approval(this)
        if (saved != null && (HomeReturnService.connected || saved != target?.id)) {
            show(AlertDialog.Builder(this).setTitle(R.string.return_title)
                .setMessage(R.string.return_disable_hint)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.return_disable) { _, _ ->
                    HomeReturn.select(this, null)
                    render()
                })
            return
        }
        if (target == null) return
        show(AlertDialog.Builder(this).setTitle(R.string.return_title)
            .setMessage(getString(R.string.return_consent, target.label, target.component.packageName))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.return_open) { _, _ ->
                if (HomeReturn.target(this)?.id != target.id) {
                    render(str(R.string.home_conflict))
                    return@setPositiveButton
                }
                HomeReturn.select(this, target)
                if (!launchSettings(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))) {
                    // AOSP TV 11 exposes Accessibility as a fragment only. Keep the explicit
                    // selection so that enabling the service manually still works.
                    render()
                    manualSettings(R.string.manual_access)
                }
            })
    }

    private fun configureFast(target: ReturnTarget?) {
        val saved = FastHome.saved(this)
        if (saved != null) {
            FastHome.clear(this)
            render()
            return
        }
        if (target == null || !FastHome.eligible(this, target)) return
        val port = store.port
        show(AlertDialog.Builder(this).setTitle(R.string.fast_home)
            .setMessage(getString(R.string.fast_consent, target.label))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.shortcut_on) { _, _ ->
                task({ LocalAdb.session(port) { true } }) {
                    val actual = HomeReturn.target(this)
                    if (port == store.port && actual?.id == target.id && FastHome.eligible(this, actual)) {
                        store.prefs.edit().putString(FastHome.KEY, target.id).apply()
                        render(str(R.string.fast_hint))
                    } else render(str(R.string.home_conflict))
                }
            })
    }

    private fun closePlan() {
        preview = null
        outcome = null
        included.clear()
    }

    private fun planHint(): String? {
        val plan = preview ?: return null
        if (outcome != null) return str(R.string.plan_undo)
        if (plan.steps.isEmpty()) return str(R.string.plan_empty)
        return str(R.string.plan_hint)
    }

    private fun stepName(step: Step) = when (step) {
        Step.HOME -> str(R.string.plan_home)
        Step.BOOT -> str(R.string.boot_title)
        Step.ADB_BOOT -> str(R.string.adb_boot_title)
        Step.GUARD -> str(R.string.guard_title)
        Step.FAST -> str(R.string.fast_home)
        else -> getString(R.string.plan_disable, quietLabel(checkNotNull(step.pkg)))
    }

    private fun progress(step: Step, read: Boolean) = runOnUiThread {
        if (busy && !abandoned && !isDestroyed && !isFinishing) {
            val label = if (step.pkg != null) quietLabel(step.pkg) else stepName(step)
            aside.text = getString(if (read) R.string.plan_check else R.string.plan_running, label)
        }
    }

    private fun inspectPlan() {
        abandoned = false
        task({ deviceSetup.inspect { progress(it, true) } }) { plan ->
            preview = plan
            included.clear()
            included.addAll(plan.steps)
            render()
        }
    }

    private fun planRows(plan: SetupPlan) {
        val report = outcome
        if (report != null) {
            for ((step, result) in report) {
                note(stepName(step), true)
                note(str(when (result) {
                    Result.APPLIED -> R.string.plan_applied
                    Result.NOT_NEEDED -> R.string.plan_direct
                    Result.CHANGED -> R.string.plan_changed
                    Result.UNVERIFIED, Result.CHECK_RETURN -> R.string.plan_check_result
                    Result.SKIPPED -> R.string.quiet_skipped
                }))
            }
            if (report[Step.FAST] == Result.APPLIED) note(str(R.string.plan_fast))
            if (report[Step.HOME] == Result.APPLIED) note(str(R.string.home_pinned))
            if (!plan.before.bootAllowed && !resolvedHome().ours &&
                !store.prefs.contains(StartupAdb.TARGET)) note(str(R.string.plan_permission))
            action(str(R.string.as_done_btn)) { closePlan(); render() }
            return
        }
        if (plan.before.direct) note(str(R.string.plan_direct), true)
        if (plan.steps.isEmpty() && !plan.before.direct) note(str(R.string.plan_manual))
        if (!plan.before.bootAllowed && !plan.before.direct && Step.ADB_BOOT !in plan.steps &&
            !store.prefs.contains(StartupAdb.TARGET)) note(str(R.string.plan_permission))
        if (plan.unavailable.isNotEmpty()) {
            note(getString(R.string.plan_excluded, plan.unavailable.joinToString { quietLabel(checkNotNull(it.pkg)) }))
        }
        for (step in plan.steps) {
            if (step == Step.GUARD && plan.guardScope(included).isEmpty()) continue
            val index = actions.size
            val checked = step in included
            action(stepName(step), if (checked) "✓" else "○", checked) {
                if (!included.remove(step)) included.add(step)
                if (plan.guardScope(included).isEmpty()) included.remove(Step.GUARD)
                render(focus = index)
            }
            val risk = when (step) {
                Step.HOME -> R.string.plan_home_hint
                Step.BOOT -> R.string.plan_boot
                Step.ADB_BOOT -> R.string.adb_boot_hint
                Step.GUARD -> R.string.guard_hint
                Step.FAST -> R.string.plan_fast
                Step.PATCHWALL -> R.string.patchwall_risk
                Step.TV_PLUS -> R.string.tvplus_risk
                Step.RECOMMENDATIONS -> R.string.quiet_suggestions_risk
                Step.ANALYTICS -> R.string.quiet_analytics_risk
                Step.STATISTICS -> R.string.statistics_risk
                Step.FEEDBACK -> R.string.feedback_risk
            }
            if (step == Step.GUARD) note(plan.guardScope(included).joinToString { quietLabel(it) }, true)
            note(listOfNotNull(step.pkg, str(risk)).joinToString("  ·  "))
        }
        if (included.isNotEmpty()) {
            action(str(R.string.plan_apply), included.size.toString() + "  ›", true) { runPlan(plan) }
        }
        action(str(if (plan.steps.isEmpty()) R.string.as_done_btn else android.R.string.cancel)) {
            closePlan()
            render()
        }
    }

    private fun runPlan(plan: SetupPlan) {
        if (preview !== plan || outcome != null || included.isEmpty() || !focused) return
        val selected = included.toSet()
        applying = true
        abandoned = false
        val foreground = { !abandoned && focused && !isFinishing && !isDestroyed }
        task({
            try {
                deviceSetup.run(plan, selected, foreground) { progress(it, false) }
            } catch (_: Exception) {
                selected.associateWith { Result.UNVERIFIED }
            } catch (_: LinkageError) {
                selected.associateWith { Result.UNVERIFIED }
            }
        }, progress = R.string.plan_working) { results ->
            applying = false
            val report = results.toMutableMap()
            if (report[Step.FAST] == Result.CHECK_RETURN) {
                report[Step.FAST] = runCatching { deviceSetup.finishReturn(plan, foreground()) }
                    .getOrDefault(Result.UNVERIFIED)
            }
            outcome = report
            render()
        }
    }

    private fun startupOptions() {
        val prefs = store.prefs
        if (prefs.contains(StartupAdb.TARGET)) {
            action(str(R.string.adb_boot_title), str(R.string.yes), true) {
                prefs.edit().remove(StartupAdb.TARGET).apply()
                StartupAdb.disarmIfIdle(applicationContext, store)
                render()
            }
            note(str(R.string.adb_boot_hint))
        }
        val guarded = StartupAdb.guarded(store)
        if (guarded.isEmpty()) return
        action(str(R.string.guard_title), str(R.string.yes), true) {
            prefs.edit().remove(StartupAdb.RECEIPTS).remove(StartupAdb.REPORT).apply()
            StartupAdb.disarmIfIdle(applicationContext, store)
            render(str(R.string.guard_off))
        }
        note(guarded.keys.joinToString { quietLabel(it) })
        note(str(R.string.guard_off_hint))
        val report = prefs.getString(StartupAdb.REPORT, null) ?: return
        val counts = report.split('/').mapNotNull { it.toIntOrNull() }
        if (counts.size == 3) note(getString(R.string.guard_report, counts[0], counts[1], counts[2]), true)
        else note(str(when (report) {
            "retry" -> R.string.adb_boot_retry
            "pending" -> R.string.guard_pending
            else -> R.string.adb_boot_error
        }), true)
    }

    private fun startup() {
        val home = resolvedHome()
        val role = homeRoleHeld()
        val fallback = HomeReturn.target(this, home)
        val active = HomeReturn.active(this, fallback)
        val approved = HomeReturn.approval(this)
        note(if (home.label != null) getString(R.string.return_current, home.label,
            home.component?.substringBefore('/').orEmpty()) else str(R.string.as_startup), true)
        action(str(R.string.plan_title), "›", true) { inspectPlan() }
        startupOptions()
        if (miProfile() && !home.ours && role != true) {
            action(str(R.string.home_pin)) { changeHome(false) }
            note(str(R.string.direct_priority))
        }
        if (FastHome.saved(this) != null || FastHome.eligible(this, fallback)) {
            val on = FastHome.active(this, fallback)
            action(str(R.string.fast_home), str(when {
                on -> R.string.yes
                FastHome.saved(this) != null -> R.string.boot_blocked
                else -> R.string.no
            }), on) { configureFast(fallback) }
        }
        action(str(R.string.as_assign)) { requestHome() }
        action(str(R.string.return_test)) {
            open(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        val backup = store.prefs.getString("previousHome", null)
        if (!miProfile() && !home.ours && role != true) action(str(R.string.home_pin)) { changeHome(false) }
        if (backup != null) action(str(R.string.home_restore)) { changeHome(true) }
        val configured = HomeShortcut.approved(this) != null
        if (HomeShortcut.supported && (configured || (fallback != null && !active))) {
            val ready = HomeShortcut.ready(this, fallback)
            action(str(R.string.shortcut_title), str(when {
                ready -> R.string.yes
                configured -> R.string.boot_blocked
                else -> R.string.no
            }), ready) { configureKey(fallback) }
            note(str(if (ready) R.string.shortcut_test else R.string.shortcut_hint))
        }
        if (Build.VERSION.SDK_INT >= 24 && (fallback != null || approved != null)) {
            val stop = approved != null && (HomeReturnService.connected || approved != fallback?.id)
            action(str(if (stop && !active) R.string.return_disable else R.string.return_title),
                str(if (active) R.string.yes else R.string.no), active) { configureReturn(fallback) }
            note(str(if (active) R.string.return_info else R.string.return_offer))
            if (approved != null && !HomeReturnService.connected && !stop) {
                action(str(R.string.tv_menu)) { manualSettings(R.string.manual_access) }
                action(str(R.string.return_cancel)) {
                    HomeReturn.select(this, null)
                    render()
                }
            }
        }
        val boot = BootHome.enabled(this)
        val needed = BootHome.permissionNeeded(this)
        action(str(R.string.boot_title), str(when {
            boot && needed -> R.string.boot_blocked
            boot -> R.string.yes
            else -> R.string.no
        }), boot && !needed) { confirmBoot() }
        if (Build.VERSION.SDK_INT >= 29 && !needed) {
            action(str(R.string.boot_grant_settings)) { overlaySettings(false) }
        }
        if (Build.MODEL.startsWith("MiTV", true) || Build.MANUFACTURER.equals("Xiaomi", true) ||
            Build.BRAND.equals("Xiaomi", true)) {
            note(str(R.string.home_xiaomi_hint))
            if (miProfile()) action(str(R.string.xiaomi_apps), "ADB  ›") {
                page = 2
                render()
                scan()
            }
            action(str(R.string.home_xiaomi)) { open(Intent(Settings.ACTION_SETTINGS)) }
            for (id in listOf("com.mitv.tvhome.mitvplus", "com.mitv.tvhome.atv")) {
                val app = runCatching { packageManager.getApplicationInfo(id, 0) }.getOrNull() ?: continue
                action(app.loadLabel(packageManager).toString(), str(R.string.app_info)) {
                    openAppInfo(id)
                }
            }
        }
        val connectIndex = actions.size
        note(str(R.string.as_about))
        action(str(R.string.as_connect), "127.0.0.1:" + store.port) {
            task({ LocalAdb.session(store.port) { true } }) { render(str(R.string.as_ok), connectIndex) }
        }
        action(str(R.string.as_dev)) { open(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) }
        action(str(R.string.as_port), store.port.toString()) { prompt(false) }
        if (Build.VERSION.SDK_INT >= 30) {
            action(str(R.string.as_pair)) { prompt(true) }
        }
        note(str(R.string.as_hide))
    }

    private fun openAppInfo(id: String) {
        open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", id, null)))
    }

    private fun overlaySettings(check: Boolean) {
        checkingGrant = check
        val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
        if (Build.VERSION.SDK_INT < 30) intent.data = Uri.parse("package:$packageName")
        if (!launchSettings(intent)) {
            checkingGrant = false
            grantForKey = null
            manualSettings(R.string.manual_overlay)
        }
    }

    private fun confirmBoot() {
        val enabled = BootHome.enabled(this)
        val needGrant = !enabled && BootHome.permissionNeeded(this)
        show(AlertDialog.Builder(this).setTitle(R.string.boot_title)
            .setMessage(when {
                enabled -> R.string.boot_disable_hint
                needGrant -> R.string.boot_grant
                else -> R.string.boot_confirm
            })
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(when {
                enabled -> R.string.boot_disable
                needGrant -> R.string.boot_grant_settings
                else -> R.string.boot_enable
            }) { _, _ ->
                if (needGrant) overlaySettings(true)
                else task({ BootHome.setEnabled(applicationContext, !enabled) },
                    R.string.as_unavailable, R.string.boot_saving) {
                    render(if (enabled) str(R.string.boot_disabled) else str(R.string.boot_enabled))
                }
            })
    }

    private fun changeHome(restore: Boolean) {
        val backup = store.prefs.getString("previousHome", null)
        val target = if (restore) backup?.substringBefore('/') ?: return else "CatTV"
        show(AlertDialog.Builder(this).setTitle(if (restore) R.string.home_restore else R.string.home_pin)
            .setMessage(getString(if (restore) R.string.home_undo_preview else R.string.home_preview, target) +
                if (restore && (BootHome.enabled(this) || store.prefs.contains(StartupAdb.TARGET)))
                    "\n\n" + str(R.string.home_boot_off) else "")
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(if (restore) R.string.as_undo else R.string.as_apply) { _, _ ->
                task({
                    LocalAdb.session(store.port) { shell ->
                        HomeAdb.change(restore, backup, { previous ->
                            if (previous == null && (resolvedHome().component != backup ||
                                    resolvedHome(0).component != backup || homeRoleHeld() == true)) {
                                throw IOException("Unconfirmed Home restore")
                            }
                            if (!store.prefs.edit().putString("previousHome", previous).commit())
                                throw IOException("HOME backup failed")
                        }, roleHeld = { homeRoleHeld() }) { cmd ->
                            if (HomeAdb.allowsWrite(cmd) && !focused) throw IOException("Left setup")
                            shell(cmd)
                        }.let { result ->
                            val restored = restore && result in setOf(HomeAdb.Result.RESTORED, HomeAdb.Result.ALREADY) &&
                                resolvedHome().component == backup
                            val bootOff = !restored || !BootHome.enabled(this) ||
                                runCatching { BootHome.setEnabled(this, false) }.isSuccess
                            result to bootOff
                        }
                    }
                }) { (result, bootOff) ->
                    val actual = resolvedHome()
                    val role = homeRoleHeld()
                    val startup = resolvedHome(0)
                    val expected = if (restore) actual.component == backup && startup.component == backup && role != true
                        else actual.ours && startup.ours && role != false
                    val verified = expected && result in setOf(HomeAdb.Result.APPLIED, HomeAdb.Result.RESTORED, HomeAdb.Result.ALREADY)
                    if (verified && restore) {
                        store.prefs.edit().remove(StartupAdb.TARGET).apply()
                        StartupAdb.disarmIfIdle(applicationContext, store)
                        FastHome.clear(this)
                        HomeReturn.select(this, null)
                        HomeShortcut.select(this, null)
                    }
                    TvDiagnostics.event(this, when {
                        !verified -> "adb_home_failed"
                        restore -> "adb_home_restored"
                        else -> "adb_home_applied"
                    })
                    render(str(when {
                        !bootOff -> R.string.home_check_boot
                        verified && restore -> R.string.home_restored
                        verified -> R.string.home_pinned
                        actual.component != startup.component -> R.string.boot_mismatch
                        role != null && role != actual.ours -> R.string.return_conflict
                        result == HomeAdb.Result.CONFLICT -> R.string.home_conflict
                        result == HomeAdb.Result.UNSUPPORTED -> R.string.home_unsupported
                        else -> R.string.home_no_verify
                    }))
                }
            })
    }

    private fun show(builder: AlertDialog.Builder) {
        alert = builder.setOnDismissListener { if (alert === it) alert = null }.show()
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
                    StartupAdb.disarmIfIdle(applicationContext, store)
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

    private fun miProfile() = ProcessReview.matches(Build.MODEL, Build.VERSION.SDK_INT, Build.ID, Build.DISPLAY)

    private fun scan() {
        task({
            val matched = miProfile()
            val users = candidates().keys
            LocalAdb.session(store.port) { shell -> ProcessReview.scan(users, matched, shell) }
        }) {
            TvDiagnostics.event(this, "care_scan")
            review = it
            render()
        }
    }

    private fun processRows(snapshot: ProcessReview.Snapshot) {
        val apps = candidates()
        note(str(if (snapshot.measured) R.string.scan_about else R.string.scan_unknown))
        if (snapshot.matched) {
            note(str(R.string.scan_xiaomi), true)
            fun group(title: Int, pair: List<String>) {
                if (ProcessReview.offers(snapshot, pair) { quietBackup(it) != null }) {
                    action(str(title), "ADB  ›", true) { quietConfirm(pair, false) }
                }
            }
            group(R.string.quiet_xiaomi, ProcessReview.xiaomiApps)
            group(R.string.quiet_both, ProcessReview.reportingApps)
        }
        action(str(R.string.scan_refresh)) { scan() }
        if (snapshot.rows.isEmpty()) note(str(R.string.scan_empty))
        for (item in snapshot.rows) {
            val user = item.kind == ProcessReview.Kind.USER
            val selected = item.id in store.selected && user
            val memory = item.kib?.let { getString(R.string.scan_rss, it / 1024.0) } ?: "—"
            val index = actions.size
            val managed = snapshot.matched && !user && SystemQuiet.supports(item.id)
            val name = when {
                user -> apps[item.id]?.title ?: item.id
                managed -> quietLabel(item.id)
                else -> item.id
            }
            val prefix = when {
                selected -> "✓  "
                user -> "+  "
                managed -> "ADB  ·  "
                else -> "ⓘ  "
            }
            action(name, prefix + memory, selected || managed) {
                if (managed) {
                    quietConfirm(listOf(item.id), quietBackup(item.id) != null)
                } else if (!user) {
                    val risk = when (item.kind) {
                        ProcessReview.Kind.REPORTING -> R.string.scan_reporting
                        ProcessReview.Kind.SUGGESTIONS -> R.string.scan_suggestions
                        else -> R.string.scan_content
                    }
                    show(AlertDialog.Builder(this).setTitle(item.id)
                        .setMessage(str(risk) + "\n\n" + str(R.string.scan_manual))
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(R.string.app_info) { _, _ -> openAppInfo(item.id) })
                } else if (item.id !in apps) {
                    aside.text = str(R.string.scan_refresh)
                } else if (!selected && store.selected.size >= 8) {
                    aside.text = str(R.string.as_limit)
                } else {
                    store.selected = if (selected) store.selected - item.id else store.selected + item.id
                    render(focus = index)
                }
            }
        }
        action(str(R.string.as_done_btn)) { review = null; render() }
    }

    private fun quietBackup(id: String) = store.prefs.getString("quiet.$id", null)

    private fun quietLabel(id: String) = when (id) {
        "com.miui.tv.analytics" -> str(R.string.quiet_analytics)
        "com.xiaomi.statistic" -> "Xiaomi Statistic"
        "com.google.android.feedback" -> "Google Feedback"
        "com.google.android.tvrecommendations" -> str(R.string.quiet_recommendations)
        "com.mitv.tvhome.atv" -> "PatchWall"
        "com.mitv.tvhome.mitvplus" -> "Xiaomi TV+"
        "com.mitv.tvhome.michannel" -> str(R.string.patchwall_channels)
        else -> id
    }

    /** Use one bounded local session per package. Never apply this from AutoCare. */
    private fun quietConfirm(ids: List<String>, restore: Boolean) {
        if (ids.size != 1 && (restore || ids !in listOf(ProcessReview.xiaomiApps, ProcessReview.reportingApps))) return
        if (!ids.all(SystemQuiet::supports)) return
        val plan = ids.associateWith(::quietBackup)
        if (plan.values.any { (it != null) != restore }) return
        val prompt = buildString {
            append(str(if (restore) R.string.quiet_restore_hint else R.string.quiet_confirm))
            for (id in ids) {
                append("\n\n").append(quietLabel(id)).append('\n').append(id)
                if (!restore) append('\n').append(str(when (id) {
                    "com.miui.tv.analytics" -> R.string.quiet_analytics_risk
                    "com.xiaomi.statistic" -> R.string.statistics_risk
                    "com.google.android.feedback" -> R.string.feedback_risk
                    "com.mitv.tvhome.atv" -> R.string.patchwall_risk
                    "com.mitv.tvhome.mitvplus" -> R.string.tvplus_risk
                    else -> R.string.quiet_suggestions_risk
                }))
            }
            if (!restore) append("\n\n").append(str(R.string.quiet_undo_hint))
        }
        val builder = AlertDialog.Builder(this).setTitle(if (restore) R.string.quiet_restore else R.string.quiet_title)
            .setMessage(prompt)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(if (restore) R.string.quiet_restore else R.string.quiet_apply) { _, _ ->
                task({
                    val results = linkedMapOf<String, SystemQuiet.Result>()
                    for ((pkg, backup) in plan) {
                        if (isFinishing || isDestroyed || quietBackup(pkg) != backup) break
                        val result = try {
                            LocalAdb.session(store.port) { shell ->
                                SystemQuiet.change(pkg, restore, backup, { state ->
                                    val edit = store.prefs.edit().putString("quiet.$pkg", state)
                                    if (state == null && backup != null) {
                                        val receipts = store.prefs.getStringSet(StartupAdb.RECEIPTS, emptySet()).orEmpty()
                                        edit.putStringSet(StartupAdb.RECEIPTS, receipts - backup).remove(StartupAdb.REPORT)
                                    }
                                    if (!edit.commit())
                                        throw IOException("Saving package state failed")
                                    if (state == null) StartupAdb.disarmIfIdle(applicationContext, store)
                                }) { cmd ->
                                    if (SystemQuiet.allowsWrite(cmd) && (!focused || !miProfile() ||
                                            isFinishing || isDestroyed)) throw IOException("Device or focus changed")
                                    shell(cmd)
                                }
                            }
                        } catch (_: Exception) {
                            if (results.isEmpty()) throw IOException("Local ADB unavailable")
                            SystemQuiet.Result.UNVERIFIED
                        }
                        results[pkg] = result
                        TvDiagnostics.event(applicationContext, when (result) {
                            SystemQuiet.Result.APPLIED -> "quiet_applied"
                            SystemQuiet.Result.RESTORED, SystemQuiet.Result.ALREADY -> "quiet_restored"
                            else -> "quiet_unconfirmed"
                        })
                        if (result == SystemQuiet.Result.UNVERIFIED || !focused) break
                    }
                    results
                }) { results ->
                    review = null
                    render()
                    val report = ids.joinToString("\n\n") { pkg ->
                        val message = when (results[pkg]) {
                            SystemQuiet.Result.APPLIED -> R.string.quiet_applied
                            SystemQuiet.Result.RESTORED, SystemQuiet.Result.ALREADY -> R.string.quiet_restored
                            SystemQuiet.Result.CONFLICT -> R.string.quiet_conflict
                            SystemQuiet.Result.UNSUPPORTED -> R.string.quiet_unsupported
                            SystemQuiet.Result.UNVERIFIED -> R.string.quiet_unconfirmed
                            null -> R.string.quiet_skipped
                        }
                        quietLabel(pkg) + "\n" + str(message)
                    }
                    show(AlertDialog.Builder(this).setTitle(R.string.as_report).setMessage(report)
                        .setPositiveButton(android.R.string.ok, null))
                }
            }
        ids.singleOrNull()?.let { pkg ->
            builder.setNeutralButton(R.string.app_info) { _, _ -> openAppInfo(pkg) }
        }
        show(builder)
    }

    private fun backgroundApps() {
        val chosen = store.selected
        if (PrivacyShield.state.active) note(str(R.string.shield_care), true)
        action(str(R.string.scan_title), "ADB  ›") { scan() }
        val backups = ProcessReview.restorable
            .filter { quietBackup(it) != null }
        if (backups.isNotEmpty()) {
            note(str(R.string.quiet_backups), true)
            for (id in backups) action(quietLabel(id), str(R.string.quiet_restore)) {
                quietConfirm(listOf(id), true)
            }
        }
        val shift = backups.size
        note(str(R.string.as_care_note))
        action(str(R.string.as_pick), chosen.size.toString() + " / 8") { picking = true; render() }
        if (chosen.isNotEmpty()) {
            action(str(if (store.auto) R.string.as_disable else R.string.as_enable), if (store.auto) "✓" else "›") {
                if (store.auto) {
                    store.auto = false
                    render(focus = 2 + shift)
                } else {
                    show(AlertDialog.Builder(this).setTitle(R.string.as_enable).setMessage(R.string.as_care_confirm)
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(R.string.as_start) { _, _ ->
                            task({ LocalAdb.session(store.port) { true } }) {
                                store.auto = true
                                store.prefs.edit().remove("paused").apply()
                                render(focus = 2 + shift)
                            }
                        })
                }
            }
            action(str(R.string.scan_low), str(if (store.lowOnly) R.string.yes else R.string.no), store.lowOnly) {
                store.lowOnly = !store.lowOnly
                render(focus = 3 + shift)
            }
            action(str(R.string.as_minutes), getString(R.string.as_mins, store.interval)) {
                store.interval = when (store.interval) { 10 -> 30; 30 -> 60; else -> 10 }
                render(focus = 4 + shift)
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
                    TvDiagnostics.event(this, "care_manual")
                    render(focus = 5 + shift)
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

    private fun <T> task(work: () -> T, error: Int = R.string.as_error, progress: Int = R.string.as_working,
                         success: (T) -> Unit) {
        if (busy) return
        busy = true
        aside.text = str(progress)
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
                TvDiagnostics.event(applicationContext, if (progress == R.string.boot_saving) "boot_error" else "adb_error")
                finishTask { render(str(error)) }
            } catch (_: LinkageError) {
                finishTask { render(str(error)) }
            }
        }
    }
}
