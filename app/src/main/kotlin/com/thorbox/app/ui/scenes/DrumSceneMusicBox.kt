// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui.scenes

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * MUSIC BOX. The pattern the kit has been playing is pins on a drum. The next bar comes up the front of it, and every
 * pin bends its tine and lets go on the hit: a swung pin sits late, a hard one stands proud. Low sounds have the long
 * tines on the left, high ones the short on the right. TUNE is the length of the comb, DECAY how long a tine shivers,
 * TONE how bright it glints, DIRT how far it is bent, how the case jumps and how dusty the attic is.
 */
internal class MusicBoxScene(cols: Int, rows: Int, seed: Int) : Scene {
    private val pen = Pen(cols, rows)
    private val h = DrumHands()
    private val salt: Int
    private val dancer: Int
    // left to right, low to high: where each pad's tine is and how thick
    private val order = intArrayOf(Pad.KICK2, Pad.KICK, Pad.TOM, Pad.SNARE, Pad.CLAP, Pad.SNARE2, Pad.TOMHI, Pad.PERC,
        Pad.BELL, Pad.SHAKER, Pad.PEDAL, Pad.CHAT, Pad.OHAT, Pad.RIDE, Pad.CYMBAL, Pad.FX)
    private val at = FloatArray(16)
    private val thick = IntArray(16)
    private val top = 21f
    private val foot = 38f

    init {
        val r = SceneRandom(seed); salt = r.int(9999); dancer = r.int(3)
        var x = 6f
        for (s in order) {
            val t = when (s) { Pad.KICK -> 5; Pad.KICK2 -> 3; Pad.SNARE, Pad.TOM, Pad.CLAP -> 2; else -> 1 }
            thick[s] = t; at[s] = x + t / 2f; x += t + 3.15f
        }
    }

    override fun frame(input: SceneInput, out: SceneCanvas) {
        h.hear(input); val p = pen; p.begin(out, h)
        p.dy = h.jolt() * 0.8f
        val left = 2f; val right = 84f; val mid = (top + foot) / 2f; val r = (foot - top) / 2f
        // the drum: two ends and a sheen, turned by the crank
        p.h(left, right, top, 0.34f, 1); p.h(left, right, foot, 0.22f, 1)
        for (i in 0..1) { val e = if (i == 0) left else right; p.v(e, top, foot, 0.42f, 2); p.v(e + (if (i == 0) -1f else 1f), top + 2f, foot - 2f, 0.3f, 1) }
        // the beats, scratched round it: they show it turning before it knows a single pin
        val beat0 = kotlin.math.floor(h.pos / 4.0).toInt()
        for (b in 0..4) {
            val q = ((beat0 + b) * 4 - h.pos).toFloat() / 16f
            if (q in 0.02f..0.98f) {
                val y = mid - r * cos(q * PI.toFloat()); val v = 0.12f + 0.16f * sin(q * PI.toFloat()); val gap = if (p.big) 4 else 5
                var x = left + 2f; while (x < right) { p.pt(x, y, if ((beat0 + b) % 4 == 0) v * 1.9f else v, 1); x += gap }
            }
        }
        // the comb's spine, a long low end and a short high one
        for (i in 0 until 16) { val s = order[i]; p.line(at[s] - 2.6f, spine(i) - 0.5f, at[s] + 2.8f, spine(i) - 0.1f, 0.5f, 2) }
        for (i in 0 until 16) { p.dim = h.awake(order[i]); tine(order[i], i, mid, r) }
        p.dim = 1f
        crank(right)
        dance()
        p.motes(h.dust, h.time, 1, salt)
    }

    private fun spine(i: Int): Float { val low = 8.5f - 7f * (h.size - 0.75f) / 0.6f; return (low + i * (0.42f + 0.02f * low)).coerceIn(0.6f, 15f) }

