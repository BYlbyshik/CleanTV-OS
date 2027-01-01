package org.cleantv.launcher

import java.io.IOException
import org.cleantv.launcher.SystemQuiet.Reassert
import org.cleantv.launcher.SystemQuiet.Result
import org.junit.Assert.*
import org.junit.Test

/** Reduced AOSP 11 formats. No connection or live device is used. */
class SystemQuietTest {
    private val analytics = "com.miui.tv.analytics"
    private val suggestions = "com.google.android.tvrecommendations"
    private val patchWall = "com.mitv.tvhome.atv"
    private val tvPlus = "com.mitv.tvhome.mitvplus"
    private val channels = "com.mitv.tvhome.michannel"
    private val televisionApps = listOf(patchWall, tvPlus, channels, "com.xiaomi.statistic",
        "com.google.android.feedback")
    private val allTargets = listOf(analytics, suggestions) + televisionApps
    private val build = "RTT2.211214.001.1065"
    private val uids = "pm list packages -U --user 0"
    private val homes = "cmd package query-activities --components --user 0 -a android.intent.action.MAIN -c android.intent.category.HOME"
    private val activeHome = "cmd package resolve-activity --components --user 0 -a android.intent.action.MAIN -c android.intent.category.HOME -c android.intent.category.DEFAULT"
    private val inputs = "cmd package query-services --components --query-flags 0x200 --user 0 -a android.media.tv.TvInputService"
    private val factory = "com.google.android.tvlauncher/.MainActivity"
    private val self = "org.cleantv.launcher/.MainActivity"
    private val tuner = "com.mediatek.wwtv.tvinput/.TunerService"

    private inner class Session(val pkg: String = analytics, var state: Int = 0) {
        val answers = mutableMapOf(
            "am get-current-user" to "0",
            "getprop ro.product.model" to "MiTV-MSSP3",
            "getprop ro.build.version.sdk" to "30",
            "getprop ro.build.version.release" to "11",
            "getprop ro.build.id" to build,
            "getprop ro.build.display.id" to "$build release-keys",
            uids to "package:android uid:1000\npackage:org.cleantv.launcher uid:10123\npackage:$pkg uid:10099",
            homes to "$self\n$factory",
            activeHome to self,
            inputs to "$tuner\ncom.mediatek.wwtv.tvinput/.HdmiService",
            "settings get secure default_input_method" to "com.android.ime/.Service",
            "settings get secure enabled_input_methods" to "com.android.ime/.Service;0;-24",
            "settings get secure enabled_accessibility_services" to "null",
            "settings get secure always_on_vpn_app" to "null"
        )
        val writes = mutableListOf<String>()
        val saves = mutableListOf<String?>()
        var backup: String? = null
        var changeDump: (String) -> String = { it }
        var onSave: (String?) -> Unit = {}
        var onWrite: (String) -> String = { it }

        private fun dump(): String {
            val active = """
                Packages:
                  Package [$pkg] (fa102):
                    userId=10099
                    versionCode=42 minSdk=23 targetSdk=30
                    flags=[ SYSTEM HAS_CODE ALLOW_CLEAR_USER_DATA ]
                    pkgFlags=[ SYSTEM HAS_CODE ]
                    User 0: ceDataInode=234 installed=true hidden=false suspended=false distractionFlags=0 stopped=false notLaunched=false enabled=$state instant=false virtual=false
            """.trimIndent()
            val caller = if (state == 3) "\n      lastDisabledCaller: shell:1000" else ""
            val old = "\nHidden system packages:\n  Package [$pkg] (052):\n    versionCode=1"
            return changeDump(active + caller + old)
        }

        private fun command(cmd: String): String {
            assertTrue(cmd, SystemQuiet.allowed(cmd))
            answers[cmd]?.let { return it }
            if (cmd == "dumpsys package $pkg") return dump()
            if (cmd == "pm list packages -s ${if (state == 3) "-d" else "-e"} --user 0 $pkg")
                return "package:$pkg"
            assertTrue(cmd, SystemQuiet.allowsWrite(cmd))
            assertNotNull(backup)
            for (method in listOf("disable-user", "enable", "default-state")) {
                for (id in allTargets) {
                    val test = "pm $method --user 0 $id"
                    assertEquals(test, cmd == test, SystemQuiet.allowed(test))
                }
            }
            writes += cmd
            val next = when (cmd) {
                "pm disable-user --user 0 $pkg" -> 3 to "disabled-user"
                "pm default-state --user 0 $pkg" -> 0 to "default"
                "pm enable --user 0 $pkg" -> 1 to "enabled"
                else -> throw AssertionError(cmd)
            }
            state = next.first
            return onWrite("Package $pkg new state: ${next.second}")
        }

        private fun save(previous: String?) {
            onSave(previous)
            backup = previous
            saves += previous
        }

        fun run(restore: Boolean = false) = SystemQuiet.change(pkg, restore, backup, ::save, ::command)
        fun inspect() = SystemQuiet.inspect(pkg, ::command)
        fun applyPlan(token: String) = SystemQuiet.change(pkg, false, backup, ::save, expected = token) {
            command(it)
        }
        fun reassert(allowed: () -> Boolean = { true }) =
            SystemQuiet.reassert(pkg, requireNotNull(backup), allowed, ::command)
    }

