// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui.scenes

import com.thorbox.model.FmMod
import com.thorbox.model.KeysMod
import com.thorbox.model.NoteEvent
import com.thorbox.model.SceneChoice
import com.thorbox.model.SynthPatch
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A plain grid that notices anything a scene should never draw. */
internal class TestCanvas(override val cols: Int, override val rows: Int) : SceneCanvas {
    val v = FloatArray(cols * rows); val s = IntArray(cols * rows); var bad = 0
    fun clear() { v.fill(0f); s.fill(0) }
    override fun dot(c: Int, r: Int, v: Float, slot: Int) {
        if (!v.isFinite() || slot !in 0..4) bad++
        if (c < 0 || r < 0 || c >= cols || r >= rows || !(v > 0f)) return
        val i = r * cols + c; if (v >= this.v[i]) { this.v[i] = minOf(1f, v); s[i] = slot }
    }
    override fun point(x: Float, y: Float, v: Float, slot: Int) {
        if (!x.isFinite() || !y.isFinite()) { bad++; return }
        val c = kotlin.math.floor(x).toInt(); val r = kotlin.math.floor(y).toInt(); val fx = x - c; val fy = y - r
        dot(c, r, v * (1 - fx) * (1 - fy), slot); dot(c + 1, r, v * fx * (1 - fy), slot); dot(c, r + 1, v * (1 - fx) * fy, slot); dot(c + 1, r + 1, v * fx * fy, slot)
    }
}

class SceneTest {
    private val sizes = listOf(96 to 40, 112 to 40, 64 to 40, 64 to 56, 40 to 24, 28 to 24, 44 to 24)

    /** [seconds] of a four-note chord every two beats at 90 BPM (or silence), at [fps]; returns the last picture. */
    private fun play(spec: SceneSpec, seconds: Float, fps: Int = 60, cols: Int = 96, rows: Int = 40, seed: Int = 7, notes: Boolean = true,
                     knobs: FloatArray = floatArrayOf(0.6f, 0.3f, 0.5f, 0.4f), chord: IntArray = intArrayOf(48, 55, 60, 63), each: (TestCanvas) -> Unit = {}): TestCanvas {
        val scene = spec.make(cols, rows, seed); val o = TestCanvas(cols, rows); val inp = SceneInput()
        val frames = (seconds * fps).toInt(); val every = fps * 4 / 3
        for (i in 0 until frames) {
            inp.dt = 1f / fps; inp.time = (i + 1f) / fps; inp.beats = inp.time * 1.5; inp.playing = notes; inp.hits = 0
            if (notes && i % every == 0) for (n in chord) { inp.hitNote[inp.hits] = n; inp.hitVel[inp.hits] = 0.85f; inp.hits++ }
            inp.held = if (notes) 4 else 0; inp.level = if (notes) 0.7f else 0f
            for (k in 0 until 4) inp.knob[k] = knobs[k]
            o.clear(); scene.frame(inp, o); each(o)
        }
        return o
    }
    private fun apart(a: TestCanvas, b: TestCanvas): Float { var d = 0f; for (i in a.v.indices) d += abs(a.v[i] - b.v[i]) + (if (a.s[i] != b.s[i]) 0.5f * minOf(a.v[i], b.v[i]) else 0f); return d }

    @Test fun sixScenesWithTheirOwnNames() {
        assertTrue(SYNTH_SCENES.size >= 6)
        assertEquals(SYNTH_SCENES.size, SYNTH_SCENES.map { it.id }.toSet().size)
        for (s in SYNTH_SCENES) assertTrue(s.title.length <= 16, s.title)
    }

    @Test fun sameSeedSameMachineAnotherSeedAnother() {
        for (s in SYNTH_SCENES) {
            assertContentEquals(play(s, 5f).v, play(s, 5f).v, s.id)
            assertTrue(apart(play(s, 2f, seed = 7), play(s, 2f, seed = 99)) > 10f, s.id)
        }
    }

    @Test fun staysFiniteAndLitAtEverySizeAndExtreme() {
        for (s in SYNTH_SCENES) for ((c, r) in sizes) for (k in listOf(0f, 1f)) for (notes in listOf(true, false)) for (fps in listOf(20, 60)) {
            val o = play(s, 5f, fps, c, r, seed = c * 31 + r, notes = notes, knobs = FloatArray(4) { k }, chord = intArrayOf(0, 36, 84, 127)) {
                val lit = it.v.count { x -> x > 0.1f }
                assertTrue(lit in 20..it.v.size * 6 / 10, "${s.id} $c x $r knobs $k: $lit lit")
            }
            assertEquals(0, o.bad, "${s.id} $c x $r")
        }
    }

