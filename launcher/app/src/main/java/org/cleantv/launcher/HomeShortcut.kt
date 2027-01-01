@file:Suppress("DEPRECATION")
package org.cleantv.launcher

import android.app.KeyguardManager
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock

/** Resolve a real, accessible system screen before launching it. Never call a TV placeholder. */
internal fun Context.systemScreen(intent: Intent): Intent? = runCatching {
    val info = packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
        .mapNotNull { it.activityInfo }
        .firstOrNull { canOpenPublicActivity(it, requireSystem = true) &&
            HomeShortcutPolicy.screen(it.name, it.targetActivity) } ?: return@runCatching null
    Intent(intent).setClassName(info.packageName, info.name)
}.getOrNull()

/**
 * Optional Android TV fallback. AOSP 11 announces a Home press with reason=homekey
 * in startDockOrHome. This broadcast is registered-only and is not guaranteed by OEMs.
 * Receive only from privileged system senders. Never send or consume key events.
 */
internal object HomeShortcut {
    private const val KEY = "stockComponent"
    private val handler by lazy { Handler(Looper.getMainLooper()) }
    @Volatile private var registered = false
    private var pending: Runnable? = null
    private val gate = HomeReturnPolicy.Gate()
    private fun prefs(context: Context) = context.getSharedPreferences("homeShortcut", Context.MODE_PRIVATE)
    val supported get() = HomeShortcutPolicy.supportsSignal(Build.VERSION.SDK_INT)
    fun approved(context: Context): String? = if (supported) prefs(context).getString(KEY, null) else null

    fun ready(context: Context, target: ReturnTarget?) = registered && target != null &&
        approved(context) == target.id && !BootHome.permissionNeeded(context) && !HomeReturn.active(context, target)

    fun select(context: Context, target: ReturnTarget?): Boolean {
        if (target != null && (!supported || HomeReturn.target(context)?.id != target.id ||
                BootHome.permissionNeeded(context) || HomeReturn.active(context, target))) return false
        if (target?.id != approved(context)) FastHome.clear(context)
        prefs(context).edit().putString(KEY, target?.id).apply()
        sync(context)
        return target == null || registered
    }

    /** Main thread only. No service, periodic polling, key list or network traffic. */
    fun sync(context: Context) {
        val app = context.applicationContext
        if (approved(app) == null || BootHome.permissionNeeded(app)) {
            pending?.let { handler.removeCallbacks(it) }
            pending = null
            if (registered) runCatching { app.unregisterReceiver(receiver) }
            registered = false
            return
        }
        if (registered) return
        registered = runCatching {
            val filter = IntentFilter(Intent.ACTION_CLOSE_SYSTEM_DIALOGS)
            // Signature permission checked on the SENDER, not requested by CatTV.
            val sender = "android.permission.STOP_APP_SWITCHES"
            if (Build.VERSION.SDK_INT >= 33)
                app.registerReceiver(receiver, filter, sender, null, Context.RECEIVER_NOT_EXPORTED)
            else registerLegacy(app, filter, sender)
            true
        }.getOrDefault(false)
    }

    // The exported flags were added in API 33. On earlier platforms require the
    // system sender permission instead of accepting an unprotected broadcast.
    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    private fun registerLegacy(app: Context, filter: IntentFilter, sender: String) {
        check(Build.VERSION.SDK_INT < 33)
        app.registerReceiver(receiver, filter, sender, null)
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!registered || !HomeShortcutPolicy.isHome(intent.action, intent.getStringExtra("reason"))) return
            val start = SystemClock.uptimeMillis()
            if (!gate.take(start)) return
            val app = context.applicationContext
            TvDiagnostics.event(app, "shortcut_received")
            val task = Runnable {
                pending = null
                val target = HomeReturn.target(app) ?: return@Runnable
                if (!registered || MainActivity.visible || !HomeShortcutPolicy.canReturn(approved(app), target.id,
                        app.getSystemService(PowerManager::class.java)?.isInteractive == true,
                        app.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != false,
                        BootHome.permissionNeeded(app), HomeReturn.active(app, target),
                        SystemClock.uptimeMillis() - start)) return@Runnable
                FastHome.request(app, target, false) {
                    try {
                        app.startActivity(Intent(app, MainActivity::class.java)
                            .setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        TvDiagnostics.event(app, "shortcut_request")
                    } catch (_: RuntimeException) {
                        TvDiagnostics.event(app, "home_return_error")
                    }
                }
            }
            pending = task
            // Allow the platform to finish its own Home transition. No retries.
            handler.postDelayed(task, if (FastHome.saved(app) != null) 80L else 260L)
        }
    }
}
