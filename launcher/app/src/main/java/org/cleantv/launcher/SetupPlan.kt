package org.cleantv.launcher

/** A short-lived preview. Only steps explicitly shown in this instance can run. */
internal class SetupPlan private constructor(
    val before: State,
    val steps: List<Step>,
    private val tickets: Map<Step, String>,
    val unavailable: List<Step>
) {
    enum class Step(val pkg: String? = null) {
        HOME, BOOT, ADB_BOOT, FAST,
        PATCHWALL("com.mitv.tvhome.atv"),
        TV_PLUS("com.mitv.tvhome.mitvplus"),
        RECOMMENDATIONS("com.google.android.tvrecommendations"),
        ANALYTICS("com.miui.tv.analytics"),
        STATISTICS("com.xiaomi.statistic"),
        FEEDBACK("com.google.android.feedback"),
        GUARD
    }

    enum class Result { APPLIED, NOT_NEEDED, CHANGED, UNVERIFIED, SKIPPED, CHECK_RETURN }

    data class State(
        val port: Int, val home: String?, val startup: String?, val role: Boolean?,
        val previous: String?, val boot: Boolean, val bootAllowed: Boolean,
        val returnTarget: String?, val xiaomi: Boolean,
        val adbBootTarget: String? = null,
        val unguarded: Map<String, String> = emptyMap()
    ) {
        val direct get() = home == HomeAdb.OURS && startup == HomeAdb.OURS && role != false
    }

    companion object {
        fun inspect(state: State, saved: (String) -> Boolean, shell: (String) -> String,
                    progress: (Step) -> Unit = {}): SetupPlan {
            require(state.port in 1024..65535 && shell("am get-current-user").trim() == "0")
            val home = state.home
            val pin = home != null && home == state.startup && state.role != true &&
                HomeAdb.canPin(home, state.previous, shell)
            val installed = if (state.xiaomi) shell(ProcessReview.SYSTEM).lineSequence()
                .map { it.trim() }.toSet() else emptySet()
            return build(state, pin, installed, saved) { step ->
                progress(step)
                SystemQuiet.inspect(checkNotNull(step.pkg), shell)
            }
        }

        internal fun build(state: State, pin: Boolean, installed: Set<String>,
                           saved: (String) -> Boolean, inspect: (Step) -> String?): SetupPlan {
            val steps = mutableListOf<Step>()
            val tickets = linkedMapOf<Step, String>()
            val skipped = mutableListOf<Step>()
            if (pin && state.home != null && state.home != HomeAdb.OURS &&
                state.home == state.startup && state.role != true &&
                (state.previous == null || state.previous == state.home)) steps += Step.HOME
            if (state.bootAllowed && !state.boot) steps += Step.BOOT
            if (!state.direct && !state.bootAllowed && state.adbBootTarget != null &&
                state.adbBootTarget == state.home && state.home == state.startup) steps += Step.ADB_BOOT
            if (!state.direct && state.returnTarget != null && state.returnTarget == state.home)
                steps += Step.FAST
            if (state.xiaomi) for (step in Step.entries) {
                val id = step.pkg ?: continue
                if ("package:$id" !in installed || saved(id) || !SystemQuiet.supports(id)) continue
                val ticket = inspect(step)
                if (ticket.isNullOrBlank()) skipped += step else tickets[step] = ticket
            }
            steps += tickets.keys
            if (state.xiaomi && (tickets.isNotEmpty() || state.unguarded.isNotEmpty())) steps += Step.GUARD
            return SetupPlan(state, steps, tickets, skipped.toList())
        }
    }

    fun ticket(step: Step) = tickets.getValue(step)

    fun guardScope(selected: Set<Step>): Set<String> = if (Step.GUARD !in steps) emptySet()
        else before.unguarded.keys + tickets.keys.filter { it in selected }.mapNotNull { it.pkg }

    /** Run only the intersection approved on screen. Stop on lost focus or an
     * uncertain package write. A factory Home that wins priority is handled
     * separately from a transport failure. */
    fun run(chosen: Set<Step>, permitted: () -> Boolean,
            apply: (Step) -> Result): Map<Step, Result> {
        require(chosen.isNotEmpty() && steps.containsAll(chosen))
        val results = linkedMapOf<Step, Result>()
        var stopped = false
        for (step in steps.filter { it in chosen }) {
            if (stopped || !permitted()) {
                stopped = true
                results[step] = Result.SKIPPED
                continue
            }
            if ((step == Step.FAST || step == Step.ADB_BOOT) && results[Step.HOME] == Result.APPLIED) {
                results[step] = Result.NOT_NEEDED
                continue
            }
            if (step == Step.GUARD && guardScope(chosen).isEmpty()) {
                results[step] = Result.SKIPPED
                continue
            }
            val result = try {
                apply(step)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                stopped = true
                Result.UNVERIFIED
            } catch (_: Exception) {
                stopped = true
                Result.UNVERIFIED
            } catch (_: LinkageError) {
                stopped = true
                Result.UNVERIFIED
            }
            results[step] = result
            if (result == Result.UNVERIFIED && step.pkg != null) stopped = true
        }
        return results
    }
}
