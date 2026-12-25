// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.synth

import com.thorbox.model.Adsr
import com.thorbox.model.FmMod
import com.thorbox.model.SynthPatch
import com.thorbox.model.VoiceMod
import kotlin.math.PI
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The pictures' maths against numbers measured from the C++ engine (Synth.h at 48 kHz), so they can't drift apart unseen. */
class WaveMathTest {
    private fun near(want: Float, got: Float, by: Float, what: String = "") = assertTrue(abs(want - got) <= by, "$what: wanted $want, got $got")

    /** kind,cutoff,reso,hz,dB: sines through synth::Svf. */
    private val filter = """
        0,300,0.0,100,-0.91 0,300,0.0,300,-6.02 0,300,0.0,1000,-21.68 0,300,0.0,5000,-49.54 0,300,0.6,100,0.63 0,300,0.6,300,1.68
        0,300,0.6,1000,-20.43 0,300,0.6,5000,-49.49 0,2000,0.0,100,-0.02 0,2000,0.0,300,-0.19 0,2000,0.0,1000,-1.92 0,2000,0.0,5000,-17.67
        0,2000,0.0,14000,-39.91 0,2000,0.6,100,0.01 0,2000,0.6,300,0.13 0,2000,0.6,1000,1.34 0,2000,0.6,5000,-15.61 0,2000,0.6,14000,-39.77
        1,300,0.0,100,-0.97 1,300,0.0,300,-9.03 1,300,0.0,1000,-42.66 1,300,0.6,100,0.57 1,300,0.6,300,-1.33 1,300,0.6,1000,-41.40
        1,2000,0.0,100,-0.02 1,2000,0.0,300,-0.19 1,2000,0.0,1000,-2.18 1,2000,0.0,5000,-34.22 1,2000,0.6,100,0.01 1,2000,0.6,300,0.13
        1,2000,0.6,1000,1.08 1,2000,0.6,5000,-32.16 2,300,0.0,100,-20.00 2,300,0.0,300,-6.02 2,300,0.0,1000,-0.75 2,300,0.0,5000,-0.03
        2,300,0.0,14000,-0.00 2,300,0.6,100,-18.46 2,300,0.6,300,1.68 2,300,0.6,1000,0.51 2,300,0.6,5000,0.02 2,300,0.6,14000,0.00
        2,2000,0.0,100,-52.16 2,2000,0.0,300,-33.24 2,2000,0.0,1000,-14.04 2,2000,0.0,5000,-1.22 2,2000,0.0,14000,-0.09 2,2000,0.6,100,-52.13
        2,2000,0.6,300,-32.93 2,2000,0.6,1000,-10.77 2,2000,0.6,5000,0.84 2,2000,0.6,14000,0.06 3,300,0.0,100,-4.44 3,300,0.0,300,-0.00
        3,300,0.0,1000,-5.19 3,300,0.0,5000,-18.76 3,300,0.0,14000,-30.42 3,300,0.6,100,-10.60 3,300,0.6,300,0.00 3,300,0.6,1000,-11.64
        3,300,0.6,5000,-26.42 3,300,0.6,14000,-38.12 3,2000,0.0,100,-20.07 3,2000,0.0,300,-10.70 3,2000,0.0,1000,-1.96 3,2000,0.0,5000,-3.42
        3,2000,0.0,14000,-13.98 3,2000,0.6,100,-27.74 3,2000,0.6,300,-18.08 3,2000,0.6,1000,-6.40 3,2000,0.6,5000,-9.07 3,2000,0.6,14000,-21.53
        4,300,0.0,100,-1.94 4,300,0.0,1000,-1.56 4,300,0.0,5000,-0.06 4,300,0.0,14000,-0.00 4,300,0.6,100,-0.40 4,300,0.6,1000,-0.31
        4,300,0.6,5000,-0.01 4,300,0.6,14000,-0.00 4,2000,0.0,100,-0.04 4,2000,0.0,300,-0.39 4,2000,0.0,1000,-4.40 4,2000,0.0,5000,-2.63
        4,2000,0.0,14000,-0.18 4,2000,0.6,100,-0.01 4,2000,0.6,300,-0.07 4,2000,0.6,1000,-1.13 4,2000,0.6,5000,-0.57 4,2000,0.6,14000,-0.03
    """

    @Test fun filterCurveIsTheEnginesFilter() {
        val rows = filter.trim().split(Regex("\\s+"))
        assertTrue(rows.size > 60)
        for (r in rows) {
            val (k, fc, res, hz, db) = r.split(',')
            near(db.toFloat(), WaveMath.filterDb(k.toInt(), hz.toFloat(), fc.toFloat(), res.toFloat()), 0.15f, r)
        }
    }

    @Test fun envelopeIsTheEnginesEnvelope() {
        near(0.6909f, WaveMath.attackLevel(50f, 100f), 0.003f); near(0.9562f, WaveMath.attackLevel(90f, 100f), 0.003f)
        near(0.5576f, WaveMath.fallLevel(100f, 400f, 1f, 0.3f), 0.003f); near(0.3128f, WaveMath.fallLevel(400f, 400f, 1f, 0.3f), 0.003f)
        near(0.1121f, WaveMath.fallLevel(50f, 200f, 0.3047f, 0f), 0.003f); near(0.0056f, WaveMath.fallLevel(200f, 200f, 0.3047f, 0f), 0.003f)
    }

