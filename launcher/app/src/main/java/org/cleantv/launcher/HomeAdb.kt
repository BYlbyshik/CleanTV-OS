package org.cleantv.launcher

/**
 * One explicit HOME change on the owner's existing LocalAdb.session worker.
 * The caller serialises requests. save must commit synchronously and throw on failure.
 */
internal object HomeAdb {
    enum class Result { APPLIED, RESTORED, ALREADY, CONFLICT, UNSUPPORTED, UNVERIFIED }

    const val OURS = "org.cleantv.launcher/.MainActivity"
    private const val HOME = "--brief --user 0 -a android.intent.action.MAIN -c android.intent.category.HOME"
    // CarePolicy protects every HOME candidate. Assignment must match resolvedHome()'s
    // MATCH_DEFAULT_ONLY even when a non-default OEM component has a higher priority.
    const val ALL_HOMES = "cmd package query-activities $HOME"
    private const val FILTER = "$HOME -c android.intent.category.DEFAULT"
    const val QUERY = "cmd package query-activities $FILTER"
    const val RESOLVE = "cmd package resolve-activity $FILTER"
    private const val SET = "cmd package set-home-activity --user 0 "
    private const val OWNER = "am get-current-user"

    // set-home-activity can accept arbitrary package names on recent Android.
    // Grant the transport only the exact, checked component during the single synchronous call.
    private val pending = ThreadLocal<String>()
    fun allowsWrite(command: String): Boolean = command.startsWith(SET) && pending.get() == command

    private val segment = Regex("[A-Za-z][A-Za-z0-9_]*")
    private val count = Regex("""([1-9][0-9]{0,2}) activities found:""")
    private val metadata = Regex(
        """priority=-?\d+ preferredOrder=-?\d+ match=0x[0-9a-fA-F]+ specificIndex=-?\d+ isDefault=(true|false)"""
    )

    private fun dotted(value: String): Boolean =
        value.length in 3..255 && '.' in value && value.split('.').all { segment.matches(it) }

    /** Normalise equivalent Android short and full names. Never interpolate unchecked text. */
    private fun component(value: String): String? {
        if (value.length > 511) return null
        val pkg = value.substringBefore('/')
        val type = value.substringAfter('/', "")
        val full = if (type.startsWith('.')) pkg + type else type
        if (!dotted(pkg) || !dotted(full)) return null
        return if (full.startsWith("$pkg.")) "$pkg/" + full.removePrefix(pkg) else "$pkg/$full"
    }

    private fun eligible(name: String): Boolean {
        val type = name.substringAfterLast('.')
        return type !in setOf("FallbackHome", "ResolverActivity", "ChooserActivity", "SetupWizardActivity") &&
            !name.substringBefore('/').endsWith(".setupwizard", ignoreCase = true)
    }

    private fun rows(text: String) = text.trim().lineSequence().map { it.trim() }.iterator()

    /** Accept AOSP's brief metadata or the component alone on builds that omit it. */
    private fun Iterator<String>.entry(): Pair<String, Boolean>? {
        if (!hasNext()) return null
        var line = next()
        val info = metadata.matchEntire(line)
        if (info != null) {
            if (!hasNext()) return null
            line = next()
        }
        val name = component(line) ?: return null
        return name to (info == null || info.groupValues[1] == "true")
    }

    private fun candidates(text: String): Set<String>? {
        val lines = rows(text)
        val n = count.matchEntire(lines.next())?.groupValues?.get(1)?.toIntOrNull() ?: return null
        val found = mutableSetOf<String>()
        repeat(n) { index ->
            if (!lines.hasNext() || lines.next() != "Activity #$index:") return null
            val (name, defaultMatch) = lines.entry() ?: return null
            if (defaultMatch && !found.add(name)) return null
        }
        if (lines.hasNext()) return null
        return found
    }

    private fun resolve(shell: (String) -> String): String? {
        val lines = rows(shell(RESOLVE))
        val (name, defaultMatch) = lines.entry() ?: return null
        return name.takeIf { defaultMatch && eligible(name) && !lines.hasNext() }
    }

