// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui.scenes

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * THE FAIR. The kick swings the mallet at the strength tester and the puck flies as high as you hit; only a real one
 * rings the bell. The snare shoots the ducks, the clap is two dodgems, the toms are moles, the closed hat walks the
 * lights along. TUNE is the size of the wheel and the pace of everything, DECAY how long fireworks hang and things
 * swing, TONE the lights and the sparks, DIRT how hard it all rattles, and the smoke from the burger stand.
 */
internal class FairScene(cols: Int, rows: Int, seed: Int) : Scene {
    private val pen = Pen(cols, rows)
    private val h = DrumHands()
    private val salt: Int
    private val ground = 37f
    private val bulbs: Int

    init { val r = SceneRandom(seed); salt = r.int(9999); bulbs = if (cols >= 64) 16 else 9 }

    override fun frame(input: SceneInput, out: SceneCanvas) {
        h.hear(input); val p = pen; p.begin(out, h); p.dy = h.jolt() * 0.6f
        p.h(0f, 95f, ground + 1f, 0.5f, 1)
        lights(); wheel(); firework(); booth(); striker(); bag(); hoopla(); dodgems(); popcorn(); ghost(); moles(); balloon(); turnstile()
        p.dim = 1f; smoke()
    }

    private fun striker() {
        val p = pen; val s = Pad.KICK; p.dim = h.awake(s); val x = 7f; val a = h.age[s]; val v = h.vel[s]
        p.v(x - 1.6f, 6f, ground, 0.4f, 1); p.v(x + 1.6f, 6f, ground, 0.4f, 1)
        var y = 9f; while (y < ground - 3f) { p.dot(x + 3f, y, 0.4f, 2); y += 5f }
        // the puck: up at once, hangs, comes down; height is velocity
        val flight = 0.55f / h.rate; val q = min(1f, a / flight); val rise = 4f * q * (1f - q); val fly = if (a < flight) rise * min(1f, v * v * 1.05f) * 27f else 0f
        p.block(x - 1f, ground - 2.6f - fly, x + 1f, ground - 1.4f - fly, 1f, if (fly > 1f) 4 else 3)
        if (fly > 3f && q < 0.5f) p.v(x, ground - 2f - fly, ground - 2f, 0.4f * (1f - q), 3)
        val top = v > 0.93f && a > flight * 0.45f && a < flight + 0.7f; val ring = if (top) exp(-(a - flight * 0.45f) * 4f) else 0f
        p.arc(x, 5f, 2.4f, 3.14f, 6.28f, 0.6f + 0.4f * ring, if (ring > 0.2f) 4 else 3); p.h(x - 3f, x + 3f, 5f, 0.6f + 0.4f * ring, if (ring > 0.2f) 4 else 3)
        if (ring > 0.05f) for (i in 0..4) { val b = 3.3f + i * 0.72f; p.line(x + cos(b) * 4.2f, 4.6f + sin(b) * 3.2f, x + cos(b) * 6f, 4.6f + sin(b) * 5f, ring, 4) }
        p.h(x - 3f, x + 5f, ground, 0.75f, 2)
        // him
        val swing = maxOf(h.up[s] * 2.1f, h.hop(s, 0.25f, 0.4f) * 0.3f, if (a > 0.5f) 0.45f else 0f); val mx = 19.5f; val sy = ground - 5f; val lean = h.up[s] * 0.8f
        p.oval(mx + lean, sy - 2.6f, 1.1f, 1.1f, 1f, 0); p.line(mx + lean, sy - 1f, mx, sy + 2.2f, 0.9f, 0); p.line(mx, sy + 2.2f, mx - 1.6f, ground, 0.8f, 0); p.line(mx, sy + 2.2f, mx + 1.6f, ground, 0.8f, 0)
        val ex = mx - cos(swing) * 8.4f; val ey = sy + 3.4f * (1f - min(1f, swing)) - sin(swing) * 8.4f
        p.line(mx + lean, sy - 0.4f, ex, ey, 0.75f, 0); val k = 1.7f * (0.7f + 0.3f * h.size); p.oval(ex, ey, k, k * 1.2f, 1f, if (h.snap(s, 0.06f) > 0.3f) 4 else 2)
        p.bits(x + 4f, ground - 1f, a, 6f + 5f * h.drive, 4 + (h.drive * 8f).toInt(), 4f, 6.1f, 0.3f, v, 4, salt)
    }

