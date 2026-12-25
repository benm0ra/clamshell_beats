// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui.scenes

import com.thorbox.app.groove.GenParams
import com.thorbox.app.groove.PatternGen
import com.thorbox.model.DemoSong
import com.thorbox.model.FactoryPresets
import com.thorbox.model.PPQN
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DrumScenesTest {
    private class Grid(override val cols: Int, override val rows: Int) : SceneCanvas {
        val lit = FloatArray(cols * rows)
        var broken = 0; var calls = 0
        fun clear() { lit.fill(0f); calls = 0 }
        override fun dot(c: Int, r: Int, v: Float, slot: Int) {
            calls++
            if (!v.isFinite() || v > 1.7f || slot !in 0..4) broken++
            if (c in 0 until cols && r in 0 until rows && v > lit[r * cols + c]) lit[r * cols + c] = minOf(1f, v)
        }
        override fun point(x: Float, y: Float, v: Float, slot: Int) { if (!x.isFinite() || !y.isFinite()) broken++; dot(x.toInt(), y.toInt(), v, slot) }
    }
    private class Hit(val step: Double, val pad: Int, val vel: Float)
    private class Pattern(val steps: Int, val hits: List<Hit>)

    /** A scene, its grid and a clock at 112.5 BPM, where a 16th is exactly 4 frames at 30 Hz. */
    private class Run(spec: SceneSpec, cols: Int = 96, rows: Int = 40, seed: Int = 5, val hz: Int = 60) {
        val scene = spec.make(cols, rows, seed); val grid = Grid(cols, rows); val inp = SceneInput(); var frame = 0
        init { inp.bpm = 112.5f; for (i in 0..3) inp.knob[i] = 0.5f }
        fun step(p: Pattern? = null, pad: Int = -1, vel: Float = 0.9f) {
            inp.hits = 0; inp.playing = p != null
            inp.dt = if (frame == 0) 0f else 1f / hz; inp.time = frame.toFloat() / hz
            val pos = frame * 7.5 / hz; inp.beats = pos / 4
            if (p != null) for (h in p.hits) {
                // the first frame of the 30 Hz grid at or after the hit, so every rate hears it at the same moment
                val due = Math.ceil(h.step * 4 - 1e-6).toInt(); val now = frame * 30.0 / hz
                if (now == Math.floor(now) && now.toInt() % (p.steps * 4) == due % (p.steps * 4) && inp.hits < 16) add(h.pad, h.vel)
            }
            if (pad >= 0) add(pad, vel)
            grid.clear(); scene.frame(inp, grid); frame++
        }
        /** Everybody plays once, then a pause: the place is awake and quiet, so what follows is one pad's own doing. */
        fun warm(): Run {
            repeat(hz) { step() }
            inp.hits = 0; for (pad in 0 until 16) add(pad, 0.5f)
            inp.dt = 1f / hz; inp.time = frame.toFloat() / hz; grid.clear(); scene.frame(inp, grid); frame++
            repeat(hz * 2) { step() }
            return this
        }
        private fun add(pad: Int, vel: Float) { inp.hitNote[inp.hits] = pad; inp.hitVel[inp.hits] = vel; inp.hits++ }
        fun run(seconds: Double, p: Pattern? = null): Run { repeat((seconds * hz).toInt()) { step(p) }; return this }
    }
    private fun diff(a: Grid, b: Grid) = a.lit.indices.sumOf { abs(a.lit[it] - b.lit[it]).toDouble() }

    /** Real beats: the demo song's drums and percussion, and one roll of every style the beat dice knows. */
    private val patterns: List<Pattern> by lazy {
        val step = PPQN / 4
        val demo = DemoSong.project().clips.filterIndexed { i, _ -> i == 1 || i == 2 }.map { c -> Pattern(c.lengthTicks / step, c.notes.map { Hit(it.tick.toDouble() / step, it.note, it.velocity) }) }
        val dice = PatternGen.BeatStyle.entries.map { st -> Pattern(16, PatternGen(4242).beat(16, GenParams(), force = st).map { Hit(it.tick.toDouble() / step, it.note, it.velocity) }) }
        demo + dice
    }
    private val swung = Pattern(16, listOf(Hit(0.0, 0, 1f), Hit(4.0, 1, 0.9f), Hit(7.25, 0, 0.8f), Hit(12.0, 1, 1f), Hit(14.0, 4, 0.7f)) + (0 until 16 step 2).map { Hit(it.toDouble(), 3, 0.6f) })

    @Test fun theCatalogueIsSound() {
        assertTrue(DRUM_SCENES.size >= 6)
        assertEquals(DRUM_SCENES.size, DRUM_SCENES.map { it.id }.toSet().size)
    }

    @Test fun sameSeedSameMachineAndAnotherSeedAnother() {
        for (s in DRUM_SCENES) {
            val a = Run(s, seed = 9).run(2.0, swung); val b = Run(s, seed = 9).run(2.0, swung); val c = Run(s, seed = 10).run(2.0, swung)
            assertEquals(0.0, diff(a.grid, b.grid), s.id)
            assertTrue(diff(a.grid, c.grid) > 1.0, "${s.id}: seeds 9 and 10 look the same")
        }
    }

    @Test fun realBeatsStayFiniteAtEverySizeAndExtreme() {
        for (s in DRUM_SCENES) for ((n, p) in patterns.withIndex()) {
            val (c, r) = listOf(96 to 40, 40 to 24, 64 to 40)[n % 3]
            val run = Run(s, c, r, seed = n * 7919, hz = 30)
            for (i in 0..3) run.inp.knob[i] = when (n % 3) { 0 -> 0f; 1 -> 1f; else -> 0.5f }
            repeat(180) {
                run.step(p)
                assertEquals(0, run.grid.broken, "${s.id} pattern $n")
                val full = run.grid.lit.count { it > 0.5f }.toFloat() / run.grid.lit.size
                assertTrue(full < 0.45f, "${s.id}: ${(full * 100).toInt()} % of the field is bright")
                assertTrue(run.grid.calls < 9000, "${s.id}: ${run.grid.calls} dots in a frame")
            }
        }
    }

    @Test fun everyPadHasItsOwnAction() {
        val wrong = ArrayList<String>()
        for (s in DRUM_SCENES) for ((c, r) in listOf(96 to 40, 40 to 24)) {
            val quiet = Run(s, c, r).warm()
            repeat(3) { quiet.step() }
            val moved = (0 until 16).map { pad ->
                val hit = Run(s, c, r).warm(); hit.step(pad = pad); repeat(2) { hit.step() }
                FloatArray(c * r) { abs(hit.grid.lit[it] - quiet.grid.lit[it]) }
            }
            for (a in 0 until 16) {
                if (!(moved[a].sum() > 1.5f)) wrong += "${s.id} ${c}x$r: pad ${a + 1} does next to nothing (${moved[a].sum()})"
                for (b in 0 until a) {
                    val apart = moved[a].indices.sumOf { abs(moved[a][it] - moved[b][it]).toDouble() } / (moved[a].sum() + moved[b].sum())
                    if (!(apart > 0.25)) wrong += "${s.id} ${c}x$r: pads ${a + 1} and ${b + 1} look alike ($apart)"
                }
            }
            if (!(moved[Pad.KICK].sum() > 2f * moved[Pad.CHAT].sum())) wrong += "${s.id}: the kick weighs more than a hat"
        }
        assertTrue(wrong.isEmpty(), wrong.joinToString("\n"))
    }

    @Test fun velocityShows() {
        val wrong = ArrayList<String>()
        for (s in DRUM_SCENES) for (pad in 0 until 16) {
            val quiet = Run(s).warm(); val soft = Run(s).warm(); val hard = Run(s).warm()
            var a = 0.0; var b = 0.0
            // the difference between a soft and a hard hit is a fair part of the hit itself
            for (i in 0 until 18) { quiet.step(); soft.step(pad = if (i == 0) pad else -1, vel = 0.25f); hard.step(pad = if (i == 0) pad else -1, vel = 1f); a += diff(soft.grid, hard.grid); b += diff(hard.grid, quiet.grid) }
            if (!(a > b * 0.15 && a > 8.0)) wrong += "${s.id} pad ${pad + 1}: hard differs from soft by $a, from nothing by $b"
        }
        assertTrue(wrong.isEmpty(), wrong.joinToString("\n"))
    }

    @Test fun everyKnobShows() {
        for (s in DRUM_SCENES) for (k in 0..3) {
            val lo = Run(s); val hi = Run(s); lo.inp.knob[k] = 0f; hi.inp.knob[k] = 1f
            var d = 0.0; repeat(240) { lo.step(swung); hi.step(swung); d += diff(lo.grid, hi.grid) }
            assertTrue(d / 240 > 3.0, "${s.id} knob $k: ${d / 240} a frame")
        }
    }

    @Test fun slowAndFastScreensAgree() {
        for (s in DRUM_SCENES) {
            val a = Run(s, hz = 30); val b = Run(s, hz = 120)
            for (i in 0 until 150) {
                a.step(swung)
                b.step(swung)
                val d = diff(a.grid, b.grid) / a.grid.lit.size
                assertTrue(d < 0.012, "${s.id} frame $i: 30 and 120 Hz differ by $d a dot")
                repeat(3) { b.step(swung) }
            }
        }
    }

    @Test fun removeAnimationsIsAStillPoseThatStillAnswers() {
        for (s in DRUM_SCENES) {
            val r = Run(s); r.inp.knob[2] = 1f; r.inp.knob[3] = 1f
            fun still(at: Float, pad: Int): FloatArray {
                r.inp.dt = 0f; r.inp.time = at; r.inp.playing = true; r.inp.beats = at * 1.9; r.inp.hits = if (pad >= 0) 1 else 0
                if (pad >= 0) { r.inp.hitNote[0] = pad; r.inp.hitVel[0] = 1f }
                r.grid.clear(); r.scene.frame(r.inp, r.grid); return r.grid.lit.copyOf()
            }
            val a = still(0f, -1); val b = still(3.7f, -1)
            assertTrue(a.contentEquals(b), "${s.id} moves"); assertTrue(a.count { it > 0.3f } > 150, "${s.id}: the pose is empty")
            for (pad in 0 until 16) { val c = still(4f, pad); assertTrue(c.indices.sumOf { abs(c[it] - a[it]).toDouble() } > 0.5, "${s.id} pad ${pad + 1} doesn't answer") }
        }
    }

    // ---- the hands: winding up for what they have learned ----

    private fun hands(p: Pattern, bars: Int, each: (h: DrumHands, pos: Double, hit: BooleanArray) -> Unit) {
        val h = DrumHands(); val i = SceneInput(); i.bpm = 112.5f; i.playing = true; val hit = BooleanArray(16)
        for (f in 0 until bars * 16 * 16) {                                 // 120 Hz
            val pos = f / 16.0; i.dt = if (f == 0) 0f else 1f / 120; i.beats = pos / 4; i.hits = 0; hit.fill(false)
            for (x in p.hits) if (f % (p.steps * 16) == (x.step * 16).toInt()) { i.hitNote[i.hits] = x.pad; i.hitVel[i.hits] = x.vel; i.hits++; hit[x.pad] = true }
            h.hear(i); each(h, pos, hit)
        }
    }

    @Test fun handsRiseBeforeTheHitAndLandOnIt() {
        var top = 0f; var before = 0f; var last = 0f
        hands(swung, 3) { h, pos, hit ->
            if (pos < 16) before = maxOf(before, h.up[0], h.up[1])
            else { if (hit[0] || hit[1]) assertTrue(last < 0.25f, "still $last up at the hit, 16th $pos"); top = maxOf(top, h.up[1]) }
            last = if (hit[0]) h.up[0] else minOf(h.up[0], h.up[1])
        }
        assertEquals(0f, before, "nothing to expect in the first bar"); assertTrue(top > 0.7f, "the snare rose only $top")
    }

    @Test fun swingIsLearned() {
        hands(swung, 3) { h, pos, _ ->                                      // the kick on 7.25 comes late, and so do the hands
            val at = pos - 32
            if (at in 6.0..7.2) assertEquals(((7.25 - at) / 4 * 60 / 112.5).toFloat(), h.eta[0], 0.01f)
        }
    }

    @Test fun fourBarPatternsAndChangesAreLearned() {
        val four = Pattern(64, listOf(0, 7, 10, 16, 23, 26, 31, 32, 39, 42, 48, 55, 58, 63).map { Hit(it.toDouble(), 0, 1f) } + listOf(4, 12, 20, 28, 36, 44, 52, 60).map { Hit(it.toDouble(), 1, 1f) })
        var surprises = 0
        val coming = BooleanArray(16)
        hands(four, 16) { h, pos, hit ->
            if (pos > 192) for (s in 0..1) if (hit[s] && !coming[s]) surprises++
            for (s in 0..1) coming[s] = h.eta[s] < 0.05f
        }
        assertEquals(0, surprises, "a four-bar loop is known by its fourth time round")
    }

    @Test fun kitQualitiesComeFromTheKit() {
        val k = FloatArray(4)
        for (p in FactoryPresets.kits) { drumSceneKnobs(p.kit, k); assertTrue(k.all { it in 0f..1f }, p.name) }
        fun of(name: String): FloatArray { val o = FloatArray(4); drumSceneKnobs(FactoryPresets.kits.first { it.name == name }.kit, o); return o }
        assertTrue(of("TOY BOX")[0] > of("808")[0] + 0.2f, "tune")
        assertTrue(of("808")[1] > of("MINIMAL")[1] + 0.2f, "decay")
        assertTrue(of("INDUSTRIAL")[2] > of("808")[2] + 0.4f, "drive")
        assertTrue(of("LO-FI DUST")[3] > 0.4f && of("909")[3] == 0f, "dust")
    }
}
