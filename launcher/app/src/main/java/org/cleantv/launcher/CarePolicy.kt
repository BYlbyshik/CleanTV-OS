package org.cleantv.launcher

import java.util.Locale

/**
 * One owner-initiated pass on return to the launcher. No loop, process ranking,
 * privilege escalation or changes to package state. The transport must reject
 * truncated replies. Only a verified absence is reported as a release.
 */
object CarePolicy {
    private fun msg(ru: String, en: String): String =
        if (Locale.getDefault().language == "ru") ru else en

    private const val SELF = "org.cleantv.launcher"
    private const val HOMES =
        "cmd package query-activities --brief --user 0 -a android.intent.action.MAIN -c android.intent.category.HOME"
    private const val PS = "ps -A -o PID,NAME"
    private const val FEATURES = "pm list features"

    data class Report(
        val released: List<String>,
        val stillRunning: List<String>,
        val skipped: Map<String, String>
    )

    private class Skip(val reason: String) : Exception()
    private fun guard(ok: Boolean, reason: String) {
        if (!ok) throw Skip(reason)
    }

    private val segment = Regex("[A-Za-z][A-Za-z0-9_]*")
    private fun valid(name: String): Boolean =
        name.length in 3..255 && '.' in name && name.split('.').all { segment.matches(it) }

    private val error = Regex(
        """(?im)(permission deni(?:ed|al)|securityexception|unknown command|unknown option|""" +
            """exception occurred while executing|can't find service|dump timed out|""" +
            """^\s*(?:error:|failure \[|truncated\b)|output truncated)"""
    )

    // Android 11 PackageManagerShellCommand.runListFeatures writes the GL version first,
    // then feature names in ascending order, optionally followed by a numeric version.
    // Only a well-formed TV inventory spanning both sides of device_admin can establish
    // absence. The transport must already have verified the command's completion.
    private val glVersion = Regex("""feature:reqGlEsVersion=0x[0-9a-fA-F]{5,8}""")
    private val feature = Regex("""feature:([A-Za-z0-9_][A-Za-z0-9_.+-]*)(?:=([1-9]\d*))?""")

    private fun needsPolicy(features: String): Boolean {
        val lines = features.lineSequence().iterator()
        val invalid = msg("Не удалось проверить функции управления ТВ", "Could not verify TV management features")
        guard(lines.hasNext() && glVersion.matches(lines.next()), invalid)
        var previous = ""
        var hardware = false
        var leanback = false
        var admin = false
        for (row in lines) {
            val match = feature.matchEntire(row) ?: throw Skip(invalid)
            val (key, version) = match.destructured
            guard(key > previous && (version.isEmpty() || version.toIntOrNull() != null), invalid)
            previous = key
            if (key.startsWith("android.hardware.")) hardware = true
            if (key == "android.software.leanback" || key == "android.software.leanback_only") leanback = true
            if (key == "android.software.device_admin" || key == "android.software.managed_users") admin = true
        }
        guard(admin || (hardware && leanback), invalid)
        return admin
    }

    private class Pass(val shell: (String) -> String) {
        private var checkAdmins = true
        private fun read(command: String): String {
            val text = try {
                shell(command).trim()
            } catch (_: Exception) {
                throw Skip(msg("Команда Android недоступна", "Android command unavailable"))
            }
            guard(text.isNotEmpty() && !error.containsMatchIn(text),
                msg("Android не подтвердил данные", "Android did not return valid data"))
            return text
        }

        private fun owner() {
            guard(read("am get-current-user") == "0",
                msg("Активный пользователь не подтверждён как владелец", "Could not confirm the active Android owner profile"))
        }

        private fun packages(flag: String): Set<String> =
            read("pm list packages $flag --user 0").lineSequence().map { row ->
                val name = row.trim().removePrefix("package:")
                guard(row.trim().startsWith("package:") && (valid(name) || name == "android"),
                    msg("Не удалось проверить типы приложений", "Could not verify the app types"))
                name
            }.toSet()

