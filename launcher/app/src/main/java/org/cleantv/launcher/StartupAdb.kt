package org.cleantv.launcher

import android.app.KeyguardManager
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.os.PowerManager
import android.os.SystemClock
import java.util.concurrent.atomic.AtomicBoolean

/** Separate from BootHome. No ADB connection, work or waiting in either receiver. */
class StartupAdb : BroadcastReceiver() {
    companion object {
        internal const val TARGET = "bootAdbTarget"
        internal const val RECEIPTS = "bootReceipts"
        internal const val REPORT = "bootReport"
        private const val FIRST = 3060
        internal const val RETRY = 3061

        internal fun profile() = ProcessReview.matches(Build.MODEL, Build.VERSION.SDK_INT, Build.ID, Build.DISPLAY)
        internal fun receipts(store: SetupStore) = BootChecks.receipts { store.prefs.getString("quiet.$it", null) }
        internal fun guarded(store: SetupStore) = BootChecks.active(receipts(store),
            store.prefs.getStringSet(RECEIPTS, emptySet()).orEmpty())

        internal fun enable(context: Context) {
            if (Build.VERSION.SDK_INT != 30) error("Unsupported Android version")
            context.packageManager.setComponentEnabledSetting(ComponentName(context, StartupAdb::class.java),
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP or PackageManager.SYNCHRONOUS)
        }

        /** No receiver wakeup on future boots after the last opt-in is cleared. */
        internal fun disarmIfIdle(context: Context, store: SetupStore) {
            if (store.prefs.contains(TARGET) || guarded(store).isNotEmpty()) return
            runCatching {
                val receiver = ComponentName(context, StartupAdb::class.java)
                val manager = context.packageManager
                if (manager.getComponentEnabledSetting(receiver) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
                    manager.setComponentEnabledSetting(receiver, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                        PackageManager.DONT_KILL_APP)
                    context.getSystemService(JobScheduler::class.java)?.cancel(RETRY)
                }
            }
        }

        internal fun schedule(context: Context, retry: Boolean) {
            val data = PersistableBundle().apply { putLong("time", SystemClock.elapsedRealtime()) }
            val job = JobInfo.Builder(if (retry) RETRY else FIRST, ComponentName(context, StartupAdbJob::class.java))
                .setExtras(data).setOverrideDeadline(if (retry) 30_000L else 0L)
            if (retry) job.setMinimumLatency(20_000L)
            val scheduler = context.getSystemService(JobScheduler::class.java)
            check(scheduler?.schedule(job.build()) == JobScheduler.RESULT_SUCCESS)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED || Build.VERSION.SDK_INT != 30) return
        val store = SetupStore(context)
        if (!store.prefs.contains(TARGET) && (!profile() || guarded(store).isEmpty())) return
        try {
            schedule(context, false)
        } catch (_: RuntimeException) {
            TvDiagnostics.event(context, "boot_adb_error")
        }
    }
}

/** Short, non-persisted job on the assistant queue. No recurring timer, root or pairing. */
class StartupAdbJob : JobService() {
    private val jobs = mutableMapOf<Int, AtomicBoolean>()
    private val main = Handler(Looper.getMainLooper())

    override fun onStartJob(params: JobParameters): Boolean {
        if (Build.VERSION.SDK_INT != 30) return false
        val active = AtomicBoolean(true)
        jobs.put(params.jobId, active)?.set(false)
        AutoCare.worker.execute {
            try {
                checkStartup(params, active)
            } catch (_: Exception) {
                failed()
            } catch (_: LinkageError) {
                failed()
            } finally {
                main.post {
                    if (jobs[params.jobId] === active) {
                        jobs.remove(params.jobId)
                        jobFinished(params, false)
                    }
                }
            }
        }
        return true
    }

    private fun failed() {
        val store = SetupStore(this)
        if (store.prefs.getString(StartupAdb.REPORT, null) == "pending")
            store.prefs.edit().putString(StartupAdb.REPORT, "error").apply()
        TvDiagnostics.event(this, "boot_adb_error")
    }

    override fun onStopJob(params: JobParameters): Boolean {
        jobs.remove(params.jobId)?.set(false)
        return false
    }

    private fun checkStartup(params: JobParameters, active: AtomicBoolean) {
        val store = SetupStore(this)
        val prefs = store.prefs
        val port = store.port
        val retry = params.jobId == StartupAdb.RETRY
        val target = if (retry) null else prefs.getString(StartupAdb.TARGET, null)
        val guard = if (StartupAdb.profile()) StartupAdb.guarded(store) else emptyMap()
        val scheduled = params.extras.getLong("time")
        fun age() = SystemClock.elapsedRealtime() - scheduled
        fun valid() = active.get() && port == store.port && age() in 0L..120_000L
        fun allowed(id: String, receipt: String) = valid() && StartupAdb.profile() &&
            StartupAdb.guarded(store)[id] == receipt
        fun canOpen() = valid() && prefs.getString(StartupAdb.TARGET, null) == target &&
            !(BootHome.enabled(this) && !BootHome.permissionNeeded(this)) &&
            BootChecks.canLaunch(age(), target, HomeReturn.target(this)?.id,
                getSystemService(PowerManager::class.java)?.isInteractive == true,
                getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != false, MainActivity.visible)

        if (!valid() || (guard.isEmpty() && (target == null || !canOpen()))) return
        var opened = false
        if (guard.isNotEmpty()) prefs.edit().putString(StartupAdb.REPORT, "pending").apply()
        val inventory = try {
            LocalAdb.session(port, auto = true) { shell ->
                opened = true
                // Launch only over the exact approved system Home, before any inventory reads.
                if (target != null && canOpen()) {
                    val started = FastHomePolicy.launch(target, shell, ::canOpen, ::canOpen)
                    TvDiagnostics.event(this, if (started) "boot_adb_open" else "boot_skipped")
                }
                if (guard.isEmpty() || !valid()) return@session null
                shell(ProcessReview.SYSTEM) to shell(BootChecks.DISABLED)
            }
        } catch (e: Exception) {
            // adbd sometimes starts later. Never repeat a launch or a write.
            if (!opened && !retry && guard.isNotEmpty() && valid()) {
                StartupAdb.schedule(this, true)
                prefs.edit().putString(StartupAdb.REPORT, "retry").apply()
                TvDiagnostics.event(this, "boot_adb_retry")
                return
            }
            throw e
        } ?: return
        val results = BootChecks.check(guard, inventory.first, inventory.second, ::allowed) { id, receipt ->
            LocalAdb.session(port, auto = true) { shell ->
                SystemQuiet.reassert(id, receipt, { allowed(id, receipt) }, shell)
            }
        }
        if (!valid() || StartupAdb.guarded(store) != guard) return
        val reapplied = results.values.count { it == SystemQuiet.Reassert.APPLIED }
        val already = results.values.count { it == SystemQuiet.Reassert.ALREADY }
        val missed = guard.size - reapplied - already
        prefs.edit().putString(StartupAdb.REPORT, "$already/$reapplied/$missed").apply()
        TvDiagnostics.event(this, when {
            missed > 0 -> "boot_adb_partial"
            reapplied > 0 -> "boot_adb_applied"
            else -> "boot_adb_ok"
        })
    }
}