    /** The second kick: a punch bag on a post. */
    private fun bag() {
        val p = pen; val s = Pad.KICK2; p.dim = h.awake(s); val a = h.shake(s, 1.9f, 0.35f) * 1.1f - h.up[s] * 0.35f; val x0 = 27.5f; val y0 = 25f; val g = h.snap(s, 0.08f)
        p.v(x0 + 3.6f, 24f, ground, 0.4f, 1); p.h(x0, x0 + 3.6f, 24f, 0.4f, 1)
        val x = x0 - sin(a) * 6.4f; val y = y0 + cos(a) * 6.4f; p.line(x0, 24f, x, y - 1f, 0.4f, 1); p.oval(x, y, 1.9f, 2.7f * h.size, 0.75f + 0.25f * g, if (g > 0.3f) 4 else 2)
        p.bits(x0 + 2f, y0 + 6f, h.age[s], 4f, 4, -1f, 1f, 0.2f, h.vel[s], 4, salt + 5, 0f)
    }

    /** The snare: the shooting gallery. A duck goes over every time. */
    private fun booth() {
        val p = pen; val s = Pad.SNARE; p.dim = h.awake(s); val g = h.snap(s, 0.08f); val x0 = 35f; val x1 = 55f
        p.v(x0, 21f, ground, 0.45f, 1); p.v(x1, 21f, ground, 0.45f, 1); var i = 0f; while (i <= x1 - x0) { p.arc(x0 + i, 20f, 1.25f, 0f, 3.14f, 0.6f, if ((i / 2.5f).toInt() % 2 == 0) 2 else 3); i += 2.5f }
        p.h(x0 - 1f, x1 + 1f, 19.4f, 0.5f, 2); p.h(x0, x1, 32f, 0.55f, 2)
        val run = ((h.pos * 0.25 * 1.6) % 6.0).toFloat(); val hit = 45f
        for (d in 0..3) {
            val x = x0 + 1f + run + d * 6f - 3f; if (x < x0 + 1.6f || x > x1 - 2.4f) continue
            // the one in the sights when it went off lies down until it is out of the way
            val gone = abs(x - (hit + h.age[s] * 0.4f)) < 3f && h.age[s] < 0.45f; val lie = if (gone) min(1f, h.age[s] * 14f) else 0f
            if (lie < 0.5f) { p.h(x - 1.6f, x + 1f, 30.6f, 0.9f, 3); p.h(x - 1.2f, x + 0.8f, 29.6f, 0.9f, 3); p.dot(x + 1f, 28.4f, 1f, 3); p.dot(x + 2f, 28.6f, 1f, 2) } else p.h(x - 2f, x + 2f, 31.2f, 0.7f, 4)
        }
        p.bits(hit, 29.5f, h.age[s], 6f + 5f * h.drive, 8, 3f, 6.4f, 0.24f, h.vel[s], 4, salt + h.count[s], 0.5f)
        // the gun, on the counter, kicks
        val kick = h.hop(s, 0.14f, 0.4f) * 2f; p.line(hit, 34f + kick * 0.5f, hit, 36.4f + kick, 1f, 0); p.line(hit, 36.4f + kick, hit + 1.6f, 37f + kick, 0.9f, 2); if (g > 0.2f) { p.dot(hit, 33f, 1f, 4); p.dot(hit - 1f, 32.6f, g, 4); p.dot(hit + 1f, 32.6f, g, 4) }
        // the bell pad: the prize bell on the corner
        val b = Pad.BELL; p.dim = h.awake(b); val r = h.glow(b, 0.3f); val j = h.shake(b, 5f, 0.3f) * 1.3f; p.line(57f, 21f, 57f + j * 0.5f, 22f, 0.5f, 2); p.line(57f + j * 0.5f, 22f, 55.8f + j, 25f, 0.8f, 3); p.line(57f + j * 0.5f, 22f, 58.6f + j, 25f, 0.8f, 3); p.dot(57.2f + j * 1.6f, 26f, 1f, 0)
        if (r > 0.06f) { val q = 3.6f + h.age[b] * 8f; p.arc(57.2f, 23.6f, q, -0.6f, 0.6f, r, 4) }
    }

