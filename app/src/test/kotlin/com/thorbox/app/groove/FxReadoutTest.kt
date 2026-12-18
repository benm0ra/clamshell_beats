// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.groove

import com.thorbox.engine.NativeEngine.Fx
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The pads' readouts say what MasterFx.h actually does. */
class FxReadoutTest {
    @Test fun filterCutoffMatchesTheEngine() {
        assertNull(filterCutoff(0.5f))
        assertTrue(abs(filterCutoff(0f)!! - 80f) < 0.5f)          // full left: LP 80 Hz
        assertTrue(abs(filterCutoff(1f)!! - 8000f) < 1f)          // full right: HP 8 kHz
        assertEquals("LP 80", fxReadout(Fx.FILTER, 0f, 0.2f).first)
        assertEquals("HP 8.0k", fxReadout(Fx.FILTER, 1f, 0.2f).first)
        assertEquals("DRV 100%", fxReadout(Fx.FILTER, 1f, 1f).second)
    }

    @Test fun timesInMs() {
        assertEquals("80ms", fxReadout(Fx.TAPE_STOP, 0f, 0f).second)
        assertEquals("1.98s", fxReadout(Fx.TAPE_STOP, 1f, 1f).second)
        // ECHO 1/8 at 120 BPM = 250 ms; LOOPER 1/4 at 90 = 667 ms
        assertEquals("1/8 250ms", fxReadout(Fx.ECHO, 2.5f / 7f, 0.5f, bpm = 120f).first)
        assertEquals("1/8", fxReadout(Fx.ECHO, 2.5f / 7f, 0.5f).first)
        assertEquals("1/4 667ms", fxReadout(Fx.LOOPER, 0f, 0.5f, bpm = 90f).first)
    }

    @Test fun reverbDecayAndTone() {
        assertTrue(reverbDecaySec(0f) in 0.5f..0.65f)
        assertTrue(reverbDecaySec(1f) in 6f..7.5f)
        assertTrue(reverbToneHz(0f) in 4400f..4700f && reverbToneHz(1f) in 17000f..18000f)
    }

    @Test fun isolatorNamesTheBandsItBlends() {
        assertEquals("LOW", fxReadout(Fx.ISOLATOR, 0f, 1f).first)
        assertEquals("LO+MID", fxReadout(Fx.ISOLATOR, 0.25f, 1f).first)
        assertEquals("MID", fxReadout(Fx.ISOLATOR, 0.5f, 1f).first)
        assertEquals("HIGH", fxReadout(Fx.ISOLATOR, 1f, 1f).first)
        assertEquals("−∞ dB", fxReadout(Fx.ISOLATOR, 1f, 1f).second)
    }
}
