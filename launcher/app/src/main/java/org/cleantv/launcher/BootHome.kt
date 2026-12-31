@file:Suppress("DEPRECATION")
package org.cleantv.launcher

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings

internal data class HomeScreen(val ours: Boolean, val label: String?, val component: String? = null)

internal fun Context.resolvedHome(): HomeScreen = runCatching {
    val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
    val pm = packageManager
    val candidates = pm.queryIntentActivities(home, PackageManager.MATCH_DEFAULT_ONLY).map {
        ComponentName(it.activityInfo.packageName, it.activityInfo.name).flattenToShortString()
    }.toSet()
    val activity = pm.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo
    val id = activity?.let { ComponentName(it.packageName, it.name).flattenToShortString() }
    if (activity != null && StartupPolicy.isUsableHome(id, candidates)) {
        val label = runCatching { activity.loadLabel(pm).toString().lineSequence().first().take(48) }
            .getOrDefault(activity.packageName)
        HomeScreen(id == HomeAdb.OURS, label, id)
    } else HomeScreen(false, null)
}.getOrDefault(HomeScreen(false, null))

/** Optional, disabled at install. No background service, ongoing retries or screen monitoring. */
class BootHome : BroadcastReceiver() {
    companion object {
        private fun component(context: Context) = ComponentName(context, BootHome::class.java)
        fun enabled(context: Context) = context.packageManager.getComponentEnabledSetting(component(context)) ==
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED

        fun permissionNeeded(context: Context) = StartupPolicy.permissionNeeded(
            Build.VERSION.SDK_INT, runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false))

        fun setEnabled(context: Context, enable: Boolean) {
            require(!enable || !permissionNeeded(context))
            // A TV may be restarted immediately after the user confirms this choice.
            val flags = PackageManager.DONT_KILL_APP or
                (if (Build.VERSION.SDK_INT >= 30) PackageManager.SYNCHRONOUS else 0)
            context.packageManager.setComponentEnabledSetting(component(context),
                if (enable) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, flags)
            check(enabled(context) == enable)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED || !enabled(context)) return
        val app = context.applicationContext
        TvDiagnostics.event(app, "boot_received")
        val pending = goAsync()
        // Let the preroll of the TV firmware finish. Stay within the broadcast time budget.
        Handler(Looper.getMainLooper()).postDelayed({
            try {
                val screen = app.getSystemService(PowerManager::class.java)
                val guard = app.getSystemService(KeyguardManager::class.java)
                if (StartupPolicy.canOpen(enabled(app), permissionNeeded(app),
                        screen?.isInteractive == true, guard?.isKeyguardLocked != false)) {
                    TvDiagnostics.event(app, "boot_open")
                    app.startActivity(Intent(app, MainActivity::class.java)
                        .setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } else TvDiagnostics.event(app, "boot_skipped")
            } catch (_: RuntimeException) {
                TvDiagnostics.event(app, "boot_error")
                // Starting an activity is subject to OEM policy. Never loop or wake the display.
                android.util.Log.w("CatTV", "Boot launch unavailable")
            } finally {
                pending.finish()
            }
        }, 5000L)
    }
}
