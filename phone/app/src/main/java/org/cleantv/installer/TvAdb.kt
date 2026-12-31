package org.cleantv.installer

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import io.github.muntashirakon.adb.AdbConnection
import io.github.muntashirakon.adb.AdbStream
import io.github.muntashirakon.adb.PairingConnectionCtx
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.security.auth.x500.X500Principal

/** Only these four read-only commands can be opened through the shell service. */
internal enum class TvQuery(val command: String) {
    MODEL("getprop ro.product.model"),
    API("getprop ro.build.version.sdk"),
    LIST("pm list packages org.cleantv.launcher"),
    DETAILS("dumpsys package org.cleantv.launcher")
}

/** Legacy shell streams can close with a final packet still queued in libadb. A unique
 * trailer distinguishes an empty successful result from a failed or truncated response. */
internal class TvReply(query: TvQuery) : ByteArrayOutputStream() {
    val marker = "__cattv_" + UUID.randomUUID() + "="
    val service = "shell:${query.command}; printf '\\n$marker%s\\n' \"\$?\""
    private val end = Regex("\n" + marker + "([0-9]{1,3})\r?\n\\z")

    fun complete(): Boolean {
        if (count < marker.length + 3 || buf[count - 1] != 10.toByte()) return false
        val n = minOf(count, marker.length + 8)
        val match = end.find(String(buf, count - n, n, Charsets.US_ASCII)) ?: return false
        if (match.groupValues[1] != "0") throw IOException("Query failed")
        return true
    }

    fun output(): String {
        if (!complete()) throw IOException("Incomplete TV response")
        return toString("UTF-8").substringBeforeLast(marker).replace("\r\n", "\n").trim()
    }
}

/** JVM-only protocol validation. No free-form host, command, package name or path. */
internal object TvProtocol {
    private const val PACKAGE = "org.cleantv.launcher"
    private val packageRow = Regex("package:[a-zA-Z0-9_.]+")
    private val codeField = Regex("versionCode=([0-9]{1,19})(?:\\s.*)?")
    private val nameField = Regex("versionName=([a-zA-Z0-9._+-]{1,80})")
    private val created = Regex("Success: created install session \\[([0-9]{1,10})\\]")
    private val modelField = Regex("[\\p{L}\\p{N} ()+.,_/-]{1,100}")
    private fun invalid(): Nothing = throw InstallerFailure(
        "Не удалось прочитать данные телевизора. Проверьте доступ ADB.",
        "Could not read the TV details. Check ADB authorization.")

    fun inspect(query: (TvQuery) -> String): Target {
        val model = query(TvQuery.MODEL).trim().takeIf { modelField.matches(it) } ?: invalid()
        val api = query(TvQuery.API).trim().toIntOrNull()?.takeIf { it in 1..999 } ?: invalid()
        val packages = query(TvQuery.LIST).lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (packages.any { !packageRow.matches(it) }) invalid()
        if ("package:$PACKAGE" !in packages) return Target(model, api, null, null)
        val info = query(TvQuery.DETAILS).lineSequence().map { it.trim() }.toList()
        if (info.none { it.startsWith("Package [$PACKAGE]") }) invalid()
        val codes = info.mapNotNull { codeField.matchEntire(it)?.groupValues?.get(1) }.distinct()
        val versionCode = codes.singleOrNull()?.toLongOrNull()?.takeIf { it >= 0 } ?: invalid()
        val version = info.mapNotNull { nameField.matchEntire(it)?.groupValues?.get(1) }
            .distinct().singleOrNull()?.takeIf { it != "null" }
        return Target(model, api, versionCode, version)
    }

    fun checkBefore(expected: Target, current: Target, apk: ReleaseApk) {
        if (expected != current) throw InstallerFailure(
            "Данные телевизора изменились. Проверьте подключение ещё раз.",
            "The TV details changed. Check the connection again.")
        validateUpdate(current, apk)
    }

