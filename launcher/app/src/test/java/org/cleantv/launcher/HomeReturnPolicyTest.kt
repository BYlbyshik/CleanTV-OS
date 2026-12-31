package org.cleantv.launcher

import org.junit.Assert.*
import org.junit.Test

class HomeReturnPolicyTest {
    private val tv = "com.google.android.tvlauncher"
    private val screen = "$tv/.MainActivity"
    private val p = HomeReturnPolicy

    @Test fun requiresEnabledSystemHomeWithExactPackage() {
        assertTrue(p.eligible(tv, true, true, true, screen, screen))
        assertFalse(p.eligible(tv, false, true, true, screen, screen))
        assertFalse(p.eligible(tv, true, false, true, screen, screen))
        assertFalse(p.eligible(tv, true, true, false, screen, screen))
        assertFalse(p.eligible(tv, true, true, true, screen, "evil/.MainActivity"))
        assertFalse(p.eligible("com.android.settings", true, true, true,
            "com.android.settings/.FallbackHome", "com.android.settings/.FallbackHome"))
    }

    @Test fun anotherDefaultOrUnresolvedChooserDoesNotQualify() {
        assertFalse(p.eligible(tv, true, true, true, null, screen))
        assertFalse(p.eligible(tv, true, true, true, "org.example.newhome/.Main", screen))
        assertTrue(p.eligible(tv, true, true, true, HomeAdb.OURS, screen))
        val stock = "com.android.launcher3"
        val id = "$stock/.uioverrides.QuickstepLauncher"
        assertTrue(p.eligible(stock, true, true, true, id, id))
        assertFalse(p.eligible(stock, true, true, true, HomeAdb.OURS, id))
    }

    private fun matches(pkg: String? = tv, activity: String? = "$tv.MainActivity",
                        event: Long = 4900, on: Boolean = true, locked: Boolean = false) =
        p.matches(pkg, activity, tv, "$tv.MainActivity", "$tv.RealHome", event, 5000, on, locked)

    @Test fun exactWindowOnlyIncludingAnExplicitActivityAlias() {
        assertTrue(matches())
        assertTrue(matches(activity = "$tv.RealHome"))
        assertFalse(matches(activity = "$tv.SettingsActivity"))
        assertFalse(matches(activity = "$tv.MainActivityOther"))
        assertFalse(matches(activity = null))
        assertFalse(matches(pkg = "com.mitv.tvhome.atv"))
        assertFalse(matches(pkg = null))
        assertFalse(p.matches(tv, null, tv, "$tv.MainActivity", null, 0, 0, true, false))
    }

    @Test fun ignoresStaleEventsScreenOffAndLockScreen() {
        assertFalse(matches(event = 3450))
        assertFalse(matches(event = 5001))
        assertFalse(matches(on = false))
        assertFalse(matches(locked = true))
    }

    @Test fun suppressesDuplicateWindowsAndAllowsIntentionalExit() {
        val gate = HomeReturnPolicy.Gate()
        assertTrue(gate.take(1000))
        assertFalse(gate.take(1001))
        assertFalse(gate.take(2799))
        assertTrue(gate.take(2800))
        gate.pause(2900)
        assertFalse(gate.take(10000))
        assertTrue(gate.take(17900))
    }

    @Test fun returnDiagnosticsUseKnownCodesOnly() {
        val first = DiagnosticLog.append("", 1, "home_return_request")!!
        val second = DiagnosticLog.append(first, 2, "home_return_error")!!
        assertEquals(2, DiagnosticLog.read(second).size)
        assertNull(DiagnosticLog.append(second, 3, "home_return_request $screen"))
    }
}
