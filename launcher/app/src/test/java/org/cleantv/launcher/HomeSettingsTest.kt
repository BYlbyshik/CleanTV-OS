package org.cleantv.launcher

import org.junit.Assert.*
import org.junit.Test

class HomeSettingsTest {
    private fun settings(vararg entries: Pair<String, Int>): HomeSettings {
        val values = mapOf(*entries)
        return HomeSettings { key, fallback -> values[key] ?: fallback }
    }

    @Test fun previousPreferencesKeepTheirMeaning() {
        val style = settings("mode" to 2, "height" to 1, "columns" to 6, "swatch" to 2)
        assertEquals(2, style.mode)
        assertEquals(87, style.tileHeight)
        assertEquals(6, style.columns)
        assertEquals(2, style.swatch)
        assertEquals(0, style.startup)
        assertTrue(style.hasDate && style.hasClock)
    }

    @Test fun invalidSettingsStayWithinBounds() {
        val style = settings("height" to -2, "columns" to 99, "swatch" to 10, "startup" to 42)
        assertEquals(70, style.tileHeight)
        assertEquals(7, style.columns)
        assertEquals(9, style.swatch)
        assertEquals(2, style.startup)
    }

    @Test fun beigeIsTheDefaultAndDarkStillUsesMintAndMountains() {
        val fresh = settings("columns" to 4)
        assertEquals(3, fresh.mode)
        assertEquals(6, fresh.swatch)
        assertEquals(5, fresh.scene)
        val old = settings("mode" to 0, "beigeSwatch" to 7, "beigeScene" to 4)
        assertEquals(0, old.mode)
        assertEquals(0, old.swatch)
        assertEquals(0, old.scene)
    }

    @Test fun priorCustomStyleIsRetainedAndCanBeSwitchedIndependently() {
        assertEquals(0, settings("swatch" to 3).mode)
        assertEquals(0, settings("scene" to 2).mode)
        val beige = settings("mode" to 3, "swatch" to 4, "scene" to 1, "beigeSwatch" to 8, "beigeScene" to 2)
        assertEquals(8, beige.swatch)
        assertEquals(2, beige.scene)
    }

    @Test fun hideClockOrHideEntirePanel() {
        val dateOnly = settings("clock" to 3)
        assertTrue(dateOnly.hasDate)
        assertFalse(dateOnly.hasClock)
        val hidden = settings("hero" to 2)
        assertFalse(hidden.hasDate)
        assertFalse(hidden.hasClock)
        assertEquals(0, hidden.bannerHeight(true, true))
    }

    @Test fun invitationShownOncePerVersionAndNeverForcedOnRotation() {
        assertTrue(showInvite(-1, 2, null))
        assertTrue(showInvite(1, 2, null))
        assertFalse(showInvite(2, 2, null))
        assertFalse(showInvite(1, 2, false))
        assertTrue(showInvite(2, 2, true))
    }

    @Test fun largestTileAndInvitationFitInTheTvDesignSpace() {
        val style = settings("height" to 2)
        val chrome = 22 + 15 + 46 + 42 + 61 + 7
        assertTrue(style.bannerHeight(true, true) + chrome + style.tileHeight + 33 <= 540)
    }
}
