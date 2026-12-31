package org.cleantv.launcher

import org.junit.Assert.*
import org.junit.Test

class StartupPolicyTest {
    @Test fun noRoleForChooserOrFallback() {
        val ids = setOf("android/.ResolverActivity", "android/com.android.internal.app.ResolverActivity",
            "com.android.settings/.FallbackHome", "com.vendor/.ChooserActivity")
        for (id in ids) assertFalse(StartupPolicy.isUsableHome(id, ids))
        assertFalse(StartupPolicy.isUsableHome(null, ids))
        assertFalse(StartupPolicy.isUsableHome(HomeAdb.OURS, ids))
        assertTrue(StartupPolicy.isUsableHome(HomeAdb.OURS, ids + HomeAdb.OURS))
    }

    @Test fun androidTenAndUpRequireUserGrantForBootFallback() {
        assertFalse(StartupPolicy.permissionNeeded(28, false))
        for (api in 29..35) {
            assertTrue(StartupPolicy.permissionNeeded(api, false))
            assertFalse(StartupPolicy.permissionNeeded(api, true))
        }
    }

    @Test fun bootCannotWakeOrUnlockAScreenOrOverrideOptOut() {
        for (bits in 0..15) {
            assertEquals(bits == 5, StartupPolicy.canOpen(bits and 1 != 0, bits and 2 != 0,
                bits and 4 != 0, bits and 8 != 0))
        }
    }
}