    fun verify(expected: Target, installed: Target, apk: ReleaseApk) {
        if (expected.model != installed.model || expected.api != installed.api ||
            installed.versionCode != apk.versionCode || installed.version != apk.version) {
            throw InstallerFailure("Версия не подтверждена. Проверьте CatTV на телевизоре.",
                "Could not verify the installed version. Check CatTV on the TV.")
        }
    }

    fun sessionId(result: String): Int {
        val id = created.matchEntire(result)?.groupValues?.get(1)?.toIntOrNull()
        return id?.takeIf { it > 0 } ?: rejected(result)
    }

    fun status(result: String) {
        if (result != "Success") rejected(result)
    }

    fun rejected(result: String): Nothing = throw when {
        "INSTALL_FAILED_UPDATE_INCOMPATIBLE" in result -> InstallerFailure(
            "Подпись установленного CatTV отличается. Замена отменена.",
            "The installed CatTV has a different signature. Update cancelled.")
        "INSTALL_FAILED_INSUFFICIENT_STORAGE" in result -> InstallerFailure(
            "Недостаточно места на телевизоре.", "Not enough space on the TV.")
        "INSTALL_FAILED_USER_RESTRICTED" in result -> InstallerFailure(
            "Установка запрещена настройками телевизора.", "The TV does not allow installation.")
        else -> InstallerFailure("Телевизор не подтвердил установку. Проверьте CatTV перед повтором.",
            "Installation was not confirmed. Check CatTV before trying again.")
    }

    /** AdbStream waits for one ACK per write call, even if it internally splits a large buffer.
     * Keep each call within the negotiated payload, including older TVs with 4096-byte packets. */
    fun copy(input: InputStream, size: Long, maxData: Int, progress: (Int) -> Unit,
             send: (ByteArray, Int) -> Unit) {
        require(size in 1L..Int.MAX_VALUE.toLong() && maxData > 0)
        val buffer = ByteArray(minOf(64 * 1024, maxData))
        var sent = 0L
        var last = 0
        while (sent < size) {
            val n = input.read(buffer, 0, minOf(size - sent, buffer.size.toLong()).toInt())
            if (n <= 0) throw IOException("Truncated APK")
            send(buffer, n)
            sent += n
            val percent = (95 * sent / size).toInt()
            if (percent > last) {
                last = percent
                progress(percent)
            }
        }
    }
}

/** Blocking API for the installer's background worker. There is one attempt per user action. */
internal class TvAdb(context: Context) {
    private val app = context.applicationContext