    // Android may assign the HOME role to the package and ignore the activity.
    // Multiple eligible components in either package make an exact restore uncertain.
    private fun Set<String>.uniqueHome(name: String): Boolean =
        name in this && count { it.substringBefore('/') == name.substringBefore('/') } == 1

    /** A preview never creates a backup or grants a write. Revalidate inside change(). */
    fun canPin(expected: String, backup: String?, shell: (String) -> String): Boolean {
        if (expected == OURS || (backup != null && backup != expected)) return false
        if (shell(OWNER).trim() != "0") return false
        val homes = candidates(shell(QUERY)) ?: return false
        return homes.uniqueHome(OURS) && homes.uniqueHome(expected) && resolve(shell) == expected
    }

    private fun write(from: String, to: String, checkRole: Boolean, roleHeld: () -> Boolean?,
                      shell: (String) -> String): Boolean {
        val command = SET + to
        val reply = try {
            pending.set(command)
            shell(command).trim()
        } finally {
            pending.remove()
        }
        if (reply != "Success") return false
        // Android may briefly report a chooser while the role and resolver catch up.
        // Retry only reads. Once role state is known, losing it cannot confirm the write.
        var roleKnown = checkRole
        for (delay in listOf(0L, 100L, 250L, 400L)) {
            if (delay > 0) Thread.sleep(delay)
            if (shell(OWNER).trim() != "0") return false
            val resolved = resolve(shell)
            if (resolved != null && resolved != from && resolved != to) return false
            val held = roleHeld()
            if (held != null) roleKnown = true
            if (resolved == to && (!roleKnown || held == (to == OURS))) return true
        }
        return false
    }

    fun change(restore: Boolean, backup: String?, save: (String?) -> Unit,
               roleHeld: () -> Boolean? = { null }, shell: (String) -> String): Result {
        if (restore && backup == null) return Result.CONFLICT
        val prior = backup?.let {
            val name = component(it) ?: return Result.CONFLICT
            if (!eligible(name) || name.substringBefore('/') == OURS.substringBefore('/')) return Result.CONFLICT
            name
        }
        val current: String
        val held: Boolean?
        try {
            if (shell(OWNER).trim() != "0") return Result.UNSUPPORTED
            val homes = candidates(shell(QUERY)) ?: return Result.UNSUPPORTED
            current = resolve(shell) ?: return Result.UNSUPPORTED
            if (!homes.uniqueHome(OURS) || !homes.uniqueHome(current)) return Result.UNSUPPORTED
            if (prior != null && (!homes.uniqueHome(prior) || current !in setOf(prior, OURS))) {
                return Result.CONFLICT
            }
            held = roleHeld()
        } catch (_: Exception) {
            return Result.UNSUPPORTED
        }

        val target = if (restore) prior ?: return Result.CONFLICT else OURS
        // isDefault in --brief only describes an intent filter. An OEM launcher can
        // still win resolution while CatTV holds ROLE_HOME. Only an explicit undo of
        // that exact saved component may change a conflicting role.
        val undoRole = restore && current == target && held == true
        if (held != null && held != (current == OURS) && !undoRole) return Result.CONFLICT
        val already = current == target && !undoRole
        if (already && !restore) return Result.ALREADY
        if (!restore && prior == null) save(current)

        // Recheck after the storage boundary. Never discard the backup on any uncertain outcome.
        var attempted = false
        try {
            val homes = candidates(shell(QUERY)) ?: return Result.UNSUPPORTED
            if (!homes.uniqueHome(OURS) || !homes.uniqueHome(current) || !homes.uniqueHome(target) ||
                resolve(shell) != current || roleHeld() != held) {
                return Result.CONFLICT
            }
            if (shell(OWNER).trim() != "0") return Result.UNSUPPORTED
            if (!already) {
                attempted = true
                if (!write(current, target, held != null, roleHeld, shell)) return Result.UNVERIFIED
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return Result.UNVERIFIED
        } catch (_: Exception) {
            return if (attempted) Result.UNVERIFIED else Result.UNSUPPORTED
        }
        if (restore) save(null)
        if (already) return Result.ALREADY
        return if (restore) Result.RESTORED else Result.APPLIED
    }
}
