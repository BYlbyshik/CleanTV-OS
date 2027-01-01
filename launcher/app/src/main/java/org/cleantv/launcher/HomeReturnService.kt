@file:Suppress("DEPRECATION")
package org.cleantv.launcher

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent

internal fun Context.homeRoleHeld(): Boolean? = if (Build.VERSION.SDK_INT < 29) null else runCatching {
    getSystemService(RoleManager::class.java)?.takeIf { it.isRoleAvailable(RoleManager.ROLE_HOME) }
        ?.isRoleHeld(RoleManager.ROLE_HOME)
}.getOrNull()

internal data class ReturnTarget(val component: ComponentName, val alias: String?, val label: String) {
    val id get() = component.flattenToShortString()
}

/** One owner-approved factory HOME activity. Never infer an app from its display name. */
internal object HomeReturn {
    private const val SAVED = "ownerApprovedHome"
    private fun prefs(context: Context) = context.getSharedPreferences("homeReturn", Context.MODE_PRIVATE)
    fun approval(context: Context): String? = prefs(context).getString(SAVED, null)
    fun select(context: Context, target: ReturnTarget?) {
        if (target?.id != approval(context)) FastHome.clear(context)
        prefs(context).edit().putString(SAVED, target?.id).apply()
        if (target == null) HomeReturnService.stop()
    }

    fun target(context: Context, home: HomeScreen = context.resolvedHome()): ReturnTarget? = runCatching {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val options = pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY).mapNotNull { item ->
            val info = item.activityInfo ?: return@mapNotNull null
            val app = info.applicationInfo
            val id = ComponentName(info.packageName, info.name)
            val system = (app.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
            if (!HomeReturnPolicy.eligible(info.packageName, system, info.exported,
                    info.enabled && app.enabled, home.component, id.flattenToShortString())) return@mapNotNull null
            ReturnTarget(id, info.targetActivity, info.loadLabel(pm).toString().lineSequence().first().take(42))
        }.distinctBy { it.id }
        options.singleOrNull()
    }.getOrNull()

    fun active(context: Context, target: ReturnTarget?): Boolean =
        target != null && target.id == approval(context) && HomeReturnService.connected
}

/**
 * Optional, explicitly enabled in Android by the owner. No window contents, keys, gestures,
 * timers or periodic work. The XML limits delivery even before Android calls onServiceConnected.
 */
class HomeReturnService : AccessibilityService() {
    companion object {
        @Volatile private var instance: HomeReturnService? = null
        internal val connected get() = instance != null
        private val gate = HomeReturnPolicy.Gate()
        internal fun allowExit() = gate.pause(SystemClock.uptimeMillis())
        internal fun stop() {
            if (Build.VERSION.SDK_INT >= 24) instance?.disableSelf()
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        val approved = HomeReturn.approval(this)?.let(ComponentName::unflattenFromString)
        if (approved == null) {
            stop()
            return
        }
        // Narrow delivery to the single, previously selected package. Never subscribe to all apps.
        serviceInfo?.let { info ->
            info.packageNames = arrayOf(approved.packageName)
            serviceInfo = info
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val approved = HomeReturn.approval(this) ?: return
        if (event.packageName?.toString() != approved.substringBefore('/')) return
        val target = HomeReturn.target(this)?.takeIf { it.id == approved } ?: return
        val now = SystemClock.uptimeMillis()
        if (!HomeReturnPolicy.matches(event.packageName?.toString(), event.className?.toString(),
                target.component.packageName, target.component.className, target.alias, event.eventTime, now,
                getSystemService(PowerManager::class.java)?.isInteractive == true,
                getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != false)) return
        if (!gate.take(now)) return
        FastHome.request(this, target, true) {
            try {
                startActivity(Intent(this, MainActivity::class.java).setAction(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                TvDiagnostics.event(this, "home_return_request")
            } catch (_: RuntimeException) {
                TvDiagnostics.event(this, "home_return_error")
            }
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }
}