    private fun tine(s: Int, i: Int, mid: Float, r: Float) {
        val p = pen; val x = at[s]; val w = thick[s]
        // the pins of the bar to come, rising up the front
        for (k in h.stepNow..h.stepNow + 16) {
            if (h.stepNow < 0) break
            val v = if (k == h.stepNow) h.owed(s) else h.expects(s, k)
            if (v <= 0f) continue
            val o = if (k == h.stepNow) h.owedOffset(s) else h.offset(s, k)
            val q = ((k + o) - h.pos).toFloat() / 16f
            if (q < 0f || q > 1f) continue
            val y = mid - r * cos(q * PI.toFloat()); val lit = (0.3f + 0.7f * (1f - q) * (1f - q)) * (0.45f + 0.55f * v)
            val slot = if (q < 0.09f) 4 else if (q < 0.4f) 3 else 2
            val half = (w - 1) / 2f + if (v > 0.8f && w > 1) 0.5f else 0f
            p.block(x - half, y - (if (v > 0.6f) 0.5f else 0.2f), x + half, y + (if (v > 0.6f) 0.5f else 0.2f), lit, slot)
        }
        // the tine: bent by the pin that is under it, then let go
        val a0 = spine(i); val tip = top - 1.2f
        val near = h.eta[s]; val push = if (near < 0.13f && h.age[s] > 0.05f) (1f - near / 0.13f) * h.due[s] else 0f
        val reach = (0.9f + 1.3f * h.drive) * (0.8f + 0.12f * w)
        val hz = 5f + i * 0.9f
        val bend = push * reach + (if (push > 0f) 0f else h.swing(s, hz, 0.22f) * reach)
        val rise = push * 1.6f
        val g = h.glow(s, 0.3f); val lit = min(1f, 0.34f + 0.8f * g + 0.3f * push); val slot = if (g > 0.5f) 4 else if (g > 0.12f || push > 0.1f) 3 else 2
        for (j in 0 until w) {
            val xx = x - (w - 1) / 2f + j; val m = (a0 + tip) / 2f
            p.line(xx, a0, xx + bend * 0.3f, m, lit * 0.8f, slot); p.line(xx + bend * 0.3f, m, xx + bend, tip - rise, lit, slot)
        }
        // the tip is the actor: white when it lets go
        val hit = h.snap(s, 0.07f)
        if (hit > 0.08f) {
            p.block(x + bend - (w - 1) / 2f, tip - 0.4f, x + bend + (w - 1) / 2f, tip + 0.4f, 0.5f + 0.5f * hit, 0)
            p.bits(x, tip, h.age[s], 2.5f + w + 4f * h.drive, 2 + w / 2 + (h.drive * 4f).toInt(), 3.5f, 5.9f, 0.24f, h.vel[s], 4, salt + s + h.count[s], 0.6f)
        }
        // long rings float off the ones that ring
        if ((s == Pad.CYMBAL || s == Pad.RIDE || s == Pad.OHAT || s == Pad.BELL) && g > 0.08f) {
            val up = h.age[s] * 9f; p.pt(x + sin(up) * 1.4f, tip - 3f - up, g, 4); p.pt(x + 1f + sin(up + 2f) * 1.4f, tip - 5.5f - up, g * 0.7f, 4)
        }
    }

    private fun crank(right: Float) {
        val p = pen; val a = (h.pos * PI / 8.0).toFloat() + salt; val cx = right + 4.5f; val cy = (top + foot) / 2f
        p.h(right, cx, cy, 0.6f, 2); p.line(cx, cy, cx + cos(a) * 3f, cy + sin(a) * 6f, 0.9f, 3); p.oval(cx + cos(a) * 3f, cy + sin(a) * 6f, 1f, 1f, 1f, 0)
    }

    /** The dancer on the lid turns once every two beats, and lifts for the snare. */
    private fun dance() {
        val p = pen; val x = 85f; val lift = maxOf(h.up[Pad.SNARE], h.hop(Pad.SNARE, 0.3f, 0.4f)) * 2f; val y = 14.5f - lift
        val a = (h.pos * PI / 4.0).toFloat() + h.idle * 0.5f * sin(h.time * 0.8f); val c = cos(a); val s = sin(a)
        p.h(80f, 90f, 16f, 0.5f, 2); p.v(85f, 16f, top - 1f, 0.3f, 1)
        p.oval(x, y - 9.5f, 0.95f, 0.95f, 1f, 0); p.line(x, y - 8f, x, y - 4.5f, 1f, 0); p.line(x, y - 3f, x, y, 0.9f, 0)
        // her skirt is a plate seen edge on, wider on a loud bar
        val w = 3.2f + h.glow(Pad.KICK, 0.25f) * 1.6f; p.line(x - w, y - 3.6f + s * 0.5f, x + w, y - 3.6f - s * 0.5f, 0.9f, 3)
        when (dancer) {
            0 -> { p.line(x, y - 7f, x - 3.4f * c, y - 10f, 0.8f, 0); p.line(x, y - 7f, x + 3.4f * c, y - 8f, 0.8f, 0) }
            1 -> { p.line(x, y - 7f, x - 2.4f * c, y - 12f, 0.8f, 0); p.line(x, y - 7f, x + 2.4f * c, y - 12f, 0.8f, 0) }
            else -> { p.line(x, y - 7f, x + 4f * c, y - 7.5f, 0.8f, 0); p.line(x, y - 2.5f, x - 4f * c, y - 3f - abs(c), 0.8f, 0) }
        }
        // once in a while she does something that isn't in the mechanism
        val every = 61f + salt % 19; val t = (h.time + salt % 37) % every
        if (!h.still && t < 1.2f) { val q = t / 1.2f; p.ring(x, y - 6f, 3f + q * 7f, 0.7f * (1f - q), 4) }
    }
}
