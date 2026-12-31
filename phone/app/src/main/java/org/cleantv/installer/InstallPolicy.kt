package org.cleantv.installer

import java.io.File
import java.io.IOException
import java.util.Locale

internal data class ReleaseApk(val file: File, val version: String, val versionCode: Long,
                               val size: Long, val sha256: String)

internal data class Target(val model: String, val api: Int, val versionCode: Long?, val version: String?)

internal class InstallerFailure(ru: String, en: String) :
    IOException(if (Locale.getDefault().language == "ru") ru else en)

/** Require canonical private unicast IPv4 literals. Never resolve a supplied hostname. */
internal fun isLocalAddress(ip: String): Boolean {
    if (ip.length !in 7..15) return false
    val octets = ip.split('.').map {
        if (it.length !in 1..3 || it.any { c -> c !in '0'..'9' } ||
            (it.length > 1 && it.startsWith('0'))) return false
        it.toInt().takeIf { n -> n in 0..255 } ?: return false
    }
    return octets.size == 4 && octets[3] in 1..254 && when (octets[0]) {
        10 -> true
        172 -> octets[1] in 16..31
        192 -> octets[1] == 168
        else -> false
    }
}

internal fun validateEndpoint(ip: String, port: Int) {
    if (!isLocalAddress(ip) || port !in 1024..65535)
        throw InstallerFailure("Введите локальный IPv4 и порт от 1024 до 65535.",
            "Enter a private IPv4 address and port 1024–65535.")
}

internal fun validateUpdate(target: Target, apk: ReleaseApk) {
    if (target.api < 23 || apk.versionCode < 1 || (target.versionCode ?: 0L) >= apk.versionCode)
        throw InstallerFailure("Установка не требуется или версия Android не поддерживается.",
            "Already up to date or Android version unsupported.")
}
