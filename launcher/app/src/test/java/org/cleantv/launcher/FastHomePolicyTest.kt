package org.cleantv.launcher

import org.junit.Assert.*
import org.junit.Test

class FastHomePolicyTest {
    private val rule = FastHomePolicy
    private val target = "com.google.android.tvlauncher/.MainActivity"
    private val stock = "  mResumedActivity: ActivityRecord{a34b21 u0 $target t9}"

    @Test fun requiresOneExactOwnerWindow() {
        assertTrue(rule.current(stock, target))
        assertTrue(rule.current(stock.replace("/.", "/com.google.android.tvlauncher."), target))
        for (dump in listOf(stock.replace("u0", "u10"), "$stock\n$stock", stock + "garbage",
            stock.replace("MainActivity", "Settings"), stock.replace("mResumedActivity", "old"),
            stock.replace("tvlauncher", "tvlauncherx"), "Permission denied")) {
            assertFalse(rule.current(dump, target))
        }
    }

    @Test fun commandPermissionExpiresEvenIfTransportFails() {
        var calls = 0
        fun run(fail: Boolean) = rule.launch(target, { cmd ->
            if (cmd == rule.ACTIVITY) stock else {
                calls++
                assertEquals(rule.START, cmd)
                assertTrue(LocalCommands.allowed(cmd))
                assertFalse(LocalCommands.allowed(cmd + " --user 1"))
                if (fail) error("disconnect")
                "Starting: Intent { act=android.intent.action.MAIN }"
            }
        }, { true }, { true })
        assertFalse(LocalCommands.allowed(rule.START))
        assertTrue(run(false))
        assertThrows(IllegalStateException::class.java) { run(true) }
        assertFalse(LocalCommands.allowed(rule.START))
        assertEquals(2, calls)
    }

    @Test fun rejectsLateOrCancelledRequests() {
        assertFalse(rule.fresh(-1))
        assertFalse(rule.fresh(rule.WINDOW_MS + 1))
        assertTrue(rule.fresh(0))
        var ok = true
        assertFalse(rule.launch(target, { ok = false; stock }, { ok }, { error("cancelled") }))
        assertFalse(rule.launch(target, { stock }, { true }, { false }))
        assertFalse(rule.launch("other/.Home", { stock }, { true }, { error("wrong target") }))
    }
}