    @Test fun bootCheckRetainsOriginalRollbackAcrossBothReenabledStates() {
        for (pkg in allTargets) for (original in 0..1) for (revived in 0..1) {
            val s = Session(pkg, original)
            assertEquals(Result.APPLIED, s.run())
            val receipt = requireNotNull(s.backup)
            assertEquals(Reassert.ALREADY, s.reassert())
            s.state = revived
            assertEquals(Reassert.APPLIED, s.reassert())
            assertEquals(Reassert.ALREADY, s.reassert())
            assertEquals(3, s.state)
            assertEquals(receipt, s.backup)
            assertEquals(2, s.saves.size)
            assertEquals(List(2) { "pm disable-user --user 0 $pkg" }, s.writes)
            assertFalse(SystemQuiet.allowed(s.writes.last()))
            assertEquals(Result.RESTORED, s.run(true))
            assertEquals(original, s.state)
            assertNull(s.backup)
        }
    }

    @Test fun bootCheckRequiresExactWrittenReceiptAndUnchangedIdentity() {
        val s = Session(tvPlus)
        val receipt = "q1|$build|$tvPlus|10099|42|0|written"
        for (bad in listOf("", receipt + " ", receipt.replace("written", "planned"),
            receipt.replace(tvPlus, patchWall), receipt.replace("10099", "10098"),
            receipt.replace("42|0", "43|0"), receipt.replace("42|0", "42|3"),
            receipt.replace(build, "RTT2.211214.001.1066"))) {
            s.backup = bad
            assertEquals(bad, Reassert.SKIPPED, s.reassert())
            assertEquals(bad, s.backup)
        }
        s.backup = receipt
        s.changeDump = { it.replace("versionCode=42", "versionCode=43") }
        assertEquals(Reassert.SKIPPED, s.reassert())
        s.changeDump = { it.replace("userId=10099", "userId=10117") }
        s.answers[uids] = s.answers.getValue(uids).replace("10099", "10117")
        assertEquals(Reassert.SKIPPED, s.reassert())
        assertTrue(s.writes.isEmpty())
        assertEquals(Reassert.SKIPPED, SystemQuiet.reassert("android",
            receipt.replace(tvPlus, "android"), { true }) { throw AssertionError(it) })
    }