    /** The ghost snare: hoopla. A ring drops on the peg. */
    private fun hoopla() {
        val p = pen; val s = Pad.SNARE2; p.dim = h.awake(s); val g = h.snap(s, 0.08f); val y = 35.4f - max(h.up[s] * 7f, h.hop(s, 0.14f, 0.4f) * 1.2f); val w = 2f
        p.v(59.4f, 32f, ground, 0.6f, 2); p.arc(59.4f, y, w, 0f, 6.28f, 0.8f + 0.2f * g, if (g > 0.2f) 4 else 0)
    }

    /** The clap: dodgems, nose to nose on the hit. */
    private fun dodgems() {
        val p = pen; val s = Pad.CLAP; p.dim = h.awake(s); val a = h.age[s]; val g = h.snap(s, 0.08f)
        val back = if (a < 9f) (1f - exp(-a * 7f)) * 3f * (0.4f + 0.6f * h.vel[s]) * (1f - h.up[s]) + h.up[s] * 4.4f else 3f; val spin = h.shake(s, 4f, 0.12f)
        for (i in 0..1) {
            val m = if (i == 0) -1f else 1f; val x = 72f + m * (3.4f + back); val y = ground - 1f
            p.h(x - 3f, x + 3f, y, 0.9f, 1); p.line(x - 2.6f, y - 1f + m * spin * 0.6f, x + 2.6f, y - 1f - m * spin * 0.6f, 0.9f, if (g > 0.2f) 4 else 2); p.oval(x + m * 0.8f, y - 3.2f, 0.9f, 0.9f, 1f, 0); p.line(x + m * 2.6f, y - 2f, x + m * 2.6f, y - 7f, 0.35f, 1)
        }
        p.h(62f, 82f, 28.6f, 0.35f, 1); if (g > 0.1f) { p.dot(72f - 6f - back, 29f, g, 4); p.dot(72f + 6f + back, 29f, g, 4) }
        p.bits(72f, ground - 3f, a, 6f, 7, 3.6f, 5.8f, 0.25f, h.vel[s], 4, salt + 7)
    }

    /** The toms and the rim: three moles, big, small and quick. */
    private fun moles() {
        val p = pen
        for (i in 0..2) {
            val s = if (i == 0) Pad.TOM else if (i == 1) Pad.TOMHI else Pad.PERC; p.dim = h.awake(s); val x = 80f + (if (i == 0) 5.5f else if (i == 1) 10.4f else 14f); val w = if (i == 0) 2f else if (i == 1) 1.4f else 0.7f; val a = h.age[s]
            // he peeps out as his beat comes, and the mallet puts him back
            val peep = if (a < 0.35f) 0f else if (h.eta[s] < 90f) 1f + 4.4f * min(1f, h.up[s] * 1.4f) else 1.6f; val head = (if (h.up[s] <= 0f && h.eta[s] < 0.02f) 0f else peep)
            p.h(x - w - 0.8f, x + w + 0.8f, ground, 0.8f, 2)
            if (head > 0.5f) { p.block(x - w, ground - head * (0.6f + 0.25f * w), x + w, ground - 1f, 0.85f, 3); p.dot(x, ground - head * (0.6f + 0.25f * w), 1f, 0) }
            val m = h.snap(s, 0.1f); val my = ground - 1.6f - min(1f, a * 6f) * 6f; if (a < 0.4f) { p.block(x - w, my - 1.4f, x + w, my, min(1f, 0.4f + m), 0); p.line(x + w, my - 0.8f, x + w + 2f, my - 3f, 0.5f * (1f - a / 0.4f), 0) }
            p.bits(x, ground - 1f, a, 5f, 4, 3.6f, 5.8f, 0.22f, h.vel[s], 4, salt + 11 + i)
        }
    }

    /** The cymbal: the rocket goes up before the beat, and opens on it. */
    private fun firework() {
        val p = pen; val s = Pad.CYMBAL; p.dim = h.awake(s); val x = 63f + (speck(salt + h.count[s]) - 0.5f) * 8f; val e = h.eta[s]; val y = 9f
        if (e < 0.7f) { val nx = 63f + (speck(salt + h.count[s] + 1) - 0.5f) * 8f; val q = 1f - e / 0.7f; val ry = ground - (ground - y) * (1f - (1f - q) * (1f - q)); p.pt(nx, ry, 1f, 0); p.pt(nx + sin(q * 30f) * 0.4f, ry + 2f, 0.7f, 3); p.pt(nx, ry + 4f, 0.4f, 2) }
        val a = h.age[s]; val life = 0.9f * (0.5f + 0.5f * h.ring); if (a > life) return
        val q = a / life; val go = 1f - (1f - q) * (1f - q) * (1f - q); val n = if (p.big) 14 else 8
        for (i in 0 until n) { val b = i * 6.2832f / n + salt; val r = (5f + 5.5f * h.vel[s]) * go * (0.8f + 0.2f * (i % 2)); val v = (1f - q) * (0.4f + 0.6f * h.vel[s]); p.pt(x + cos(b) * r, y + sin(b) * r * 0.85f + 5f * q * q, v, if (q < 0.25f) 0 else if (q < 0.6f) 4 else 2); p.pt(x + cos(b) * r * 0.7f, y + sin(b) * r * 0.6f + 5f * q * q, v * 0.6f, 3) }
    }

