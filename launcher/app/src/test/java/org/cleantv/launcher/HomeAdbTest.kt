package org.cleantv.launcher

import java.io.IOException
import org.junit.Assert.*
import org.junit.Test
import org.cleantv.launcher.HomeAdb.Result

class HomeAdbTest {
    private val ours = HomeAdb.OURS
    private val stock = "com.vendor.tv/.Home"
    private val other = "com.example.tv/com.example.home.TV"
    private val prefix = "cmd package set-home-activity --user 0 "
    private val owner = "am get-current-user"
    private val meta = "priority=0 preferredOrder=0 match=0x108000 specificIndex=-1 isDefault=true"

    private fun listing(vararg names: String) = names.mapIndexed { i, name ->
        "  Activity #$i:\r\n    $meta\r\n    $name"
    }.joinToString("\r\n", prefix = names.size.toString() + " activities found:\r\n")

    private inner class Session {
        var user = "0"
        var homes = listing(stock, ours, other, "com.android.settings/.FallbackHome")
        var home = stock
        var backup: String? = null
        var afterSave: () -> Unit = {}
        var assignment: (String) -> String = { home = it; "Success" }
        val events = mutableListOf<String>()

        fun run(restore: Boolean = false) = HomeAdb.change(restore, backup, { previous ->
            events += "save $previous"
            backup = previous
            afterSave()
        }) { command ->
            assertTrue(command, LocalCommands.allowed(command))
            when (command) {
                owner -> user
                HomeAdb.QUERY -> homes
                HomeAdb.RESOLVE -> "$meta\n$home"
                prefix + ours, prefix + stock, prefix + other -> {
                    val chosen = command.removePrefix(prefix)
                    assertFalse(LocalCommands.allowed(prefix + if (chosen == ours) stock else ours))
                    assertTrue(LocalCommands.Reply(command).service.startsWith("shell:$command;"))
                    events += command
                    assignment(chosen)
                }
                else -> throw AssertionError(command)
            }
        }
    }

    @Test fun writeOnlyWithBackupThenVerifyAndClearAfterRestore() {
        val s = Session()
        s.home = "com.vendor.tv/com.vendor.tv.Home"
        assertEquals(Result.APPLIED, s.run())
        assertEquals(stock, s.backup)
        assertEquals(ours, s.home)
        assertEquals(Result.ALREADY, s.run())
        assertEquals(Result.RESTORED, s.run(true))
        assertEquals(stock, s.home)
        assertNull(s.backup)
        assertEquals(listOf("save $stock", prefix + ours, prefix + stock, "save null"), s.events)
        assertEquals(Result.CONFLICT, s.run(true))
    }

    @Test fun differentActivityNamespaceAndShortTranscripts() {
        val s = Session()
        s.home = other
        s.homes = listing(other, ours).replace("    $meta\r\n", "")
        assertEquals(Result.APPLIED, s.run())
        assertEquals(other, s.backup)
        assertEquals(Result.RESTORED, s.run(true))
        assertEquals(other, s.home)
    }

    @Test fun alreadyRestoredByOwnerDoesNotWrite() {
        val s = Session()
        s.backup = stock
        assertEquals(Result.ALREADY, s.run(true))
        assertEquals(listOf("save null"), s.events)
        s.home = ours
        assertEquals(Result.ALREADY, s.run())
        assertNull(s.backup)
    }

    @Test fun refusesChangedDefaultOrRemovedBackup() {
        for (restore in listOf(false, true)) {
            val s = Session()
            s.home = other
            s.backup = stock
            assertEquals(Result.CONFLICT, s.run(restore))
            s.home = ours
            s.homes = listing(ours, other)
            assertEquals(Result.CONFLICT, s.run(restore))
            assertTrue(s.events.isEmpty())
            assertEquals(stock, s.backup)
        }
    }

