package org.cleantv.launcher

import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class CarePolicyTest {
    private val app = "org.cleantv.sample"
    private val launcher = "org.cleantv.launcher"
    private val ps = "ps -A -o PID,NAME"
    private val kill = "am kill --user 0 $app"
    private val features = "pm list features"
    private val tvFeatures = """
        feature:reqGlEsVersion=0x30002
        feature:android.hardware.audio.output
        feature:android.hardware.type.television
        feature:android.hardware.vulkan.version=4198400
        feature:android.software.leanback
        feature:android.software.live_tv
        feature:android.software.webview
        feature:com.vendor.tv.HEVC
    """.trimIndent()
    private val managedFeatures = tvFeatures.replace("feature:android.software.leanback",
        "feature:android.software.device_admin\nfeature:android.software.leanback")
    private val homes = "cmd package query-activities --brief --user 0 -a android.intent.action.MAIN -c android.intent.category.HOME"

    /** Reduced Android 15 shell transcripts. An unlisted command always fails the test. */
    private inner class Session {
        val commands = mutableListOf<String>()
        val base = "PID NAME\n1 init\n220 $launcher\n444 $app.pro\n"
        val output = mutableMapOf(
            "am get-current-user" to "0",
            features to managedFeatures,
            "pm list packages -3 --user 0" to "package:$app\npackage:$launcher",
            "pm list packages -s --user 0" to "package:android\npackage:com.android.settings",
            homes to "2 activities found:\n Activity #0:\n  $launcher/.MainActivity\n Activity #1:\n  com.android.settings/.FallbackHome",
            "settings get secure default_input_method" to "com.android.inputmethod.latin/.LatinIME",
            "settings get secure enabled_input_methods" to "com.android.inputmethod.latin/.LatinIME;0;-24",
            "settings get secure enabled_accessibility_services" to "null",
            "settings get secure always_on_vpn_app" to "null",
            "dumpsys package $app" to """
                Package [$app] (4083a20):
                  appId=10148
                  pkgFlags=[ DEBUGGABLE HAS_CODE ALLOW_CLEAR_USER_DATA ALLOW_BACKUP ]
                  User 0: installed=true hidden=false suspended=false stopped=false enabled=0
            """.trimIndent(),
            "dumpsys device_policy" to "Current Device Policy Manager state:\n Enabled Device Admins (User 0, provisioningState: 0):",
            "dumpsys connectivity" to "Current Networks:\n Transports: WIFI Capabilities: INTERNET&NOT_VPN\nStatus for known UIDs:",
            "dumpsys media_session" to "MEDIA SESSION SERVICE (dumpsys media_session)\n Sessions Stack - have 0 sessions:",
            "dumpsys activity services" to "ACTIVITY MANAGER SERVICES (dumpsys activity services)\n User 0 active services:",
            "dumpsys activity activities" to """
                topResumedActivity=ActivityRecord{abc u0 $launcher/.SetupActivity t3}
                ResumedActivity: ActivityRecord{abc u0 $launcher/.SetupActivity t3}
                mCurrentFocus=Window{f55 u0 $launcher/$launcher.SetupActivity}
                mFocusedApp=ActivityRecord{abc u0 $launcher/.SetupActivity t3}
            """.trimIndent(),
            ps to base + "335 $app\n336 $app:helper\n",
            kill to ""
        )
        var after = base
        var hook: (String) -> Unit = {}

        fun execute(vararg names: String): CarePolicy.Report =
            CarePolicy.run(names.toSet()) { command ->
                commands += command
                hook(command)
                if (command == kill) output[ps] = after
                output[command] ?: throw AssertionError(command)
            }
    }

    @Test fun exactAllowlistAndPidVerificationWithSetupOrMainVisible() {
        for (screen in listOf("SetupActivity", "MainActivity")) {
            val session = Session()
            val activities = "dumpsys activity activities"
            session.output[activities] = session.output.getValue(activities).replace("SetupActivity", screen)
            val report = session.execute(app, app)
            assertEquals(listOf(app), report.released)
            assertTrue(report.skipped.isEmpty())
            assertTrue(report.stillRunning.isEmpty())
            assertEquals(listOf("am get-current-user", kill, ps), session.commands.takeLast(3))
            assertEquals(1, session.commands.count { it == kill })
        }
    }

    @Test fun android11TvWithoutDeviceAdministration() {
        // Reduced AOSP 11 forms. The device does not advertise an admin service.
        val session = Session()
        session.output[features] = tvFeatures.replace("\n", "\r\n")
        session.output.remove("dumpsys device_policy")
        session.output["dumpsys package $app"] = """
            Packages:
              Package [$app] (4083a20):
                userId=10148
                flags=[ HAS_CODE ALLOW_CLEAR_USER_DATA ]
                pkgFlags=[ HAS_CODE ALLOW_CLEAR_USER_DATA ]
                User 0: ceDataInode=234 installed=true hidden=false suspended=false distractionFlags=0 stopped=false notLaunched=false enabled=0 instant=false virtual=false
        """.trimIndent()
        session.output["dumpsys activity activities"] = """
            ACTIVITY MANAGER ACTIVITIES (dumpsys activity activities)
              ResumedActivity: ActivityRecord{a9ce2b u0 $launcher/.MainActivity t84}
        """.trimIndent()
        session.output["dumpsys connectivity"] = """
            Current Networks:
              network{100} Transports: ETHERNET Capabilities: INTERNET&NOT_VPN
            Status for known UIDs:
            Network Requests:
              NetworkRequest [ TRANSPORT_VPN ]
        """.trimIndent()
        session.output[ps] = session.output.getValue(ps).replace("1 init", "1 /init")
        val report = session.execute(app)
        assertEquals(listOf(app), report.released)
        assertFalse("dumpsys device_policy" in session.commands)
        assertEquals(1, session.commands.count { it == features })
        assertEquals(1, session.commands.count { it == kill })
    }

    @Test fun adminFeatureAbsenceRequiresCompleteOrderedTvEvidence() {
        for (invalid in listOf(
            "feature:android.software.leanback",
            tvFeatures.substringBefore("feature:android.software.leanback"),
            tvFeatures.substringAfter("feature:reqGlEsVersion=0x30002\n"),
            tvFeatures.replace("android.software.leanback", "android.software.backup"),
            tvFeatures.replace("android.hardware.", "a."),
            tvFeatures.replace("vulkan.version=4198400", "vulkan.version=-1"),
            tvFeatures.replace("android.software.leanback", "android.software.device_admin=0"),
            tvFeatures.replace("android.software.live_tv", "android.software.leanback"),
            tvFeatures + "\nfeature:android.software.device_admin",
            tvFeatures + "\ntruncated response"
        )) {
            val session = Session()
            session.output[features] = invalid
            assertTrue(invalid, app in session.execute(app).skipped)
            assertFalse(invalid, kill in session.commands)
        }
    }

    @Test fun declaredPolicySupportRequiresAccessibleAdminState() {
        val key = "dumpsys device_policy"
        for (listing in listOf(managedFeatures, managedFeatures.replace("device_admin", "device_admin=1"),
            tvFeatures.replace("feature:android.software.webview", "feature:android.software.managed_users"))) {
            for (missing in listOf("Can't find service: device_policy", "Current Device Policy Manager state:",
                "Current Device Policy Manager state:\nEnabled Device Admins (User 01):")) {
                val session = Session()
                session.output[features] = listing
                session.output[key] = missing
                assertTrue(key, app in session.execute(app).skipped)
                assertTrue(key in session.commands)
                assertFalse(kill in session.commands)
            }
        }
    }

    @Test fun tvWithoutDeviceAdminsStillProtectsServicesAndPackageState() {
        val pkg = "dumpsys package $app"
        for ((key, text) in listOf(
            pkg to "\nandroid.app.action.DEVICE_ADMIN_ENABLED",
            pkg to "\nflags=[ SYSTEM HAS_CODE ]",
            pkg to "\nflags=[ PERSISTENT ]",
            "dumpsys activity services" to "\n  ServiceRecord{abc u0 $app/.Player}",
            "dumpsys media_session" to "\n  package=$app",
            "dumpsys activity activities" to "\n  topResumedActivity: ActivityRecord{a u0 $app/.Other t7}"
        )) {
            val session = Session()
            session.output[features] = tvFeatures
            session.output[key] += text
            assertTrue(key, app in session.execute(app).skipped)
            assertFalse(kill in session.commands)
        }
    }

    @Test fun suspensionListIsNotAnAdminRole() {
        val cmd = "dumpsys device_policy"
        val valid = "\nPackages subject to suspension: 2 apps\n  0: $app\n  1: $launcher"
        for (extra in listOf(valid, valid + "\nDevice Owner: $app/.Admin", valid.substringBefore("1:"),
            valid.replace("0: ", "4: "), "\n  0: $app")) {
            val run = Session()
            run.output[cmd] = run.output.getValue(cmd) + extra
            run.execute(app)
            assertEquals(extra, extra == valid, kill in run.commands)
        }
    }

    @Test fun emptyOrInvalidSelectionNeverReachesShell() {
        for (selected in listOf(emptySet(), setOf("", launcher, "android", "bad..name", "org.hi;id",
            "app.bad\nid", "org.-flag", "org.name/other", "org." + "a".repeat(252)))) {
            val report = CarePolicy.run(selected) { throw AssertionError(it) }
            assertEquals(selected, report.skipped.keys)
        }
    }

    @Test fun skipReasonsFollowCurrentLanguageWithEnglishFallback() {
        val original = Locale.getDefault()
        try {
            for ((language, message) in listOf("ru" to "Нет запущенных процессов", "fr" to "No running processes")) {
                Locale.setDefault(Locale.forLanguageTag(language))
                val session = Session()
                session.output[ps] = session.base
                assertEquals(message, session.execute(app).skipped[app])
            }
        } finally {
            Locale.setDefault(original)
        }
    }

    @Test fun systemOrUnconfirmedEntriesAreExcludedEvenIfSelected() {
        val session = Session()
        session.output["pm list packages -s --user 0"] += "\npackage:$app"
        val report = session.execute(app, "com.android.settings", "org.unknown", launcher)
        assertEquals(4, report.skipped.size)
        assertFalse(kill in session.commands)
        assertFalse(homes in session.commands)
    }

    @Test fun noActionForAbsentProcessOrOnlySimilarName() {
        val session = Session()
        session.output[ps] = session.base
        assertTrue(app in session.execute(app).skipped)
        assertFalse(homes in session.commands)
        assertFalse(kill in session.commands)
    }

    @Test fun protectedHomeImeAccessibilityVpnAdminMediaAndServices() {
        val examples = listOf(
            homes to "2 activities found:\n $launcher/.MainActivity\n $app/.Home",
            "settings get secure default_input_method" to "$app/.Ime",
            "settings get secure enabled_input_methods" to "org.other/.Ime:$app/.Ime;0;23",
            "settings get secure enabled_accessibility_services" to "$app/.Accessibility",
            "settings get secure always_on_vpn_app" to app,
            "dumpsys device_policy" to "Current Device Policy Manager state:\n Enabled Device Admins (User 0): $app/.Admin",
            "dumpsys connectivity" to "Current Networks:\n Transports: VPN\nStatus for known UIDs:",
            "dumpsys media_session" to "MEDIA SESSION SERVICE\nSessions Stack\n package=$app\n active=true",
            "dumpsys activity services" to "ACTIVITY MANAGER SERVICES\nUser 0 active services:\n $app/.Playback",
            "dumpsys activity activities" to "topResumedActivity=ActivityRecord{abc u0 $app/.MainActivity t4}"
        )
        for ((key, text) in examples) {
            val session = Session()
            session.output[key] = text
            assertTrue(key, app in session.execute(app).skipped)
            assertFalse(key, kill in session.commands)
        }
    }

    @Test fun sharedUidProtectedPackageAndUnknownStatesArePreserved() {
        val key = "dumpsys package $app"
        for (marker in listOf("sharedUser=shared", "android.permission.BIND_ACCESSIBILITY_SERVICE",
            "android.media.tv.TvInputService", "android.net.VpnService", "android.intent.category.HOME")) {
            val session = Session()
            session.output[key] += "\n$marker"
            assertTrue(marker, app in session.execute(app).skipped)
            assertFalse(kill in session.commands)
        }
        for ((old, replacement) in listOf("10148" to "1000", "enabled=0" to "enabled=3",
            "HAS_CODE" to "SYSTEM", "stopped=false" to "stopped=true", "Package [$app]" to "Package [other]")) {
            val session = Session()
            session.output[key] = session.output.getValue(key).replace(old, replacement)
            assertTrue(app in session.execute(app).skipped)
            assertFalse(kill in session.commands)
        }
    }

    @Test fun missingDeniedTruncatedOrUnavailableQueriesFailClosed() {
        for (query in Session().output.keys - kill) {
            for (bad in listOf("", "Permission Denial: no access", "Unknown command", "output truncated")) {
                val session = Session()
                session.output[query] = bad
                assertTrue(query, app in session.execute(app).skipped)
                assertFalse(query, kill in session.commands)
            }
            val session = Session()
            session.hook = { if (it == query) throw IllegalStateException() }
            assertTrue(query, app in session.execute(app).skipped)
            assertFalse(query, kill in session.commands)
        }
    }

    @Test fun ownerOrProcessChangeCancelsRequest() {
        for (query in listOf("am get-current-user", ps)) {
            val session = Session()
            session.hook = {
                if (it == query && session.commands.count { item -> item == query } == 2) {
                    session.output[query] = if (query == ps) session.base + "999 $app" else "10"
                }
            }
            assertTrue(app in session.execute(app).skipped)
            assertFalse(kill in session.commands)
        }
    }

    @Test fun samePidWithADifferentChildProcessCancelsTheRequest() {
        val session = Session()
        session.hook = { cmd ->
            if (cmd == ps && session.commands.count { it == ps } == 2) {
                session.output[ps] = session.output.getValue(ps).replace(":helper", ":video")
            }
        }
        assertTrue(app in session.execute(app).skipped)
        assertFalse(kill in session.commands)
    }

    @Test fun delayedExitIsVerifiedOnceWithoutAnotherKill() {
        val session = Session()
        session.after = session.base + "336 $app:helper"
        session.hook = { cmd ->
            if (cmd == ps && session.commands.count { it == ps } == 4) {
                session.output[ps] = session.base
            }
        }
        val report = session.execute(app)
        assertEquals(listOf(app), report.released)
        assertEquals(4, session.commands.count { it == ps })
        assertEquals(1, session.commands.count { it == kill })
    }

    @Test fun silentNoOpSurvivingChildOrRestartAreNotConfirmedReleases() {
        for (remaining in listOf("335 $app", "336 $app:helper", "998 $app", "335 org.other")) {
            val session = Session()
            session.after += remaining
            val report = session.execute(app)
            assertTrue(report.released.isEmpty())
            assertEquals(listOf(app), report.stillRunning)
        }
    }

    @Test fun failedRequestOrMissingVerificationIsExplicitlyUnconfirmed() {
        val denied = Session()
        denied.output[kill] = "Permission denied"
        assertTrue(app in denied.execute(app).skipped)
        val inaccessible = Session()
        inaccessible.after = "PID NAME"
        assertTrue(app in inaccessible.execute(app).skipped)
    }
}
