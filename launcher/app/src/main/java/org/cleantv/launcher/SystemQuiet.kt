package org.cleantv.launcher

/**
 * One explicit package change per owner confirmation. The caller serialises changes,
 * checks foreground focus immediately before a write and commits each save synchronously.
 * The shell must reject truncated, failed and unauthorised commands.
 */
internal object SystemQuiet {
    enum class Result { APPLIED, RESTORED, ALREADY, CONFLICT, UNSUPPORTED, UNVERIFIED }

    private const val BUILD = "RTT2.211214.001.1065"
    private const val OWNER = "am get-current-user"
    private const val MODEL = "getprop ro.product.model"
    private const val API = "getprop ro.build.version.sdk"
    private const val RELEASE = "getprop ro.build.version.release"
    private const val ID = "getprop ro.build.id"
    private const val DISPLAY = "getprop ro.build.display.id"
    private const val UIDS = "pm list packages -U --user 0"
    private const val HOMES =
        "cmd package query-activities --components --user 0 -a android.intent.action.MAIN -c android.intent.category.HOME"
    private const val ACCESSIBILITY = "settings get secure enabled_accessibility_services"
    private const val SELF = "org.cleantv.launcher"
    private val targets = setOf("com.google.android.tvrecommendations", "com.miui.tv.analytics")
    private val settings = listOf("settings get secure default_input_method",
        "settings get secure enabled_input_methods", ACCESSIBILITY, "settings get secure always_on_vpn_app")

    private enum class State(val code: String, val command: String, val reply: String) {
        DEFAULT("0", "default-state", "default"),
        ENABLED("1", "enable", "enabled"),
        DISABLED("3", "disable-user", "disabled-user");

        fun write(pkg: String) = "pm $command --user 0 $pkg"
    }

    private fun effective(pkg: String, disabled: Boolean) =
        "pm list packages -s ${if (disabled) "-d" else "-e"} --user 0 $pkg"

    private val reads = setOf(OWNER, MODEL, API, RELEASE, ID, DISPLAY, UIDS, HOMES) + settings +
        targets.flatMap { listOf("dumpsys package $it", effective(it, false), effective(it, true)) }
    private val writes = targets.flatMap { pkg -> State.entries.map { it.write(pkg) } }.toSet()
    private val pending = ThreadLocal<String>()
    fun supports(pkg: String) = pkg in targets
    fun allowsWrite(cmd: String) = cmd in writes && pending.get() == cmd
    fun allowed(cmd: String) = cmd in reads || allowsWrite(cmd)

    private val errors = Regex("""(?im)permission deni(?:ed|al)|securityexception|unknown (?:option|command)|dump timed out|truncated|^\s*(?:error:|failure \[|exception occurred)""")
    private val uidRow = Regex("""package:([A-Za-z0-9_.]+) uid:([0-9]+)""")
    // AOSP 11 prints userId alone. Accept only the known legacy numeric gids suffix.
    private val appId = Regex("""(?:userId|appId)=(\d+)(?:\s+gids=(?:null|\[\s*(?:\d+(?:,\s*\d+)*)?\s*\]))?""")
    private val component = Regex("""([A-Za-z0-9_.]+)/[A-Za-z0-9_.$]+""")
    private val flags = Regex("""(?:flags|pkgFlags)\s*=\s*\[\s*([A-Z0-9_]+(?:\s+[A-Z0-9_]+)*)\s*\]""")
    private val shellCaller = Regex("""lastDisabledCaller:\s*shell:(?:1000|2000)""")
    private val dangerous = Regex("""(?i)\b(?:PERSISTENT|REQUIRED_FOR_SYSTEM_USER|CORE_APP|TEST_ONLY|SYSTEM_USER_ONLY)\b|\b(?:sharedUser(?:Id)?|sharedUid|parentPackage|childPackages)\s*=|\b(?:persistent|coreApp)=true""")
    private val reserved = listOf(
        "android.intent.category.HOME", "android.media.tv.TvInputService",
        "android.app.action.DEVICE_ADMIN_", "android.view.InputMethod",
        "android.net.VpnService", "android.accessibilityservice.AccessibilityService",
        "android.service.voice.VoiceInteractionService", "android.permission.BIND_DEVICE_ADMIN",
        "android.permission.BIND_TV_INPUT", "android.permission.BIND_INPUT_METHOD",
        "android.permission.BIND_ACCESSIBILITY_SERVICE", "android.permission.BIND_VPN_SERVICE",
        "android.permission.SUSPEND_APPS", "android.permission.MANAGE_USERS",
        "android.permission.REBOOT", "android.permission.MASTER_CLEAR"
    )

    private data class Snapshot(val pkg: String, val uid: Int, val version: Long, val state: State) {
        fun record(written: Boolean) = "q1|$BUILD|$pkg|$uid|$version|${state.code}|${if (written) "written" else "planned"}"
    }

    private class Reader(val shell: (String) -> String, val pkg: String) {
        fun read(cmd: String): String {
            require(cmd in reads)
            // Removing the final accessibility service can leave a present, empty setting.
            // LocalCommands.Reply independently verifies the shell footer and exit code.
            return shell(cmd).trim().also {
                require((it.isNotBlank() || cmd == ACCESSIBILITY) && !errors.containsMatchIn(it))
            }
        }

        fun owner() = require(read(OWNER) == "0")

        fun profile() {
            owner()
            require(read(MODEL) == "MiTV-MSSP3" && read(API) == "30" && read(RELEASE) == "11")
            val id = read(ID)
            require(id == BUILD || (id == BUILD.substringBeforeLast('.') &&
                read(DISPLAY).substringBefore(' ') == BUILD))
        }

