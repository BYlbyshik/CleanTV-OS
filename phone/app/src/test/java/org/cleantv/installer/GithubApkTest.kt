package org.cleantv.installer

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.net.URI

class GithubApkTest {
    private val hash = "d94cf3409788298272031151c3e6b5257d387c62b52d8b3b45bcd86a74ed4cdf"

    private fun release(version: String = "0.3.0"): JSONObject {
        val tag = "launcher-v$version"
        fun asset(name: String) = JSONObject()
            .put("name", name).put("size", 2048).put("state", "uploaded")
            .put("browser_download_url", "https://github.com/BYlbyshik/CleanTV-OS/releases/download/$tag/$name")
        val apk = asset("CatTV-$version.apk").put("digest", "sha256:${hash.uppercase()}")
        return JSONObject().put("tag_name", tag).put("draft", false).put("prerelease", true)
            .put("assets", JSONArray().put(apk).put(asset("SHA256SUMS")))
    }

    private fun JSONObject.apk() = getJSONArray("assets").getJSONObject(0)
    private fun reject(item: JSONObject) {
        assertThrows(RuntimeException::class.java) { GithubReleases.select(listOf(item)) }
    }

    @Test fun selectsByNumericVersionRegardlessOfPublishOrderAndGithubPrereleaseFlag() {
        val selected = GithubReleases.select(listOf(
            release("0.3.9"), release("0.3.10"), release("0.3.1").put("prerelease", false),
            release("1.0.0").put("draft", true), release("2.0.0").put("tag_name", "v2.0.0")
        ))
        assertEquals("0.3.10", selected.version)
        assertEquals(hash, selected.apk.sha)
        assertNull(selected.sums)
        assertEquals("1.0.0", GithubReleases.select(listOf(release("0.99.99"), release("1.0.0"))).version)
    }

    @Test fun rejectsNonCanonicalVersionsOlderBrandsAndAmbiguousTags() {
        for (v in listOf("0.2.0", "0.3", "00.3.1", "0.3.01", "0.3.1v", "0.3.1-beta",
            "1.2.3/../", "1234567890.0.0")) reject(release(v))
        assertThrows(IllegalArgumentException::class.java) {
            GithubReleases.select(listOf(release(), release()))
        }
    }

    @Test fun refusesBadNewestAssetRatherThanFallingBack() {
        val bad = release("0.3.1").also { it.apk().put("state", "open") }
        assertThrows(IllegalArgumentException::class.java) {
            GithubReleases.select(listOf(release(), bad))
        }
    }

    @Test fun requiresUploadedExactFileAndRepository() {
        reject(release().also { it.apk().put("name", "CatTV-0.3.0.apk.zip") })
        reject(release().also { it.apk().put("browser_download_url", "https://github.com/some/other/repo") })
        reject(release().also { it.getJSONArray("assets").put(it.apk()) })
        reject(release().also { it.apk().put("digest", "sha256:123") })
        reject(release().also { it.apk().put("digest", "md5:$hash") })
    }

    @Test fun enforcesExactIntegerByteBounds() {
        for (bad in listOf(0, -1, 0.1, "1234", GithubReleases.MAX_APK + 1, Long.MAX_VALUE)) {
            reject(release().also { it.apk().put("size", bad) })
        }
        val item = release().also { it.apk().put("size", GithubReleases.MAX_APK) }
        assertEquals(GithubReleases.MAX_APK, GithubReleases.select(listOf(item)).apk.size)
    }

    @Test fun requiresSameReleaseChecksumsOnlyWhenDigestIsMissing() {
        val item = release()
        item.apk().put("digest", JSONObject.NULL)
        val selected = GithubReleases.select(listOf(item))
        assertNull(selected.apk.sha)
        assertNotNull(selected.sums)
        item.apk().remove("digest")
        item.getJSONArray("assets").getJSONObject(1).put("size", GithubReleases.MAX_SUMS + 1)
        reject(item)
        item.getJSONArray("assets").remove(1)
        reject(item)
    }

    @Test fun checksumMatchesOneExactFilenameAcrossCommonFormats() {
        val other = "a".repeat(64)
        val data = "\uFEFF$other  CatTV-0.3.0-dependency-sources.zip\r\n" +
            "${hash.uppercase()}  CatTV-0.3.0.apk\r\n$other  third-party.txt\r\n"
        assertEquals(hash, GithubReleases.checksum(data, "0.3.0"))
        assertEquals(hash, GithubReleases.checksum("$hash *CatTV-0.3.0.apk\n", "0.3.0"))
        for (bad in listOf("", "$hash  ../CatTV-0.3.0.apk", "$hash  CatTV-0.3.0.apk.bak",
            "$hash  CatTV-0.3.1.apk", "abc  CatTV-0.3.0.apk", data + "$other  CatTV-0.3.0.apk")) {
            assertThrows(RuntimeException::class.java) { GithubReleases.checksum(bad, "0.3.0") }
        }
    }

    @Test fun checksEveryHttpsDestinationAgainstTheCorrectHostList() {
        val api = URI(GithubReleases.API)
        assertEquals(api, GithubReleases.checked(api, true))
        assertThrows(IllegalArgumentException::class.java) { GithubReleases.checked(api, false) }
        for (host in listOf("github.com", "objects.githubusercontent.com",
            "release-assets.githubusercontent.com", "github-releases.githubusercontent.com")) {
            val url = URI("https://$host/a/b?signature=abc%2F123")
            assertEquals(url, GithubReleases.checked(url, false))
            assertThrows(IllegalArgumentException::class.java) { GithubReleases.checked(url, true) }
        }
        for (url in listOf("http://github.com/1", "https://github.com.evil.example/a",
            "https://github.com@other.example/path", "https://user@github.com/path",
            "https://github.com:444/a", "file:///tmp/x", "https://127.0.0.1/a",
            "https://github.com/a#b", "https://github.com%2Fevil.example/a", "//github.com/a")) {
            assertThrows(IllegalArgumentException::class.java) {
                GithubReleases.checked(URI(url), false)
            }
        }
    }
}
