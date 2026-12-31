package org.cleantv.launcher

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import io.github.muntashirakon.adb.AdbConnection
import io.github.muntashirakon.adb.PairingConnectionCtx
import java.io.IOException
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.FutureTask
import java.util.concurrent.atomic.AtomicBoolean
import javax.security.auth.x500.X500Principal

/** All calls run on the assistant worker. No remote endpoint or arbitrary shell API. */
internal object LocalAdb {
    private const val HOST = "127.0.0.1"
    private const val ALIAS = "CleanTV.local.adb.v1"
    private const val NAME = "CleanTV"
    private val watchdog = ScheduledThreadPoolExecutor(1).apply { removeOnCancelPolicy = true }
    private val pairing = AtomicBoolean()

    private fun identity(): KeyStore.PrivateKeyEntry {
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (!keys.containsAlias(ALIAS)) {
            KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, "AndroidKeyStore").apply {
                initialize(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_DECRYPT)
                    .setKeySize(2048)
                    .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA1, KeyProperties.DIGEST_SHA256,
                        KeyProperties.DIGEST_SHA384, KeyProperties.DIGEST_SHA512)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_RSA_PKCS1, KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1, KeyProperties.SIGNATURE_PADDING_RSA_PSS)
                    .setCertificateSubject(X500Principal("CN=CleanTV"))
                    .build())
                generateKeyPair()
            }
        }
        return keys.getEntry(ALIAS, null) as KeyStore.PrivateKeyEntry
    }

    fun pair(port: Int, code: ByteArray) {
        try {
            require(Build.VERSION.SDK_INT >= 30 && port in 1024..65535)
            require(code.size == 6 && code.all { it.toInt() in 48..57 })
            val entry = identity()
            val ctx = PairingConnectionCtx(HOST, port, code, entry.privateKey, entry.certificate, NAME)
            // A wrong local port can accept TCP and never finish TLS. Until that
            // handshake finishes libadb has no closeable input stream. Bound the
            // caller independently and never accumulate blocked pairing threads.
            if (!pairing.compareAndSet(false, true)) throw IOException("Pairing in progress")
            val closed = AtomicBoolean()
            fun closeOnce() {
                if (closed.compareAndSet(false, true)) runCatching { ctx.close() }
            }
            val attempt = FutureTask<Unit> {
                try {
                    ctx.start()
                } finally {
                    closeOnce()
                    pairing.set(false)
                }
            }
            val thread = Thread(attempt, "CleanTV-pairing").apply { isDaemon = true }
            try {
                thread.start()
                attempt.get(25, TimeUnit.SECONDS)
            } finally {
                if (!attempt.isDone) {
                    thread.interrupt()
                    closeOnce()
                }
            }
        } finally {
            code.fill(0)
        }
    }

    fun <T> session(port: Int, auto: Boolean = false, action: ((String) -> String) -> T): T {
        require(port in 1024..65535)
        val entry = identity()
        val connection = AdbConnection.Builder(HOST, port).setApi(Build.VERSION.SDK_INT)
            .setDeviceName(NAME).setPrivateKey(entry.privateKey).setCertificate(entry.certificate).build()
        return connection.use { adb ->
            val deadline = watchdog.schedule({ runCatching { adb.close() } }, if (auto) 30L else 75L, TimeUnit.SECONDS)
            try {
                if (!adb.connect(if (auto) 5L else 40L, TimeUnit.SECONDS, auto)) throw IOException("Timeout")
                val shell: (String) -> String = { cmd ->
                    if (deadline.isDone) throw IOException("Timeout")
                    execute(adb, cmd)
                }
                if (shell("am get-current-user") != "0") throw IOException("Owner required")
                action(shell)
            } finally {
                deadline.cancel(false)
            }
        }
    }

    private fun execute(adb: AdbConnection, cmd: String): String {
        val reply = LocalCommands.Reply(cmd)
        val caller = Thread.currentThread()
        val guard = Any()
        var active = true
        val expiry = watchdog.schedule({
            synchronized(guard) { if (active) caller.interrupt() }
        }, 10, TimeUnit.SECONDS)
        try {
            adb.open(reply.service).use { stream ->
                val buffer = ByteArray(16384)
                while (!reply.complete()) {
                    val n = stream.read(buffer, 0, buffer.size)
                    if (n <= 0) break
                    if (reply.size() + n > 2 * 1024 * 1024) throw IOException("Reply too large")
                    reply.write(buffer, 0, n)
                }
            }
            return reply.output()
        } finally {
            synchronized(guard) { active = false }
            expiry.cancel(false)
            Thread.interrupted()
        }
    }
}