    /** The ride: the big wheel moves on by a car. */
    private fun wheel() {
        val p = pen; val s = Pad.RIDE; p.dim = h.awake(s); val cx = 29f; val cy = 10f; val r = 7.6f * (0.85f + 0.15f * h.size); val g = h.glow(s, 0.5f); val step = 6.2832f / 8f
        val a = (h.count[s] % 8) * step - step * (if (h.age[s] > 9f) 0f else exp(-h.age[s] * 7f)) + (h.pos * PI / 64.0).toFloat() + h.time * 0.1f
        p.ring(cx, cy, r, 0.32f + 0.4f * g, if (g > 0.4f) 3 else 1); p.line(cx, cy, cx - 3f, 22f, 0.35f, 1); p.line(cx, cy, cx + 3f, 22f, 0.35f, 1); p.dot(cx, cy, 0.8f, 0)
        for (i in 0 until 8) { val b = a + i * step; val x = cx + cos(b) * r * p.sr / p.sx; val y = cy + sin(b) * r * p.sr / p.sy; if (p.big) p.line(cx, cy, x, y, 0.13f + 0.25f * g, 1); p.pt(x, y, 0.65f + 0.35f * g, if (g > 0.3f) 4 else 3); p.pt(x, y + 1f, 0.6f, 2) }
    }

    /** The closed hat: one bulb along. */
    private fun lights() {
        val p = pen; val s = Pad.CHAT; p.dim = h.awake(s); val now = h.count[s] % bulbs; val g = h.snap(s, 0.12f)
        for (i in 0 until bulbs) {
            val x = 44f + i * 50f / (bulbs - 1); val sag = sin((i % (bulbs / 2 + 1)) * PI.toFloat() / (bulbs / 2 + 1)) * 2f; val on = i == now
            p.dot(x, 1f + sag, if (on) 0.7f + 0.3f * g else 0.3f + 0.25f * h.idle * abs(sin(h.time * 1.3f + i * 1.7f)), if (on) 0 else 2); if (on && g > 0.15f) { p.dot(x, 2f + sag, g, 4); p.dot(x - 1f, 1f + sag, g * 0.8f, 4); p.dot(x + 1f, 1f + sag, g * 0.8f, 4) }
        }
    }

    /** The open hat: a balloon let go, a long rude hiss. */
    private fun balloon() {
        val p = pen; val s = Pad.OHAT; p.dim = h.awake(s); val life = 0.8f * (0.5f + 0.5f * h.ring); val a = h.age[s]; val x0 = 62f; val y0 = 24f
        if (a < life) { val q = a / life; val f = 0.35f + 0.65f * h.vel[s]; val x = x0 + (sin(q * 13f) * 5f * (1f - q * 0.4f) + q * 9f) * f; val y = y0 + (cos(q * 17f) * 2.6f - q * 12f) * f; val r = (1.1f + 1.2f * h.vel[s]) * (1f - q) + 0.3f; p.oval(x, y, r, r, 0.6f + 0.4f * h.vel[s], 4)
            for (i in 1..4) { val b = max(0f, q - i * 0.035f); p.pt(x0 + (sin(b * 13f) * 5f * (1f - b * 0.4f) + b * 9f) * f, y0 + (cos(b * 17f) * 2.6f - b * 12f) * f, 0.6f * (1f - q) * (1f - i * 0.2f) + 0.1f, 0) } }
        val grow = if (a < life) 0f else min(1f, (a - life) * 2f); if (grow > 0f) { p.oval(x0, y0, (1f + 0.9f * grow) * (1f + 0.25f * h.up[s]), (1.1f + 1.1f * grow) * (1f + 0.25f * h.up[s]), 0.8f, 3); p.line(x0, y0 + 2.4f, x0, 31f, 0.3f, 1) }
    }

