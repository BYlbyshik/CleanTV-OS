package org.cleantv.launcher

/** Scope is the intersection of explicit approvals and the original rollback receipts. */
internal object BootChecks {
    const val DISABLED = "pm list packages -s -d --user 0"
    private val packageRow = Regex("""package:([A-Za-z0-9._]+)""")

    fun receipts(backup: (String) -> String?): Map<String, String> =
        ProcessReview.restorable.mapNotNull { id ->
            val record = backup(id) ?: return@mapNotNull null
            val fields = record.split('|')
            if (fields.size != 7 || fields[0] != "q1" || fields[2] != id ||
                fields[6] != "written" || !SystemQuiet.supports(id)) null else id to record
        }.toMap()

    fun active(all: Map<String, String>, approved: Set<String>) = all.filterValues { it in approved }

    fun canLaunch(age: Long, approved: String?, current: String?, interactive: Boolean, locked: Boolean,
                  visible: Boolean) = age in 0L..12_000L && approved != null && current == approved &&
        interactive && !locked && !visible

    /** Missing from the enabled list alone is not proof of a successful disable. */
    fun check(guard: Map<String, String>, enabled: String, disabled: String,
              allowed: (String, String) -> Boolean,
              reassert: (String, String) -> SystemQuiet.Reassert): Map<String, SystemQuiet.Reassert> {
        fun parse(text: String) = text.lineSequence().filter { it.isNotBlank() }.map {
            requireNotNull(packageRow.matchEntire(it.trim())).groupValues[1]
        }.toSet()
        val on = parse(enabled)
        val off = parse(disabled)
        val results = linkedMapOf<String, SystemQuiet.Reassert>()
        for ((id, receipt) in guard) {
            if (!SystemQuiet.supports(id) || !allowed(id, receipt)) break
            val state = when {
                id in off && id !in on -> SystemQuiet.Reassert.ALREADY
                id in on && id !in off -> reassert(id, receipt)
                else -> SystemQuiet.Reassert.SKIPPED
            }
            results[id] = state
            if (state == SystemQuiet.Reassert.UNVERIFIED) break
        }
        return results
    }
}
