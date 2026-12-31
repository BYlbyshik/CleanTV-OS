@file:Suppress("DEPRECATION")
package org.cleantv.installer

import android.content.Context
import android.os.Build
import com.android.apksig.ApkVerifier
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.io.OutputStream
import java.net.URI
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection

/** GitHub's prerelease flag is independent of CatTV's numeric launcher tags. */
internal object GithubReleases {
    const val REPO = "BYlbyshik/CleanTV-OS"
    const val API = "https://api.github.com/repos/$REPO/releases"
    const val PAGE_SIZE = 30
    const val MAX_APK = 15L * 1024 * 1024
    const val MAX_SUMS = 64L * 1024
    private val hosts = setOf("github.com", "objects.githubusercontent.com",
        "release-assets.githubusercontent.com", "github-releases.githubusercontent.com")
    private val numbers = Regex("""(0|[1-9][0-9]{0,8})\.(0|[1-9][0-9]{0,8})\.(0|[1-9][0-9]{0,8})""")
    private val digest = Regex("""sha256:([a-fA-F0-9]{64})""")
    private val sum = Regex("""([a-fA-F0-9]{64}) [ *](.+)""")

    data class Asset(val url: URI, val size: Long, val sha: String?)
    data class Release(val version: String, val apk: Asset, val sums: Asset?)

    fun checked(uri: URI, api: Boolean): URI {
        require(uri.scheme == "https" && !uri.isOpaque && uri.rawUserInfo == null &&
            uri.rawFragment == null && uri.port in setOf(-1, 443) && !uri.rawPath.isNullOrEmpty())
        require(if (api) uri.host == "api.github.com" else uri.host in hosts)
        return uri
    }

    private fun rank(version: String): List<Int> =
        requireNotNull(numbers.matchEntire(version)).groupValues.drop(1).map { it.toInt() }

    private fun asset(assets: JSONArray, tag: String, name: String, max: Long): Asset {
        val item = (0 until assets.length()).map { assets.getJSONObject(it) }
            .single { it.opt("name") == name }
        require(item.opt("state") == "uploaded")
        val size = when (val value = item.opt("size")) {
            is Int -> value.toLong()
            is Long -> value
            else -> throw IllegalArgumentException()
        }
        require(size in 1..max)
        // Never follow a repository-provided link to another repository, tag or file.
        val url = "https://github.com/$REPO/releases/download/$tag/$name"
        require(item.opt("browser_download_url") == url)
        val sha = if (item.isNull("digest")) null else
            requireNotNull(digest.matchEntire(item.getString("digest"))).groupValues[1].lowercase()
        return Asset(URI(url), size, sha)
    }

    // Choose before validating assets. A broken newest release must not cause a silent downgrade.
    fun select(releases: List<JSONObject>): Release {
        val eligible = releases.mapNotNull { item ->
            val tag = item.opt("tag_name") as? String ?: return@mapNotNull null
            if (item.opt("draft") != false || !tag.startsWith("launcher-v")) return@mapNotNull null
            val version = tag.removePrefix("launcher-v")
            if (!numbers.matches(version)) return@mapNotNull null
            val key = rank(version)
            if (key[0] == 0 && key[1] < 3) return@mapNotNull null
            key to item
        }
        val top = requireNotNull(eligible.maxWithOrNull(compareBy({ it.first[0] },
            { it.first[1] }, { it.first[2] })))
        require(eligible.count { it.first == top.first } == 1)
        val tag = top.second.getString("tag_name")
        val version = tag.removePrefix("launcher-v")
        val assets = top.second.getJSONArray("assets")
        val apk = asset(assets, tag, "CatTV-$version.apk", MAX_APK)
        val sums = if (apk.sha == null) asset(assets, tag, "SHA256SUMS", MAX_SUMS) else null
        return Release(version, apk, sums)
    }

    fun checksum(lines: String, version: String): String {
        require(numbers.matches(version))
        val name = "CatTV-$version.apk"
        return lines.removePrefix("\uFEFF").lineSequence().filterNot { it.isBlank() }
            .map { requireNotNull(sum.matchEntire(it)) }
            .single { it.groupValues[2] == name }.groupValues[1].lowercase()
    }
}

/** Blocking, owner-initiated download. The caller owns the verified temporary file on success. */
internal class GithubApk(context: Context) {
    private val app = context.applicationContext
    private val signer = "c22f578f75cac537cc67733cc07a7931266bf48d6c2f6cd67f5b58226faccff6"
    private val cacheName = Regex("""cattv-[a-zA-Z0-9_-]+\.apk""")

    private fun invalid(): Nothing = throw InstallerFailure(
        "Не удалось подтвердить выпуск CatTV, контрольную сумму или подпись APK.",
        "Could not verify the CatTV release, checksum or APK signature.")

    private inline fun <T> verified(block: () -> T): T = try {
        block()
    } catch (e: InstallerFailure) {
        throw e
    } catch (_: Exception) {
        invalid()
    } catch (_: LinkageError) {
        invalid()
    }

    private fun checkDeadline(deadline: Long) {
        if (Thread.currentThread().isInterrupted || System.nanoTime() - deadline >= 0)
            throw InterruptedIOException()
    }

