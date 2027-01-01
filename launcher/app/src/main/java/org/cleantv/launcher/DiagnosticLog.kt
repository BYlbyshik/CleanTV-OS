package org.cleantv.launcher

/** A bounded journal of application-defined event codes, never arbitrary log messages. */
internal object DiagnosticLog {
    const val LIMIT = 160
    private const val MAX_CHARS = LIMIT * 48
    private val codes = setOf(
        "diagnostics_enabled",
        "launcher_start",
        "home_intent",
        "return_to_home",
        "back_on_home",
        "boot_received",
        "boot_open",
        "boot_skipped",
        "boot_error",
        "boot_adb_open",
        "boot_adb_error",
        "boot_adb_retry",
        "boot_adb_applied",
        "boot_adb_partial",
        "boot_adb_ok",
        "role_picker",
        "home_assigned",
        "home_other",
        "home_return_request",
        "home_return_error",
        "shortcut_received",
        "shortcut_request",
        "fast_request",
        "fast_unavailable",
        "quiet_applied",
        "quiet_restored",
        "quiet_unconfirmed",
        "adb_home_applied",
        "adb_home_restored",
        "adb_home_failed",
        "adb_error",
        "care_scan",
        "care_auto",
        "care_manual",
        "care_paused",
        "care_low_skip",
    )
    private val timestamp = Regex("[0-9]{1,13}")
    private val packageId = Regex("[a-zA-Z][a-zA-Z0-9_]*(?:\\.[a-zA-Z][a-zA-Z0-9_]*)+")
    private val deviceField = Regex("[\\p{L}0-9][\\p{L}0-9._+() -]{0,62}")
    private val suspect = Regex("[0-9]{10,}|(?:[0-9]{1,3}\\.){3}[0-9]{1,3}|[A-Fa-f0-9]{16,}")

    data class Entry(val millis: Long, val code: String)

    fun read(text: String): List<Entry> {
        if (text.length > MAX_CHARS) return emptyList()
        return text.lineSequence().mapNotNull { line ->
            val time = line.substringBefore(' ')
            val code = line.substringAfter(' ', "")
            if (!timestamp.matches(time) || code !in codes) return@mapNotNull null
            val millis = time.toLongOrNull() ?: return@mapNotNull null
            if (millis > 0) Entry(millis, code) else null
        }.toList().takeLast(LIMIT)
    }

    /** Preserve insertion order even if the TV clock is corrected during startup. */
    fun append(text: String, millis: Long, code: String): String? {
        if (millis !in 1L..9_999_999_999_999L || code !in codes) return null
        return buildString {
            for (entry in read(text).takeLast(LIMIT - 1)) {
                append(entry.millis).append(' ').append(entry.code).append('\n')
            }
            append(millis).append(' ').append(code).append('\n')
        }
    }

    fun packageName(value: String?) = value?.takeIf { it.length <= 180 && packageId.matches(it) }

    /** Only for fixed model, manufacturer, OS and build ID fields. No settings or user labels. */
    fun deviceValue(value: String?) = value?.trim()?.takeIf {
        it.length <= 63 && deviceField.matches(it) && !suspect.containsMatchIn(it)
    }
}
