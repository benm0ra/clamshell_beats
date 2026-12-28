// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import com.thorbox.model.FactoryPresets
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** How the synth display moves: the real [SynthWave], fed by a stand-in for the engine. */
class ScopeMotionTest {
    /** Plays [amp] × a sine while [on]; previews a square of the same pitch. */
    private class Fake : WaveSource {
        var on = false; var amp = 0.3f
        @Volatile var previews = 0
        override fun tap(on: Boolean) = Unit
        override fun live(pre: FloatArray, post: FloatArray, info: FloatArray, follow: Boolean): Boolean {
            if (!on) return false
            for (i in post.indices) { post[i] = amp * sin(4f * PI.toFloat() * i / post.size); pre[i] = post[i] }
            info[0] = 130f; info[1] = 2f; info[2] = amp; info[3] = amp
            return true
        }
        override fun preview(params: FloatArray, note: Int, pre: FloatArray, post: FloatArray, rows: FloatArray, info: FloatArray): Boolean {
            for (i in post.indices) { post[i] = if (i * 4 / post.size % 2 == 0) 0.2f else -0.2f; pre[i] = post[i] }
            for (i in rows.indices) rows[i] = post[i % 128 * 8]
            info[0] = 130f; info[1] = 2f; info[2] = 0.2f; info[3] = 0.2f; info[4] = 1000f
            previews++
            return true
        }
    }
    private class Rig(calm: Boolean = false) {
        val fake = Fake(); val wave = SynthWave(fake); var time = 0f; var stageTime = 0f
        init {
            wave.calm = calm; wave.open(); wave.patch(FactoryPresets.synth[0].patch)
            val until = System.nanoTime() + 5_000_000_000L
            while (fake.previews == 0 && System.nanoTime() < until) Thread.sleep(2)
            Thread.sleep(20); run(1f)
        }
        fun frame(dt: Float = 1f / 60f) {
            time += dt; stageTime += dt
            wave.note(if (fake.on) 1 else 0, 48, if (fake.on) 3 else 0, stageTime)
            wave.frame(if (fake.on) 1 else 0, 48, 1000f, dt, true, if (fake.on) 0.8f else 0f, time)
        }
        fun run(sec: Float) { repeat((sec * 60f).toInt()) { frame() } }
        fun shares() = FloatArray(wave.post.size) { wave.post[it] * wave.scale }
        fun press() { fake.on = true; stageTime = 0f }
    }
    private fun gap(a: FloatArray, b: FloatArray): Float { var g = 0f; for (i in a.indices) g = max(g, abs(a[i] - b[i])); return g }

    @Test fun aNoteGrowsOutOfThePreviewAndSoonIsTheSoundItself() {
        val r = Rig(); val before = r.shares(); val truth = FloatArray(1024) { 0.3f * sin(4f * PI.toFloat() * it / 1024f) }
        r.press(); r.frame()
        assertTrue(gap(before, r.shares()) < 0.75f * gap(before, FloatArray(1024) { truth[it] * r.wave.scale }), "the first frame is on its way, not there")
        r.run(0.25f)
        assertEquals(0f, gap(truth, r.wave.post), 1e-6f, "a quarter of a second in, it's exactly what the engine plays")
    }

    @Test fun withoutAnimationsPicturesCut() {
        val r = Rig(calm = true)
        r.press(); r.run(0.2f)
        assertEquals(0f, gap(FloatArray(1024) { 0.3f * sin(4f * PI.toFloat() * it / 1024f) }, r.wave.post), 1e-6f)
        assertTrue(!r.wave.light.on && (0 until r.wave.wake.size).all { r.wave.wake.light(it) == 0f }, "no light runs and nothing trails")
    }

    @Test fun lightCrossesTheWaveWhenANoteLandsAndOnlyThen() {
        val r = Rig()
        assertTrue(!r.wave.light.on, "dark in silence")
        r.press(); r.frame(); r.frame()
        fun peak() = r.wave.light.glow.indices.maxByOrNull { r.wave.light.glow[it] }!!
        assertTrue(peak() < 16 && r.wave.light.glow.max() > 0.7f, "it starts at the left: ${peak()}")
        r.run(0.12f); assertTrue(peak() in 20..52, "halfway: ${peak()}")
        r.run(1.5f); assertTrue(r.wave.light.glow.max() <= WaveLight.RUN, "then only the path's own pulse")
        r.stageTime = 0f; r.frame(); r.frame()
        assertTrue(r.wave.light.glow.max() > 0.7f, "the same key again lights it again")
    }

    @Test fun theDisplayComesToRest() {
        val r = Rig(); r.press(); r.run(0.5f); r.fake.on = false; r.run(5f)
        val at = r.wave.tick.longValue; r.run(1f)
        assertEquals(at, r.wave.tick.longValue, "nothing is redrawn in silence")
        assertEquals(1f, abs(r.wave.line(0)!![3]) / abs(r.wave.line(31)!![3]), 1e-3f, "SHAPE is back to the whole preview")
    }

    @Test fun shapeRollsThePreviewAwayInsteadOfDroppingIt() {
        val r = Rig(); val was = r.wave.line(10)!!.copyOf()
        r.press(); r.frame()
        assertEquals(0f, gap(was, r.wave.line(11)!!), 1e-6f, "each line is one further back")
    }

    @Test fun theWakeShowsOnlyMovement() {
        val w = WaveWake(); val still = FloatArray(1024) { 0.5f }
        repeat(30) { w.step(1f / 60f); w.keep(still, 1f) }
        assertTrue((0 until w.size).all { i -> w.light(i) in 0f..0.62f && w.wave(i).all { it == 0.5f } }, "a still wave covers its own wake")
        repeat(30) { w.step(1f / 60f) }
        assertTrue((0 until w.size).all { w.light(it) == 0f }, "gone in a third of a second")
    }
}
