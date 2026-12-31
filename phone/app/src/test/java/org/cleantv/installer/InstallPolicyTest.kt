package org.cleantv.installer

import java.io.File
import org.junit.Test
import org.junit.Assert.*

class InstallPolicyTest {
    @Test fun noHostnamesOrNonCanonicalPublicTargets() {
        for (ip in listOf("127.0.0.1", "localhost", "1.1.1.1", "172.32.0.1", "192.168.01.4",
                "10.0.0.255", "10.0.1.4:1234", "10.0.0.1 ", "10.0.0.1;id", "192.168.0.999"))
            assertFalse(ip, isLocalAddress(ip))
        for (ip in listOf("10.0.2.2", "172.16.0.10", "172.31.0.1", "192.168.1.11"))
            assertTrue(ip, isLocalAddress(ip))
        assertThrows(InstallerFailure::class.java) { validateEndpoint("10.1.2.3", 443) }
    }

    @Test fun updateOnlyForSupportedNewerRelease() {
        val apk = ReleaseApk(File("test.apk"), "0.3.1", 4, 1, "")
        val target = Target("TV", 30, null, null)
        validateUpdate(target, apk)
        validateUpdate(target.copy(versionCode = 3), apk)
        for (blocked in listOf(target.copy(api = 22), target.copy(versionCode = 4), target.copy(versionCode = 7)))
            assertThrows(InstallerFailure::class.java) { validateUpdate(blocked, apk) }
    }
}
