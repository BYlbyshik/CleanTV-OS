package org.cleantv.launcher

internal object StartupPolicy {
    fun permissionNeeded(api: Int, granted: Boolean) = api >= 29 && !granted

    fun canOpen(enabled: Boolean, permissionNeeded: Boolean, interactive: Boolean, locked: Boolean) =
        enabled && !permissionNeeded && interactive && !locked

    fun isUsableHome(component: String?, candidates: Set<String>) =
        component != null && component in candidates &&
            !component.endsWith(".FallbackHome") && !component.startsWith("android/") &&
            !component.endsWith(".ResolverActivity") && !component.endsWith(".ChooserActivity")
}
