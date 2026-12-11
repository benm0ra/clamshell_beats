// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.groove

import com.thorbox.model.EqBandDto
import com.thorbox.model.EqDto
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TrackEqTest {
    private fun near(want: Float, got: Float, tol: Float) = assertTrue(abs(want - got) <= tol, "want $want ±$tol, got $got")
    private fun one(b: EqBand) = TrackEq().band(0) { b }

    @Test fun defaultIsFlatAndHasNoBands() {
        val e = TrackEq()
        for (f in listOf(20f, 100f, 1000f, 10000f, 20000f)) assertEquals(0f, e.responseDb(f))
        assertFalse(e.shaped); assertTrue(e.used.isEmpty()); assertEquals(0, e.freeSlot())
    }

    @Test fun shapesMatchTheEngine() {
        near(6f, one(EqBand(true, shape = EqShape.BELL, hz = 1000f, db = 6f, q = 1f)).responseDb(1000f), 0.01f)
        near(6f, one(EqBand(true, shape = EqShape.LOW_SHELF, hz = 200f, db = 6f)).responseDb(20f), 0.3f)
        near(-6f, one(EqBand(true, shape = EqShape.HIGH_SHELF, hz = 4000f, db = -6f)).responseDb(20000f), 0.5f)
        val tilt = one(EqBand(true, shape = EqShape.TILT, hz = 1000f, db = 6f))
        near(-3f, tilt.responseDb(20f), 0.4f); near(3f, tilt.responseDb(20000f), 0.6f)
        assertTrue(one(EqBand(true, shape = EqShape.NOTCH, hz = 1000f, q = 4f)).responseDb(1000f) < -40f)
        near(0f, one(EqBand(true, shape = EqShape.BAND_PASS, hz = 1000f, q = 2f)).responseDb(1000f), 0.01f)
    }

    @Test fun cutsHaveEverySlope() {
        for (s in EqBand.SLOPES) {
            val e = one(EqBand(true, shape = EqShape.LOW_CUT, hz = 1000f, slope = s))
            near(-3.01f, e.responseDb(1000f), 0.05f)
            near(-2f * s, e.responseDb(250f), 0.12f * 2f * s + 1f)
        }
        near(-48f, one(EqBand(true, shape = EqShape.HIGH_CUT, hz = 1000f, slope = 24)).responseDb(4000f), 1.5f)
    }

    @Test fun bypassedAndUnusedBandsDoNothing() {
        assertEquals(0f, one(EqBand(true, on = false, db = 9f)).responseDb(1000f))
        assertEquals(0f, one(EqBand(false, db = 9f)).responseDb(1000f))
        assertEquals(0f, one(EqBand(true, db = 9f)).copy(on = false).responseDb(1000f))
    }

    @Test fun dynamicMovementShowsOnTheCurve() {
        val e = one(EqBand(true, hz = 1000f, db = 0f, dynDb = -9f, threshDb = -30f))
        assertTrue(e.shaped)
        near(-6f, e.responseDb(1000f, dyn = floatArrayOf(-6f)), 0.01f)
        assertFalse(EqBand(true, shape = EqShape.LOW_CUT, dynDb = -6f).dynamic)
    }

    @Test fun valuesLineUpWithEngineIds() {
        val e = TrackEq(outDb = -2f).band(3) { EqBand(true, shape = EqShape.HIGH_CUT, hz = 9000f, slope = 48, q = 1.2f, dynDb = 0f, threshDb = -10f) }
        val v = e.values()
        assertEquals(2 + 8 * 8, v.size)
        assertEquals(1f, v[0]); assertEquals(-2f, v[1])
        val b3 = 2 + 3 * 8
        assertEquals(listOf(1f, EqShape.HIGH_CUT.ordinal.toFloat(), 9000f, 0f, 1.2f, 48f, 0f, -10f), v.copyOfRange(b3, b3 + 8).toList())
        assertEquals(0f, v[2])     // band 0 unused → off in the engine
    }

    @Test fun clampingPullsBackIn() {
        val c = TrackEq(outDb = 99f).band(0) { EqBand(true, hz = 1f, db = 50f, q = 0f, slope = 30, dynDb = 40f, threshDb = 9f) }.clamped().bands[0]
        assertEquals(EqBand.MIN_HZ, c.hz); assertEquals(EqBand.MAX_DB, c.db); assertEquals(EqBand.MIN_Q, c.q)
        assertEquals(24, c.slope); assertEquals(EqBand.MAX_DYN, c.dynDb); assertEquals(0f, c.threshDb)
    }

    @Test fun savesAndLoads() {
        val e = TrackEq(on = false, outDb = 1.5f)
            .band(2) { EqBand(true, false, EqShape.NOTCH, 3150f, 0f, 9f) }
            .band(6) { EqBand(true, shape = EqShape.BELL, hz = 250f, db = -3f, q = 2f, dynDb = -6f, threshDb = -28f) }
        assertEquals(e, e.toDto().toTrackEq())
        assertEquals(2, e.toDto().bands!!.size)
        // garbage in a hand-edited file is skipped or clamped
        val d = EqDto(bands = listOf(EqBandDto(9), EqBandDto(1, shape = "WOBBLE"), EqBandDto(2, hz = Float.NaN), EqBandDto(3, db = 99f)))
        val t = d.toTrackEq()
        assertEquals(listOf(3), t.used); assertEquals(EqBand.MAX_DB, t.bands[3].db)
    }

    @Test fun oldProjectsConvert() {
        val old = EqDto(hpHz = 80f, hp24 = true, lowDb = 2f, lowHz = 120f, midDb = -4f, midHz = 400f, midQ = 1.4f, highDb = 3f, lpHz = 15000f)
        val e = old.toTrackEq()
        assertEquals(listOf(0, 1, 3, 5, 7), e.used)
        assertEquals(EqShape.LOW_CUT, e.bands[0].shape); assertEquals(24, e.bands[0].slope); assertEquals(80f, e.bands[0].hz)
        assertEquals(-4f, e.bands[3].db); assertEquals(1.4f, e.bands[3].q)
        assertEquals(EqShape.HIGH_CUT, e.bands[7].shape); assertEquals(12, e.bands[7].slope)
        // a flat old EQ has no bands; a broken one falls back to flat
        assertTrue(EqDto().toTrackEq().used.isEmpty())
        assertEquals(TrackEq(), EqDto(midDb = Float.NaN).toTrackEq())
    }
}
