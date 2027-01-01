package org.cleantv.launcher

import org.junit.Assert.*
import org.junit.Test

class HomeShortcutPolicyTest {
    private val rule = HomeShortcutPolicy
    private val action = "android.intent.action.CLOSE_SYSTEM_DIALOGS"

    @Test fun excludesAndroidVersionsWithDeferredHomeBroadcasts() {
        assertTrue(rule.supportsSignal(30))
        assertTrue(rule.supportsSignal(33))
        assertFalse(rule.supportsSignal(34))
        assertFalse(rule.supportsSignal(35))
    }

    @Test fun acceptsOnlyTheHomeReasonOnTheExpectedAction() {
        assertTrue(rule.isHome(action, "homekey"))
        for (reason in listOf(null, "globalactions", "recentapps", "assist", "", "homekey ")) {
            assertFalse(rule.isHome(action, reason))
        }
        assertFalse(rule.isHome("other", "homekey"))
    }

    private fun allowed(approved: String? = "vendor/Launcher", current: String? = "vendor/Launcher",
                        interactive: Boolean = true, locked: Boolean = false, grantNeeded: Boolean = false,
                        service: Boolean = false, delay: Long = 260L) =
        rule.canReturn(approved, current, interactive, locked, grantNeeded, service, delay)

    @Test fun requiresLiveApprovalAndAnUnchangedHome() {
        assertTrue(allowed())
        assertFalse(allowed(approved = null, current = null))
        assertFalse(allowed(current = "vendor/Different"))
        assertFalse(allowed(approved = null))
        assertFalse(allowed(grantNeeded = true))
    }

    @Test fun suppressesDelayedLockedAndDuplicateReturns() {
        assertFalse(allowed(interactive = false))
        assertFalse(allowed(locked = true))
        assertFalse(allowed(delay = 1201))
        assertFalse(allowed(delay = -1))
        assertFalse(allowed(service = true))
    }

    @Test fun skipsDummyTvSettingsAndAliases() {
        assertFalse(rule.screen(null, null))
        assertFalse(rule.screen("com.android.tv.settings.EmptyStubActivity", null))
        assertFalse(rule.screen("com.vendor.Alias", ".EmptyStubActivity"))
        assertFalse(rule.screen("android.ResolverActivity", null))
        assertTrue(rule.screen("com.android.tv.settings.MainSettings", null))
    }
}
