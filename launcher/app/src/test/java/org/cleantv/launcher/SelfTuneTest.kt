package org.cleantv.launcher

import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class SelfTuneTest {
    private val first = SelfTune.keys[0]
    private val second = SelfTune.keys[1]
    private val third = SelfTune.keys[2]

    /** In-memory command transcripts exercise only the engine's exact allowlist. */
    private class Settings(vararg readings: String) {
        val values = SelfTune.keys.zip(readings.toList()).toMap().toMutableMap()
        val writes = mutableListOf<String>()
        var owner = "0"
        var afterWrite: (String) -> Unit = {}

        fun command(text: String): String {
            if (text == "am get-current-user") return owner
            val parts = text.split(' ')
            assertEquals("settings", parts[0])
            assertEquals("global", parts[2])
            val key = parts[3]
            assertTrue(key in SelfTune.keys)
            when (parts[1]) {
                "get" -> {
                    assertEquals(4, parts.size)
                    return values.getValue(key) + "\r\n"
                }
                "put" -> {
                    assertEquals(5, parts.size)
                    assertTrue(parts[4].all { it in '0'..'9' || it == '.' })
                    values[key] = parts[4]
                }
                "delete" -> {
                    assertEquals(4, parts.size)
                    values[key] = "null"
                }
                else -> throw AssertionError(text)
            }
            writes += text
            afterWrite(key)
            return if (parts[1] == "delete") "Deleted 1 rows\n" else ""
        }
    }

    private fun failure(block: () -> Unit): SelfTune.Failure =
        assertThrows(SelfTune.Failure::class.java) { block() }

    @Test fun localizedErrorsUseEnglishForUnsupportedLocales() {
        val original = Locale.getDefault()
        try {
            for ((language, message) in listOf("ru" to "Неизвестный профиль", "de" to "Unknown profile")) {
                Locale.setDefault(Locale.forLanguageTag(language))
                val problem = failure { SelfTune.plan("other") { throw AssertionError(it) } }
                assertEquals(message, problem.message)
            }
        } finally {
            Locale.setDefault(original)
        }
    }

    @Test fun plansAreReadOnlyAndNeverIncreaseAScale() {
        for ((profile, target) in mapOf("safe" to "0.75", "balanced" to "0.5", "maximum" to "0")) {
            val settings = Settings("1.0", "0", "null")
            val plan = SelfTune.plan(profile, settings::command)
            assertEquals(settings.values, plan.before)
            assertEquals(mapOf(first to target, third to target), plan.intended)
            assertTrue(settings.writes.isEmpty())
        }
        val reduced = Settings("0.50", "0.25", "0")
        assertEquals(0, SelfTune.apply(SelfTune.plan("balanced", reduced::command), reduced::command))
        assertTrue(reduced.writes.isEmpty())
    }

    @Test fun exactRestoreDeletesMissingOriginalAndLeavesUnmanagedValuesAlone() {
        val settings = Settings("1.00", "0", "null")
        val plan = SelfTune.plan("safe", settings::command)
        assertEquals(2, SelfTune.apply(plan, settings::command))
        settings.values[second] = "0.3"
        assertEquals(2, SelfTune.restore(plan, settings::command))
        assertEquals("1.00", settings.values[first])
        assertEquals("0.3", settings.values[second])
        assertEquals("null", settings.values[third])
        assertTrue("settings delete global $third" in settings.writes)
        assertEquals(0, SelfTune.restore(plan, settings::command))
    }

    @Test fun staleApplyOrRestoreStopsBeforeAnyWrite() {
        val settings = Settings("1", "1", "1")
        val plan = SelfTune.plan("maximum", settings::command)
        settings.values[third] = "1.0"
        failure { SelfTune.apply(plan, settings::command) }
        assertTrue(settings.writes.isEmpty())
        settings.values[third] = "1"
        assertEquals(3, SelfTune.apply(plan, settings::command))
        settings.values[third] = "0.25"
        failure { SelfTune.restore(plan, settings::command) }
        assertEquals(3, settings.writes.size)
        assertEquals("0", settings.values[first])
    }

    @Test fun nonOwnerOrMissingCommandsAlwaysFailClosed() {
        val settings = Settings("1", "1", "1")
        val plan = SelfTune.plan("safe", settings::command)
        for (invalid in listOf("10", "", "Permission denied", "0\n1", "UserInfo{0}")) {
            settings.owner = invalid
            failure { SelfTune.plan("safe", settings::command) }
            failure { SelfTune.apply(plan, settings::command) }
            failure { SelfTune.restore(plan, settings::command) }
        }
        settings.owner = "0"
        for (invalid in listOf("", "NaN", "1;id", "1e2", "11", "-1", "Permission denied")) {
            settings.values[third] = invalid
            failure { SelfTune.plan("safe", settings::command) }
        }
        failure { SelfTune.plan("safe") { throw IllegalStateException("unavailable") } }
        failure { SelfTune.plan("other", settings::command) }
        assertTrue(settings.writes.isEmpty())
    }

    @Test fun modifiedStoredPlansNeverReachTheTransport() {
        val settings = Settings("1", "1", "1")
        val plan = SelfTune.plan("safe", settings::command)
        for (bad in listOf(
            plan.copy(before = plan.before - second),
            plan.copy(before = plan.before + (second to "1;id")),
            plan.copy(intended = plan.intended + ("adb_enabled" to "1")),
            plan.copy(intended = plan.intended + (second to "0.5")),
            plan.copy(intended = plan.intended - second)
        )) {
            failure { SelfTune.apply(bad) { throw AssertionError(it) } }
            failure { SelfTune.restore(bad) { throw AssertionError(it) } }
        }
    }

    @Test fun droppedReplyIncludesTheLastAttemptInReverseRollback() {
        val settings = Settings("null", "0.9", "1")
        val plan = SelfTune.plan("balanced", settings::command)
        settings.afterWrite = {
            if (settings.writes.size == 2) throw IllegalStateException("reply lost")
        }
        assertTrue(failure { SelfTune.apply(plan, settings::command) }.rollbackComplete)
        assertEquals(plan.before, settings.values)
        assertEquals(listOf(first, second, second, first), settings.writes.map { it.split(' ')[3] })
    }

    @Test fun silentWriteFailureAndDeniedCommandsAreNotSuccess() {
        for (response in listOf("", "Permission denied")) {
            val settings = Settings("1", "1", "1")
            val plan = SelfTune.plan("maximum", settings::command)
            val failure = failure {
                SelfTune.apply(plan) {
                    if (it == "settings put global $second 0") response else settings.command(it)
                }
            }
            assertTrue(failure.rollbackComplete)
            assertEquals(plan.before, settings.values)
        }
    }

    @Test fun anotherWriterDuringOperationIsNeverOverwritten() {
        val settings = Settings("1", "1", "1")
        val plan = SelfTune.plan("maximum", settings::command)
        settings.afterWrite = { if (it == second) settings.values[second] = "0.7" }
        assertFalse(failure { SelfTune.apply(plan, settings::command) }.rollbackComplete)
        assertEquals("1", settings.values[first])
        assertEquals("0.7", settings.values[second])
        assertEquals("1", settings.values[third])
    }

    @Test fun cannotRollbackUnderAnotherUser() {
        val settings = Settings("1", "1", "1")
        val plan = SelfTune.plan("safe", settings::command)
        settings.afterWrite = { settings.owner = "11" }
        assertFalse(failure { SelfTune.apply(plan, settings::command) }.rollbackComplete)
        assertEquals(1, settings.writes.size)
        settings.owner = "0"
        assertEquals(1, SelfTune.restore(plan, settings::command))
        assertEquals(plan.before, settings.values)
    }
}
