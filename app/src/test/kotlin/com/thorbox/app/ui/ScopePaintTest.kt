// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import com.thorbox.app.synth.Harmonics
import com.thorbox.app.synth.SynthParams
import com.thorbox.app.synth.WaveMath
import com.thorbox.app.ui.phosphor.DotSink
import com.thorbox.model.FactoryPresets
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The synth's pictures, drawn onto a plain array and looked at. */
class ScopePaintTest {
    private class Sheet(override val cols: Int, override val rows: Int) : DotSink {
        val v = FloatArray(cols * rows); val slot = IntArray(cols * rows)
        override fun lift(c: Int, r: Int, v: Float, colorSlot: Int) {
            assertTrue(!v.isNaN() && colorSlot in 0..7, "a dot of $v in slot $colorSlot")
            if (c in 0 until cols && r in 0 until rows && v > this.v[r * cols + c]) { this.v[r * cols + c] = v; slot[r * cols + c] = colorSlot }
        }
        fun at(c: Int, r: Int) = v[r * cols + c]
        fun lit(min: Float = 0.6f) = v.count { it >= min }
        /** The brightest row of a column. */
        fun top(c: Int): Int = (0 until rows).maxByOrNull { at(c, it) }!!
    }
    private fun wave(f: (Float) -> Float) = FloatArray(1024) { f((2f * it / 1024f) % 1f) }
    private val sine = wave { sin(2f * PI.toFloat() * it) }
    private val saw = wave { 2f * it - 1f }

    @Test fun waveDrawsTwoCyclesWhereTheyAre() {
        val s = Sheet(120, 41)
        s.paintWave(sine, sine, 2f, 1f, 1f)
        for (c in listOf(15, 75)) assertTrue(s.top(c) <= 3, "peak at column $c is row ${s.top(c)}")
        for (c in listOf(45, 105)) assertTrue(s.top(c) >= 37, "trough at column $c is row ${s.top(c)}")
        val half = Sheet(120, 41); half.paintWave(sine, sine, 2f, 0.5f, 1f)
        assertTrue(half.top(15) in 9..12, "half the level is half as tall: ${half.top(15)}")
    }

    @Test fun theOscillatorsShowBehindWhatTheFilterLeft() {
        val s = Sheet(120, 41)
        s.paintWave(saw, FloatArray(1024), 2f, 1f, 1f)            // the filter took everything
        assertTrue(s.at(55, 5) + s.at(56, 5) + s.at(57, 5) + s.at(54, 5) > 0.3f, "the saw's top is still there as a ghost")
        assertTrue(s.at(30, 20) >= 0.9f, "the output is the flat line")
        val hot = Sheet(120, 41); hot.paintWave(saw, FloatArray(1024), 2f, 1f, 1f, hotPre = 1f)
        assertTrue(hot.lit(0.8f) > s.lit(0.8f) + 50, "turning an oscillator knob lights the ghost")
    }

    @Test fun aSawsCliffIsAnUnbrokenLine() {
        val s = Sheet(120, 41); s.paintWave(FloatArray(1024), saw, 2f, 1f, 1f)
        val cliff = (57..62).maxOf { c -> (2 until 39).count { r -> s.at(c, r) > 0.7f } }
        assertTrue(cliff >= 35, "$cliff rows")
    }

    @Test fun spectrumPutsHarmonicsAtTheirPitchUnderTheCurve() {
        val pre = Harmonics().also { it.analyze(saw) }; val post = Harmonics().also { it.analyze(sine) }
        val s = Sheet(200, 50)
        s.paintSpectrum(pre, post, 200f, 2f, pre.amp[2], 1f, 1, 1000f, 0f)
        val c1 = (WaveMath.freqX(200f) * 199).roundToInt()
        assertTrue(s.at(c1, 40) > 0.5f && s.at(c1, 20) > 0.5f, "the fundamental is a tall column")
        val c4 = (WaveMath.freqX(800f) * 199).roundToInt()
        assertTrue(s.at(c4, 47) < 0.5f, "the 4th harmonic was filtered away")
        val curve = (0 until 50).filter { s.at(10, it) > 0.8f && s.slot[it * 200 + 10] == IceSlot.HOT }
        assertTrue(curve.any { abs(it - 8) <= 1 }, "0 dB line at the top: $curve")
        assertTrue((0 until 50).none { s.at(190, it) > 0.8f }, "24 dB down each octave: gone by 14 kHz")
    }

