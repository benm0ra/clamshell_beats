// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SplitFitTest {
    /** What a screen inside the left pane gets: the pane less its padding, the 56 dp screen keys and the gap. */
    private fun content(width: Float) = width - SplitFit.BAR - SplitFit.deck(width, live = false) - 12f - 56f - 6f

    @Test fun onlyAPhoneIsShort() {
        for (h in listOf(360f, 384f, 411.4f)) assertTrue(SplitFit.short(h))
        for (h in listOf(480f, 600f, 800f)) assertFalse(SplitFit.short(h))       // 1920 × 1080 at 360 dpi, tablets
    }
    @Test fun aPhonesDeckIsAsWideAsTheOneItWasDrawnFor() {
        assertEquals(308f, SplitFit.deck(914f, false))
        assertEquals(308f, SplitFit.deck(869f, false))                            // with the camera's cutout taken off
    }
    @Test fun aPhonesScreensGetOneTopBarRowAndOneSoundRow() {
        assertTrue(content(914f) >= 480f)
        assertTrue(content(869f) >= 432f)
    }
    @Test fun stepsTakesTurnsOnAPhonesPageOnly() {
        assertTrue(SplitFit.shortSteps(318f))                                     // a phone's SHAPE page, 411 dp tall
        assertFalse(SplitFit.shortSteps(369f))                                    // SPLIT at 1920 × 1080, 360 dpi: the top bar has two rows
        assertFalse(SplitFit.shortSteps(386f))                                    // the Thor's top screen
    }
    @Test fun aSmallPhoneKeepsTheOldShares() = assertEquals((731f - 40f) / 2.65f, SplitFit.deck(731f, false))
    @Test fun liveGivesTheDeckTheBiggerHalf() {
        for ((w, h) in listOf(914f to 411f, 869f to 411f, 731f to 411f, 780f to 360f)) {
            assertTrue(SplitFit.deck(w, true) > w / 2)
            assertTrue(SplitFit.deck(w, true) > h)                                // wide enough for LIVE's three columns
        }
    }
}