    @Test fun envelopePictureHasNoJumpsAndTheNoteRidesIt() {
        val e = Adsr(attackMs = 40f, decayMs = 900f, sustain = 0.6f, releaseMs = 300f)
        val s = FloatArray(4).also { WaveMath.envSpans(e, it) }
        near(1f, s.sum(), 1e-4f)
        var last = WaveMath.envAt(e, s, 0f)
        for (i in 1..2000) { val v = WaveMath.envAt(e, s, i / 2000f); assertTrue(abs(v - last) < 0.03f, "jump at $i"); last = v }
        // the engine's stage and time give a place on the curve whose height is the level there
        val x = WaveMath.envX(e, s, 2, 0.3f)
        near(WaveMath.fallLevel(300f, 900f, 1f, 0.6f), WaveMath.envAt(e, s, x), 0.01f)
        assertTrue(WaveMath.envX(e, s, 3, 100f) <= s[0] + s[1] + s[2] + 1e-4f, "a held note stays on the plateau")
    }

    @Test fun driveIsTheEnginesClip() {
        near(0.2922f, WaveMath.drive(0.25f, 0f), 1e-3f); near(0.8541f, WaveMath.drive(1f, 0f), 1e-3f)
        near(0.4745f, WaveMath.drive(0.25f, 0.5f), 1e-3f); near(0.5556f, WaveMath.drive(1f, 0.5f), 1e-3f); near(0.3846f, WaveMath.drive(1f, 1f), 1e-3f)
    }

    @Test fun harmonicsOfASawFallAsOneOverN() {
        val h = Harmonics()
        h.analyze(FloatArray(1024) { i -> val t = (2f * i / 1024f) % 1f; 2f * t - 1f })        // two cycles
        for (n in 1..12) near(2f / (PI.toFloat() * n), h.amp[2 * n], 0.01f, "harmonic $n")
        for (n in 0..11) assertTrue(h.amp[2 * n + 1] < 0.002f, "nothing between them")
        assertEquals(0f, h.amp[0], "the average isn't a harmonic")
    }

    @Test fun lfoShapesAndHowMuchOfThemIsShown() {
        near(1f, WaveMath.lfo(0, 0.25f), 1e-3f); near(1f, WaveMath.lfo(1, 0.5f), 1e-3f); near(-1f, WaveMath.lfo(2, 3f), 1e-3f); assertEquals(-1f, WaveMath.lfo(3, 0.75f))
        assertEquals(WaveMath.lfo(4, 2.1f), WaveMath.lfo(4, 2.9f), "sample and hold holds")
        for (i in 0..50) assertTrue(abs(WaveMath.lfo(4, i.toFloat())) <= 1.001f)
        assertEquals(4, WaveMath.lfoBeats(1f, 90f)); assertEquals(1, WaveMath.lfoBeats(8f, 90f))
    }

    @Test fun namesAndPlaces() {
        assertEquals("C3", WaveMath.noteName(48)); assertEquals("A4", WaveMath.noteName(69)); assertEquals("B-1", WaveMath.noteName(11))
        near(0f, WaveMath.freqX(20f), 1e-5f); near(1f, WaveMath.freqX(20000f), 1e-5f); near(500f, WaveMath.xFreq(WaveMath.freqX(500f)), 0.1f)
        assertEquals(1f, WaveMath.levelHeight(0.5f)); assertTrue(WaveMath.levelHeight(0.02f) < WaveMath.levelHeight(0.1f)); near(0.5f, WaveMath.levelHeight(0f), 1e-4f)
        near(-18f, WaveMath.unisonCents(0, 3, 0.5f), 1e-3f); assertEquals(0f, WaveMath.unisonCents(0, 1, 1f)); near(0.5f, WaveMath.unisonPan(2, 3, 0.5f), 1e-4f)
        near(1f, WaveMath.drawbar(0f, 0), 1e-4f); near(0f, WaveMath.drawbar(0f, 3), 1e-4f); near(1f, WaveMath.drawbar(1f, 8), 1e-4f)
    }

    private fun params(p: SynthPatch) = FloatArray(SynthId.COUNT).also { SynthParams.toEngine(p, it) }

    @Test fun aTurnedKnobLightsItsPartAndSaysItsName() {
        val p = SynthPatch()
        fun part(q: SynthPatch) = WaveChange.between(params(p), params(q))
        assertEquals(WavePart.NONE, part(p))
        assertEquals(WavePart.FILTER, part(p.copy(cutoffHz = 400f))); assertEquals(WavePart.SOURCE, part(p.copy(oscMix = 0.9f)))
        assertEquals(WavePart.MOTION, part(p.copy(voice = VoiceMod(unison = 3)))); assertEquals(WavePart.LEVEL, part(p.copy(ampEnv = p.ampEnv.copy(attackMs = 90f))))
        assertEquals(WavePart.SOUND, part(p.copy(cutoffHz = 400f, oscMix = 0.9f)), "several at once: another sound")
        assertEquals("CUTOFF" to "400", WaveChange.knob(p, p.copy(cutoffHz = 400f)))
        assertEquals("DRIVE", WaveChange.knob(p, p.copy(voice = VoiceMod(drive = 0.5f)))?.first, "a knob on two pages is one knob")
        assertNull(WaveChange.knob(p, p.copy(cutoffHz = 400f, oscMix = 0.9f)))
        assertNull(WaveChange.knob(p, p.copy(fm = FmMod(on = true))), "another engine isn't a knob")
        assertNull(WaveChange.knob(p, p.copy(name = "OTHER", cutoffHz = 400f)), "another sound isn't a knob")
        assertEquals("CUTOFF", WaveChange.knob(p, p.copy(name = p.name + "*", cutoffHz = 400f))?.first, "an edited name is the same sound")
    }
}