        fun ordinary(): Set<String> {
            owner()
            val users = packages("-3")
            val system = packages("-s")
            guard("android" in system, msg("Неполный список системных приложений", "Incomplete system app list"))
            return users - system
        }

        private fun component(value: String): String {
            val name = value.substringBefore('/')
            val type = value.substringAfter('/', "")
            guard(valid(name) && type.isNotEmpty() && type.none { it.isWhitespace() || it == '/' },
                msg("Не удалось распознать системный компонент", "Unrecognized system component"))
            return name
        }

        fun protectedRoles(): Set<String> {
            val listing = read(HOMES)
            val count = Regex("""^(\d+) activities found:""").find(listing)
                ?.groupValues?.get(1)?.toIntOrNull()
            val homes = listing.lineSequence().map { it.trim() }
                .filter { '/' in it }.map { component(it) }.toList()
            guard(count == homes.size && SELF in homes,
                msg("Не подтверждён список домашних экранов", "Could not verify the list of home screens"))
            val result = homes.toMutableSet()
            for (setting in listOf("default_input_method", "enabled_input_methods", "enabled_accessibility_services")) {
                val value = read("settings get secure $setting")
                if (value != "null") {
                    for (entry in value.split(':')) {
                        result += component(entry.substringBefore(';'))
                    }
                }
            }
            val vpn = read("settings get secure always_on_vpn_app")
            guard(vpn == "null" || valid(vpn),
                msg("Не удалось проверить постоянный VPN", "Could not check the always-on VPN setting"))
            if (vpn != "null") result += vpn
            // Some TVs have no device-admin feature. Probing a missing binder service
            // can close the authorised ADB session, so check the feature list first.
            checkAdmins = needsPolicy(read(FEATURES))
            return result
        }

        private fun ordinaryUid(name: String) {
            val info = read("dumpsys package $name")
            // Android 11 uses userId and can print both flags and pkgFlags. Never
            // allow a later package block or a second set of flags to mask a system app.
            val section = info.substringAfter("Package [$name]", "").substringBefore("Package [")
            val uid = Regex("""(?m)^[ \t]*(?:appId|userId)[ \t]*=[ \t]*(\d+)\b""").find(section)
                ?.groupValues?.get(1)?.toIntOrNull()
            val flags = Regex("""(?m)^[ \t]*(?:pkgFlags|flags)[ \t]*=[ \t]*\[([^\]\r\n]+)]""")
                .findAll(section).map { it.groupValues[1] }.toList()
            val user = section.lineSequence().map { it.trim() }
                .firstOrNull { it.startsWith("User 0:") && "installed=" in it }
                ?.split(Regex("""\s+""")).orEmpty()
            guard(uid != null && uid in 10000..19999 && flags.isNotEmpty() &&
                flags.all { it.isNotBlank() && "SYSTEM" !in it && "PERSISTENT" !in it } &&
                "installed=true" in user && "hidden=false" in user &&
                "suspended=false" in user && "stopped=false" in user &&
                "instant=true" !in user && "quarantined=true" !in user &&
                ("enabled=0" in user || "enabled=1" in user),
                msg("Не подтверждён обычный пользовательский пакет", "Could not confirm an ordinary user app"))
            val reserved = listOf(
                "sharedUser=", "sharedUserId=", "PRIVILEGED", "android.permission.BIND_",
                "android.view.InputMethod", "android.accessibilityservice.AccessibilityService",
                "android.net.VpnService", "android.media.tv.TvInputService", "android.app.action.DEVICE_ADMIN_",
                "android.service.notification.NotificationListenerService", "android.service.voice.VoiceInteractionService",
                "android.service.dreams.DreamService", "android.service.wallpaper.WallpaperService",
                "android.intent.category.HOME"
            )
            guard(reserved.none { it in info }, msg("Системная роль или общий UID", "System role or shared UID"))
        }

