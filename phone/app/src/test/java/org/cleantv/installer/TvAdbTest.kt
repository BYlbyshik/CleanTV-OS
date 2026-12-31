package org.cleantv.installer

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class TvAdbTest {
    private val source = ReleaseApk(File("test.apk"), "0.4.0", 4L, 123L, "0".repeat(64))
    private val target = Target("Mi TV 4A", 30, 3L, "0.3.0")

    private fun inspect(
        model: String = "Mi TV 4A",
        sdk: String = "30",
        packages: String = "package:org.cleantv.launcher",
        dump: String = "  Package [org.cleantv.launcher] (abcd):\r\n" +
            "    versionCode=3 minSdk=23 targetSdk=35\r\n    versionName=0.3.0\n"
    ) = TvProtocol.inspect { query ->
        when (query) {
            TvQuery.MODEL -> model
            TvQuery.API -> sdk
            TvQuery.LIST -> packages
            TvQuery.DETAILS -> dump
        }
    }

    @Test fun resolvesOnlyExactPackage() {
        assertEquals(target, inspect())
        assertNull(inspect(packages = "package:org.cleantv.launcher.beta").versionCode)
        assertNull(inspect(model = "sdk_gphone64_x86_64", sdk = "35", packages = "").versionCode)
        assertEquals(3L, inspect(packages = "package:org.cleantv.launcher\npackage:org.cleantv.launcher.beta").versionCode)
    }

    @Test fun deniesMalformedOrAmbiguousMetadata() {
        assertThrows(InstallerFailure::class.java) { inspect(packages = "Permission denied") }
        assertThrows(InstallerFailure::class.java) { inspect(model = "bad\ninjection") }
        assertThrows(InstallerFailure::class.java) { inspect(sdk = "30.5") }
        assertThrows(InstallerFailure::class.java) { inspect(dump = "Package [other]\nversionCode=2") }
        assertThrows(InstallerFailure::class.java) {
            inspect(dump = "Package [org.cleantv.launcher]\nversionCode=4\nversionCode=3")
        }
    }

    @Test fun markerDistinguishesSuccessfulEmptyReplyFromConnectionLoss() {
        val reply = TvReply(TvQuery.LIST)
        assertFalse(reply.complete())
        reply.write("\r\n${reply.marker}0".toByteArray())
        assertThrows(IOException::class.java) { reply.output() }
        reply.write("\r\n".toByteArray())
        assertEquals("", reply.output())
        assertTrue(reply.service.startsWith("shell:pm list packages org.cleantv.launcher; printf "))
        val error = TvReply(TvQuery.DETAILS)
        error.write("\n${error.marker}127\n".toByteArray())
        assertThrows(IOException::class.java) { error.complete() }
    }

    @Test fun readOnlyQuerySetIsClosed() {
        assertEquals(setOf("getprop ro.product.model", "getprop ro.build.version.sdk",
            "pm list packages org.cleantv.launcher", "dumpsys package org.cleantv.launcher"),
            TvQuery.entries.map { it.command }.toSet())
    }

    @Test fun transferUsesNegotiatedFrameSizeAndLeavesVerificationPending() {
        val original = ByteArray(170_001) { it.toByte() }
        for (maximum in listOf(4096, 65536, 1048576)) {
            val received = ByteArrayOutputStream()
            val progress = mutableListOf<Int>()
            TvProtocol.copy(original.inputStream(), original.size.toLong(), maximum, { progress += it }) { buf, n ->
                assertTrue(n in 1..minOf(maximum, 65536))
                received.write(buf, 0, n)
            }
            assertArrayEquals(original, received.toByteArray())
            assertTrue(progress.zipWithNext().all { it.first < it.second })
            assertEquals(95, progress.last())
        }
    }

    @Test fun shortFilesNeverProduceSuccess() {
        assertThrows(IOException::class.java) {
            TvProtocol.copy(byteArrayOf(1,2).inputStream(), 3L, 4096, {}) { _, _ -> }
        }
        assertThrows(IllegalArgumentException::class.java) {
            TvProtocol.copy(byteArrayOf(1).inputStream(), 1L, 0, {}) { _, _ -> }
        }
    }

    @Test fun acceptsOnlyExplicitInstallAcknowledgement() {
        TvProtocol.status("Success")
        assertEquals(42, TvProtocol.sessionId("Success: created install session [42]"))
        for (invalid in listOf("", "Success: pending", "Success\nFailure", "Failure [INSTALL_FAILED_USER_RESTRICTED]")) {
            assertThrows(InstallerFailure::class.java) { TvProtocol.status(invalid) }
        }
        assertThrows(InstallerFailure::class.java) {
            TvProtocol.sessionId("Success: created install session [1]; reboot")
        }
    }

    @Test fun revalidationProtectsAgainstDeviceChangesAndDowngrades() {
        TvProtocol.checkBefore(target, target, source)
        assertThrows(InstallerFailure::class.java) { TvProtocol.checkBefore(target, target.copy(api = 32), source) }
        assertThrows(InstallerFailure::class.java) { TvProtocol.checkBefore(target, target, source.copy(versionCode = 3)) }
        assertThrows(InstallerFailure::class.java) { TvProtocol.checkBefore(target, target, source.copy(versionCode = 2)) }
        assertThrows(InstallerFailure::class.java) { TvProtocol.verify(target, target, source) }
        assertThrows(InstallerFailure::class.java) { TvProtocol.verify(target, target.copy(versionCode = 4), source) }
        TvProtocol.verify(target, target.copy(versionCode = 4, version = "0.4.0"), source)
    }
}
