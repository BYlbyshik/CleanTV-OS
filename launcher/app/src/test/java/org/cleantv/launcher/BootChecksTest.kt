package org.cleantv.launcher

import org.junit.Assert.*
import org.junit.Test

class BootChecksTest {
    private val id = "com.miui.tv.analytics"
    private val next = "com.xiaomi.statistic"
    private val record = "q1|RTT2.211214.001.1065|$id|10123|77|1|written"
    private val other = record.replace(id, next)
    private val both = linkedMapOf(id to record, next to other)
    private val rows = "package:$id\npackage:$next"

    @Test fun approvalsAreForExactSavedReceiptsOnly() {
        assertTrue(BootChecks.receipts { record.replace("written", "planned") }.isEmpty())
        assertEquals(mapOf(id to record), BootChecks.receipts { record })
        assertEquals(both, BootChecks.receipts { both[it] })
        assertTrue(BootChecks.active(both, setOf(id, next, record.replace("|77|", "|78|"))).isEmpty())
        assertEquals(mapOf(next to other), BootChecks.active(both, setOf(other)))
        assertTrue(BootChecks.active(emptyMap(), setOf(other)).isEmpty())
    }

    @Test fun alreadyDisabledNeedsNoWritesAndPrefixesAreIgnored() {
        assertTrue(LocalCommands.allowed(BootChecks.DISABLED))
        assertFalse(LocalCommands.allowed(BootChecks.DISABLED + " && reboot"))
        val result = BootChecks.check(both, "package:$next.extra", rows,
            { _, _ -> true }) { _, _ -> throw AssertionError() }
        assertEquals(setOf(SystemQuiet.Reassert.ALREADY), result.values.toSet())
    }

    @Test fun rolledBackAndChangedStatesAreNeverAssumedToBeOff() {
        for (on in listOf("", rows)) {
            val result = BootChecks.check(both, on, on, { _, _ -> true }) { _, _ -> throw AssertionError() }
            assertEquals(2, result.size)
            assertTrue(result.values.all { it == SystemQuiet.Reassert.SKIPPED })
        }
        assertThrows(IllegalArgumentException::class.java) {
            BootChecks.check(both, rows, "Permission denied", { _, _ -> true }) { _, _ -> throw AssertionError() }
        }
    }

    @Test fun onlyReenabledPackagesReachTheDeviceVerifier() {
        val result = BootChecks.check(both, "package:$next", "package:$id",
            { pkg, key -> key == both[pkg] }) { pkg, key ->
            assertEquals(next, pkg)
            assertEquals(other, key)
            SystemQuiet.Reassert.APPLIED
        }
        assertEquals(mapOf(id to SystemQuiet.Reassert.ALREADY, next to SystemQuiet.Reassert.APPLIED), result)
    }

    @Test fun revokedOrAmbiguousWriteStopsBeforeNextPackage() {
        assertTrue(BootChecks.check(both, rows, "", { _, _ -> false }) { _, _ -> throw AssertionError() }.isEmpty())
        val result = BootChecks.check(both, rows, "", { _, _ -> true }) { pkg, _ ->
            assertEquals(id, pkg)
            SystemQuiet.Reassert.UNVERIFIED
        }
        assertEquals(mapOf(id to SystemQuiet.Reassert.UNVERIFIED), result)
    }

    @Test fun bootLaunchRequiresRecentExactHomeOnAwakeUnlockedScreen() {
        val home = "com.google.android.tvlauncher/.Main"
        assertTrue(BootChecks.canLaunch(5, home, home, true, false, false))
        for (age in listOf(-1L, 12001L)) assertFalse(BootChecks.canLaunch(age, home, home, true, false, false))
        assertFalse(BootChecks.canLaunch(10, null, null, true, false, false))
        assertFalse(BootChecks.canLaunch(10, home, "com.android.tv/.Input", true, false, false))
        assertFalse(BootChecks.canLaunch(10, home, home, false, false, false))
        assertFalse(BootChecks.canLaunch(10, home, home, true, true, false))
        assertFalse(BootChecks.canLaunch(10, home, home, true, false, true))
    }
}
