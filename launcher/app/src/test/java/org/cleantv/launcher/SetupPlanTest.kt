package org.cleantv.launcher

import java.io.IOException
import org.cleantv.launcher.SetupPlan.Result
import org.cleantv.launcher.SetupPlan.Step
import org.junit.Assert.*
import org.junit.Test

class SetupPlanTest {
    private val stock = "com.vendor.tv/.Home"
    private val other = "com.example.tv/.Launcher"
    private val owner = "am get-current-user"
    private val meta = "priority=0 preferredOrder=0 match=0x108000 specificIndex=-1 isDefault=true"
    private val initial = SetupPlan.State(
        port = 5555, home = stock, startup = stock, role = false, previous = null,
        boot = false, bootAllowed = true, returnTarget = stock, xiaomi = true
    )
    private val apps = listOf(Step.PATCHWALL, Step.TV_PLUS, Step.RECOMMENDATIONS, Step.ANALYTICS)
    private val installed = apps.map { "package:${it.pkg}" }.toSet()

    private fun listing(vararg entries: String) = entries.mapIndexed { i, name ->
        "  Activity #$i:\r\n    $meta\r\n    $name"
    }.joinToString("\r\n", prefix = "${entries.size} activities found:\r\n")

    private fun plan(state: SetupPlan.State = initial) =
        SetupPlan.build(state, true, installed, { false }) { "ticket-$it" }

    @Test fun canPinOnlyReadsDefaultCandidatesAndRequiresUnchangedHome() {
        val commands = mutableListOf<String>()
        val answers = mutableMapOf(
            owner to "0\r\n",
            HomeAdb.QUERY to listing(stock, HomeAdb.OURS, other),
            HomeAdb.RESOLVE to "$meta\ncom.vendor.tv/com.vendor.tv.Home"
        )
        fun read(cmd: String): String {
            commands += cmd
            assertTrue(LocalCommands.allowed(cmd))
            assertFalse(HomeAdb.allowsWrite("cmd package set-home-activity --user 0 ${HomeAdb.OURS}"))
            return answers[cmd] ?: throw AssertionError(cmd)
        }
        assertTrue(HomeAdb.canPin(stock, null, ::read))
        assertEquals(listOf(owner, HomeAdb.QUERY, HomeAdb.RESOLVE), commands)
        assertTrue(HomeAdb.QUERY.endsWith("-c android.intent.category.DEFAULT"))
        assertTrue(HomeAdb.RESOLVE.endsWith("-c android.intent.category.DEFAULT"))
        assertTrue(HomeAdb.canPin(stock, stock, ::read))
        assertFalse(HomeAdb.canPin(stock, other, ::read))
        assertFalse(HomeAdb.canPin(HomeAdb.OURS, null, ::read))
        for ((cmd, bad) in listOf(
            owner to "10", HomeAdb.RESOLVE to other, HomeAdb.RESOLVE to "No activity found",
            HomeAdb.RESOLVE to "${meta.replace("true", "false")}\n$stock",
            HomeAdb.QUERY to listing(stock, HomeAdb.OURS).replaceFirst("true", "false"),
            HomeAdb.QUERY to listing(HomeAdb.OURS, stock).replaceFirst("true", "false"),
            HomeAdb.QUERY to listing(stock, HomeAdb.OURS, "com.vendor.tv/.Second"),
            HomeAdb.QUERY to "Permission denied"
        )) {
            val original = answers.put(cmd, bad)!!
            assertFalse(bad, HomeAdb.canPin(stock, null, ::read))
            answers[cmd] = original
        }
    }

    @Test fun inspectRefusesUnknownOwnersAndPortsBeforeScanning() {
        for (user in listOf("10", "", "Permission denied")) {
            assertThrows(IllegalArgumentException::class.java) {
                SetupPlan.inspect(initial, { false }, { assertEquals(owner, it); user })
            }
        }
        for (port in listOf(0, 1023, 65536)) {
            assertThrows(IllegalArgumentException::class.java) {
                SetupPlan.inspect(initial.copy(port = port), { false }, { throw AssertionError(it) })
            }
        }
    }

