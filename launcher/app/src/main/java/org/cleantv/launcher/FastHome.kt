package org.cleantv.launcher

import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import java.util.concurrent.atomic.AtomicBoolean

/** Optional acceleration of an already approved Home gesture on Android 11.
 * No daemon or polling. The ordinary launch remains available without ADB.
 */
internal object FastHome {
    const val KEY = "fastHome.component"
    val supported get() = Build.VERSION.SDK_INT == 30
    private val main by lazy { Handler(Looper.getMainLooper()) }
    fun saved(context: Context) = SetupStore(context).prefs.getString(KEY, null)
    fun clear(context: Context) {
        if (saved(context) != null) SetupStore(context).prefs.edit().remove(KEY).apply()
    }

    fun eligible(context: Context, target: ReturnTarget?) = supported && target != null &&
        (HomeShortcut.ready(context, target) || HomeReturn.active(context, target))

    fun active(context: Context, target: ReturnTarget?) =
        eligible(context, target) && saved(context) == target?.id

    fun request(context: Context, target: ReturnTarget, service: Boolean, normal: () -> Unit) {
        val app = context.applicationContext
        if (!active(app, target)) {
            normal()
            return
        }
        val port = SetupStore(app).port
        val start = SystemClock.elapsedRealtime()
        val claimed = AtomicBoolean()
        fun valid(): Boolean {
            val current = HomeReturn.target(app)
            return target.id == current?.id && active(app, current) &&
                HomeReturn.active(app, current) == service && SetupStore(app).port == port &&
                app.getSystemService(PowerManager::class.java)?.isInteractive == true &&
                app.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == false
        }
        val fallback = Runnable {
            if (claimed.compareAndSet(false, true) && SystemClock.elapsedRealtime() - start in 0L..1300L &&
                valid() && !MainActivity.visible) {
                TvDiagnostics.event(app, "fast_unavailable")
                normal()
            }
        }
        main.postDelayed(fallback, FastHomePolicy.WINDOW_MS)
        AutoCare.worker.execute {
            fun live() = !claimed.get() && FastHomePolicy.fresh(SystemClock.elapsedRealtime() - start)
            if (!live()) return@execute
            var attempted = false
            val result = try {
                LocalAdb.session(port, auto = true) { shell ->
                    FastHomePolicy.launch(target.id, shell, { live() && valid() }) {
                        attempted = live() && claimed.compareAndSet(false, true)
                        attempted
                    }
                }
            } catch (_: Exception) { false }
            catch (_: LinkageError) { false }
            main.post {
                main.removeCallbacks(fallback)
                when {
                    result -> TvDiagnostics.event(app, "fast_request")
                    !claimed.get() -> fallback.run()
                    attempted -> {
                        TvDiagnostics.event(app, "fast_unavailable")
                        if (!MainActivity.visible && valid() && FastHomePolicy.fresh(
                                SystemClock.elapsedRealtime() - start)) normal()
                    }
                    else -> TvDiagnostics.event(app, "fast_unavailable")
                }
            }
        }
    }
}
