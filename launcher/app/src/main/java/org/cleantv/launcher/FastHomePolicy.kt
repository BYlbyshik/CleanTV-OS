package org.cleantv.launcher

/** A single local request for our own launcher. Never put data from dumpsys in a command. */
internal object FastHomePolicy {
    const val ACTIVITY = "dumpsys activity activities"
    const val START = "am start --user 0 -a android.intent.action.MAIN -c android.intent.category.HOME -n " + HomeAdb.OURS
    const val WINDOW_MS = 1050L
    private val permit = ThreadLocal<Boolean>()
    // ICU on the TV and java.util.regex on the JVM differ on unmatched braces.
    // Parse only the fields needed for an exact match, with no full-dump regex.

    fun allows(command: String) = command == START && permit.get() == true
    fun fresh(elapsed: Long) = elapsed in 0L..WINDOW_MS

    // Only the owner's single resumed stock Activity qualifies. No process names,
    // alias guesses, title matches, or stale entries from task history.
    fun current(dump: String, expected: String): Boolean {
        val line = dump.lineSequence().map { it.trim() }
            .filter { it.startsWith("mResumedActivity") }.singleOrNull() ?: return false
        val body = line.removePrefix("mResumedActivity")
        if (body.firstOrNull() !in listOf(':', '=')) return false
        val record = body.drop(1).trimStart()
        if (!record.startsWith("ActivityRecord{") || !record.endsWith('}')) return false
        val parts = record.removePrefix("ActivityRecord{").dropLast(1).split(' ', limit = 5)
        if (parts.size < 4 || parts[0].toLongOrNull(16) == null || parts[1] != "u0" ||
            !parts[3].startsWith('t') || parts[3].drop(1).toIntOrNull() == null) return false
        val pkg = parts[2].substringBefore('/')
        val cls = parts[2].substringAfter('/', "")
        if (pkg.isBlank() || cls.isBlank() || '/' in cls) return false
        val short = if (cls.startsWith(pkg + ".")) cls.removePrefix(pkg) else cls
        return "$pkg/$short" == expected
    }

    fun launch(expected: String, shell: (String) -> String, stillAllowed: () -> Boolean,
               claim: () -> Boolean): Boolean {
        if (!stillAllowed() || !current(shell(ACTIVITY), expected) ||
            !stillAllowed() || !claim()) return false
        try {
            permit.set(true)
            val reply = shell(START)
            return reply.startsWith("Starting: Intent") && !reply.contains("Error:") &&
                !reply.contains("Exception") && !reply.contains("Permission Denial")
        } finally {
            permit.remove()
        }
    }
}
