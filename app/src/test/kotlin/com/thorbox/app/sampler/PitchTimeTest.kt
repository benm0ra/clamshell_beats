// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.sampler

import com.thorbox.model.MusicalKey
import com.thorbox.model.PitchClass
import com.thorbox.model.PlayMode
import com.thorbox.model.ScaleMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PitchTimeTest {
    @Test fun aKeyIsReachedTheShortestWay() {
        for (from in PitchClass.entries) for (to in PitchClass.entries) {
            val st = PitchTime.nearest(from, to)
            assertTrue(st in -5..6)
            assertEquals(to, PitchTime.moved(from, st))
        }
        assertEquals(-1, PitchTime.nearest(PitchClass.C, PitchClass.B))
        assertEquals(MusicalKey(PitchClass.A, ScaleMode.MINOR), PitchTime.moved(MusicalKey(PitchClass.C, ScaleMode.MINOR), -15))
    }

    @Test fun linkMovesLikeARecord() {
        assertEquals(12.0, PitchTime.turntable(2.0), 1e-9)
        assertEquals(-24.0, PitchTime.turntable(0.25), 1e-9)
        assertEquals(0.0, PitchTime.turntable(1.0), 1e-9)
    }

    @Test fun tempoStepsLandOnHalfBpms() {
        assertEquals(90.5f, PitchTime.step(1f, 90f, 1) * 90f, 1e-3f)
        assertEquals(93f, PitchTime.step(92.8f / 90f, 90f, 0) * 90f, 1e-3f)          // from in between: onto the nearest
        assertEquals(1.01f, PitchTime.step(1f, null, 1), 1e-5f)                      // no tempo: percent
        assertEquals(1f, PitchTime.step(PitchTime.step(1f, 87.3f, 7), 87.3f, -7), 0.25f / 87.3f)
        assertEquals(PitchTime.MAX_SPEED, PitchTime.step(4f, 90f, 5)); assertEquals(PitchTime.MIN_SPEED, PitchTime.step(0.25f, null, -5))
    }

    @Test fun pullingTheWaveLongerIsSlower() {
        assertEquals(0.5f, PitchTime.pulled(1f, 90f, 0.5f), 1e-3f)
        assertEquals(2f, PitchTime.pulled(1f, 90f, -0.5f), 1e-3f)
        assertEquals(1f, PitchTime.pulled(1f, 90f, 0f))
    }

    @Test fun speedIsAlwaysOneThatCanBeRendered() {
        assertEquals(1f, PitchTime.speed(Float.NaN)); assertEquals(4f, PitchTime.speed(9f)); assertEquals(0.25f, PitchTime.speed(0f))
    }

    @Test fun padSpeedsGoThroughAHundred() {
        assertEquals(PitchTime.PAD_SPEEDS.sorted().distinct(), PitchTime.PAD_SPEEDS)
        assertEquals(1.02f, PitchTime.padStep(1f, 1)); assertEquals(0.98f, PitchTime.padStep(1f, -1))
        assertEquals(1f, PitchTime.padStep(PitchTime.padStep(1f, 9), -9))
        assertEquals(4f, PitchTime.padStep(4f, 3)); assertEquals(0.25f, PitchTime.padStep(0.25f, -3))
    }

    @Test fun runOnGoesToTheEndButNotForLoopsAndReverse() {
        val r = Region(100, 200)
        assertEquals(Region(100, 900), PitchTime.runOn(r, 900, true, PadSlot()))
        assertEquals(Region(100, 900), PitchTime.runOn(r, 900, true, PadSlot(mode = PlayMode.GATE)))
        assertEquals(r, PitchTime.runOn(r, 900, false, PadSlot()))
        assertEquals(r, PitchTime.runOn(r, 900, true, PadSlot(mode = PlayMode.LOOP)))
        assertEquals(r, PitchTime.runOn(r, 900, true, PadSlot(reverse = true)))
    }
}
