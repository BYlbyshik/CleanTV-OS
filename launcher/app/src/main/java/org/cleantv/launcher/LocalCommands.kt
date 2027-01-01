package org.cleantv.launcher

import java.io.IOException
import java.io.ByteArrayOutputStream
import java.util.UUID

/** This is deliberately not a terminal. Only exact operations used by the local assistant. */
internal object LocalCommands {
    private val fixed = setOf(
        "am get-current-user", "pm list packages -3 --user 0", "pm list packages -s --user 0",
        HomeAdb.ALL_HOMES, HomeAdb.QUERY, HomeAdb.RESOLVE, "pm list features", ProcessReview.PROCESSES, ProcessReview.SYSTEM,
        BootChecks.DISABLED,
        "settings get secure default_input_method", "settings get secure enabled_input_methods",
        "settings get secure enabled_accessibility_services", "settings get secure always_on_vpn_app",
        "dumpsys device_policy", "dumpsys media_session", "dumpsys activity services",
        "dumpsys activity activities", "dumpsys connectivity", "ps -A -o PID,NAME"
    )
    private val pkg = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
    private val number = Regex("[0-9.]{1,16}")

    fun allowed(cmd: String): Boolean {
        if (cmd in fixed || HomeAdb.allowsWrite(cmd) || SystemQuiet.allowed(cmd)) return true
        if (cmd == FastHomePolicy.START) return FastHomePolicy.allows(cmd)
        for (prefix in listOf("dumpsys package ", "am kill --user 0 ")) {
            if (cmd.startsWith(prefix)) {
                val name = cmd.removePrefix(prefix)
                return name.length <= 255 && pkg.matches(name) && name != "org.cleantv.launcher"
            }
        }
        for (key in SelfTune.keys) {
            if (cmd == "settings get global $key" || cmd == "settings delete global $key") return true
            val prefix = "settings put global $key "
            if (cmd.startsWith(prefix)) {
                val value = cmd.removePrefix(prefix)
                return number.matches(value) && value.toFloatOrNull()?.let { it in 0f..10f } == true
            }
        }
        return false
    }

    // A stream can have its last packet queued when the peer closes. Do not wait
    // for a second close notification. Delimit each command with its own footer.
    class Reply(cmd: String) : ByteArrayOutputStream() {
        init { require(allowed(cmd)) }
        val marker = "__cleantv_" + UUID.randomUUID() + "="
        val service = "shell:$cmd; printf '\\n$marker%s\\n' \"\$?\""
        private val trailer = Regex("\n" + marker + "([0-9]{1,3})\r?\n\\z")

        fun complete(): Boolean {
            if (count < marker.length + 3 || buf[count-1] != 10.toByte()) return false
            val n = minOf(count, marker.length + 8)
            val match = trailer.find(String(buf, count - n, n, Charsets.US_ASCII)) ?: return false
            if (match.groupValues[1] != "0") throw IOException("ADB command failed")
            return true
        }

        fun output(): String {
            if (!complete()) throw IOException("Incomplete ADB reply")
            return toString("UTF-8").substringBeforeLast(marker).replace("\r\n", "\n").trim()
        }
    }
}
