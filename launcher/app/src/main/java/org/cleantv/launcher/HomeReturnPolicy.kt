package org.cleantv.launcher

/** Only a system package with a real, enabled HOME entry can qualify. */
internal object HomeReturnPolicy {
    private val tvHomes = setOf("com.google.android.tvlauncher", "com.google.android.apps.tv.launcherx")
    private const val AOSP = "com.android.launcher3"

    fun eligible(pkg: String, system: Boolean, exported: Boolean, enabled: Boolean,
                 current: String?, candidate: String): Boolean {
        if (!system || !exported || !enabled || !candidate.startsWith("$pkg/")) return false
        if (pkg == AOSP) return candidate == current
        // Some TV firmwares explicitly launch Android TV Home even when CatTV holds HOME.
        return pkg in tvHomes && (candidate == current || current == HomeAdb.OURS)
    }

    fun matches(pkg: String?, activity: String?, approvedPackage: String, approvedClass: String,
                aliasTarget: String?, eventTime: Long, now: Long, interactive: Boolean, locked: Boolean): Boolean {
        if (pkg != approvedPackage || activity.isNullOrBlank() || !interactive || locked) return false
        if (eventTime < 0 || eventTime > now || now - eventTime > 1500L) return false
        return activity == approvedClass || activity == aliasTarget
    }

    /** Ignore duplicate events. Never schedule a delayed launch on top of a different window. */
    class Gate {
        private var blockedUntil = 0L
        fun pause(now: Long) { blockedUntil = now + 15_000L }
        fun take(now: Long): Boolean {
            if (now < blockedUntil) return false
            blockedUntil = now + 1800L
            return true
        }
    }
}