    @Test fun bootChecksAllTargetsForUnsafeRolesUnknownProfileAndIncompleteReads() {
        for (pkg in allTargets) {
            val s = Session(pkg)
            val receipt = "q1|$build|$pkg|10099|42|1|written"
            s.backup = receipt
            for ((cmd, bad) in listOf(
                "am get-current-user" to "10", "getprop ro.build.id" to "other",
                "getprop ro.product.model" to "MiTV-MSSP2",
                homes to "$self\n$factory\n$pkg/.Home", activeHome to "No activity found",
                inputs to "$tuner\n$pkg/.Input", inputs to "Permission denied",
                uids to s.answers.getValue(uids) + "\npackage:mitv.service uid:10099"
            )) {
                val old = s.answers.put(cmd, bad)!!
                assertEquals("$pkg $cmd", Reassert.SKIPPED, s.reassert())
                s.answers[cmd] = old
            }
            s.changeDump = { it.substringBefore("installed=true") }
            assertEquals(Reassert.SKIPPED, s.reassert())
            assertEquals(receipt, s.backup)
            assertTrue(s.writes.isEmpty())
        }
    }

    @Test fun bootCheckRevalidatesStateAndOptInAtWriteBoundary() {
        val s = Session(patchWall)
        s.backup = "q1|$build|$patchWall|10099|42|0|written"
        assertEquals(Reassert.SKIPPED, s.reassert { false })
        var reads = 0
        s.changeDump = { reads++; it }
        assertEquals(Reassert.SKIPPED, s.reassert { reads < 2 })
        assertEquals(2, reads)
        reads = 0
        s.changeDump = { if (++reads == 2) it.replace("enabled=0", "enabled=1") else it }
        assertEquals(Reassert.SKIPPED, s.reassert())
        assertTrue(s.writes.isEmpty())
        assertNotNull(s.backup)
    }

    @Test fun bootWriteFailureKeepsReceiptAndRevokesCommandAccess() {
        for (failure in listOf("transport", "response", "readback")) {
            val s = Session(analytics)
            val receipt = "q1|$build|$analytics|10099|42|0|written"
            s.backup = receipt
            s.onWrite = {
                when (failure) {
                    "transport" -> throw IOException()
                    "response" -> "Success"
                    else -> { s.answers[inputs] = "unknown"; it }
                }
            }
            assertEquals(Reassert.UNVERIFIED, s.reassert())
            assertEquals(receipt, s.backup)
            assertFalse(SystemQuiet.allowed(s.writes.single()))
        }
    }

    @Test fun inspectionIsReadOnlyAndConfirmedPlanRetainsExistingRollbackFormat() {
        for (pkg in allTargets) for (before in 0..1) {
            val s = Session(pkg, before)
            val token = requireNotNull(s.inspect())
            assertEquals("q1|$build|$pkg|10099|42|$before|planned", token)
            assertEquals(token, s.inspect())
            assertTrue(s.writes.isEmpty())
            assertTrue(s.saves.isEmpty())
            assertFalse(SystemQuiet.allowed("pm disable-user --user 0 $pkg"))
            assertEquals(Result.APPLIED, s.applyPlan(token))
            assertEquals(token, s.saves.first())
            assertNull(s.inspect())
            assertEquals(Result.CONFLICT, s.applyPlan(token))
            assertEquals(1, s.writes.size)
            assertEquals(2, s.saves.size)
            assertEquals(Result.RESTORED, s.run(true))
            assertEquals(before, s.state)
        }
    }

    @Test fun changedPreviewCannotSaveOrWriteEvenWhenNewStateIsEligible() {
        val s = Session(patchWall)
        val token = requireNotNull(s.inspect())
        for (invalid in listOf("", token + " ", token.replace("planned", "written"),
            requireNotNull(Session(tvPlus).inspect()))) {
            assertEquals(Result.CONFLICT, s.applyPlan(invalid))
        }
        for (changed in listOf(1, 3)) {
            s.state = changed
            assertEquals(Result.CONFLICT, s.applyPlan(token))
        }
        s.state = 0
        s.changeDump = { it.replace("versionCode=42", "versionCode=43") }
        assertEquals(Result.CONFLICT, s.applyPlan(token))
        s.changeDump = { it.replace("userId=10099", "userId=10100") }
        s.answers[uids] = s.answers.getValue(uids).replace("10099", "10100")
        assertEquals(Result.CONFLICT, s.applyPlan(token))
        assertNull(s.backup)
        assertTrue(s.saves.isEmpty())
        assertTrue(s.writes.isEmpty())
    }

