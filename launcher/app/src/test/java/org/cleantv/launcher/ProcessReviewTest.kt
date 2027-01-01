package org.cleantv.launcher

import org.junit.Assert.*
import org.junit.Test

class ProcessReviewTest {
    private val sample = """  PID   RSS  NAME
       1   1040 init
     102  18522 org.cleantv.launcher
     225   3100 org.example.app
     226   1700 org.example.app:cache
     227  48900 org.example.app2
     229  12800 com.miui.tv.analytics
     230    512 com.other.app"""
    private fun snapshot(raw: String = sample) =
        ProcessReview.scan(setOf("org.example.app", "org.cleantv.launcher"), true) {
            when (it) {
                ProcessReview.PROCESSES -> raw
                ProcessReview.SYSTEM -> "package:com.miui.tv.analytics\npackage:com.android.settings\n" +
                    "package:com.mitv.tvhome.atv\npackage:com.mitv.tvhome.mitvplus"
                else -> error("read-only")
            }
        }

    @Test fun exactRevisionOnly() {
        val build = "RTT2.211214.001.1065"
        assertTrue(ProcessReview.matches("MiTV-MSSP3", 30, "other", "$build release-keys"))
        assertTrue(ProcessReview.matches("MiTV-MSSP3", 30, build, "other"))
        assertFalse(ProcessReview.matches("MiTV-MSSP2", 30, build, build))
        assertFalse(ProcessReview.matches("MiTV-MSSP3", 29, build, build))
        assertFalse(ProcessReview.matches("MiTV-MSSP3", 30, build + "1", build + ".1"))
    }
    @Test fun separateReviewFromSelectableUsers() {
        val rows = snapshot().rows
        assertEquals(4, rows.size)
        assertEquals(ProcessReview.Kind.REPORTING, rows.first().kind)
        assertEquals(4800L, rows[1].kib)
        assertEquals(ProcessReview.Kind.USER, rows[1].kind)
        assertNull(rows.last().kib)
        assertEquals(ProcessReview.Kind.CONTENT, rows.last().kind)
    }
    @Test fun noSystemPackageQueryOnUnknownDevices() {
        val result = ProcessReview.scan(setOf("org.example.app"), false) {
            assertEquals(ProcessReview.PROCESSES, it)
            sample
        }
        assertEquals(1, result.rows.size)
        assertFalse(result.matched)
    }

    @Test fun keepsTheTwoPlansSeparateEvenWhenSortedByMemory() {
        val snap = snapshot()
        val apps = ProcessReview.xiaomiApps
        val reports = ProcessReview.reportingApps
        assertTrue(ProcessReview.offers(snap, apps) { false })
        assertFalse(ProcessReview.offers(snap, reports) { false })
        val all = snap.copy(rows = snap.rows.reversed() +
            ProcessReview.Row(reports.first(), ProcessReview.Kind.SUGGESTIONS, 42))
        assertTrue(ProcessReview.offers(all, reports) { false })
        assertTrue(ProcessReview.offers(all, apps) { false })
        assertFalse(ProcessReview.offers(all, listOf(apps.first(), reports.last())) { false })
        assertFalse(ProcessReview.offers(all, apps) { it == apps.last() })
        assertFalse(ProcessReview.offers(all.copy(matched = false), apps) { false })
        assertFalse(ProcessReview.offers(all.copy(rows = all.rows.map {
            if (it.id == apps.first()) it.copy(kind = ProcessReview.Kind.USER) else it
        }), apps) { false })
        assertTrue(ProcessReview.restorable.all(SystemQuiet::supports))
        assertFalse("com.mitv.tvhome.michannel" in apps + reports)
    }
    @Test fun invalidStatsStayUnknown() {
        for (bad in listOf("permission denied", sample + "\n1 70 bad", sample + "\ntruncated", sample.replace("init", "bad"))) {
            assertFalse(snapshot(bad).measured)
            assertTrue(snapshot(bad).rows.all { it.kib == null && it.kind != ProcessReview.Kind.USER })
        }
    }
}
