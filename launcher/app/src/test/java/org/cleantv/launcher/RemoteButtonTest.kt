package org.cleantv.launcher

import android.view.KeyEvent.*
import org.junit.Assert.*
import org.junit.Test

class RemoteButtonTest {
    @Test fun excludesNavigationAwayFromAppAndTextEntry() {
        for (code in listOf(KEYCODE_HOME, KEYCODE_BACK, KEYCODE_POWER, KEYCODE_UNKNOWN,
            KEYCODE_SPACE, KEYCODE_NUMPAD_0, KEYCODE_SEARCH) + (KEYCODE_A..KEYCODE_Z) + (KEYCODE_0..KEYCODE_9)) {
            assertNull(code.toString(), RemoteButton.from(code))
        }
    }

    @Test fun dpadAndOtherRemotesMapToDisplayStates() {
        assertEquals(RemoteButton.UP, RemoteButton.from(KEYCODE_DPAD_UP))
        assertEquals(RemoteButton.RIGHT, RemoteButton.from(KEYCODE_DPAD_RIGHT))
        assertEquals(RemoteButton.DOWN, RemoteButton.from(KEYCODE_DPAD_DOWN))
        assertEquals(RemoteButton.LEFT, RemoteButton.from(KEYCODE_DPAD_LEFT))
        assertEquals(RemoteButton.OK, RemoteButton.from(KEYCODE_DPAD_CENTER))
        assertEquals(RemoteButton.OK, RemoteButton.from(KEYCODE_ENTER))
        assertEquals(RemoteButton.VOLUME, RemoteButton.from(KEYCODE_VOLUME_UP))
        assertEquals(RemoteButton.MEDIA, RemoteButton.from(KEYCODE_MEDIA_PAUSE))
        assertEquals(RemoteButton.TV, RemoteButton.from(KEYCODE_TV_INPUT_HDMI_1))
        assertEquals(RemoteButton.COLOUR, RemoteButton.from(KEYCODE_PROG_BLUE))
    }
}