    /** The shaker: popcorn. */
    private fun popcorn() {
        val p = pen; val s = Pad.SHAKER; p.dim = h.awake(s); val g = h.snap(s, 0.06f); val x = 90f; p.box(86.6f, 23f, 93.4f, 29f, 0.5f + 0.5f * g, if (g > 0.25f) 4 else 2); p.h(86f, 94f, 22f, 0.6f, 3); p.line(88f, 29f, 88f, 31f, 0.35f, 1); p.line(92f, 29f, 92f, 31f, 0.35f, 1)
        val n = if (p.big) 8 else 4
        for (i in 0 until n) { val a = h.age[s] - speck(salt + i) * 0.02f; val t = a / 0.26f; val jump = if (t in 0f..1f) 4f * t * (1f - t) * (1.5f + 3f * speck(i + h.count[s] * 5)) * (0.4f + 0.6f * h.vel[s]) else 0f; p.pt(87.8f + i * 4.6f / max(1, n - 1), 28f - jump, 0.6f + 0.4f * g, if (i % 3 == 0) 0 else 4) }
        p.dot(x, 21f, 0.4f, 3)
    }

    /** The pedal hat: the turnstile goes round by one arm. */
    private fun turnstile() {
        val p = pen; val s = Pad.PEDAL; p.dim = h.awake(s); val x = 25f; val a = h.count[s] * 1.0472f - 1.0472f * (if (h.age[s] > 9f) 0f else exp(-h.age[s] * 22f)) - h.up[s] * 0.25f + h.shake(s, 6f, 0.07f) * 0.7f; val y = 33.6f; val g = h.snap(s, 0.06f)
        p.bits(x, y, h.age[s], 4.5f, 3, 3.8f, 5.6f, 0.16f, h.vel[s], 4, salt + 71 + h.count[s], 0.4f)
        for (i in 0..2) { val b = a + i * 2.0944f; p.line(x, y, x + cos(b) * 2.7f, y + sin(b) * 2.7f, 0.6f + 0.4f * g, if (g > 0.2f) 4 else 3) }; p.dot(x, y, 1f, 0)
    }

    /** The FX pad: whoever lives in the ghost train. */
    private fun ghost() {
        val p = pen; val s = Pad.FX; p.dim = h.awake(s); val x = 82f; val g = h.glow(s, 0.45f); val y0 = 20f; p.arc(x, 16f, 3.6f, 3.14f, 6.28f, 0.45f, 1); p.v(x - 3.6f, 16f, y0, 0.45f, 1); p.v(x + 3.6f, 16f, y0, 0.45f, 1); p.h(x - 5f, x + 5f, y0, 0.4f, 1)
        val e = h.up[s]; if (g < 0.05f) { if (e > 0.1f || h.age[s] > 9f) { p.dot(x - 1f, 17f, 0.4f + e * 0.6f, 4); p.dot(x + 1f, 17f, 0.4f + e * 0.6f, 4) }; return }
        val out = min(1f, h.age[s] * 9f); val y = 17f - out * 6f; val w = sin(h.age[s] * 14f) * 1.2f
        p.arc(x + w, y, 2.4f, 3.14f, 6.28f, min(1f, g * 1.4f), 0); for (i in 0..2) { val xx = x - 2.4f + i * 2.4f; p.line(xx + w, y, xx + sin(h.age[s] * 14f - 1f) * 1.2f, y + 5f + (i % 2), min(1f, g * 1.3f), 0) }; p.dot(x + w - 1f, y - 0.4f, 1f, 4); p.dot(x + w + 1f, y - 0.4f, 1f, 4)
    }

    /** DIRT: smoke from the burger stand drifts over; and now and then somebody loses their hat. */
    private fun smoke() {
        val p = pen; p.motes(h.dust, h.time, 1, salt)
        if (h.still) return
        val every = 51f + salt % 19; val t = (h.time + salt % 23) % every; if (t < 6f) { val x = 24f + t * 13f; val y = 16f - sin(t * 0.9f) * 9f + sin(t * 4f) * 1.5f; p.line(x - 2.4f, y + 1f + sin(t * 5f), x + 2.4f, y + 1f - sin(t * 5f), 1f, 0); p.block(x - 1f, y - 1f, x + 1f, y, 1f, 0) }
    }

}
