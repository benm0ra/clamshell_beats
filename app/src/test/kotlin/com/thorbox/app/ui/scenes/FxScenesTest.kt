// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui.scenes

import com.thorbox.app.groove.FX_INFO
import com.thorbox.app.groove.SLICE_PATTERNS
import com.thorbox.app.groove.echoMs
import com.thorbox.app.groove.looperMs
import com.thorbox.app.groove.looperSpeed
import com.thorbox.app.groove.reverbDecaySec
import com.thorbox.app.groove.slicerPattern
import com.thorbox.app.groove.tapeStopSec
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FxScenesTest {
    private class Grid(override val cols: Int, override val rows: Int) : SceneCanvas {
        val v = FloatArray(cols * rows); val slots = IntArray(cols * rows)
        fun clear() { v.fill(0f); slots.fill(0) }
        override fun dot(c: Int, r: Int, v: Float, slot: Int) {
            assertTrue(v.isFinite() && slot in 0..4, "bad light $v in slot $slot")
            assertTrue(abs(c) < 4000 && abs(r) < 4000, "far off the grid: $c,$r")
            if (c !in 0 until cols || r !in 0 until rows || v <= 0f) return
            val i = r * cols + c; if (v >= this.v[i]) { this.v[i] = minOf(1f, v); slots[i] = slot }
        }
        override fun point(x: Float, y: Float, v: Float, slot: Int) {
            assertTrue(x.isFinite() && y.isFinite(), "point at $x,$y")
            dot(kotlin.math.floor(x + 0.5f).toInt(), kotlin.math.floor(y + 0.5f).toInt(), v, slot)
        }
    }

    /** Run a scene: off for a moment, then on at x, y. [each] sees the seconds since it was switched on. */
    private fun run(sc: Scene, x: Float, y: Float, sec: Float, hz: Int = 60, bpm: Float = 90f, cols: Int = 50, rows: Int = 20, playing: Boolean = true, each: (Double, Grid) -> Unit = { _, _ -> }): Grid {
        val g = Grid(cols, rows); val i = SceneInput(); i.bpm = bpm; i.playing = playing; i.x = x; i.y = y; i.dt = 1f / hz
        val pre = hz / 5; val n = (sec * hz + 0.5f).toInt()
        for (k in 0 until pre + n) {
            i.on = k >= pre; i.time += i.dt; i.beats = (k - pre + 1).toDouble() / hz * bpm / 60.0 + 4.0       // switched on at the top of a beat
            g.clear(); sc.frame(i, g)
            if (k >= pre) each((k - pre + 1).toDouble() / hz, g)
        }
        return g
    }
    private fun still(spec: SceneSpec, x: Float, y: Float, on: Boolean): Grid {
        val g = Grid(50, 20); val i = SceneInput(); i.dt = 0f; i.x = x; i.y = y; i.on = on; i.bpm = 120f
        spec.make(50, 20, 5).frame(i, g); return g
    }
    private fun differs(a: Grid, b: Grid): Float { var d = 0f; var s = 0f; for (k in a.v.indices) { d += abs(a.v[k] - b.v[k]); s += maxOf(a.v[k], b.v[k]) }; return d / s }

    @Test fun oneScenePerEffectWithItsName() {
        assertEquals(FX_INFO.values.map { it.name }.toSet(), FX_SCENES.map { it.id }.toSet())
        assertEquals(12, FX_SCENES.size)
    }

    @Test fun sameSeedSameMachine() = FX_SCENES.forEach { s ->
        val a = run(s.make(50, 20, 9), 0.7f, 0.6f, 3f); val b = run(s.make(50, 20, 9), 0.7f, 0.6f, 3f)
        assertContentEquals(a.v, b.v, s.id); assertContentEquals(a.slots, b.slots, s.id)
    }

    @Test fun everySizeAndEveryCornerStaysOnTheGrid() {
        for (s in FX_SCENES) for ((c, r) in listOf(24 to 16, 40 to 16, 40 to 24, 88 to 26, 96 to 40, 110 to 60)) for (x in listOf(0f, 0.5f, 1f)) for (y in listOf(0f, 1f)) {
            val g = run(s.make(c, r, 3), x, y, 1.5f, cols = c, rows = r, bpm = 140f)
            assertTrue(g.v.count { it > 0.2f } > 12, "${s.id} is empty at ${c}x$r x=$x y=$y")
        }
    }

    @Test fun xAndYBothShow() = FX_SCENES.forEach { s ->
        fun at(x: Float, y: Float) = run(s.make(50, 20, 4), x, y, 1.1f)
        assertTrue(differs(at(0.15f, 0.5f), at(0.9f, 0.5f)) > 0.12f, "${s.id}: X doesn't show")
        // TAPE STOP's time and RESONATOR's ring are only visible while it happens: look early
        fun early(y: Float) = run(s.make(50, 20, 4), 0.2f, y, 0.3f)
        assertTrue(maxOf(differs(at(0.4f, 0.05f), at(0.4f, 0.95f)), differs(early(0.05f), early(0.95f))) > 0.08f, "${s.id}: Y doesn't show")
    }

    @Test fun offIsStillAndDim() = FX_SCENES.forEach { s ->
        val a = still(s, 0.5f, 0.5f, false)
        assertContentEquals(a.v, still(s, 0.5f, 0.5f, false).v, s.id)
        assertTrue(a.v.max() <= FxScene.QUIET + 1e-4f, "${s.id} is too bright when off")
        assertTrue(a.v.count { it > 0.1f } > 20, "${s.id} has no still pose")
    }

    @Test fun theStillPoseFollowsXAndY() = FX_SCENES.forEach { s ->
        assertTrue(differs(still(s, 0.2f, 0.5f, true), still(s, 0.9f, 0.5f, true)) > 0.08f, "${s.id}: X in the still pose")
        assertTrue(differs(still(s, 0.2f, 0.5f, true), still(s, 0.2f, 0.5f, false)) > 0.3f, "${s.id}: on and off look alike")
    }

    /** WCAG's large flash: a quarter of the picture brightening together. None of them comes near it, at any setting. */
    @Test fun neverFlashesTheWholeField() = FX_SCENES.forEach { s ->
        for ((x, y) in listOf(0f to 1f, 1f to 1f, 0.7f to 0.9f, 1f to 0f)) {
            var prev: FloatArray? = null; var frame = 0
            run(s.make(50, 20, 6), x, y, 4f, bpm = 140f) { t, g ->
                if (t > 0.4 && frame++ % 6 == 0) { val p = prev; if (p != null) { var up = 0; for (k in p.indices) if (g.v[k] - p[k] > 0.4f) up++; assertTrue(up < g.v.size / 4, "${s.id} flashes $up cells at $x,$y") }; prev = g.v.copyOf() }
            }
        }
    }

    // ------------------------------------------------ the engine's own numbers

    @Test fun echoBouncesAtTheDelayTime() {
        for (bpm in listOf(90f, 140f)) for (hz in listOf(30, 60, 120)) for (x in listOf(0.05f, 0.36f, 0.65f, 0.95f)) {
            val sc = StairScene(50, 20, 1); val d = echoMs(x, bpm) / 1000.0; var seen = 0
            run(sc, x, 0.6f, 1.9f * 60f / bpm, hz, bpm) { t, _ ->                          // the first ball only (the next is thrown after 2 beats)
                while (seen < sc.landings) { seen++; assertTrue(abs(t - seen * d) <= 1.0 / hz + 1e-3, "bounce $seen at $t, repeat at ${seen * d} (x=$x, $bpm BPM, $hz Hz)") }
            }
            val expect = (1.9f * 60f / bpm / d - 0.05).toInt()
            assertTrue(seen >= minOf(expect, 5), "only $seen of $expect bounces (x=$x, $bpm BPM)")
        }
        assertEquals(1.05f, StairScene(50, 20, 1).feedback(1f), 1e-4f)
    }

    @Test fun echoRingsOutAfterRelease() {
        val sc = StairScene(50, 20, 1); run(sc, 0.3f, 1f, 2f)
        assertTrue(sc.ringing)
        val i = SceneInput(); i.dt = 1f / 60f; i.on = false; i.x = 0.3f; i.y = 1f; val g = Grid(50, 20)
        for (k in 0 until 60 * 8) { g.clear(); sc.frame(i, g) }
        assertTrue(!sc.ringing, "runaway feedback must die once it's let go")
    }

    @Test fun oneLapIsOneLoop() {
        for (bpm in listOf(90f, 140f)) for (hz in listOf(30, 120)) for (x in listOf(0.05f, 0.5f, 0.95f)) for (y in listOf(0.1f, 0.5f, 1f)) {
            val sc = TrainScene(50, 20, 1); run(sc, x, y, 3f, hz, bpm)
            assertEquals(3000.0 / looperMs(x, bpm) * looperSpeed(y), sc.laps, 0.01, "x=$x y=$y $bpm BPM")
        }
    }

    @Test fun theBladeCutsTheRealPattern() {
        assertContentEquals(SLICE_PATTERNS, SLICES)
        val sc = DeliScene(50, 20, 1)
        for (x in listOf(0f, 0.2f, 0.4f, 0.6f, 0.9f)) for (y in listOf(0f, 0.5f, 1f)) for (step in 0 until 32) {
            val open = (SLICE_PATTERNS[slicerPattern(x)] shr (step % 16)) and 1 == 1; val duty = 0.15 + 0.8 * y
            assertEquals(open, sc.open(step + 0.01, x, y)); assertEquals(open, sc.open(step + duty - 0.01, x, y)); assertEquals(false, sc.open(step + duty + 0.01, x, y))
        }
    }

    @Test fun theTreadmillStopsWhenTheTapeDoes() {
        for (bpm in listOf(90f, 140f)) for (hz in listOf(30, 120)) for (y in listOf(0.3f, 0.7f, 1f)) {
            val sc = TreadmillScene(50, 20, 1); val stop = tapeStopSec(y); var at = -1.0
            run(sc, 0.2f, y, stop + 0.3f, hz, bpm) { t, _ -> if (at < 0 && sc.speed <= 1e-6) at = t }
            assertTrue(abs(at - stop) <= 1.0 / hz + 0.005, "stopped at $at, tape stops at $stop")
        }
        // backspin: flat out backwards in a quarter of the time, and silent when the time is up
        val sc = TreadmillScene(50, 20, 1); val time = tapeStopSec(0.8f); var full = -1.0; var gone = -1.0
        run(sc, 0.8f, 0.8f, time + 0.3f, 120) { t, _ -> if (full < 0 && sc.speed <= -3 + 1e-6) full = t; if (gone < 0 && sc.left <= 1e-5f) gone = t }
        assertEquals(time * 0.25, full, 0.02); assertEquals(time.toDouble(), gone, 0.02)
    }

    @Test fun theOtherNumbersAreTheEnginesToo() {
        for (x in listOf(0f, 0.3f, 0.7f, 1f)) assertEquals(reverbDecaySec(x), ClapScene(50, 20, 1).decay(x), 0.01f)
        val f = ForkScene(60, 20, 1)
        assertEquals(f.length(0f) / 2f, f.length(0.5f), 1e-3f)                             // two octaves up is half as long
        assertTrue(f.ring(0f, 1f) > f.ring(1f, 1f) && f.ring(0.5f, 1f) > 10 * f.ring(0.5f, 0f))
        val p = PressScene(50, 20, 1)
        assertEquals(1f, p.cut(0, 0f, 1f)); assertEquals(0f, p.cut(1, 0f, 1f)); assertEquals(1f, p.cut(1, 0.5f, 0.9f)); assertEquals(0.5f, p.cut(2, 0.75f, 1f), 1e-4f)
        val s = SubmarineScene(50, 20, 1)
        assertTrue(s.level(0f) > s.level(0.25f) && s.level(0.25f) > s.level(0.5f) && s.level(0.5f) > s.level(1f))
        val o = PhotoScene(50, 20, 1); assertEquals(1, o.shades(1f)); assertEquals(1, o.block(0f)); assertTrue(o.block(1f) > o.block(0.6f) && o.shades(0f) > o.shades(0.5f))
        // SCATTER: about as many slices touched as the depth says, the beats spared half the time
        val g = FrogScene(50, 20, 1); val n = (0 until 400).sumOf { k -> val i = SceneInput(); i.dt = 0.01f; i.on = k % 2 == 1; i.x = 0.2f; i.y = 1f; g.frame(i, Grid(50, 20)); (0 until 16).count { g.action(it, 0.2f, 1f) != 0 } }
        assertEquals(0.95f * (0.75f + 0.25f * 0.5f), n / (400f * 16f), 0.06f)
    }

    @Test fun anyFrameRateGivesTheSamePicture() = FX_SCENES.forEach { s ->
        val a = run(s.make(50, 20, 8), 0.3f, 0.7f, 2f, 30); val b = run(s.make(50, 20, 8), 0.3f, 0.7f, 2f, 120)
        val d = differs(a, b); assertTrue(d < 0.3f, "${s.id}: 30 and 120 Hz differ by $d")
    }

    @Test fun stoppedItRunsOnAtTheTempo() {
        val sc = StairScene(50, 20, 1); run(sc, 0.36f, 0.6f, 1.2f, playing = false)        // the engine's effects free-run too
        assertTrue(sc.landings in 3..4, "${sc.landings}")
    }
}