    @Test fun unknownFirmwareDoesNotQueryOrOfferSystemPackages() {
        val state = initial.copy(xiaomi = false)
        val preview = SetupPlan.inspect(state, { throw AssertionError(it) }, { cmd ->
            when (cmd) {
                owner -> "0"
                HomeAdb.QUERY -> listing(stock, HomeAdb.OURS)
                HomeAdb.RESOLVE -> stock
                else -> throw AssertionError(cmd)
            }
        }) { throw AssertionError(it) }
        assertEquals(listOf(Step.HOME, Step.BOOT, Step.FAST), preview.steps)
        assertTrue(preview.unavailable.isEmpty())
        assertThrows(IllegalArgumentException::class.java) {
            preview.run(setOf(Step.HOME, Step.TV_PLUS), { true }) { throw AssertionError(it) }
        }
    }

    @Test fun onlyInstalledUnsavedPackagesWithVerifiedTicketsCanRun() {
        val seen = mutableListOf<Step>()
        val inventory = (installed - "package:${Step.TV_PLUS.pkg}") + setOf(
            "package:${Step.TV_PLUS.pkg}.helper", "package:com.mitv.tvhome.michannel", "package:unknown"
        )
        val preview = SetupPlan.build(initial, false, inventory, { it == Step.ANALYTICS.pkg }) {
            seen += it
            if (it == Step.PATCHWALL) "checked" else null
        }
        assertEquals(listOf(Step.PATCHWALL, Step.RECOMMENDATIONS), seen)
        assertEquals(listOf(Step.BOOT, Step.FAST, Step.PATCHWALL, Step.GUARD), preview.steps)
        assertEquals(listOf(Step.RECOMMENDATIONS), preview.unavailable)
        assertEquals("checked", preview.ticket(Step.PATCHWALL))
        assertThrows(NoSuchElementException::class.java) { preview.ticket(Step.RECOMMENDATIONS) }
        assertThrows(IllegalArgumentException::class.java) {
            preview.run(emptySet(), { true }) { throw AssertionError(it) }
        }
    }

    @Test fun deniedProfileReadCannotCreateATicketOrAllowOtherPackages() {
        val checked = mutableListOf<Step>()
        val preview = SetupPlan.inspect(initial, { it == Step.ANALYTICS.pkg }, { cmd ->
            when (cmd) {
                owner -> "0"
                HomeAdb.QUERY -> listing(stock, HomeAdb.OURS)
                HomeAdb.RESOLVE -> other
                ProcessReview.SYSTEM -> "package:${Step.PATCHWALL.pkg}\npackage:${Step.ANALYTICS.pkg}\npackage:com.example.other"
                "getprop ro.product.model" -> "Permission denied"
                else -> throw AssertionError(cmd)
            }
        }) { checked += it }
        assertEquals(listOf(Step.PATCHWALL), checked)
        assertEquals(checked, preview.unavailable)
        assertEquals(listOf(Step.BOOT, Step.FAST), preview.steps)
        assertThrows(IllegalArgumentException::class.java) {
            preview.run(setOf(Step.PATCHWALL), { true }) { throw AssertionError(it) }
        }
    }

    @Test fun aChangedPackageDoesNotPreventIndependentVerifiedChanges() {
        val results = plan().run(setOf(Step.PATCHWALL, Step.TV_PLUS), { true }) {
            if (it == Step.PATCHWALL) Result.CHANGED else Result.APPLIED
        }
        assertEquals(mapOf(Step.PATCHWALL to Result.CHANGED, Step.TV_PLUS to Result.APPLIED), results)
    }

    @Test fun repeatedPlanSkipsDirectHomeBootAndSavedPackages() {
        val configured = initial.copy(home = HomeAdb.OURS, startup = HomeAdb.OURS,
            previous = stock, role = true, boot = true)
        assertTrue(configured.direct)
        val preview = SetupPlan.build(configured, true, installed, { true }) { throw AssertionError(it) }
        assertTrue(preview.steps.isEmpty())
        assertTrue(preview.unavailable.isEmpty())
        assertFalse(configured.copy(role = false).direct)
        assertFalse(configured.copy(startup = stock).direct)
        assertTrue(configured.copy(role = null).direct)
    }

    @Test fun conflictingHomeOrMissingPermissionsDoNotOfferIneligibleChanges() {
        val state = initial.copy(xiaomi = false, bootAllowed = false, returnTarget = other)
        assertEquals(listOf(Step.HOME), plan(state).steps)
        for (conflict in listOf(state.copy(role = true), state.copy(startup = other),
            state.copy(previous = other), state.copy(home = null, startup = null))) {
            assertTrue(plan(conflict).steps.isEmpty())
        }
    }

