// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui.scenes

import com.thorbox.app.sampler.PadSlot
import com.thorbox.model.TrackKind
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SamplerScenesTest {
    private val sizes = listOf(96 to 40, 112 to 40, 64 to 40, 64 to 56, 44 to 24, 40 to 24, 28 to 24)
    private val cuts = intArrayOf(0, -1, -1, 2, -1, -1, 9, -1, 5, -1, -1, 13, 12, -1, 7, -1)

    /** A scene played by the bar above (112.5 BPM: a 16th is 4 frames at 30 Hz), or left alone. */
    private class Run(spec: SceneSpec, cols: Int = 96, rows: Int = 40, seed: Int = 5, val hz: Int = 60) {
        val scene = spec.make(cols, rows, seed); val o = TestCanvas(cols, rows); val inp = SceneInput(); var frame = 0
        init { inp.bpm = 112.5f; inp.knob[0] = 0.5f; inp.knob[1] = 0.4f; inp.knob[2] = 0.6f }
        fun step(cuts: IntArray? = null, pad: Int = -1, vel: Float = 0.9f) {
            inp.hits = 0; inp.playing = cuts != null; inp.dt = if (frame == 0) 0f else 1f / hz; inp.time = frame.toFloat() / hz
            inp.beats = frame * 7.5 / hz / 4
            val per = hz * 4 / 30
            if (cuts != null && frame % per == 0) cuts[frame / per % 16].let { if (it >= 0) hit(it, 0.9f) }
            if (pad >= 0) hit(pad, vel)
            o.clear(); scene.frame(inp, o); frame++
        }
        private fun hit(pad: Int, vel: Float) { inp.hitNote[inp.hits] = pad; inp.hitVel[inp.hits] = vel; inp.hits++ }
    }
    private fun apart(a: TestCanvas, b: TestCanvas) = a.v.indices.sumOf { abs(a.v[it] - b.v[it]).toDouble() }

    @Test fun aSamplerTrackHasAMachine() {
        assertTrue(SceneCatalog.list(TrackKind.SAMPLER).isNotEmpty())
        for (k in TrackKind.entries) for (s in SceneCatalog.list(k)) assertTrue(s.title.length <= 16, s.title)
        val all = TrackKind.entries.flatMap { SceneCatalog.list(it) }.map { it.id }
        assertEquals(all.size, all.toSet().size)                                // a saved choice names one machine only
    }

    @Test fun sameSampleSameMachineAnotherSampleAnother() {
        for (s in SAMPLER_SCENES) {
            val a = Run(s, seed = 9); val b = Run(s, seed = 9); val c = Run(s, seed = 10)
            repeat(120) { a.step(cuts); b.step(cuts); c.step(cuts) }
            assertContentEquals(a.o.v, b.o.v); assertTrue(apart(a.o, c.o) > 10)
        }
    }

    @Test fun staysFiniteAndLitAtEverySizeAndExtreme() {
        for (s in SAMPLER_SCENES) for ((c, r) in sizes) for (k in listOf(0f, 1f)) for (play in listOf(true, false)) {
            val run = Run(s, c, r, seed = c * 31 + r); run.inp.knob.fill(k)
            repeat(240) {
                run.step(if (play) cuts else null)
                val lit = run.o.v.count { it > 0.1f }; val full = run.o.v.count { it > 0.5f }
                assertTrue(lit > 60 && full < run.o.v.size * 45 / 100, "${s.id} $c x $r knobs $k: $lit lit, $full bright")
            }
            assertEquals(0, run.o.bad)
        }
    }

    @Test fun everyPadIsItsOwnPiece() {
        for (s in SAMPLER_SCENES) for ((c, r) in listOf(96 to 40, 40 to 24)) {
            fun after(pad: Int): FloatArray { val run = Run(s, c, r); repeat(90) { run.step() }; run.step(pad = pad); repeat(3) { run.step() }; return run.o.v.copyOf() }
            val quiet = after(-1); val moved = (0 until 16).map { p -> after(p).let { v -> FloatArray(v.size) { abs(v[it] - quiet[it]) } } }
            for (a in 0 until 16) {
                assertTrue(moved[a].sum() > 4f, "${s.id} pad ${a + 1}: ${moved[a].sum()}")
                for (b in 0 until a) assertTrue(moved[a].indices.sumOf { abs(moved[a][it] - moved[b][it]).toDouble() } > 0.25 * (moved[a].sum() + moved[b].sum()), "${s.id} pads ${a + 1} and ${b + 1} look alike")
            }
        }
    }

    @Test fun everyKnobAndHowHardShow() {
        for (s in SAMPLER_SCENES) {
            for (k in 0 until 4) {
                val lo = Run(s); val hi = Run(s); lo.inp.knob[k] = 0f; hi.inp.knob[k] = 1f; var d = 0.0
                repeat(240) { lo.step(cuts); hi.step(cuts); d += apart(lo.o, hi.o) }
                assertTrue(d / 240 > 3, "${s.id} knob $k: ${d / 240} a frame")
            }
            val soft = Run(s); val hard = Run(s); var d = 0.0
            for (i in 0 until 20) { soft.step(pad = if (i == 0) 6 else -1, vel = 0.25f); hard.step(pad = if (i == 0) 6 else -1, vel = 1f); d += apart(soft.o, hard.o) }
            assertTrue(d > 40, "${s.id}: soft and hard differ by $d")
        }
    }

    @Test fun slowAndFastScreensAgree() {
        for (s in SAMPLER_SCENES) {
            val a = Run(s, hz = 30); val b = Run(s, hz = 120)
            for (i in 0 until 150) {
                a.step(cuts); b.step(cuts)
                assertTrue(apart(a.o, b.o) / a.o.v.size < 0.02, "${s.id} frame $i: ${apart(a.o, b.o) / a.o.v.size} a dot")
                repeat(3) { b.step(cuts) }
            }
        }
    }

    @Test fun aPadsSettingsAreItsKnobs() {
        val k = FloatArray(4)
        SceneKnobs.sampler(PadSlot(), 0, 0.5f, k); val mid = k.copyOf()
        assertEquals(0.5f, mid[0]); assertEquals(1f, mid[2]); assertEquals(0f, mid[3])
        SceneKnobs.sampler(PadSlot(reverse = true, cutoff = 0.2f), 12, 4f, k)
        assertTrue(k[0] > mid[0] && k[1] > mid[1]); assertEquals(0.2f, k[2]); assertEquals(1f, k[3])
        SceneKnobs.sampler(PadSlot(), -36, 0f, k); assertTrue(k.all { it in 0f..1f })
    }

    @Test fun thePickersPhraseKeepsTime() {
        for (kind in listOf(TrackKind.SAMPLER, TrackKind.SYNTH, TrackKind.DRUMS)) for (fps in listOf(30, 120)) {
            val f = DemoFeed(kind) { 120f }; val inp = SceneInput(); var hits = 0
            repeat(fps * 4) { inp.dt = 1f / fps; inp.hits = 0; f.fill(inp); hits += inp.hits }         // two bars
            assertTrue(hits in (if (kind == TrackKind.DRUMS) 25..28 else 11..15), "$kind at $fps: $hits")
        }
    }
}