    @Test fun previewRunsLiveRoleAndDeviceChecksAndCannotBeUsedForRestore() {
        assertNull(SystemQuiet.inspect("android") { throw AssertionError(it) })
        assertNull(SystemQuiet.inspect(tvPlus) { throw IOException() })
        val s = Session(tvPlus)
        val token = requireNotNull(s.inspect())
        for ((cmd, unsafe) in listOf("am get-current-user" to "10", "getprop ro.build.id" to "unverified",
            homes to "$self\n$factory\n$tvPlus/.Home", inputs to "$tuner\n$tvPlus/.TvInputService",
            uids to s.answers.getValue(uids) + "\npackage:mitv.service uid:10099")) {
            val previous = s.answers.put(cmd, unsafe)!!
            assertNull(s.inspect())
            assertEquals(Result.UNSUPPORTED, s.applyPlan(token))
            s.answers[cmd] = previous
        }
        assertTrue(s.saves.isEmpty())
        assertTrue(s.writes.isEmpty())
        assertEquals(Result.CONFLICT, SystemQuiet.change(tvPlus, true, token, { fail() }, expected = token) {
            throw AssertionError(it)
        })
    }

    @Test fun exactOwnerChoiceAndSeparateRollbackForDefaultAndEnabled() {
        for (pkg in allTargets) for (before in listOf(0, 1)) {
            val s = Session(pkg, before)
            assertEquals(Result.APPLIED, s.run())
            assertEquals(3, s.state)
            assertEquals(2, s.saves.size)
            assertNotEquals(s.saves.first(), s.saves.last())
            assertEquals(Result.CONFLICT, s.run())
            assertEquals(Result.RESTORED, s.run(true))
            assertEquals(before, s.state)
            assertNull(s.backup)
            assertEquals(Result.CONFLICT, s.run(true))
            val method = if (before == 0) "default-state" else "enable"
            assertEquals(listOf("pm disable-user --user 0 $pkg", "pm $method --user 0 $pkg"), s.writes)
            s.writes.forEach { assertFalse(SystemQuiet.allowed(it)) }
        }
    }

    @Test fun noArbitraryPackageOrTransportWrites() {
        for (id in listOf("android", "com.google.android.tvlauncher", "org.cleantv.launcher",
            "$analytics.test", "$analytics; reboot", "$suggestions\n", "$channels.extra",
            "com.mediatek.wwtv.tvcenter", "com.mediatek.wwtv.tvinput", "mitv.service",
            "com.mi.bluetooth", "com.mediatek.hotkey.dispatcher", "com.google.android.tv.remote.service",
            "com.xiaomi.mitv.updateservice", "$patchWall.extra", "$tvPlus/.Player", "$tvPlus ")) {
            assertFalse(SystemQuiet.supports(id))
            assertEquals(Result.UNSUPPORTED, SystemQuiet.change(id, false, null, { fail() }) {
                throw AssertionError(it)
            })
        }
        for (cmd in listOf("pm disable-user --user 0 $analytics", "pm enable --user 0 $suggestions",
            "pm default-state --user 0 $analytics", "dumpsys package android", "$uids; reboot",
            "pm disable-user --user 10 $analytics", "getprop")) assertFalse(SystemQuiet.allowed(cmd))
    }

    @Test fun preservesWrittenAndUnconfirmedRecordsFromVersion033() {
        for (pkg in listOf(analytics, suggestions)) for (code in 0..1) {
            val s = Session(pkg, 3)
            s.answers.remove(activeHome)
            s.answers.remove(inputs)
            val record = "q1|$build|$pkg|10099|42|$code|"
            s.backup = record + "planned"
            assertEquals(Result.CONFLICT, s.run(true))
            assertTrue(s.writes.isEmpty())
            s.backup = record + "written"
            assertEquals(Result.RESTORED, s.run(true))
            assertEquals(code, s.state)
            assertNull(s.backup)
        }
    }