    @Test fun everyKnobShows() {
        val mid = floatArrayOf(0.5f, 0.5f, 0.5f, 0.5f)
        for (s in SYNTH_SCENES) for (k in 0 until 4) {
            var most = 0f
            for (t in listOf(1.5f, 2.6f, 3.4f)) most = maxOf(most, apart(
                play(s, t, knobs = mid.copyOf().also { it[k] = 0.05f }), play(s, t, knobs = mid.copyOf().also { it[k] = 0.95f })))
            assertTrue(most > 12f, "${s.id} knob $k: $most")
        }
    }

    @Test fun aNoteIsSeenAtOnce() {
        for (s in SYNTH_SCENES) for ((c, r) in listOf(96 to 40, 40 to 24)) {
            // the same machine, with and without a note in the last tenth of a second
            fun run(note: Boolean): TestCanvas {
                val scene = s.make(c, r, 5); val o = TestCanvas(c, r); val inp = SceneInput(); inp.dt = 1f / 60f
                for (i in 0 until 186) {
                    inp.time += inp.dt; inp.hits = 0
                    if (note && i == 180) { inp.hits = 1; inp.hitNote[0] = 60; inp.hitVel[0] = 0.9f }
                    if (note && i >= 180) { inp.held = 1; inp.level = 0.9f }
                    o.clear(); scene.frame(inp, o)
                }
                return o
            }
            assertTrue(apart(run(true), run(false)) > 6f, "${s.id} $c x $r")
        }
    }

    @Test fun thirtyAndHundredTwentyFramesASecondAgree() {
        for (s in SYNTH_SCENES) {
            val a = play(s, 4f, fps = 30); val b = play(s, 4f, fps = 120)
            val lit = b.v.sum()
            assertTrue(apart(a, b) < lit * 0.35f, "${s.id}: ${apart(a, b)} of $lit")
        }
    }

    // ---- the catalogue ----

    @Test fun aSoundKeepsItsScene() {
        val fits = synthFits(SynthPatch())
        val a = SceneCatalog.choose(SYNTH_SCENES, fits, "WARM PAD", null)!!
        val b = SceneCatalog.choose(SYNTH_SCENES, fits, "warm pad*", null)!!
        assertEquals(a.spec.id, b.spec.id); assertEquals(a.seed, b.seed)
        assertTrue(a.spec.id in fits)
        assertNotEquals(a.seed, SceneCatalog.choose(SYNTH_SCENES, fits, "WARM PAD 2", null)!!.seed)
        assertEquals(447806413, SceneCatalog.seedOf(""))                       // the hash itself may never change: saved songs rely on it
        assertNull(SceneCatalog.choose(emptyList(), fits, "X", null))
    }

    @Test fun everySceneIsReachedAndTheNamesSpreadOut() {
        val fits = synthFits(SynthPatch(fm = FmMod(on = true)))
        val names = com.thorbox.model.FactoryPresets.synth.map { it.name }
        assertEquals(fits.toSet(), names.map { SceneCatalog.choose(SYNTH_SCENES, fits, it, null)!!.spec.id }.toSet())
        var c: SceneChoice? = null; val seen = HashSet<String>()
        repeat(SYNTH_SCENES.size) { c = SceneCatalog.next(SYNTH_SCENES, fits, "BELL", c); seen += c!!.id }
        assertEquals(SYNTH_SCENES.map { it.id }.toSet(), seen)
    }

    @Test fun aPinOutlivesTheSoundASwapDoesNot() {
        val fits = synthFits(SynthPatch(keys = KeysMod(on = true)))
        val swap = SceneCatalog.next(SYNTH_SCENES, fits, "RHODES", null)!!
        assertEquals(swap.id, SceneCatalog.choose(SYNTH_SCENES, fits, "RHODES*", swap)!!.spec.id)
        assertEquals(SceneCatalog.choose(SYNTH_SCENES, fits, "ORGAN", null)!!.spec.id, SceneCatalog.choose(SYNTH_SCENES, fits, "ORGAN", swap)!!.spec.id)
        val pin = SceneCatalog.togglePin(SYNTH_SCENES, fits, "RHODES", swap)!!
        val there = SceneCatalog.choose(SYNTH_SCENES, fits, "ORGAN", pin)!!
        assertTrue(there.pinned); assertEquals(swap.id, there.spec.id); assertEquals(SceneCatalog.seedOf("RHODES"), there.seed)
        assertNull(SceneCatalog.togglePin(SYNTH_SCENES, fits, "ORGAN", pin))
        // a scene that no longer exists falls back to the sound's own
        assertTrue(SceneCatalog.choose(SYNTH_SCENES, fits, "ORGAN", SceneChoice("gone", "ORGAN", true))!!.spec.id in fits)
    }

