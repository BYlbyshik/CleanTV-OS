package org.cleantv.launcher

import java.util.Locale

/**
 * Owner-only tuning of three global animation scales through an authorised local transport.
 * Persist the plan before applying it. Retain it until a successful restore or a failed
 * apply with a fully verified rollback. The caller serialises requests and handles storage.
 */
object SelfTune {
    private fun msg(ru: String, en: String): String =
        if (Locale.getDefault().language == "ru") ru else en

    private val allowed = listOf(
        "window_animation_scale",
        "transition_animation_scale",
        "animator_duration_scale"
    )
    val keys: List<String> get() = allowed.toList()
    private val scales = mapOf("safe" to "0.75", "balanced" to "0.5", "maximum" to "0")

    /** before contains all three exact readings. intended contains changed keys only. */
    data class Plan(val before: Map<String, String>, val intended: Map<String, String>)

    /** False means an attempted change could still be present on the device. */
    class Failure(message: String, val rollbackComplete: Boolean = true) : IllegalStateException(message)

    fun plan(profile: String, shell: (String) -> String): Plan {
        val scale = scales[profile] ?: throw Failure(msg("Неизвестный профиль", "Unknown profile"))
        requireOwner(shell)
        val before = allowed.associateWith { read(it, shell) }
        return Plan(before, targets(before, scale))
    }

    /** Return the number of verified changes. A stale plan never authorises a write. */
    fun apply(plan: Plan, shell: (String) -> String): Int = execute(plan, false, shell)

    /** Restore only settings this plan changed. Already restored keys are skipped. */
    fun restore(plan: Plan, shell: (String) -> String): Int = execute(plan, true, shell)

    private fun checked(value: String): String {
        if (value == "null") return value
        if (value.length !in 1..16 || value.any { it !in '0'..'9' && it != '.' } ||
            value.toFloatOrNull()?.let { it in 0f..10f } != true
        ) throw Failure(
            msg("Android не вернул допустимый масштаб анимации", "Android returned an invalid animation scale"))
        return value
    }

    private fun targets(before: Map<String, String>, scale: String): Map<String, String> =
        allowed.filter { key ->
            val old = checked(before[key] ?: throw Failure(msg("Неполная резервная копия", "The backup is incomplete")))
            val current = if (old == "null") 1f else old.toFloat()
            current > scale.toFloat()
        }.associateWith { scale }

    private fun send(command: String, shell: (String) -> String): String = try {
        shell(command).trim()
    } catch (_: Exception) {
        throw Failure(
            msg("Команда Android недоступна. Проверьте подключение и разрешения.", "Android command unavailable. Check the connection and permissions."))
    }

    private fun requireOwner(shell: (String) -> String) {
        if (send("am get-current-user", shell) != "0") {
            throw Failure(
                msg("Не удалось подтвердить профиль владельца Android", "Could not confirm the Android owner profile"))
        }
    }

    private fun read(key: String, shell: (String) -> String): String =
        checked(send("settings get global $key", shell))

    private data class Step(val key: String, val from: String, val to: String)

    private fun write(key: String, value: String, shell: (String) -> String) {
        if (key !in allowed) throw Failure(msg("Неизвестный параметр", "Unknown setting"))
        checked(value)
        val ok = if (value == "null") {
            send("settings delete global $key", shell) in listOf("", "Deleted 1 rows", "Deleted 1 row")
        } else {
            send("settings put global $key $value", shell).isEmpty()
        }
        if (!ok || read(key, shell) != value) {
            throw Failure(
                msg("Android не подтвердил изменение параметра $key", "Android did not confirm the new value for $key"))
        }
    }

    private fun execute(plan: Plan, restoring: Boolean, shell: (String) -> String): Int {
        // Copy maps before calling external code. A persisted plan must be a complete
        // result of one of the known profiles, even if its storage has been edited.
        val before = plan.before.toMap()
        val intended = plan.intended.toMap()
        if (before.keys != allowed.toSet() || scales.values.none { targets(before, it) == intended }) {
            throw Failure(
                msg("Сохранённый план не соответствует профилю", "The saved plan does not match a supported profile"))
        }
        requireOwner(shell)
        val steps = mutableListOf<Step>()
        for (key in allowed) {
            if (restoring && key !in intended) continue
            val original = before.getValue(key)
            val current = read(key, shell)
            if (restoring && current == original) continue
            val expected = if (restoring) intended.getValue(key) else original
            if (expected != current) throw Failure(
                msg("Параметр $key уже изменён. Проверьте текущие настройки.", "The value of $key has changed. Check the current settings."))
            if (key in intended) {
                steps += Step(key, current, if (restoring) original else intended.getValue(key))
            }
        }
        val attempted = mutableListOf<Step>()
        try {
            for (step in steps) {
                requireOwner(shell)
                if (read(step.key, shell) != step.from) {
                    throw Failure(
                        msg("Параметр ${step.key} изменился во время операции", "The value of ${step.key} changed during this operation"))
                }
                // A transport failure can occur after Android has accepted the write.
                attempted += step
                write(step.key, step.to, shell)
            }
        } catch (failure: Failure) {
            var complete = true
            for (step in attempted.asReversed()) {
                try {
                    requireOwner(shell)
                    when (read(step.key, shell)) {
                        step.from -> Unit
                        step.to -> write(step.key, step.from, shell)
                        else -> complete = false // A later manual change takes precedence.
                    }
                } catch (_: Failure) {
                    complete = false
                }
            }
            val warning = if (complete) "" else
                msg(" Не все исходные значения удалось подтвердить.", " Some original values could not be verified.")
            throw Failure(failure.message.orEmpty() + warning, complete)
        }
        return attempted.size
    }
}