    @Test fun directHomeTakesPriorityAndUntickedStepsNeverRun() {
        val calls = mutableListOf<Step>()
        val selected = linkedSetOf(Step.ANALYTICS, Step.FAST, Step.HOME)
        val results = plan().run(selected, { true }) { calls += it; Result.APPLIED }
        assertEquals(listOf(Step.HOME, Step.ANALYTICS), calls)
        assertEquals(listOf(Step.HOME, Step.FAST, Step.ANALYTICS), results.keys.toList())
        assertEquals(Result.NOT_NEEDED, results[Step.FAST])
        assertEquals(Result.APPLIED, results[Step.ANALYTICS])
        val fallbackOnly = plan().run(setOf(Step.FAST), { true }) {
            assertEquals(Step.FAST, it)
            Result.CHECK_RETURN
        }
        assertEquals(mapOf(Step.FAST to Result.CHECK_RETURN), fallbackOnly)
    }

    @Test fun unconfirmedHomeAllowsApprovedFallbackButUncertainPackageStopsBatch() {
        val preview = plan()
        val results = preview.run(preview.steps.toSet() - Step.BOOT, { true }) {
            when (it) {
                Step.HOME, Step.TV_PLUS -> Result.UNVERIFIED
                Step.FAST -> Result.CHECK_RETURN
                Step.PATCHWALL -> Result.APPLIED
                else -> throw AssertionError(it)
            }
        }
        assertEquals(Result.CHECK_RETURN, results[Step.FAST])
        assertEquals(Result.APPLIED, results[Step.PATCHWALL])
        assertEquals(Result.UNVERIFIED, results[Step.TV_PLUS])
        assertEquals(Result.SKIPPED, results[Step.RECOMMENDATIONS])
        assertEquals(Result.SKIPPED, results[Step.ANALYTICS])
    }

    @Test fun lossOfFocusStopsFurtherWritesEvenIfFocusReturns() {
        var checks = 0
        val results = plan().run(apps.toSet(), { ++checks != 2 }) {
            assertEquals(Step.PATCHWALL, it)
            Result.APPLIED
        }
        assertEquals(Result.APPLIED, results[apps.first()])
        for (step in apps.drop(1)) assertEquals(Result.SKIPPED, results[step])
    }

    @Test fun disconnectOnHomeStopsEvenApprovedFallback() {
        val preview = plan()
        val results = preview.run(preview.steps.toSet(), { true }) {
            assertEquals(Step.HOME, it)
            throw IOException("Disconnected")
        }
        assertEquals(Result.UNVERIFIED, results[Step.HOME])
        for (step in preview.steps.drop(1)) assertEquals(Result.SKIPPED, results[step])
    }

    @Test fun adbBootRequiresRecognizedMatchingHomeAndNoNormalBootPermission() {
        val state = initial.copy(bootAllowed = false, adbBootTarget = stock)
        val preview = plan(state)
        assertTrue(Step.ADB_BOOT in preview.steps)
        assertFalse(Step.BOOT in preview.steps)
        for (ineligible in listOf(state.copy(adbBootTarget = null), state.copy(adbBootTarget = other),
            state.copy(startup = other), state.copy(home = null), state.copy(bootAllowed = true),
            state.copy(home = HomeAdb.OURS, startup = HomeAdb.OURS, role = true, adbBootTarget = HomeAdb.OURS))) {
            assertFalse(Step.ADB_BOOT in plan(ineligible).steps)
        }
        assertTrue(Step.BOOT in plan(state.copy(bootAllowed = true)).steps)
    }

    @Test fun confirmedHomeSupersedesBothAdbFallbacksRegardlessOfSelectionOrder() {
        val preview = plan(initial.copy(bootAllowed = false, adbBootTarget = stock))
        val selected = linkedSetOf(Step.FAST, Step.ADB_BOOT, Step.HOME)
        val direct = preview.run(selected, { true }) {
            assertEquals(Step.HOME, it)
            Result.APPLIED
        }
        assertEquals(Result.APPLIED, direct[Step.HOME])
        assertEquals(Result.NOT_NEEDED, direct[Step.ADB_BOOT])
        assertEquals(Result.NOT_NEEDED, direct[Step.FAST])
        val fallback = preview.run(setOf(Step.HOME, Step.ADB_BOOT), { true }) {
            if (it == Step.HOME) Result.UNVERIFIED else Result.APPLIED
        }
        assertEquals(mapOf(Step.HOME to Result.UNVERIFIED, Step.ADB_BOOT to Result.APPLIED), fallback)
        assertEquals(mapOf(Step.ADB_BOOT to Result.APPLIED),
            preview.run(setOf(Step.ADB_BOOT), { true }) { Result.APPLIED })
    }