    @Test fun protectEveryHomeCandidateEvenIfAnotherLauncherIsDefault() {
        for (pkg in televisionApps) {
            for ((cmd, bad) in listOf(homes to "$self\n$factory\n$pkg/.Home",
                homes to self, activeHome to "$pkg/.Home", activeHome to "No activity found",
                activeHome to "android/com.android.internal.app.ResolverActivity",
                activeHome to "$self\n$factory", activeHome to "com.other.launcher/.Main",
                activeHome to "com.google.android.tvlauncher/.DifferentActivity")) {
                val s = Session(pkg)
                s.answers[cmd] = bad
                assertEquals(bad, Result.UNSUPPORTED, s.run())
                assertTrue(s.saves.isEmpty())
                assertTrue(s.writes.isEmpty())
            }
        }
    }

    @Test fun tunerInputServiceAndMissingRoleEvidenceBlockBothNewTargets() {
        for (pkg in televisionApps) {
            for (bad in listOf("$tuner\n$pkg/.TvInputService", "No services found", "Permission Denial",
                "Unknown option: --query-flags", "$tuner\ntruncated", "")) {
                val s = Session(pkg)
                s.answers[inputs] = bad
                assertEquals(bad, Result.UNSUPPORTED, s.run())
                assertTrue(s.writes.isEmpty())
            }
            for (role in listOf("android.permission.BIND_TV_INPUT", "android.media.tv.TvInputService",
                "android.intent.category.HOME", "android.permission.BIND_DEVICE_ADMIN")) {
                val s = Session(pkg)
                s.changeDump = { "Service Resolver Table:\n  $role\n$it" }
                assertEquals(Result.UNSUPPORTED, s.run())
                assertTrue(s.writes.isEmpty())
            }
        }
    }

    @Test fun roleChangesAfterSaveCancelTheWriteAndStockHomeCanRemainDefault() {
        for (pkg in televisionApps) {
            val s = Session(pkg)
            s.onSave = { s.answers[inputs] = "$tuner\n$pkg/.NewSource" }
            assertEquals(Result.UNSUPPORTED, s.run())
            assertTrue(s.writes.isEmpty())
            assertNotNull(s.backup)
            assertEquals(Result.ALREADY, s.run(true))
            assertNull(s.backup)
            val t = Session(pkg)
            t.answers[activeHome] = factory
            assertEquals(Result.APPLIED, t.run())
            t.answers[homes] = "$self\ncom.example.other/.Home"
            t.answers[activeHome] = "com.example.other/.Home"
            assertEquals(Result.RESTORED, t.run(true))
            assertEquals(0, t.state)
        }
    }

    @Test fun exactSystemStateRequiredEvenWithMatchingCompanionsAndHiddenFactoryPackage() {
        for (pkg in televisionApps) {
            val s = Session(pkg)
            val enabled = "pm list packages -s -e --user 0 $pkg"
            s.answers[enabled] = "package:$pkg.helper"
            assertEquals(Result.UNSUPPORTED, s.run())
            assertTrue(s.writes.isEmpty())
            s.answers[enabled] = "package:$pkg.helper\r\npackage:$pkg"
            s.changeDump = { text ->
                text.replace("flags=[ SYSTEM", "flags=[ SYSTEM UPDATED_SYSTEM_APP")
                    .replace("pkgFlags=", "privateFlags=[ PRODUCT PRIVILEGED ]\n    pkgFlags=")
                    .replace("versionCode=1", "versionCode=1\n    flags=[ SYSTEM PERSISTENT ]") +
                    "\nQueries:\n  userId=1000"
            }
            assertEquals(Result.APPLIED, s.run())
            assertEquals(Result.RESTORED, s.run(true))
        }
    }