        private fun administrators(name: String) {
            val policy = read("dumpsys device_policy")
            guard("Current Device Policy Manager state:" in policy &&
                Regex("""Enabled Device Admins \(User 0(?:,|\))""").containsMatchIn(policy),
                msg("Не удалось проверить администраторов", "Could not check device administrators"))
            // Android 15 also enumerates ordinary launchable apps that *could*
            // be suspended. Only ignore complete, numbered rows in that list.
            var count = 0
            var next = 0
            val header = Regex("""Packages subject to suspension: (\d+) apps?""")
            for (line in policy.lineSequence().map { it.trim() }) {
                if (next < count) {
                    val entry = line.removePrefix("$next: ")
                    if (entry != line && valid(entry)) {
                        next++
                        continue
                    }
                    throw Skip(msg("Неизвестный список политик", "Unrecognized policy list"))
                }
                guard(name !in line, msg("Управление устройством", "Device management"))
                header.matchEntire(line)?.let {
                    count = it.groupValues[1].toIntOrNull() ?: 0
                    next = 0
                }
            }
            guard(next == count, msg("Неполный список политик", "Incomplete policy list"))
        }

        private fun activeRoles(name: String) {
            if (checkAdmins) administrators(name)
            val network = read("dumpsys connectivity")
            val active = network.substringAfter("Current Networks:", "")
            guard("Network Requests:" in active || "Status for known UIDs:" in active,
                msg("Не удалось проверить сетевые службы", "Could not check network services"))
            val current = active.substringBefore("Status for known UIDs:").substringBefore("Network Requests:")
            guard(!Regex("""(?i)\bVPN\b|TRANSPORT_VPN|\btun\d+\b""").containsMatchIn(current),
                msg("Активен VPN", "VPN is active"))

            val media = read("dumpsys media_session")
            guard("MEDIA SESSION SERVICE" in media && "Sessions Stack" in media,
                msg("Не удалось проверить воспроизведение", "Could not check playback"))
            guard(name !in media,
                msg("Медиасеанс или управление воспроизведением", "Media session or playback controls"))

            val services = read("dumpsys activity services")
            guard("ACTIVITY MANAGER SERVICES" in services && "User 0 active services:" in services,
                msg("Не удалось проверить активные службы", "Could not check active services"))
            // Bound and background services are also retained, even if Android
            // doesn't expose a reliable foreground flag on this version.
            guard(name !in services, msg("Используется активной службой", "In use by an active service"))
        }

        private fun launcherVisible() {
            val state = read("dumpsys activity activities")
            val resumed = state.lineSequence().map { it.trim() }.filter {
                it.startsWith("topResumedActivity=") || it.startsWith("topResumedActivity:") ||
                    it.startsWith("mResumedActivity:") || it.startsWith("mResumedActivity=") ||
                    it.startsWith("ResumedActivity:") || it.startsWith("ResumedActivity=")
            }.toList()
            val launcher = Regex(
                // Android ICU rejects a literal unescaped closing brace, unlike the host JVM.
                """\bu0\s+org\.cleantv\.launcher/(?:org\.cleantv\.launcher)?\.(?:MainActivity|SetupActivity)(?=\s|\})"""
            )
            guard(resumed.isNotEmpty() && resumed.all { launcher.containsMatchIn(it) },
                msg("CatTV не на переднем плане", "CatTV is not in the foreground"))
            val focus = state.lineSequence().map { it.trim() }.filter {
                it.startsWith("mFocusedApp=") || it.startsWith("mCurrentFocus=")
            }
            guard(focus.all { launcher.containsMatchIn(it) },
                msg("Фокус у другого приложения", "Another app has focus"))
        }

