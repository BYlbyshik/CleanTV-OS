package org.cleantv.launcher

/** Read-only snapshot. A review entry never authorises a stop or a package-state change. */
internal object ProcessReview {
    const val PROCESSES = "ps -A -o PID,RSS,NAME"
    const val SYSTEM = "pm list packages -s -e --user 0"
    private const val BUILD = "RTT2.211214.001.1065"
    enum class Kind { USER, REPORTING, SUGGESTIONS, CONTENT }
    data class Row(val id: String, val kind: Kind, val kib: Long?)
    data class Snapshot(val rows: List<Row>, val matched: Boolean, val measured: Boolean)

    private val profile = mapOf(
        "com.miui.tv.analytics" to Kind.REPORTING, "com.xiaomi.statistic" to Kind.REPORTING,
        "com.google.android.feedback" to Kind.REPORTING,
        "com.mitv.tvhome.atv" to Kind.CONTENT, "com.mitv.tvhome.michannel" to Kind.SUGGESTIONS,
        "com.google.android.tvrecommendations" to Kind.SUGGESTIONS,
        "com.mitv.tvhome.mitvplus" to Kind.CONTENT, "com.xiaomi.mimusic2" to Kind.CONTENT,
        "com.mitv.gallery" to Kind.CONTENT, "com.google.android.play.games" to Kind.CONTENT,
        "com.google.android.youtube.tvmusic" to Kind.CONTENT, "com.google.android.videos" to Kind.CONTENT
    )

    // Keep channel removal an independent decision. The order of rows depends on
    // RSS and must never implicitly decide which two apps a confirmation affects.
    val xiaomiApps = listOf("com.mitv.tvhome.atv", "com.mitv.tvhome.mitvplus")
    val reportingApps = listOf("com.google.android.tvrecommendations", "com.miui.tv.analytics")
    val restorable = xiaomiApps + "com.mitv.tvhome.michannel" + reportingApps +
        listOf("com.xiaomi.statistic", "com.google.android.feedback")

    fun offers(snapshot: Snapshot, pair: List<String>, saved: (String) -> Boolean): Boolean {
        if (!snapshot.matched || (pair != xiaomiApps && pair != reportingApps)) return false
        return pair.all { id -> !saved(id) && SystemQuiet.supports(id) &&
            snapshot.rows.any { it.id == id && it.kind != Kind.USER } }
    }

    fun matches(model: String, api: Int, id: String, display: String) =
        model.equals("MiTV-MSSP3", ignoreCase = true) && api == 30 &&
            (id == BUILD || display.substringBefore(' ') == BUILD)

    private val header = Regex("""PID\s+RSS\s+NAME""")
    private val record = Regex("""(\d+)\s+(\d+)\s+(.+)""")
    private fun memory(text: String): Map<String, Long>? {
        val lines = text.trim().lineSequence().iterator()
        if (!lines.hasNext() || !header.matches(lines.next().trim())) return null
        val pids = mutableSetOf<Int>()
        val totals = mutableMapOf<String, Long>()
        var init = false
        for (line in lines) {
            val (_, pidText, rss, process) = record.matchEntire(line.trim())?.groupValues ?: return null
            val pid = pidText.toIntOrNull() ?: return null
            if (pid <= 0 || !pids.add(pid)) return null
            if (pid == 1 && process in setOf("init", "/init", "/system/bin/init")) init = true
            val kib = rss.toLongOrNull()?.takeIf { it in 0..Int.MAX_VALUE.toLong() } ?: return null
            val id = process.substringBefore(':')
            totals[id] = (totals[id] ?: 0L) + kib
        }
        return totals.takeIf { init && "org.cleantv.launcher" in totals }
    }

    fun scan(users: Set<String>, match: Boolean, shell: (String) -> String): Snapshot {
        val totals = runCatching { memory(shell(PROCESSES)) }.getOrNull()
        val rows = users.filter { it != "org.cleantv.launcher" && totals?.containsKey(it) == true }
            .map { Row(it, Kind.USER, totals?.get(it)) }.toMutableList()
        if (match) {
            val installed = shell(SYSTEM).lineSequence().map { it.trim() }.toSet()
            for ((id, kind) in profile) {
                if ("package:$id" in installed && id !in users) rows += Row(id, kind, totals?.get(id))
            }
        }
        return Snapshot(rows.sortedWith(compareByDescending<Row> { it.kib }.thenBy { it.id }),
            match, totals != null)
    }
}
