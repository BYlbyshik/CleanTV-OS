package org.cleantv.launcher

import org.junit.Assert.*
import org.junit.Test

class ControlPolicyTest {
    @Test fun requiresEnabledExportedAccessibleScreens() {
        assertTrue(canOpenControl(true, true, true, true, true))
        assertFalse(canOpenControl(false, true, true, true, true))
        assertFalse(canOpenControl(true, false, true, true, true))
        assertFalse(canOpenControl(true, true, false, true, true))
    }

    @Test fun thirdPartyTvCanViewSourcesButCannotMasqueradeAsSystemSettings() {
        assertFalse(canOpenControl(true, true, true, false, true))
        assertTrue(canOpenControl(true, true, true, false, false))
    }

    @Test fun usesOwnerLabelBeforeSystemLabelAndStableFallback() {
        assertEquals("Console", inputLabel(" Console ", "HDMI", "tv/1"))
        assertEquals("HDMI", inputLabel(" ", " HDMI ", "tv/1"))
        assertEquals("tv/1", inputLabel(null, "", "tv/1"))
    }

    @Test fun limitsCapabilityListsAndIgnoresInvalidRates() {
        assertNull(audioCapabilities(intArrayOf(0, -1)))
        assertEquals("2, 6", audioCapabilities(intArrayOf(6, 2, 6, 0)))
        assertEquals("1, 2, 3, 5…", audioCapabilities(intArrayOf(8, 3, 1, 2, 5)))
    }

    @Test fun suppressesDeviceAddressesAndUnhelpfulProductNames() {
        assertNull(audioName(" HDMI ", "HDMI"))
        assertNull(audioName("Headphones (ab:1C:ff:00:ab:12)", "Bluetooth"))
        assertNull(audioName("11-22-33-44-55-66", "Bluetooth"))
        assertNull(audioName(null, "HDMI"))
        assertEquals("Bar One", audioName(" Bar\nOne ", "USB"))
    }
}
