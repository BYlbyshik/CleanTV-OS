package org.cleantv.launcher

import org.junit.Assert.*
import org.junit.Test

class PanelTest {
    @Test fun patternsWaitForInputAndWrapBothWays() {
        for (i in 0..8) {
            assertEquals(i, stepPattern(i, 0, 9))
            assertEquals(i, stepPattern(stepPattern(i, -1, 9), 1, 9))
        }
        assertEquals(8, stepPattern(0, -1, 9))
        assertEquals(0, stepPattern(8, 1, 9))
    }
}
