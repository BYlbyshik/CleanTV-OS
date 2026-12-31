@file:Suppress("DEPRECATION")
package org.cleantv.launcher

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import java.util.concurrent.Executors

internal data class ShieldStatus(
    val active: Boolean = false,
    val updating: Boolean = false,
    val exceptions: Set<String> = emptySet(),
    val always: Boolean = false,
    val locked: Boolean = false,
    val error: Boolean = false
)

/** A local packet sink. The app never reads, logs, forwards or responds to packets. */
class PrivacyShield : VpnService() {
    companion object {
        private const val CHANNEL = "isolation"
        private const val NOTICE = 310
        private const val CONFIG = "network_policy"
        private const val TOKENS = "exceptions"
        private const val APPLY = "org.cleantv.launcher.APPLY_SHIELD"
        private var running: PrivacyShield? = null
        internal var changed: (() -> Unit)? = null
        internal var state = ShieldStatus()
            private set

        internal fun saved(ctx: Context): Set<String> = ctx.getSharedPreferences(CONFIG, MODE_PRIVATE)
            .getStringSet(TOKENS, emptySet()).orEmpty().toSet()

        internal fun enable(ctx: Context, selected: Set<String>) {
            require(selected.size <= IsolationPolicy.MAX_EXCEPTIONS)
            // Only the private in-process activity submits a policy. Never take
            // exception IDs from a system intent or an exported entry point.
            ctx.getSharedPreferences(CONFIG, MODE_PRIVATE).edit().putStringSet(TOKENS, selected.toSet()).apply()
            val request = Intent(ctx, PrivacyShield::class.java).setAction(APPLY)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(request) else ctx.startService(request)
        }

        internal fun refresh() { running?.refreshFlags() }

        internal fun stop(ctx: Context) {
            refresh()
            if (state.always || state.locked) return
            // Android keeps an auto-create binding to the VPN while its tunnel
            // is open. Waiting for onDestroy() to close it leaves the VPN live.
            val instance = running
            if (instance != null) instance.disconnect() else ctx.stopService(Intent(ctx, PrivacyShield::class.java))
        }

        private fun publish(next: ShieldStatus) {
            state = next
            changed?.invoke()
        }
    }

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var tunnel: ParcelFileDescriptor? = null
    private var revision = 0L
    private var registered = false
    private val packages = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (running !== this@PrivacyShield) return
            val name = intent.data?.schemeSpecificPart ?: return
            if (name in state.exceptions || saved(context).any { it.substringAfter('|').substringBefore('|') == name }) {
                applyPolicy()
            }
        }
    }

    private fun notification(text: String): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.shield_name),
                NotificationManager.IMPORTANCE_LOW))
            Notification.Builder(this, CHANNEL)
        } else Notification.Builder(this)
        return builder.setSmallIcon(R.drawable.shield)
            .setContentTitle(getString(R.string.shield_name))
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(PendingIntent.getActivity(this, 0,
                Intent(this, PrivacyActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .build()
    }

    private fun foreground(msg: String) {
        val note = notification(msg)
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTICE, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
        } else startForeground(NOTICE, note)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        running = this
        try {
            foreground(getString(R.string.shield_wait))
            if (prepare(this) != null) throw IllegalStateException()
            if (!registered) {
                val filter = IntentFilter().apply {
                    addAction(Intent.ACTION_PACKAGE_ADDED)
                    addAction(Intent.ACTION_PACKAGE_REMOVED)
                    addAction(Intent.ACTION_PACKAGE_CHANGED)
                    addAction(Intent.ACTION_PACKAGE_REPLACED)
                    addDataScheme("package")
                }
                if (Build.VERSION.SDK_INT >= 33) registerReceiver(packages, filter, RECEIVER_NOT_EXPORTED)
                else registerReceiver(packages, filter)
                registered = true
            }
            applyPolicy()
        } catch (_: Exception) {
            publish(state.copy(updating = false, error = true))
            disconnect()
            return START_NOT_STICKY
        }
        // Android may also start this service for a system-configured always-on VPN.
        return START_STICKY
    }

    private fun refreshFlags() {
        if (Build.VERSION.SDK_INT >= 29 && tunnel != null) {
            val next = runCatching { state.copy(always = isAlwaysOn, locked = isLockdownEnabled) }.getOrNull()
            if (next != null && next != state) publish(next)
        }
    }

    private fun establish(ids: Set<String>): ParcelFileDescriptor {
        val configure = PendingIntent.getActivity(this, 1, Intent(this, PrivacyActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val builder = Builder().setSession(getString(R.string.shield_name)).setConfigureIntent(configure)
            .setMtu(1500)
            .addAddress("192.0.2.1", 32).addAddress("2001:db8::1", 128)
            .addDnsServer("192.0.2.2").addDnsServer("2001:db8::2")
            .addRoute("0.0.0.0", 0).addRoute("::", 0)
        if (Build.VERSION.SDK_INT >= 29) builder.setMetered(false)
        for (id in ids) builder.addDisallowedApplication(id)
        // No allowBypass, allowFamily, protect(), upstream socket, or packet reader.
        // TUN has a bounded kernel queue. Packets have no path to a remote host.
        return checkNotNull(builder.establish())
    }

    private fun replace(ids: Set<String>) {
        val previous = tunnel
        tunnel = establish(ids)
        runCatching { previous?.close() }
        publish(ShieldStatus(active = true, exceptions = ids))
        refreshFlags()
        foreground(if (ids.isEmpty()) getString(R.string.shield_strict)
            else getString(R.string.shield_count, ids.size))
    }

    private fun applyPolicy() {
        val requested = saved(this)
        val generation = ++revision
        try {
            // Close all exceptions first on package changes and policy edits.
            // Android switches interfaces when the new establish() succeeds.
            if (tunnel == null || state.exceptions.isNotEmpty()) replace(emptySet())
            else {
                publish(state.copy(error = false, updating = false))
                foreground(getString(R.string.shield_strict))
            }
            if (requested.isEmpty()) return
            publish(state.copy(updating = true))
            worker.execute {
                val permitted = runCatching {
                    IsolationPolicy.allowed(requested, privacyApps()).mapTo(linkedSetOf()) { it.id }
                }.getOrNull()
                main.post {
                    if (generation != revision || running !== this || tunnel == null) return@post
                    try {
                        if (permitted == null) throw IllegalStateException()
                        if (permitted.isNotEmpty()) replace(permitted)
                        publish(state.copy(updating = false, error = permitted.size != requested.size))
                    } catch (_: Exception) {
                        publish(state.copy(updating = false, error = true))
                    }
                }
            }
        } catch (_: Exception) {
            publish(state.copy(updating = false, error = true))
            if (tunnel == null) stopSelf()
        }
    }

    override fun onRevoke() {
        main.post {
            if (running === this) disconnect()
        }
    }

    private fun disconnect() {
        closeTunnel()
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else stopForeground(true)
        stopSelf()
    }

    private fun closeTunnel() {
        revision++
        runCatching { tunnel?.close() }
        tunnel = null
        if (running === this) {
            running = null
            publish(ShieldStatus(error = state.error))
        }
    }

    override fun onDestroy() {
        if (registered) unregisterReceiver(packages)
        worker.shutdownNow()
        closeTunnel()
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else stopForeground(true)
        super.onDestroy()
    }
}