    @Test fun guardCannotRunOnForeignFirmwareOrUnderAnotherUser() {
        val pkg = requireNotNull(Step.PATCHWALL.pkg)
        val state = initial.copy(unguarded = mapOf(pkg to "receipt"), bootAllowed = false,
            returnTarget = null, adbBootTarget = stock)
        assertThrows(IllegalArgumentException::class.java) {
            SetupPlan.inspect(state, { throw AssertionError(it) }, {
                assertEquals(owner, it)
                "10"
            })
        }
        val foreign = SetupPlan.build(state.copy(xiaomi = false, adbBootTarget = null), false,
            installed, { throw AssertionError(it) }, { throw AssertionError(it) })
        assertTrue(foreign.steps.isEmpty())
        assertTrue(foreign.guardScope(setOf(Step.GUARD, Step.PATCHWALL)).isEmpty())
        assertThrows(IllegalArgumentException::class.java) {
            foreign.run(setOf(Step.GUARD), { true }) { throw AssertionError(it) }
        }
    }

    @Test fun guardScopeUsesOnlyExistingReceiptsAndCheckedSelectedTickets() {
        val prior = requireNotNull(Step.PATCHWALL.pkg)
        val state = initial.copy(unguarded = mapOf(prior to "receipt"))
        val preview = SetupPlan.build(state, false, installed, { it == prior }) {
            if (it == Step.RECOMMENDATIONS) null else "verified-$it"
        }
        assertEquals(Step.GUARD, preview.steps.last())
        assertEquals(setOf(prior), preview.guardScope(setOf(Step.GUARD)))
        assertEquals(setOf(prior, Step.ANALYTICS.pkg),
            preview.guardScope(setOf(Step.GUARD, Step.ANALYTICS, Step.RECOMMENDATIONS, Step.BOOT)))
        assertEquals(mapOf(Step.GUARD to Result.APPLIED),
            preview.run(setOf(Step.GUARD), { true }) { Result.APPLIED })
        assertEquals(mapOf(Step.ANALYTICS to Result.APPLIED),
            preview.run(setOf(Step.ANALYTICS), { true }) { Result.APPLIED })
        val priorOnly = SetupPlan.build(state, false, emptySet(), { true }) { throw AssertionError(it) }
        assertEquals(setOf(prior), priorOnly.guardScope(setOf(Step.GUARD)))
        assertTrue(Step.GUARD in priorOnly.steps)
    }

    @Test fun guardSkipsEmptySelectionOrUncertainPackageWrite() {
        val preview = plan()
        val noApps = setOf(Step.GUARD)
        assertTrue(preview.guardScope(noApps).isEmpty())
        assertEquals(mapOf(Step.GUARD to Result.SKIPPED),
            preview.run(noApps, { true }) { throw AssertionError(it) })
        val uncertain = preview.run(setOf(Step.TV_PLUS, Step.GUARD), { true }) {
            assertEquals(Step.TV_PLUS, it)
            Result.UNVERIFIED
        }
        assertEquals(Result.UNVERIFIED, uncertain[Step.TV_PLUS])
        assertEquals(Result.SKIPPED, uncertain[Step.GUARD])
    }

    @Test fun statisticsAndFeedbackAreIndependentSelectionsAndGuardRunsLast() {
        val ids = mapOf(Step.STATISTICS to "com.xiaomi.statistic", Step.FEEDBACK to "com.google.android.feedback")
        val inventory = ids.values.map { "package:$it" }.toSet()
        val preview = SetupPlan.build(initial, false, inventory, { false }) { "preview-$it" }
        for ((step, pkg) in ids) {
            assertEquals(pkg, step.pkg)
            assertEquals("preview-$step", preview.ticket(step))
            val chosen = linkedSetOf(Step.GUARD, step)
            assertEquals(setOf(pkg), preview.guardScope(chosen))
            val calls = mutableListOf<Step>()
            preview.run(chosen, { true }) { calls += it; Result.APPLIED }
            assertEquals(listOf(step, Step.GUARD), calls)
            val single = SetupPlan.build(initial, false, setOf("package:$pkg"), { false }) {
                assertEquals(step, it)
                "preview-$it"
            }
            assertEquals(listOf(step), single.steps.filter { it.pkg != null })
        }
    }
}
