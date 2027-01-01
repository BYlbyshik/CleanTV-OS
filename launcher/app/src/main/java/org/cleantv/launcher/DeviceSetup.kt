package org.cleantv.launcher

import android.content.Context
import android.os.Build
import java.io.IOException
import org.cleantv.launcher.SetupPlan.Step
import org.cleantv.launcher.SetupPlan.Result

/** Uses the same local-only transport and rollback records as individual actions. */
internal class DeviceSetup(private val context: Context, private val store: SetupStore) {
    private val prefs get() = store.prefs
    private fun backup(id: String) = prefs.getString("quiet.$id", null)
    private fun profile() = ProcessReview.matches(Build.MODEL, Build.VERSION.SDK_INT, Build.ID, Build.DISPLAY)

    private fun state(): SetupPlan.State {
        val home = context.resolvedHome()
        val target = HomeReturn.target(context, home)
        val allowed = !BootHome.permissionNeeded(context)
        val approved = HomeShortcut.approved(context)
        val fast = target?.takeIf {
            FastHome.supported && FastHome.saved(context) == null &&
                (HomeReturn.active(context, it) ||
                    (allowed && (approved == null || approved == it.id)))
        }
        val bootTarget = target?.takeIf {
            FastHome.supported && !allowed && !prefs.contains(StartupAdb.TARGET)
        }
        val unguarded = if (profile()) StartupAdb.receipts(store) - StartupAdb.guarded(store).keys else emptyMap()
        return SetupPlan.State(store.port, home.component, context.resolvedHome(0).component,
            context.homeRoleHeld(), prefs.getString("previousHome", null), BootHome.enabled(context),
            allowed, fast?.id, profile(), bootTarget?.id, unguarded)
    }

    fun inspect(progress: (Step) -> Unit): SetupPlan {
        val port = store.port
        return LocalAdb.session(port) { shell ->
            val current = state()
            check(port == current.port)
            SetupPlan.inspect(current, { backup(it) != null }, shell, progress)
        }
    }

    private fun pin(plan: SetupPlan, allowed: () -> Boolean): Result {
        val before = plan.before
        val expected = before.home ?: return Result.CHANGED
        fun sameHome() = context.resolvedHome().component == expected &&
            context.resolvedHome(0).component == before.startup && context.homeRoleHeld() == before.role
        if (!sameHome() || prefs.getString("previousHome", null) != before.previous) return Result.CHANGED
        val result = LocalAdb.session(before.port, auto = true) { shell ->
            HomeAdb.change(false, before.previous, { previous ->
                if (previous != expected || !allowed() || !sameHome() ||
                    prefs.contains("previousHome") ||
                    !prefs.edit().putString("previousHome", previous).commit())
                    throw IOException("Home snapshot changed")
            }, roleHeld = { context.homeRoleHeld() }) { cmd ->
                if (HomeAdb.allowsWrite(cmd) && (!allowed() || !sameHome() ||
                        prefs.getString("previousHome", null) != expected))
                    throw IOException("Home no longer matches")
                shell(cmd)
            }
        }
        val ok = result in setOf(HomeAdb.Result.APPLIED, HomeAdb.Result.ALREADY) && state().direct
        TvDiagnostics.event(context, if (ok) "adb_home_applied" else "adb_home_failed")
        return when {
            ok -> Result.APPLIED
            result == HomeAdb.Result.CONFLICT -> Result.CHANGED
            else -> Result.UNVERIFIED
        }
    }