    @Test fun unrelatedShellOrUnsafeComponentsNeverAuthoriseWrites() {
        for (bad in listOf(ours, "org.cleantv.launcher/.Other", "$stock;id", "$stock\n",
            "x.y/.A && id", "x.y/.A|id", "com.foo/.a/b", "com.foo/.A\$id", "foo..bar/.Test",
            "com.foo/.Test --user 10", "com.foo/.Test.", "com.foo", "x.y/.", "x.y/.ResolverActivity",
            "com.android.settings/.FallbackHome", "x.y/." + "a".repeat(256))) {
            val s = Session()
            s.home = ours
            s.backup = bad
            assertFalse(bad, LocalCommands.allowed(prefix + bad))
            assertEquals(bad, Result.CONFLICT, s.run(true))
            assertTrue(s.events.isEmpty())
        }
        for (cmd in listOf(prefix + stock, prefix + other, HomeAdb.QUERY + " --user 10",
            HomeAdb.RESOLVE + "\nid", "pm disable-user --user 0 com.vendor.tv")) {
            assertFalse(cmd, LocalCommands.allowed(cmd))
        }
    }

    @Test fun rejectsChooserUnknownAndFallbackActivities() {
        for (value in listOf("android/com.android.internal.app.ResolverActivity", "No activity found",
            "com.android.settings/.FallbackHome", "com.example.missing/.Home",
            "$stock\n$other", "$stock\nError: permission denied", "")) {
            val s = Session()
            s.home = value
            assertEquals(value, Result.UNSUPPORTED, s.run())
            assertTrue(s.events.isEmpty())
        }
    }

    @Test fun refusesIncompleteOrAmbiguousCandidateList() {
        val normal = listing(ours, stock)
        for (bad in listOf("No activities found", "", "Unknown command\n$normal", normal + "\nError",
            normal.replaceFirst("2 activities", "3 activities"), normal.replace("#1", "#0"),
            normal.replaceFirst("isDefault=true", "isDefault=false"), listing(stock),
            listing(ours, stock, stock), listing(ours, stock, "com.vendor.tv/.Second"))) {
            val s = Session()
            s.homes = bad
            assertEquals(bad, Result.UNSUPPORTED, s.run())
            assertTrue(s.events.isEmpty())
        }
    }

    @Test fun persistenceFailureAndLastMinuteChangesPreventWrite() {
        val s = Session()
        s.afterSave = { throw IOException() }
        assertThrows(IOException::class.java) { s.run() }
        assertEquals(listOf("save $stock"), s.events)
        val changed = Session()
        changed.afterSave = { changed.home = other }
        assertEquals(Result.CONFLICT, changed.run())
        assertEquals(listOf("save $stock"), changed.events)
        val user = Session()
        user.afterSave = { user.user = "11" }
        assertEquals(Result.UNSUPPORTED, user.run())
        assertEquals(listOf("save $stock"), user.events)
        assertEquals(Result.UNSUPPORTED, user.run())
        assertEquals(stock, user.home)
    }

    @Test fun transportFailuresKeepBackupAndRevokePermission() {
        val s = Session()
        s.assignment = { throw IOException("Disconnected after request") }
        assertEquals(Result.UNVERIFIED, s.run())
        assertFalse(LocalCommands.allowed(prefix + ours))
        assertEquals(stock, s.backup)
        s.home = ours
        s.assignment = { "Permission denied" }
        assertEquals(Result.UNVERIFIED, s.run(true))
        assertFalse(LocalCommands.allowed(prefix + stock))
        assertEquals(stock, s.backup)
    }

    @Test fun successMessageWithoutVerifiedHomeNeverCounts() {
        val s = Session()
        s.assignment = { "Success" }
        assertEquals(Result.UNVERIFIED, s.run())
        assertEquals(listOf("save $stock", prefix + ours), s.events)
        assertEquals(stock, s.backup)
        s.home = ours
        s.assignment = { s.home = other; "Success" }
        assertEquals(Result.UNVERIFIED, s.run(true))
        assertEquals(stock, s.backup)
        assertEquals(other, s.home)
    }
}
