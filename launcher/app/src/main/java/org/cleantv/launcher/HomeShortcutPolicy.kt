package org.cleantv.launcher

/** Do not confuse Recents, Assistant, power dialogs or anonymous dismissals with Home. */
internal object HomeShortcutPolicy {
    // On Android 14+ system_server can defer homekey until CatTV is foreground again.
    // The intent carries no reliable timestamp to reject a stale press.
    fun supportsSignal(sdk: Int) = sdk in 23..33

    fun isHome(action: String?, reason: String?) =
        action == "android.intent.action.CLOSE_SYSTEM_DIALOGS" && reason == "homekey"

    fun canReturn(approved: String?, current: String?, interactive: Boolean, locked: Boolean,
                  permissionNeeded: Boolean, serviceActive: Boolean, elapsed: Long) =
        !approved.isNullOrBlank() && approved == current && interactive && !locked &&
            !permissionNeeded && !serviceActive && elapsed in 0L..1200L

    // AOSP TvSettings registers dummy activities for some Settings actions.
    fun screen(name: String?, alias: String?): Boolean {
        fun supported(value: String) = value.isNotBlank() &&
            value.substringAfterLast('.') !in setOf("EmptyStubActivity", "ResolverActivity", "ChooserActivity")
        return name != null && supported(name) && (alias == null || supported(alias))
    }
}