    @Test fun shapeHidesWhatIsBehindAHill() {
        class Cloud : DotCloud { val y = ArrayList<Float>(); val size = ArrayList<Int>(); override fun dot(x: Float, y: Float, size: Int, slot: Int) { assertTrue(slot in 1..7 && size in 0 until LandPaint.SIZES && !x.isNaN()); this.y += y; this.size += size } }
        val flat = Cloud(); LandPaint().paint(800f, 300f, 32, 0f, 1f, 1, flat) { FloatArray(128) }
        assertEquals(32 * 128, flat.y.size, "a flat field shows every line")
        assertTrue(flat.y.all { it in 0f..300f })
        val hill = Cloud(); LandPaint().paint(800f, 300f, 32, 0f, 1f, 1, hill) { k -> FloatArray(128) { if (k == 0) 1f else 0f } }
        assertTrue(hill.y.size < flat.y.size - 400, "a loud newest line covers the ones just behind it: ${hill.y.size}")
        val gone = Cloud(); LandPaint().paint(800f, 300f, 32, 0.5f, 1f, 1, gone) { null }
        assertTrue(gone.y.size > 0, "silence is a flat field, not an empty one")
    }

    @Test fun everyPageDrawsSomethingAtEverySizeForEverySound() {
        val spans = FloatArray(4)
        for ((c, r) in listOf(8 to 4, 40 to 12, 90 to 30, 320 to 60)) for (p in FactoryPresets.synth.map { it.patch }.filterIndexed { i, _ -> i % 5 == 0 }) {
            fun page(name: String, paint: DotSink.() -> Unit) { val s = Sheet(c, r); s.paint(); assertTrue(s.v.any { it > 0.3f }, "$name is empty at $c x $r for ${p.name}") }
            page("osc") { paintOsc(p, 0.3f) }; page("fm") { paintFm(p, 1f) }
            page("drawbars") { paintDrawbars(p.keys.tone, 0.5f) }; page("ring") { paintRing(p.keys.tone, 2f, 0.1f, 3f, 0.2f) }
            page("filter") { paintFilter(p.voice.filterType, p.resonance, p.cutoffHz, max(20f, p.cutoffHz / 2f), p.cutoffHz, 1f) }
            WaveMath.envSpans(p.ampEnv, spans); page("env") { paintEnv(p.ampEnv, spans, 2, 0.1f, 0.7f) }
            page("lfo") { paintLfo(p.lfo.shape.ordinal, p.lfo.depth, p.lfo.rateHz * 2f, 4, 0.4f) }
            page("pitch") { paintPitch(p.voice.pitchEnvSemis, p.voice.pitchEnvDecayMs, 200f, p.osc1.octave, p.osc2.octave, 20f) }
            page("tone") { paintTone(p.fm.tone, p.fm.sustain, p.fm.decayMs, 500f, 20f) }; page("trem") { paintTrem(p.keys.model, p.keys.trem, p.keys.tremHz, 0.2f) }
            page("voice") { paintVoice(p, 3, 0.5f, 1f) }; page("wide") { paintWide(p, 0.5f, 1f) }; page("tape") { paintTape(p, 1f) }; page("vox") { paintVox(p, 0.5f, 1f) }
            page("wave") { paintWave(saw, sine, 2f, 1f, 0.3f) }
        }
        assertTrue(SynthParams.pages.isNotEmpty())
    }
}
