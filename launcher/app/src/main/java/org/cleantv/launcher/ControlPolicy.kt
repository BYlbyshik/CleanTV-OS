package org.cleantv.launcher

/** Labels are supplied by TV input services and drivers. Never use an address as the audio label. */
internal fun inputLabel(custom: String?, system: String?, id: String): String =
    sequenceOf(custom, system, id).filterNotNull().map { it.trim() }.first { it.isNotEmpty() }

internal fun canOpenControl(
    enabled: Boolean, exported: Boolean, allowed: Boolean, system: Boolean, requireSystem: Boolean
): Boolean = enabled && exported && allowed && (system || !requireSystem)

internal fun audioCapabilities(values: IntArray): String? {
    val valid = values.filter { it > 0 }.distinct().sorted()
    if (valid.isEmpty()) return null
    return valid.take(4).joinToString(", ") + if (valid.size > 4) "…" else ""
}

internal fun audioName(value: String?, label: String): String? {
    val clean = value?.trim().orEmpty().replace(Regex("[\\p{Cntrl}]+"), " ")
    if (clean.isBlank() || clean.equals(label, ignoreCase = true)) return null
    if (Regex("(?i)([a-f0-9]{2}[:-]){5}[a-f0-9]{2}").containsMatchIn(clean)) return null
    return clean.take(72)
}