    @Test fun systemOrSharedUidAndPersistentServicesBlockEveryXiaomiTarget() {
        for (pkg in televisionApps) {
            val s = Session(pkg)
            s.changeDump = { it.replace("flags=[ SYSTEM", "flags=[ SYSTEM PERSISTENT") }
            assertEquals(Result.UNSUPPORTED, s.run())
            s.changeDump = { it.replace("userId=10099", "userId=1000") }
            s.answers[uids] = s.answers.getValue(uids).replace("10099", "1000")
            assertEquals(Result.UNSUPPORTED, s.run())
            s.changeDump = { it }
            s.answers[uids] = Session(pkg).answers.getValue(uids) + "\npackage:mitv.service uid:10099"
            assertEquals(Result.UNSUPPORTED, s.run())
            assertTrue(s.saves.isEmpty())
            assertTrue(s.writes.isEmpty())
        }
    }

    @Test fun exactPlatformProfileAndOwnerAreRequired() {
        val s = Session()
        for ((cmd, bad) in mapOf("getprop ro.product.model" to "MiTV-MSSP3 Pro",
            "getprop ro.build.version.sdk" to "31", "getprop ro.build.version.release" to "12",
            "getprop ro.build.id" to "${build}0", "am get-current-user" to "10")) {
            val old = s.answers.put(cmd, bad)!!
            assertEquals(Result.UNSUPPORTED, s.run())
            assertTrue(s.saves.isEmpty())
            s.answers[cmd] = old
        }
        s.answers["getprop ro.build.id"] = build.substringBeforeLast('.')
        assertEquals(Result.APPLIED, s.run())
    }

    @Test fun emptyAccessibilityListOptionalGidsAndPerUserCaller() {
        for (suffix in listOf("", " gids=[3003, 3002]", " gids=[]", " gids=null")) {
            val s = Session()
            s.answers["settings get secure enabled_accessibility_services"] = ""
            s.changeDump = { text ->
                text.replace("userId=10099", "userId=10099$suffix")
                    .replace("SYSTEM HAS_CODE", "SYSTEM\tHAS_CODE")
                    .replace("lastDisabledCaller: shell:1000", "lastDisabledCaller:  shell:2000")
                    .replace("Hidden system packages:", """
                          User 10: installed=true hidden=false suspended=false enabled=3 instant=false virtual=false
                            lastDisabledCaller: com.android.settings
                        Hidden system packages:
                    """.trimIndent()).replace("\n", "\r\n")
            }
            assertEquals(suffix, Result.APPLIED, s.run())
            assertEquals(suffix, Result.RESTORED, s.run(true))
        }
    }

    @Test fun noUnknownUidSuffixNoBlankOtherReadsAndNoMissingCaller() {
        for (suffix in listOf(" gids=[3003, invalid]", " userId=1000", " sharedUser=android.uid.system",
            " gids=[3002] unknown", "0")) {
            val s = Session()
            s.changeDump = { it.replace("userId=10099", "userId=10099$suffix") }
            assertEquals(suffix, Result.UNSUPPORTED, s.run())
            assertTrue(s.writes.isEmpty())
        }
        val noIme = Session()
        noIme.answers["settings get secure enabled_input_methods"] = ""
        assertEquals(Result.UNSUPPORTED, noIme.run())
        val s = Session()
        assertEquals(Result.APPLIED, s.run())
        s.changeDump = { it.replace("lastDisabledCaller: shell:1000", "") }
        assertEquals(Result.UNSUPPORTED, s.run(true))
        assertNotNull(s.backup)
        assertEquals(1, s.writes.size)
    }

    @Test fun rejectsSharedUidSystemUidMissingInventoryAndActiveRoles() {
        for ((cmd, text) in listOf(
            uids to Session().answers.getValue(uids) + "\npackage:com.example.other uid:10099",
            uids to Session().answers.getValue(uids).replace("10099", "1000"),
            uids to "package:$analytics uid:10099", homes to "No activities found",
            homes to Session().answers.getValue(homes) + "\n$analytics/.Home",
            "settings get secure enabled_accessibility_services" to "$analytics/.Reader",
            "settings get secure default_input_method" to "$analytics/.IME",
            "settings get secure always_on_vpn_app" to analytics,
            "pm list packages -s -e --user 0 $analytics" to ""
        )) {
            val s = Session()
            s.answers[cmd] = text
            assertEquals(Result.UNSUPPORTED, s.run())
            assertTrue(s.saves.isEmpty())
            assertTrue(s.writes.isEmpty())
        }
    }

