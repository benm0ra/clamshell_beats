// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.groove

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ScratchMixerTest {
    @Test fun everyCurveIsOpenAtTheOpenEndAndSilentInTheCutIn() {
        for (c in ScratchMixer.CURVES.indices) {
            assertEquals(1f, ScratchMixer.level(0f, c), 1e-4f, "curve $c open")
            assertEquals(0f, ScratchMixer.level(1f, c), 1e-4f, "curve $c closed")
            assertEquals(0f, ScratchMixer.level(1f - ScratchMixer.cutIn(c) + 1e-4f, c), 1e-4f, "curve $c silent in the cut-in")
        }
    }

    @Test fun curvesGoFromSmoothToRazor() {
        // halfway: SMOOTH is already fading, DIP is just starting, the scratch curves are wide open
        assertTrue(ScratchMixer.level(0.5f, ScratchMixer.SMOOTH) in 0.6f..0.8f)
        assertEquals(1f, ScratchMixer.level(0.5f, ScratchMixer.DIP), 1e-4f)
        assertEquals(1f, ScratchMixer.level(0.9f, ScratchMixer.SHARP), 1e-4f)
        assertEquals(1f, ScratchMixer.level(0.98f, ScratchMixer.HAIR), 1e-4f)
        // SHARP's cut happens over 2 % of travel, HAIR's over 0.5 %
        assertEquals(0.5f, ScratchMixer.level(0.95f, ScratchMixer.SHARP), 1e-3f)
        assertEquals(0.5f, ScratchMixer.level(0.9875f, ScratchMixer.HAIR), 1e-3f)
    }

    @Test fun levelsNeverRiseTowardsTheClosedEnd() {
        for (c in ScratchMixer.CURVES.indices) {
            var last = 2f
            for (i in 0..1000) { val l = ScratchMixer.level(i / 1000f, c); assertTrue(l <= last + 1e-6f, "curve $c at $i"); last = l }
        }
    }

    @Test fun torquePresetsAndNotches() {
        assertEquals("TORQ MID", ScratchMixer.torque(ScratchMixer.TORQUE_DEFAULT).label)
        assertTrue(ScratchMixer.TORQUES.zipWithNext().all { (a, b) -> a.startSec < b.startSec && a.stopSec < b.stopSec })
        assertEquals(ScratchMixer.torque(2), ScratchMixer.torque(99))
        assertEquals(0, ScratchMixer.notch(0.1))
        assertEquals(-1, ScratchMixer.notch(-0.1))
        assertEquals(4, ScratchMixer.notch(Math.PI + 0.01))
    }
}
