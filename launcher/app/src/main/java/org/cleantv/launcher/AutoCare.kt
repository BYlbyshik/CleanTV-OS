package org.cleantv.launcher

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

internal class SetupStore(context: Context) {
    val prefs: SharedPreferences = context.getSharedPreferences("assistant", Context.MODE_PRIVATE)
    var port: Int
        get() = prefs.getInt("port", 5555)
        set(value) {
            require(value in 1024..65535)
            if (value != port) prefs.edit().putInt("port", value).putBoolean("auto", false)
                .remove("paused").remove(FastHome.KEY)
                .remove(StartupAdb.TARGET).remove(StartupAdb.RECEIPTS).remove(StartupAdb.REPORT).apply()
        }
    var selected: Set<String>
        get() = prefs.getStringSet("selected", emptySet()).orEmpty().toSet()
        set(value) {
            require(value.size <= 8)
            prefs.edit().putStringSet("selected", value.toSet()).putBoolean("auto", false).apply()
        }
    var auto: Boolean
        get() = prefs.getBoolean("auto", false)
        set(value) { prefs.edit().putBoolean("auto", value).apply() }
    var interval: Int
        get() = prefs.getInt("interval", 30).coerceIn(10, 60)
        set(value) { prefs.edit().putInt("interval", value).apply() }

    var lowOnly: Boolean
        get() = prefs.getBoolean("lowOnly", false)
        set(value) { prefs.edit().putBoolean("lowOnly", value).apply() }

    val backup: SelfTune.Plan? get() {
        if (!prefs.getBoolean("backup", false)) return null
        fun read(prefix: String) = SelfTune.keys.mapNotNull { key ->
            prefs.getString(prefix + key, null)?.let { key to it }
        }.toMap()
        return SelfTune.Plan(read("from."), read("to."))
    }

    private fun saveBackup(plan: SelfTune.Plan?) {
        val edit = prefs.edit().putBoolean("backup", plan != null)
        for (key in SelfTune.keys) {
            edit.putString("from.$key", plan?.before?.get(key))
            edit.putString("to.$key", plan?.intended?.get(key))
        }
        // Never allow the first system write until the recovery data is on disk.
        if (!edit.commit()) throw IOException("Backup write failed")
    }

    fun tune(plan: SelfTune.Plan, restore: Boolean, shell: (String) -> String): Int {
        if (restore) {
            check(backup == plan)
            val count = SelfTune.restore(plan, shell)
            saveBackup(null)
            return count
        }
        check(backup == null && plan.intended.isNotEmpty())
        saveBackup(plan)
        try {
            return SelfTune.apply(plan, shell)
        } catch (failure: SelfTune.Failure) {
            if (failure.rollbackComplete) saveBackup(null)
            throw failure
        }
    }

    fun record(report: CarePolicy.Report) {
        prefs.edit().putLong("last", System.currentTimeMillis())
            .putInt("released", report.released.size).putInt("running", report.stillRunning.size)
            .putInt("skipped", report.skipped.size).remove("paused").apply()
    }
}

internal fun Context.candidates() = applications().filterValues { entry ->
    val flags = entry.app?.activityInfo?.applicationInfo?.flags
    flags != null && flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
}

internal object AutoCare {
    val worker by lazy { Executors.newSingleThreadExecutor() }
    private val pending = AtomicBoolean()

    /** Return-to-home only. No receiver, persistent service, polling or automatic ADB pairing. */
    fun onHome(activity: MainActivity) {
        val context = activity.applicationContext
        val store = SetupStore(context)
        if (!store.auto || PrivacyShield.state.active) return
        val window = activity.window.decorView
        window.postDelayed({
            if (!window.hasWindowFocus() || !window.isShown || !store.auto ||
                PrivacyShield.state.active) return@postDelayed
            val now = System.currentTimeMillis()
            val last = store.prefs.getLong("last", 0)
            if (now - last in 0 until store.interval * 60_000L || !pending.compareAndSet(false, true)) return@postDelayed
            worker.execute {
                try {
                    if (store.lowOnly) {
                        val memory = android.app.ActivityManager.MemoryInfo()
                        context.getSystemService(android.app.ActivityManager::class.java)?.getMemoryInfo(memory)
                        if (!memory.lowMemory) {
                            TvDiagnostics.event(context, "care_low_skip")
                            return@execute
                        }
                    }
                    val chosen = store.selected.intersect(context.candidates().keys)
                    if (chosen.isEmpty() || !store.auto || !activity.homeFocused) return@execute
                    var cancelled = false
                    var disconnected = false
                    val report = LocalAdb.session(store.port, auto = true) { shell ->
                        CarePolicy.run(chosen) { cmd ->
                            if (cancelled || !activity.homeFocused || !store.auto || PrivacyShield.state.active ||
                                (cmd.startsWith("am kill ") && cmd.substringAfterLast(' ') !in store.selected)) {
                                cancelled = true
                                throw IOException("No longer active")
                            }
                            if (disconnected) throw IOException("Disconnected")
                            try {
                                shell(cmd)
                            } catch (e: Exception) {
                                disconnected = true
                                throw e
                            }
                        }
                    }
                    if (cancelled || !store.auto) return@execute
                    if (disconnected) throw IOException("Disconnected")
                    store.record(report)
                    TvDiagnostics.event(context, "care_auto")
                } catch (_: Exception) {
                    TvDiagnostics.event(context, "care_paused")
                    store.prefs.edit().putBoolean("auto", false).putBoolean("paused", true).apply()
                } catch (_: LinkageError) {
                    TvDiagnostics.event(context, "care_paused")
                    store.prefs.edit().putBoolean("auto", false).putBoolean("paused", true).apply()
                } finally {
                    pending.set(false)
                }
            }
        }, 2500)
    }
}