    @Test fun unknownDisabledCriticalAndAmbiguousPackageRecordsStayUntouched() {
        for (state in listOf(2, 3, 4, 9)) assertTrue(Session(state = state).run() in
            setOf(Result.CONFLICT, Result.UNSUPPORTED))
        for ((from, to) in listOf("userId=10099" to "userId=1000", "flags=[" to "flags=[ PERSISTENT",
            "userId=10099" to "userId=10099\n    sharedUser=SharedUserSetting{uid}",
            "pkgFlags=[" to "pkgFlags=[ CORE_APP", "flags=" to "unknown=",
            "enabled=0" to "enabled=0 enabled=1", "installed=true" to "installed=false",
            "hidden=false" to "hidden=true", "suspended=false" to "suspended=true",
            "Packages:" to "android.media.tv.TvInputService\nPackages:",
            "Packages:" to "android.intent.category.HOME\nPackages:",
            "Packages:" to "Permission Denial: packages")) {
            val s = Session()
            s.changeDump = { it.replaceFirst(from, to) }
            assertEquals(to, Result.UNSUPPORTED, s.run())
            assertTrue(s.saves.isEmpty())
            assertTrue(s.writes.isEmpty())
        }
    }

    @Test fun persistenceFailureAndChangedStateBeforeWriteBlockMutation() {
        val failed = Session()
        failed.onSave = { throw IOException() }
        assertEquals(Result.UNSUPPORTED, failed.run())
        assertTrue(failed.writes.isEmpty())
        val s = Session()
        s.onSave = { s.state = 1 }
        assertEquals(Result.CONFLICT, s.run())
        assertTrue(s.writes.isEmpty())
        assertNotNull(s.backup)
    }

    @Test fun uncertainCommandDoesNotGrantRestoreAuthority() {
        for (fail in listOf(true, false)) {
            val s = Session()
            s.onWrite = { if (fail) throw IOException() else "Success" }
            assertEquals(Result.UNVERIFIED, s.run())
            assertFalse(SystemQuiet.allowed(s.writes.single()))
            assertEquals(Result.CONFLICT, s.run(true))
            assertEquals(1, s.writes.size)
            assertNotNull(s.backup)
            s.state = 0
            assertEquals(Result.ALREADY, s.run(true))
            assertNull(s.backup)
        }
    }

    @Test fun refusesDifferentVersionPackageOrExternalChangeOnRestore() {
        val s = Session()
        assertEquals(Result.APPLIED, s.run())
        val other = Session(suggestions, 3)
        other.backup = s.backup
        assertEquals(Result.CONFLICT, other.run(true))
        assertTrue(other.writes.isEmpty())
        s.changeDump = { it.replace("versionCode=42", "versionCode=43") }
        assertEquals(Result.CONFLICT, s.run(true))
        s.changeDump = { it.replace("shell:1000", "com.android.settings") }
        assertEquals(Result.UNSUPPORTED, s.run(true))
        s.changeDump = { it }
        s.state = 1
        assertEquals(Result.CONFLICT, s.run(true))
        assertEquals(1, s.writes.size)
        assertNotNull(s.backup)
    }

    @Test fun independentReadbackRequiredForBothDirections() {
        val s = Session()
        s.onWrite = { s.answers[uids] = "unknown"; it }
        val ids = s.answers.getValue(uids)
        assertEquals(Result.UNVERIFIED, s.run())
        assertNotNull(s.backup)
        s.answers[uids] = ids
        assertEquals(Result.UNVERIFIED, s.run(true))
        assertNotNull(s.backup)
        s.answers[uids] = ids
        assertEquals(Result.ALREADY, s.run(true))
        assertEquals(2, s.writes.size)
    }
}