        fun processes(): Map<Int, String> {
            val lines = read(PS).lineSequence().iterator()
            guard(lines.hasNext() && Regex("""PID\s+NAME""").matches(lines.next().trim()),
                msg("Неизвестный формат списка процессов", "Unrecognized process list format"))
            val result = mutableMapOf<Int, String>()
            for (line in lines) {
                val row = line.trim()
                val separator = row.indexOfFirst { it.isWhitespace() }
                guard(separator > 0, msg("Неизвестный формат записи процесса", "Unrecognized process record"))
                val pid = row.take(separator).toIntOrNull()
                val name = row.drop(separator).trimStart()
                if (pid == null || pid <= 0 || name.isEmpty() || pid in result) {
                    throw Skip(msg("Неполный список процессов", "Incomplete process list"))
                }
                result[pid] = name
            }
            guard(result[1] in setOf("init", "/init", "/system/bin/init") && SELF in result.values,
                msg("Не подтверждены системные процессы", "Could not verify system processes"))
            return result
        }

        fun pids(name: String, snapshot: Map<Int, String>) = snapshot.filterValues {
            it == name || it.startsWith("$name:")
        }

        fun release(name: String, original: Map<Int, String>): Boolean {
            guard(valid(name) && name != SELF, msg("Защищённое приложение", "Protected app"))
            ordinaryUid(name)
            activeRoles(name)
            launcherVisible()
            val before = pids(name, processes())
            guard(before.isNotEmpty() && before == original,
                msg("Список процессов изменился", "The process list changed"))
            owner()
            val response = try {
                shell("am kill --user 0 $name").trim()
            } catch (_: Exception) {
                throw Skip(msg("Нет подтверждения от Android", "No confirmation from Android"))
            }
            guard(response.isEmpty(), msg("Android отклонил запрос", "Android rejected the request"))
            try {
                // ActivityManager can return before the original process has exited.
                // Recheck once only for a surviving original process, never repeat am kill.
                repeat(2) { attempt ->
                    val after = processes()
                    val live = pids(name, after)
                    if (before.any { (pid, old) -> pid in after && after[pid] != old } ||
                        live.keys.any { it !in before }) return false
                    if (live.isEmpty()) return true
                    if (attempt == 0) Thread.sleep(150)
                }
                return false
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                throw Skip(msg("Проверка прервана", "Verification interrupted"))
            } catch (_: Skip) {
                throw Skip(
                    msg("Результат не подтверждён списком процессов", "Could not verify the result in the process list"))
            }
        }
    }

    /** selected must come from the owner's explicit allowlist. No automatic additions. */
    fun run(selected: Set<String>, shell: (String) -> String): Report {
        val released = mutableListOf<String>()
        val running = mutableListOf<String>()
        val skipped = mutableMapOf<String, String>()
        val pass = Pass(shell)
        val candidates = selected.toList().filter { name ->
            if (valid(name) && name != SELF) true
            else {
                skipped[name] = msg("Защищённое или неизвестное приложение", "Protected or unknown app")
                false
            }
        }
        if (candidates.isEmpty()) return Report(released, running, skipped)
        try {
            val users = pass.ordinary()
            val start = pass.processes()
            // Avoid all further dumps if the allowlist has no live eligible processes.
            val live = candidates.filter { name ->
                if (name !in users) skipped[name] =
                    msg("Не подтверждён пользовательский пакет", "Could not verify a user app")
                else if (pass.pids(name, start).isEmpty()) skipped[name] =
                    msg("Нет запущенных процессов", "No running processes")
                name !in skipped
            }
            if (live.isNotEmpty()) {
                val reserved = pass.protectedRoles()
                for (name in live) {
                    try {
                        guard(name !in reserved,
                            msg("Домашний экран, клавиатура или защищённая служба", "Home screen, keyboard or protected service"))
                        if (pass.release(name, pass.pids(name, start))) released += name
                        else running += name
                    } catch (skip: Skip) {
                        skipped[name] = skip.reason
                    }
                }
            }
        } catch (skip: Skip) {
            for (name in candidates) if (name !in skipped) skipped[name] = skip.reason
        }
        return Report(released, running, skipped)
    }
}
