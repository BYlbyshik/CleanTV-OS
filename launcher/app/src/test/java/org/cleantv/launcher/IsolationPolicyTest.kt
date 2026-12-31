package org.cleantv.launcher

import org.junit.Assert.*
import org.junit.Test

class IsolationPolicyTest {
    private val player = "org.example.player"
    private val cert = byteArrayOf(21, 63, 90, 8)
    private fun app(
        packageName: String = player, title: String = "Player", uid: Int = 10123,
        whenInstalled: Long = 123456L, signer: ByteArray = cert
    ) = requireNotNull(IsolationPolicy.candidate(packageName, title, uid, whenInstalled, signer))

    @Test fun noImplicitExceptions() {
        val sample = app()
        assertTrue(IsolationPolicy.allowed(emptySet(), listOf(sample)).isEmpty())
        assertTrue(IsolationPolicy.allowed(setOf(sample.token), emptyList()).isEmpty())
        assertTrue(IsolationPolicy.allowed(setOf(sample.id), listOf(sample)).isEmpty())
        val another = app("org.example.other", uid = 10124)
        assertEquals(listOf(sample), IsolationPolicy.allowed(setOf(sample.token), listOf(another, sample)))
    }

    @Test fun changesToAnyIdentityFieldInvalidateTheGrant() {
        val saved = app().token
        for (replacement in listOf(
            app("org.example.other"), app(uid = 10234), app(whenInstalled = 123457L),
            app(signer = byteArrayOf(21, 63, 90, 9))
        )) {
            assertNotEquals(saved, replacement.token)
            assertTrue(IsolationPolicy.allowed(setOf(saved), listOf(replacement)).isEmpty())
        }
        val renamed = app(title = "Проигрыватель")
        assertEquals(listOf(renamed), IsolationPolicy.allowed(setOf(saved), listOf(renamed)))
    }

    @Test fun rejectAmbiguousPackagesAndUidAliases() {
        val a = app()
        val grants = setOf(a.token)
        for (conflict in listOf(a, app(uid = 10124), app("org.example.alias"), a.copy(id = "org.example.fake"))) {
            assertTrue(IsolationPolicy.allowed(grants, listOf(a, conflict)).isEmpty())
        }
    }

    @Test fun badGrantsAndOversizedSelectionsFailClosed() {
        val apps = (1..13).map { app("org.example.app$it", uid = 10100 + it) }
        val tokens = apps.map { it.token }.toSet()
        assertTrue(IsolationPolicy.allowed(tokens, apps).isEmpty())
        val twelve = apps.take(12)
        assertEquals(twelve, IsolationPolicy.allowed(twelve.map { it.token }.toSet(), apps))
        val one = apps.first()
        for (bad in listOf("", "v1", one.token + "x", one.token.replace("v1|", "v2|"),
            one.token.replace("|10101|", "|010101|"), one.token.replace("|123456|", "|0|"),
            one.token.dropLast(1) + "z", one.token.replace("|10101|", "|1000|"))) {
            assertTrue(IsolationPolicy.allowed(setOf(bad), listOf(one.copy(token = bad))).isEmpty())
        }
    }

    @Test fun invalidIdsAndUnknownInstallationDataDoNotBecomeTokens() {
        for (bad in listOf("", "android", "org.cleantv.launcher", "org..example", "org.example|foo",
            "org.example\n", "a.3x", "org.app/.Main", ".app", "com." + "a".repeat(252))) {
            assertNull(IsolationPolicy.candidate(bad, "Title", 10100, 1, cert))
        }
        assertNull(IsolationPolicy.candidate(player, "", 10100, 0, cert))
        assertNull(IsolationPolicy.candidate(player, "", 10100, 1, byteArrayOf()))
        assertNull(IsolationPolicy.candidate(player, "", 1000, 1, cert))
        assertEquals(player, app(title = "Video\u202Etxt.exe").title)
    }

    @Test fun sharedCrossProfileSystemAndUnverifiedUidsAreExcluded() {
        fun isolated(uid: Int = 10123, caller: Int = 10124, shared: String? = null,
                     packages: List<String>? = listOf(player), uidName: String? = player) =
            IsolationPolicy.isolatedUid(player, uid, caller, shared, packages, uidName)
        assertTrue(isolated())
        assertTrue(isolated(uid = 110123, caller = 110124))
        for (uid in listOf(0, 1000, 9999, 20000, 99001, 10124, 110123)) assertFalse(isolated(uid))
        assertFalse(isolated(shared = "android.uid.system"))
        assertFalse(isolated(shared = "org.example.shared"))
        assertFalse(isolated(packages = listOf(player, "org.example.other")))
        assertFalse(isolated(packages = null))
        assertFalse(isolated(uidName = null))
        assertFalse(isolated(uidName = "org.example.shared:10123"))
    }

    @Test fun requireOrdinaryVerifiedApkLocation() {
        assertTrue(IsolationPolicy.ordinaryPath("/data/app/~~xyz/org.example-1/base.apk", false, false))
        assertTrue(IsolationPolicy.ordinaryPath("/mnt/expand/abc/app/org.example/base.apk", false, false))
        assertTrue(IsolationPolicy.ordinaryPath("/product/app/Player/Player.apk", true, false))
        assertTrue(IsolationPolicy.ordinaryPath("/system/app/Player.apk", true, false))
        assertFalse(IsolationPolicy.ordinaryPath("/data/app/Player/base.apk", true, true))
        assertFalse(IsolationPolicy.ordinaryPath("/data/app/Player/base.apk", false, true))
        for (path in listOf("/system/priv-app/Player/Player.apk", "/product/app/../priv-app/Player.apk",
            "/apex/x/app/Player.apk", "/system/framework/Player.apk", "/unknown/app/Player.apk",
            "/product/app/Player/priv-app/a.apk", "/product/app/Player/", "/data/app/base.apk")) {
            assertFalse(path, IsolationPolicy.ordinaryPath(path, true, false))
        }
    }
}