    @Test fun gridsStayInRange() {
        for (w in listOf(40f, 75f, 240f, 470f, 1900f)) for (h in listOf(40f, 58f, 150f, 900f)) for (tile in listOf(true, false)) {
            val g = SceneGrid.of(w, h, tile); val c = g ushr 16; val r = g and 0xFFFF
            if (tile) assertTrue(c in 28..44 && r == 24, "$w $h: $c x $r") else assertTrue(c in 64..112 && r in 40..56, "$w $h: $c x $r")
        }
        assertEquals(0, SceneGrid.of(0f, 10f, false))
    }

    @Test fun drawsWhilePlayingRestsWhenSettled() {
        val ms = 1_000_000L; val p = ScenePace()
        assertEquals(0L, p.due(0, true)); assertEquals(16 * ms, p.due(16 * ms, true)); assertEquals(16 * ms, p.due(16 * ms, true))
        p.moving = false
        var t = 16 * ms; var drawn = 0; var last = t
        repeat(1200) { t += 16 * ms; val d = p.due(t, false); if (d != last) { drawn++; last = d } }
        assertTrue(drawn in 370..380, "$drawn")                                 // six seconds, then nothing
        assertEquals(t + 16 * ms, p.due(t + 16 * ms, true))                     // a note: at once
        p.calm = true; p.moving = true; t += 16 * ms; drawn = 0; last = t
        repeat(60) { t += 16 * ms; val d = p.due(t, true); if (d != last) { drawn++; last = d } }
        assertEquals(30, drawn)
    }

    // ---- what it hears ----

    @Test fun aPatternIsReadOnceRoundTheLoop() {
        val notes = listOf(NoteEvent(0, 240, 36, 1f), NoteEvent(960, 240, 38, 0.5f), NoteEvent(3800, 240, 42, 0.7f))
        val r = ClipReader(); val inp = SceneInput(); val heard = ArrayList<Int>(); var tick = 10.0
        while (tick < 3840 * 2 + 10) { inp.hits = 0; r.read(notes, 3840, tick, inp); for (i in 0 until inp.hits) heard += inp.hitNote[i]; tick += 23.7 }
        assertEquals(listOf(38, 42, 36, 38, 42, 36), heard)
        inp.hits = 0; r.read(notes, 3840, 100.0, inp); assertEquals(0, inp.hits)   // a jump back is not a burst
        assertEquals(2, inp.held)                                                  // the first, and the last still ringing over the bar line
    }

    @Test fun knobsFollowTheSound() {
        val out = FloatArray(4)
        fun of(p: SynthPatch) = out.also { SceneKnobs.synth(p, it) }.copyOf()
        val base = SynthPatch()
        assertTrue(of(base.copy(cutoffHz = 12000f))[0] > of(base.copy(cutoffHz = 200f))[0] + 0.5f)
        assertTrue(of(base.copy(lfo = base.lfo.copy(depth = 1f, rateHz = 6f)))[1] > of(base.copy(lfo = base.lfo.copy(depth = 0f)))[1] + 0.5f)
        val pluck = base.copy(ampEnv = com.thorbox.model.Adsr(1f, 90f, 0f, 40f)); val pad = base.copy(ampEnv = com.thorbox.model.Adsr(900f, 800f, 0.9f, 2500f))
        assertTrue(of(pad)[2] > of(pluck)[2] + 0.5f)
        assertTrue(of(base.copy(osc2 = base.osc2.copy(detuneCents = 35f), oscMix = 0.5f))[3] > of(base.copy(osc2 = base.osc2.copy(detuneCents = 0f)))[3] + 0.5f)
        for (p in com.thorbox.model.FactoryPresets.synth) for (k in of(p.patch)) assertTrue(k in 0f..1f, p.name)
    }
}
