package org.cleantv.launcher

import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class LocalCommandsTest {
    @Test fun onlyExactCommands() {
        for (cmd in listOf("settings put global adb_enabled 1", "am force-stop com.example.player",
            "am kill --user 0 com.x;id", "am kill --user 10 com.example.app", "am kill --user 0 org.cleantv.launcher",
            "am kill --user 0 com.x\n", "dumpsys package com.x && id",
            "settings put global animator_duration_scale NaN", "settings put global animator_duration_scale 11",
            "settings put global window_animation_scale 1\nid", "settings delete global transition_animation_scale ")) {
            assertFalse(cmd, LocalCommands.allowed(cmd))
        }
        for (cmd in listOf("am kill --user 0 com.example.X2_2", "dumpsys package com.example.player",
            "settings put global window_animation_scale 0.75", "settings delete global animator_duration_scale")) {
            assertTrue(cmd, LocalCommands.Reply(cmd).service.startsWith("shell:$cmd;"))
        }
    }
    @Test fun onlyCompleteSuccessfulReplies() {
        fun make(text: String) = LocalCommands.Reply("am get-current-user").apply {
            write(text.replace("FOOTER", marker).toByteArray())
        }
        assertEquals("0", make("0\r\n\r\nFOOTER0\r\n").output())
        assertEquals("", make("\nFOOTER0\n").output())
        for (reply in listOf("0", "\nFOOTER1\n", "\nFOOTER0", "\nFOOTER0\nmore")) {
            assertThrows(IOException::class.java) { make(reply).output() }
        }
        val split = make("a".repeat(30000) + "\nFOOTER")
        assertFalse(split.complete())
        split.write("0\n".toByteArray())
        assertEquals(30000, split.output().length)
    }
}