    // Validate every hop before opening the connection. Never forward credentials or cache redirects.
    private fun fetch(source: URI, api: Boolean, limit: Long, deadline: Long,
                      out: OutputStream, progress: (Long) -> Unit = {}) {
        var uri = source
        for (hop in 0..4) {
            checkDeadline(deadline)
            val url = GithubReleases.checked(uri, api).toURL()
            val conn = url.openConnection() as HttpsURLConnection
            try {
                conn.instanceFollowRedirects = false
                conn.useCaches = false
                conn.connectTimeout = 12_000
                conn.readTimeout = 18_000
                conn.setRequestProperty("User-Agent", "CatTV-Installer-Android")
                conn.setRequestProperty("Accept-Encoding", "identity")
                if (api) conn.setRequestProperty("Accept", "application/vnd.github+json")
                when (conn.responseCode) {
                    301, 302, 303, 307, 308 -> {
                        uri = uri.resolve(requireNotNull(conn.getHeaderField("Location")))
                        continue
                    }
                    403, 429 -> throw InstallerFailure(
                        "GitHub ограничил доступ. Повторите попытку позже.",
                        "GitHub restricted access. Try again later.")
                    200 -> Unit
                    else -> throw IOException()
                }
                val declared = conn.contentLengthLong
                if (declared > limit || (!api && declared >= 0 && declared != limit)) invalid()
                var count = 0L
                conn.inputStream.use { input ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        checkDeadline(deadline)
                        val n = input.read(buffer)
                        if (n < 0) break
                        count += n
                        if (count > limit) invalid()
                        out.write(buffer, 0, n)
                        progress(count)
                    }
                }
                if (count == 0L || (!api && count != limit) || (declared >= 0 && declared != count))
                    invalid()
                return
            } finally {
                conn.disconnect()
            }
        }
        invalid()
    }

    private fun latest(deadline: Long): GithubReleases.Release {
        val releases = mutableListOf<JSONObject>()
        val pageSize = GithubReleases.PAGE_SIZE
        // Bound both JSON exposure and anonymous API usage. Never guess from a truncated list.
        for (page in 1..6) {
            val out = ByteArrayOutputStream()
            fetch(URI("${GithubReleases.API}?per_page=$pageSize&page=$page"),
                true, 1024L * 1024, deadline, out)
            val items = JSONArray(out.toString("UTF-8"))
            require(items.length() <= pageSize)
            for (i in 0 until items.length()) {
                val item = items.getJSONObject(i)
                if (item.optString("tag_name").startsWith("launcher-v")) releases += item
            }
            if (items.length() < pageSize) return GithubReleases.select(releases)
        }
        invalid()
    }

    private fun expected(release: GithubReleases.Release, deadline: Long): String {
        release.apk.sha?.let { return it }
        val sums = release.sums ?: invalid()
        val out = ByteArrayOutputStream()
        fetch(sums.url, false, sums.size, deadline, out)
        if (sums.sha != null && sha256().digest(out.toByteArray()).hex() != sums.sha) invalid()
        return GithubReleases.checksum(out.toString("UTF-8"), release.version)
    }

    private fun sha256() = MessageDigest.getInstance("SHA-256")
    private fun ByteArray.hex() = joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }

    private fun verify(file: File, version: String, size: Long, sha: String): ReleaseApk = verified {
        require(cacheName.matches(file.name) && file.isFile && !Files.isSymbolicLink(file.toPath()) &&
            file.canonicalFile.parentFile == app.cacheDir.canonicalFile)
        require(size in 1..GithubReleases.MAX_APK && file.length() == size)
        val digest = sha256()
        file.inputStream().use { input ->
            val buffer = ByteArray(32 * 1024)
            var count = 0L
            while (true) {
                val bytes = input.read(buffer)
                if (bytes < 0) break
                count += bytes
                require(count <= size && !Thread.currentThread().isInterrupted)
                digest.update(buffer, 0, bytes)
            }
            require(count == size && digest.digest().hex() == sha)
        }

        // Verify APK contents and signers before asking Android to parse package metadata.
        val result = ApkVerifier.Builder(file).setMinCheckedPlatformVersion(23)
            .setMaxCheckedPlatformVersion(35).build().verify()
        require(result.isVerified && result.isVerifiedUsingV2Scheme)
        require(sha256().digest(result.signerCertificates.single().encoded).hex() == signer)
        val info = requireNotNull(app.packageManager.getPackageArchiveInfo(file.absolutePath, 0))
        require(info.packageName == "org.cleantv.launcher" && info.versionName == version)
        val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        require(code > 0)
        ReleaseApk(file, version, code, size, sha)
    }

    fun recheck(apk: ReleaseApk) {
        if (verify(apk.file, apk.version, apk.size, apk.sha256).versionCode != apk.versionCode) invalid()
    }

    fun download(progress: (Int) -> Unit): ReleaseApk {
        var incomplete: File? = null
        try {
            // Recover cache space if Android killed a previous process mid-download.
            val stale = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1)
            app.cacheDir.listFiles()?.filter { cacheName.matches(it.name) &&
                it.isFile && !Files.isSymbolicLink(it.toPath()) && it.lastModified() < stale }
                ?.forEach { it.delete() }
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(120)
            progress(0)
            val release = latest(deadline)
            val expected = expected(release, deadline)
            val file = File.createTempFile("cattv-", ".apk", app.cacheDir)
            incomplete = file
            var shown = 0
            file.outputStream().use { out ->
                fetch(release.apk.url, false, release.apk.size, deadline, out) { bytes ->
                    val percent = (bytes * 99 / release.apk.size).toInt()
                    if (percent > shown) {
                        shown = percent
                        progress(percent)
                    }
                }
            }
            val apk = verify(file, release.version, release.apk.size, expected)
            checkDeadline(deadline)
            progress(100)
            incomplete = null
            return apk
        } catch (e: InstallerFailure) {
            throw e
        } catch (_: IOException) {
            throw InstallerFailure("Не удалось загрузить APK с GitHub. Проверьте сеть и свободное место.",
                "Could not download the APK from GitHub. Check your connection and free space.")
        } catch (_: Exception) {
            invalid()
        } finally {
            incomplete?.delete()
        }
    }
}
