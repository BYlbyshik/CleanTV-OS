package org.cleantv.launcher

import java.security.MessageDigest
import java.util.Locale

/** The UI shows both the application label and its canonical Android package ID. */
internal data class PrivacyApp(val id: String, val title: String, val token: String)

/**
 * Exceptions belong to one installation of a package, never to its label alone.
 * The token is an identity comparison key for private preferences, not a credential.
 * Re-resolve the current PackageManager snapshot before each VPN establishment.
 */
internal object IsolationPolicy {
    const val MAX_EXCEPTIONS = 12

    private const val SELF = "org.cleantv.launcher"
    private val segment = Regex("[A-Za-z][A-Za-z0-9_]*")
    private val digest = Regex("[0-9a-f]{64}")
    private val unsafeLabel = Regex("""[\p{Cc}\p{Cf}\p{Zl}\p{Zp}]""")

    private fun validPackage(id: String): Boolean =
        id != SELF && id.length in 3..255 && '.' in id && id.split('.').all(segment::matches)

    // Android assigns application IDs within a per-user range of 100000.
    private fun ordinaryUid(uid: Int): Boolean = uid >= 0 && uid % 100000 in 10000..19999

    internal fun isolatedUid(
        id: String, uid: Int, callerUid: Int, sharedUser: String?,
        packages: List<String>?, uidName: String?
    ): Boolean = validPackage(id) && ordinaryUid(uid) && ordinaryUid(callerUid) &&
        uid != callerUid && uid / 100000 == callerUid / 100000 &&
        sharedUser == null && packages?.singleOrNull() == id && uidName == id

    /** Do not infer the original partition or privilege of an updated system package. */
    internal fun ordinaryPath(path: String, preinstalled: Boolean, updatedSystem: Boolean): Boolean {
        if (updatedSystem || !path.startsWith('/') || !path.endsWith(".apk") ||
            '\\' in path || path.any { it.isISOControl() }) return false
        val parts = path.drop(1).split('/')
        if (parts.any { it.isEmpty() || it == "." || it == ".." || it == "priv-app" }) return false
        if (!preinstalled) {
            return path.startsWith("/data/app/") ||
                (parts.size >= 5 && parts[0] == "mnt" && parts[1] == "expand" && parts[3] == "app")
        }
        // Canonical read-only app directories. Do not accept framework, APEX,
        // overlay, vendor-specific privileged directories or unknown layouts.
        return parts.size in 3..4 && parts[1] == "app" &&
            parts[0] in setOf("system", "system_ext", "vendor", "product", "odm", "oem")
    }

    internal fun candidate(
        id: String, title: String, uid: Int, firstInstallTime: Long, certificate: ByteArray
    ): PrivacyApp? {
        if (!validPackage(id) || !ordinaryUid(uid) || firstInstallTime <= 0 || certificate.isEmpty()) return null
        val fingerprint = MessageDigest.getInstance("SHA-256").digest(certificate)
            .joinToString("") { "%02x".format(Locale.ROOT, it.toInt() and 255) }
        val safeTitle = title.trim().takeIf {
            it.isNotBlank() && it.length <= 120 && !unsafeLabel.containsMatchIn(it)
        } ?: id
        return PrivacyApp(id, safeTitle, "v1|$id|$uid|$firstInstallTime|$fingerprint")
    }

    private data class Identity(val id: String, val uid: Int)

    private fun identity(token: String): Identity? {
        if (token.length > 360) return null
        val fields = token.split('|')
        if (fields.size != 5 || fields[0] != "v1" || !validPackage(fields[1])) return null
        val uid = fields[2].toIntOrNull() ?: return null
        val installed = fields[3].toLongOrNull() ?: return null
        if (!ordinaryUid(uid) || fields[2] != uid.toString() || installed <= 0 ||
            fields[3] != installed.toString() || !digest.matches(fields[4])) return null
        return Identity(fields[1], uid)
    }

    /** Unknown or stale grants never turn into package-name-only exceptions. */
    fun allowed(tokens: Set<String>, apps: List<PrivacyApp>): List<PrivacyApp> {
        if (tokens.isEmpty() || tokens.size > MAX_EXCEPTIONS) return emptyList()
        val grants = tokens.toSet()
        val requests = grants.map { identity(it) ?: return emptyList() }
        if (requests.distinctBy { it.id }.size != requests.size ||
            requests.distinctBy { it.uid }.size != requests.size) return emptyList()

        val current = apps.map { app ->
            val owner = identity(app.token) ?: return emptyList()
            if (owner.id != app.id) return emptyList()
            app to owner
        }
        val occurrences = current.groupingBy { it.second.uid }.eachCount()
        val names = current.groupingBy { it.second.id }.eachCount()
        return current.filter { (app, owner) ->
            app.token in grants && names[owner.id] == 1 && occurrences[owner.uid] == 1
        }.map { it.first }
    }
}