        private fun uniqueUid(): Int {
            val ids = mutableMapOf<String, Int>()
            for (row in read(UIDS).lineSequence()) {
                val (name, value) = requireNotNull(uidRow.matchEntire(row.trim())).destructured
                require(ids.put(name, value.toInt()) == null)
            }
            require(ids["android"] == 1000 && SELF in ids)
            val uid = ids.getValue(pkg)
            require(uid in 10000..19999 && ids.values.count { it == uid } == 1)
            return uid
        }

        private fun protectRoles() {
            val homes = read(HOMES).lineSequence().map {
                requireNotNull(component.matchEntire(it.trim())).groupValues[1]
            }.toSet()
            require(SELF in homes && pkg !in homes)
            for (cmd in settings) {
                val value = read(cmd)
                if (value == "null" || value.isEmpty()) continue
                if (cmd.endsWith("always_on_vpn_app")) {
                    require(value != pkg && Regex("[A-Za-z0-9_.]+").matches(value))
                } else for (item in value.split(':')) {
                    val role = requireNotNull(component.matchEntire(item.substringBefore(';')))
                    require(role.groupValues[1] != pkg)
                }
            }
        }

        fun snapshot(): Snapshot {
            val uid = uniqueUid()
            val info = read("dumpsys package $pkg")
            require(reserved.none { it in info })
            // Updated system apps may also have a factory copy under Hidden system packages.
            // Only the active Packages section describes the current user state.
            val rows = info.lineSequence().dropWhile { it.trim() != "Packages:" }.drop(1)
                .takeWhile { it.isBlank() || it.first().isWhitespace() }
                .map { it.trim() }.filter { it.isNotEmpty() }.toList()
            require(rows.first().startsWith("Package [$pkg] (") &&
                rows.count { it.startsWith("Package [") } == 1)
            require(rows.none { dangerous.containsMatchIn(it) })
            val uidLine = rows.single { it.startsWith("userId=") || it.startsWith("appId=") }
            require(requireNotNull(appId.matchEntire(uidLine)).groupValues[1].toInt() == uid)
            val version = rows.single { it.startsWith("versionCode=") }
                .substringAfter('=').substringBefore(' ').toLong()
            require(version > 0)
            // pkgFlags is a stored subset. The live flags line must also be present.
            for (prefix in listOf("flags=", "pkgFlags=")) {
                val row = rows.single { it.startsWith(prefix) }
                val values = requireNotNull(flags.matchEntire(row)).groupValues[1].split(Regex("""\s+"""))
                require("SYSTEM" in values && "PERSISTENT" !in values)
            }
            val user = rows.single { it.startsWith("User 0:") && "installed=" in it }
            val fields = user.split(Regex("""\s+"""))
            fun value(key: String) = fields.single { it.startsWith("$key=") }.substringAfter('=')
            require(value("installed") == "true" && value("hidden") == "false" &&
                value("suspended") == "false" && value("instant") == "false" &&
                value("virtual") == "false" && "quarantined=true" !in fields)
            val state = State.entries.single { it.code == value("enabled") }
            val callers = rows.drop(rows.indexOf(user) + 1).takeWhile { !it.startsWith("User ") }
                .filter { it.startsWith("lastDisabledCaller:") }
            if (state == State.DISABLED) {
                require(shellCaller.matches(callers.single()))
            } else require(callers.isEmpty())
            // A default-disabled manifest also has enabled=0. Never turn it on by accident.
            require(read(effective(pkg, state == State.DISABLED)) == "package:$pkg")
            protectRoles()
            owner()
            return Snapshot(pkg, uid, version, state)
        }
    }

    /** A pre-write record alone can never grant permission to re-enable a package. */
    fun change(pkg: String, restore: Boolean, backup: String?, save: (String?) -> Unit,
               shell: (String) -> String): Result {
        if (!supports(pkg)) return Result.UNSUPPORTED
        if (restore != (backup != null)) return Result.CONFLICT
        val reader = Reader(shell, pkg)
        var attempted = false
        try {
            reader.profile()
            val before = reader.snapshot()
            val target = if (restore) {
                val original = listOf(State.DEFAULT, State.ENABLED).map { before.copy(state = it) }
                    .singleOrNull { it.record(true) == backup || it.record(false) == backup }
                    ?: return Result.CONFLICT
                if (before == original) {
                    if (reader.snapshot() != before) return Result.CONFLICT
                    save(null)
                    return Result.ALREADY
                }
                if (before.state != State.DISABLED || backup != original.record(true)) return Result.CONFLICT
                original.state
            } else {
                if (before.state == State.DISABLED) return Result.CONFLICT
                save(before.record(false))
                State.DISABLED
            }
            if (reader.snapshot() != before) return Result.CONFLICT
            val command = target.write(pkg)
            val response = try {
                pending.set(command)
                attempted = true
                shell(command).trim()
            } finally {
                pending.remove()
            }
            if (response != "Package $pkg new state: ${target.reply}") return Result.UNVERIFIED
            // AOSP 11 prints getApplicationEnabledSetting after a successful pm write.
            // Commit its receipt before the independent UID, role and state checks.
            if (!restore) save(before.record(true))
            if (reader.snapshot() != before.copy(state = target)) return Result.UNVERIFIED
            if (restore) save(null)
            return if (restore) Result.RESTORED else Result.APPLIED
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return Result.UNVERIFIED
        } catch (_: Exception) {
            return if (attempted) Result.UNVERIFIED else Result.UNSUPPORTED
        }
    }
}