    private fun identity(): KeyStore.PrivateKeyEntry {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (!store.containsAlias(ALIAS)) {
            val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(2048)
                .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA1, KeyProperties.DIGEST_SHA256,
                    KeyProperties.DIGEST_SHA384, KeyProperties.DIGEST_SHA512)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_RSA_PKCS1, KeyProperties.ENCRYPTION_PADDING_NONE)
                .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1, KeyProperties.SIGNATURE_PADDING_RSA_PSS)
                .setCertificateSubject(X500Principal("CN=CatTV Installer"))
                .build()
            KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, "AndroidKeyStore").apply {
                initialize(spec)
                generateKeyPair()
            }
        }
        return store.getEntry(ALIAS, null) as KeyStore.PrivateKeyEntry
    }

    /** libadb opens its socket in the builder and can block before a stream exists.
     * Bound the caller independently and never accumulate stalled transport threads. */
    private class Attempt {
        private val cancelled = AtomicBoolean()
        private val resource = AtomicReference<Closeable?>()

        fun checkActive() {
            if (cancelled.get() || Thread.currentThread().isInterrupted) throw InterruptedException()
        }

        fun attach(link: Closeable) {
            resource.set(link)
            checkActive()
        }

        fun close() {
            resource.getAndSet(null)?.let { runCatching { it.close() } }
        }

        fun cancel() {
            cancelled.set(true)
            Thread({ close() }, "CatTV-close").apply { isDaemon = true }.start()
        }
    }

    private fun <T> bounded(seconds: Long, failure: InstallerFailure,
                            busy: AtomicBoolean = transferBusy, action: (Attempt) -> T): T {
        if (!busy.compareAndSet(false, true)) {
            if (busy === pairingBusy) throw InstallerFailure(
                "Сопряжение ещё закрывается. Если ожидание затянулось, закройте установщик полностью и проверьте порт сопряжения.",
                "Pairing is still closing. If it persists, fully close the installer and check the pairing port.")
            throw InstallerFailure("Предыдущее подключение ещё закрывается.", "Previous connection is still closing.")
        }
        val attempt = Attempt()
        val job = FutureTask<T> {
            try { action(attempt) } finally { attempt.close(); busy.set(false) }
        }
        val worker = Thread(job, "CatTV-ADB").apply { isDaemon = true }
        try {
            worker.start()
        } catch (e: Throwable) {
            busy.set(false)
            throw e
        }
        try {
            return job.get(seconds, TimeUnit.SECONDS)
        } catch (e: ExecutionException) {
            throw (e.cause as? InstallerFailure ?: failure)
        } catch (_: TimeoutException) {
            throw InstallerFailure("Время ожидания истекло. Проверьте состояние телевизора.",
                "Timed out. Check the TV before trying again.")
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            throw failure
        } finally {
            if (!job.isDone) {
                attempt.cancel()
                worker.interrupt()
            }
        }
    }

    fun pair(ip: String, port: Int, code: ByteArray) {
        try {
            validateEndpoint(ip, port)
            if (code.size != 6 || code.any { it.toInt() !in 48..57 })
                throw InstallerFailure("Введите шесть цифр с телевизора.", "Enter six digits shown on the TV.")
            bounded(30, InstallerFailure("Сопряжение не удалось. Проверьте порт и новый код с ТВ.",
                "Pairing failed. Check the pairing port and a fresh code on the TV."), pairingBusy) { attempt ->
                val key = identity()
                attempt.checkActive()
                val pairing = PairingConnectionCtx(ip, port, code, key.privateKey, key.certificate, NAME)
                attempt.attach(pairing)
                pairing.start()
            }
        } finally {
            code.fill(0)
        }
    }

    private fun <T> session(ip: String, port: Int, seconds: Long, action: (Attempt, AdbConnection) -> T): T {
        validateEndpoint(ip, port)
        return bounded(seconds, InstallerFailure(
            "Нет подтверждения от ТВ. Проверьте адрес, порт подключения и разрешение ADB на телевизоре.",
            "No confirmation from TV. Check address, connection port and ADB authorization on the TV.")) { attempt ->
            val key = identity()
            attempt.checkActive()
            val connection = AdbConnection.Builder(ip, port).setApi(Build.VERSION.SDK_INT)
                .setDeviceName(NAME).setPrivateKey(key.privateKey).setCertificate(key.certificate).build()
            attempt.attach(connection)
            if (!connection.connect(40, TimeUnit.SECONDS, false)) throw IOException("ADB timeout")
            if (connection.maxData !in 4096..1048576) throw IOException("Invalid ADB payload limit")
            attempt.checkActive()
            action(attempt, connection)
        }
    }

    fun inspect(ip: String, port: Int): Target = session(ip, port, 65) { attempt, adb ->
        target(attempt, adb)
    }

    private fun target(attempt: Attempt, adb: AdbConnection): Target = TvProtocol.inspect { query ->
        attempt.checkActive()
        val reply = TvReply(query)
        adb.open(reply.service).use { stream ->
            val bytes = ByteArray(16384)
            while (!reply.complete()) {
                attempt.checkActive()
                val n = stream.read(bytes, 0, bytes.size)
                if (n <= 0 || reply.size() + n > 1024 * 1024) throw IOException("Unexpected TV response")
                reply.write(bytes, 0, n)
            }
        }
        reply.output()
    }

    fun install(ip: String, port: Int, apk: ReleaseApk, expected: Target, progress: (Int) -> Unit): Target {
        validateEndpoint(ip, port)
        validateUpdate(expected, apk)
        progress(0)
        return session(ip, port, 210) { attempt, adb ->
            val current = target(attempt, adb)
            TvProtocol.checkBefore(expected, current, apk)
            val file = apk.file.canonicalFile
            if (file.parentFile != app.cacheDir.canonicalFile || !file.isFile || file.length() != apk.size ||
                apk.size !in 1L..Int.MAX_VALUE.toLong()) throw invalidApk()
            // The release client already authenticated the publisher. Hash and stream the same
            // open descriptor to avoid a file replacement between the check and upload.
            FileInputStream(file).use { input ->
                val digest = MessageDigest.getInstance("SHA-256")
                val bytes = ByteArray(64 * 1024)
                while (true) {
                    attempt.checkActive()
                    val n = input.read(bytes)
                    if (n < 0) break
                    digest.update(bytes, 0, n)
                }
                val hex = digest.digest().joinToString("") { "%02x".format(it) }
                if (!hex.equals(apk.sha256, ignoreCase = true) || input.channel.size() != apk.size) throw invalidApk()
                input.channel.position(0)
                attempt.checkActive()
                transfer(attempt, adb, current.api, input, apk.size, progress)
            }
            attempt.checkActive()
            progress(97)
            val installed = target(attempt, adb)
            TvProtocol.verify(expected, installed, apk)
            progress(100)
            installed
        }
    }

    private fun invalidApk() = InstallerFailure("Файл APK изменился. Загрузите выпуск заново.",
        "The APK file changed. Download the release again.")

    private fun transfer(attempt: Attempt, adb: AdbConnection, api: Int, input: InputStream,
                         size: Long, progress: (Int) -> Unit) {
        fun upload(stream: AdbStream): String {
            TvProtocol.copy(input, size, adb.maxData, progress) { bytes, n ->
                attempt.checkActive()
                stream.write(bytes, 0, n)
            }
            // sendPacket already flushes each frame. Keep the stream open until the package
            // manager acknowledges the declared size; close() is not a half-close in libadb.
            return result(attempt, stream)
        }
        if (api >= 24) {
            adb.open("exec:cmd package install -r -S $size").use { TvProtocol.status(upload(it)) }
            return
        }
        // Android 6 pm lacks single-command streaming. Use its standard install session.
        val id = adb.open("exec:pm install-create -r -S $size").use {
            TvProtocol.sessionId(result(attempt, it))
        }
        var commitRequested = false
        try {
            attempt.checkActive()
            val response = adb.open("exec:pm install-write -S $size $id base.apk -").use { upload(it) }
            if (response != "Success: streamed $size bytes") TvProtocol.rejected(response)
            attempt.checkActive()
            commitRequested = true
            adb.open("exec:pm install-commit $id").use { TvProtocol.status(result(attempt, it)) }
        } finally {
            if (!commitRequested) runCatching {
                attempt.checkActive()
                adb.open("exec:pm install-abandon $id").use { result(attempt, it) }
            }
        }
    }

    private fun result(attempt: Attempt, stream: AdbStream): String {
        val bytes = ByteArray(4096)
        var used = 0
        while (used < bytes.size) {
            attempt.checkActive()
            val n = stream.read(bytes, used, bytes.size - used)
            if (n <= 0) break
            used += n
            if (bytes[used - 1] == 10.toByte()) {
                return String(bytes, 0, used, Charsets.UTF_8).trim()
            }
        }
        throw IOException("Incomplete installation status")
    }

    private companion object {
        const val ALIAS = "CatTV.installer.adb.v1"
        const val NAME = "CatTV Installer"
        // A stalled pairing TLS handshake in libadb may outlive its timeout. Keep at most
        // one of each transport and allow a normal ADB check on the correct connection port.
        val pairingBusy = AtomicBoolean()
        val transferBusy = AtomicBoolean()
    }
}
