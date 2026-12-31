package org.cleantv.launcher

import org.junit.Assert.*
import org.junit.Test

class DiagnosticLogTest {
    @Test fun rollingLimitSurvivesPersistence() {
        var text = ""
        for (i in 1..200) text = requireNotNull(DiagnosticLog.append(text, i.toLong(), "launcher_start"))
        val entries = DiagnosticLog.read(text)
        assertEquals(160, entries.size)
        assertEquals(41L, entries.first().millis)
        assertEquals(200L, entries.last().millis)
    }

    @Test fun clockCorrectionsPreserveEventOrder() {
        val text = DiagnosticLog.append("500 boot_received\n", 50, "boot_skipped")!!
        assertEquals(listOf("boot_received", "boot_skipped"), DiagnosticLog.read(text).map { it.code })
    }

    @Test fun rejectsUnknownAndInjectedContent() {
        for (code in listOf("private_name", "care_auto user", "home_intent\n2 boot_open", "10.0.2.2")) {
            assertNull(DiagnosticLog.append("", 1, code))
        }
        assertNull(DiagnosticLog.append("", -1, "boot_error"))
        assertTrue(DiagnosticLog.read("X".repeat(9000)).isEmpty())
    }

    @Test fun damagedEntriesAreDropped() {
        val text = "1 care_manual\ninvalid boot_error\n2 shell_command\n3 boot_open\n"
        assertEquals("1 care_manual\n3 boot_open\n4 home_other\n",
            DiagnosticLog.append(text, 4L, "home_other"))
        assertTrue(DiagnosticLog.read("").isEmpty())
    }

    @Test fun filtersUnexpectedDeviceFields() {
        assertEquals("Mi TV 4A", DiagnosticLog.deviceValue(" Mi TV 4A "))
        assertEquals("AP3A.241005.015", DiagnosticLog.deviceValue("AP3A.241005.015"))
        for (unsafe in listOf("localhost:5555", "10.0.2.2", "user@example", "A\nB", "123456789012")) {
            assertNull(DiagnosticLog.deviceValue(unsafe))
        }
        assertEquals("org.cleantv.launcher", DiagnosticLog.packageName("org.cleantv.launcher"))
        assertNull(DiagnosticLog.packageName("android"))
        assertNull(DiagnosticLog.packageName("vendor.tv/.Home"))
    }
}