    private fun disable(plan: SetupPlan, step: Step, allowed: () -> Boolean): Result {
        val id = checkNotNull(step.pkg)
        if (!profile() || !plan.before.xiaomi || backup(id) != null) return Result.CHANGED
        val ticket = plan.ticket(step)
        val result = LocalAdb.session(plan.before.port, auto = true) { shell ->
            SystemQuiet.change(id, false, backup(id), { record ->
                // Once the shell reports a write, keep its receipt even if the owner leaves.
                val original = backup(id)
                if (record == null || (original == null && (record != ticket || !allowed())) ||
                    (original != null && original != ticket) ||
                    !prefs.edit().putString("quiet.$id", record).commit())
                    throw IOException("Package backup changed")
            }, expected = ticket) { cmd ->
                if (SystemQuiet.allowsWrite(cmd) && (!allowed() || !profile() || backup(id) != ticket))
                    throw IOException("Package approval changed")
                shell(cmd)
            }
        }
        TvDiagnostics.event(context, if (result == SystemQuiet.Result.APPLIED) "quiet_applied" else "quiet_unconfirmed")
        return when (result) {
            SystemQuiet.Result.APPLIED -> Result.APPLIED
            SystemQuiet.Result.UNVERIFIED -> Result.UNVERIFIED
            else -> Result.CHANGED
        }
    }

    fun run(plan: SetupPlan, chosen: Set<Step>, foreground: () -> Boolean,
            progress: (Step) -> Unit): Map<Step, Result> {
        val before = plan.before
        fun allowed() = foreground() && store.port == before.port && profile() == before.xiaomi
        // Reconfirm the owner and local endpoint before any writes, even for boot-only plans.
        if (!allowed()) return chosen.associateWith { Result.SKIPPED }
        LocalAdb.session(before.port, auto = true) { check(it("am get-current-user") == "0") }
        if (state() != before) return chosen.associateWith { Result.CHANGED }
        val approved = before.unguarded.toMutableMap()
        return plan.run(chosen, ::allowed) { step ->
            progress(step)
            when (step) {
                Step.HOME -> pin(plan, ::allowed)
                Step.BOOT -> {
                    if (!allowed() || BootHome.enabled(context) || BootHome.permissionNeeded(context))
                        Result.CHANGED
                    else {
                        BootHome.setEnabled(context, true)
                        Result.APPLIED
                    }
                }
                Step.ADB_BOOT -> {
                    val target = before.adbBootTarget
                    val now = state()
                    when {
                        now.direct -> Result.NOT_NEEDED
                        target == null || !allowed() || now.adbBootTarget != target ||
                            now.home != target || now.startup != target -> Result.CHANGED
                        else -> {
                            StartupAdb.enable(context)
                            check(allowed() && prefs.edit().putString(StartupAdb.TARGET, target).commit())
                            Result.APPLIED
                        }
                    }
                }
                Step.FAST -> if (state().direct) Result.NOT_NEEDED else Result.CHECK_RETURN
                Step.GUARD -> {
                    val scope = plan.guardScope(chosen)
                    val live = StartupAdb.receipts(store)
                    if (!profile() || !allowed() || approved.isEmpty() || approved.keys != scope ||
                        approved.any { (id, receipt) -> live[id] != receipt }) Result.CHANGED
                    else {
                        StartupAdb.enable(context)
                        val entries = (StartupAdb.guarded(store) + approved).values.toSet()
                        check(allowed() && prefs.edit().putStringSet(StartupAdb.RECEIPTS, entries)
                            .remove(StartupAdb.REPORT).commit())
                        Result.APPLIED
                    }
                }
                else -> disable(plan, step, ::allowed).also { result ->
                    if (result == Result.APPLIED) {
                        val id = checkNotNull(step.pkg)
                        approved[id] = checkNotNull(backup(id))
                    }
                }
            }
        }
    }

    /** Must run on the UI thread after the worker finishes, even for mixed outcomes. */
    fun finishReturn(plan: SetupPlan, foreground: Boolean): Result {
        val expected = plan.before.returnTarget ?: return Result.CHANGED
        val now = state()
        if (now.direct) return Result.NOT_NEEDED
        if (!foreground || now.port != plan.before.port || now.home != expected ||
            now.returnTarget != expected) return Result.CHANGED
        val target = HomeReturn.target(context)?.takeIf { it.id == expected } ?: return Result.CHANGED
        if (!FastHome.eligible(context, target) && !HomeShortcut.select(context, target))
            return Result.UNVERIFIED
        if (!FastHome.eligible(context, target)) return Result.CHANGED
        prefs.edit().putString(FastHome.KEY, target.id).apply()
        return if (FastHome.active(context, target)) Result.APPLIED else Result.UNVERIFIED
    }
}
