// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui.scenes

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/**
 * THE KITCHEN. Dinner for one, by a cook who is always in time. The kick is dough slammed on the counter, the snare a
 * cleaver on a carrot (it gets shorter), the hats the stove. TUNE is the size of the portions, DECAY how long things
 * sizzle, swing and spin, TONE the lights and the crumbs, DIRT how hard the counter jumps and the flour in the air.
 */
internal class KitchenScene(cols: Int, rows: Int, seed: Int) : Scene {
    private val pen = Pen(cols, rows)
    private val h = DrumHands()
    private val salt: Int
    private val slices: Int
    private val top = 31f

    init { val r = SceneRandom(seed); salt = r.int(9999); slices = 7 + r.int(4) }

    override fun frame(input: SceneInput, out: SceneCanvas) {
        h.hear(input); val p = pen; p.begin(out, h); val j = h.jolt() * 0.7f; p.dy = j
        p.h(0f, 95f, top, 0.7f, 2)
        below()
        p.dy = j * 0.4f
        shelf(); rail(); p.dim = 1f
        p.dy = j
        dough(); mallet(); bowl(); carrot(); stove()
        p.dim = 1f; p.motes(h.dust, h.time, 1, salt)
        mouse()
    }

    private fun dough() {
        val p = pen; val s = Pad.KICK; p.dim = h.awake(s); val x = 12.5f; val k = 0.75f + 0.25f * h.size; val up = h.up[s]
        val spread = if (up > 0.03f) 0f else if (h.age[s] > 9f) 0.55f else 0.55f + 0.45f * exp(-h.age[s] * 3f) + h.shake(s, 6f, 0.1f) * 0.25f
        val rx = (5.6f + 3.6f * spread) * k; val ry = (4.4f - 2f * spread) * k; val y = top - 0.8f - ry - up * 8.5f
        val g = h.snap(s, 0.09f)
        p.oval(x, y, rx, ry, 0.72f + 0.28f * g, if (g > 0.35f) 4 else 3)
        // two hands: on it as it goes up, off it when it lands
        val off = if (up > 0.03f) 0f else min(1f, h.age[s] * 6f)
        val hy = y - off * 5f; val hx = rx + 0.6f + off * 1.5f
        p.oval(x - hx, hy, 1.3f, 1.2f, 1f, 0); p.oval(x + hx, hy, 1.3f, 1.2f, 1f, 0)
        p.line(x - hx - 0.6f, hy - 1f, x - hx - 2f, hy - 5f, 0.45f, 0); p.line(x + hx + 0.6f, hy - 1f, x + hx + 2f, hy - 5f, 0.45f, 0)
        val flour = 5 + (h.dust * 12f).toInt() + (h.drive * 5f).toInt()
        p.bits(x - rx, top - 1f, h.age[s], 9f, flour, 3.3f, 4.6f, 0.45f, 0.9f * h.vel[s], 4, salt, 0.5f); p.bits(x + rx, top - 1f, h.age[s], 9f, flour, 4.8f, 6.1f, 0.45f, 0.9f * h.vel[s], 4, salt + 20, 0.5f)
    }

    /** The second kick: a mallet on a steak. */
    private fun mallet() {
        val p = pen; val s = Pad.KICK2; p.dim = h.awake(s); val g = h.snap(s, 0.06f); val x = 29f; val flat = h.swing(s, 9f, 0.06f) * 0.7f
        p.oval(x, top - 1.6f, 4f + flat, 1.3f - flat * 0.4f, 0.6f + 0.4f * g, 1)
        val a = maxOf(h.up[s] * 1.15f, h.hop(s, 0.22f, 0.4f) * 0.4f, if (h.age[s] > 0.3f) 0.12f else 0f)
        val hx = 36.5f; val hy = top - 3.2f; val ex = hx - cos(a) * 7.5f; val ey = hy - sin(a) * 7.5f
        p.line(hx, hy, ex, ey, 0.8f, 0); val nx = sin(a); val ny = cos(a)
        for (i in 0..1) p.line(ex - cos(a) * i + nx * 2f, ey - sin(a) * i - ny * 2f, ex - cos(a) * i - nx * 1.4f, ey - sin(a) * i + ny * 1.4f, 1f, if (g > 0.3f) 4 else 3)
        p.oval(hx + 0.6f, hy, 1f, 1f, 1f, 0)
    }

    /** The rim: an egg tapped on the bowl. */
    private fun bowl() {
        val p = pen; val s = Pad.PERC; p.dim = h.awake(s); val x = 41.5f; val g = h.snap(s, 0.06f); val e = if (h.age[s] < 0.05f) 0f else 1.2f + h.up[s] * 3.4f
        p.arc(x, top - 4.4f, 3.6f, 0.05f, 3.09f, 0.6f + 0.4f * g, if (g > 0.3f) 4 else 2)
        p.oval(x + 3.4f + e * 0.3f, top - 6f - e, 1.1f, 1.4f, 1f, 0)
        p.bits(x + 3f, top - 5f, h.age[s], 3.5f, 3, 3.6f, 5.8f, 0.2f, h.vel[s], 4, salt + h.count[s])
    }

    /** The snare: chop. One slice shorter every time; then a new carrot rolls in. */
    private fun carrot() {
        val p = pen; val s = Pad.SNARE; p.dim = h.awake(s); val g = h.snap(s, 0.07f); val n = h.count[s] % slices; val x = 54f; val k = 0.8f + 0.2f * h.size
        p.h(47f, 68f, top - 1f, 0.45f, 1)
        val whole = 13f; val left = whole * (1f - n.toFloat() / slices); val roll = if (n == 0 && h.count[s] > 0) (1f - min(1f, h.age[s] * 2.5f)) * 14f else 0f
        var i = 0f
        while (i < left) { val q = (left - i) / whole; val r = 0.5f + 2.2f * k * (0.35f + 0.65f * (i + whole - left) / whole); p.block(x + 0.8f + i + roll, top - 2f - r * 1.2f, x + 1.2f + i + roll, top - 2f, 0.85f - 0.15f * q, 2); i += 0.8f }
        val leaf = x + 1.5f + left + roll; p.line(leaf, top - 3.4f, leaf + 3f, top - 6f, 0.7f, 3); p.line(leaf, top - 3.4f, leaf + 3.6f, top - 3.8f, 0.7f, 3); p.line(leaf, top - 3.2f, leaf + 3f, top - 2f, 0.5f, 3)
        val jump = h.hop(s, 0.2f, 0.4f) * 3.2f
        for (c in 0 until n) { val f = if (c == n - 1) min(1f, h.age[s] * 9f) else 1f; val sx = x - 1f - f * (0.8f + (n - 1 - c) * 0.95f).coerceAtMost(6f); val y0 = top - 2f - (if (c > n - 4) jump * (1f - (n - 1 - c) * 0.25f) else 0f); p.v(sx, y0 - (1.6f + (c % 2)) * (0.6f + 0.4f * f), y0, 0.8f, if (c % 2 == 0) 2 else 3) }
        // the cleaver
        val y = top - 2f - maxOf(h.up[s] * 11f, h.hop(s, 0.16f, 0.4f) * 1.6f, if (h.age[s] > 0.16f) min(1f, (h.age[s] - 0.16f) * 5f) * 3f else 0f)
        p.block(x - 0.4f, y - 5f, x + 0.6f, y, 1f, 0); p.block(x + 0.6f, y - 5f, x + 6f, y - 2.6f + 0.4f, if (g > 0.3f) 1f else 0.82f, 0); p.h(x + 6.6f, x + 10f, y - 4.4f, 0.8f, 3); p.oval(x + 9.4f, y - 4.4f, 1.3f, 1.3f, 1f, 0)
        p.bits(x, top - 2f, h.age[s], 9f + 4f * h.drive, 6 + (h.drive * 5f).toInt(), 3.4f, 5.2f, 0.26f, h.vel[s], 4, salt + h.count[s], 0.8f)
    }

    /** The stove: a lighter's click for the closed hat, a sizzle for the open one, two pots that go bloop for the toms. */
    private fun stove() {
        val p = pen
        p.dim = maxOf(h.awake(Pad.OHAT), h.awake(Pad.CHAT)); p.box(71f, top - 3f, 80f, top - 1.6f, 0.75f, 3); p.line(80f, top - 3f, 83f, top - 4f, 0.7f, 2)
        val o = Pad.OHAT; val g = h.glow(o, 0.3f); val toss = maxOf(h.up[o], h.hop(o, 0.25f, 0.5f)) * 3f
        p.oval(75.5f, top - 4f - toss, 2.6f, 0.8f, 0.8f + 0.2f * g, 4); p.dot(75.5f, top - 4.4f - toss, 1f, 3)
        p.steam(75.5f, top - 5f, h.age[o], 0.32f * h.ring, 12f, 0.35f + 0.65f * h.vel[o], 4, salt + 3)
        val c = Pad.CHAT; val k = h.snap(c, 0.05f)
        for (i in 0..3) p.dot(72.5f + i * 2f, top - 0.2f, 0.4f + 0.6f * k, if (k > 0.2f) 4 else 1)
        p.dot(75.5f, 35f, 0.6f + 0.4f * k, 3)      // the knob clicks, the gas catches
        if (h.age[c] < 0.14f) { p.oval(75.5f, 35f, 1f + 1.6f * k, 1f + 1.4f * k, 0.2f + 0.8f * k, 4); p.dot(75.5f, 35f, 1f, 0); p.dot(70f, top - 1f, 1f, 0); p.line(69.4f, top - 2f, 68.4f, top - 3.4f, k + 0.2f, 4); p.line(69f, top - 0.8f, 67.6f, top - 1f, k + 0.2f, 4) }
        // something is always just about to boil
        if (!h.still) for (i in 0..2) { val t = (h.time * 0.35f + i / 3f) % 1f; p.pt(86f + sin(t * 6f + i) * 1.4f, top - 11f - t * 8f, 0.45f * (1f - t), 0) }
        for (i in 0..1) {
            val s = if (i == 0) Pad.TOM else Pad.TOMHI; p.dim = h.awake(s); val x = if (i == 0) 86f else 93f; val w = (if (i == 0) 3.6f else 2f); val t = if (i == 0) 7f else 4.6f
            val lid = maxOf(h.up[s] * 0.9f, h.hop(s, 0.3f / h.rate, 0.55f) * 3.6f); val tilt = h.shake(s, 7f, 0.1f) * 1.4f; val b = h.snap(s, 0.1f)
            p.v(x - w, top - t, top - 1f, 0.7f, 2); p.v(x + w, top - t, top - 1f, 0.7f, 2); p.h(x - w, x + w, top - 1f, 0.7f, 2)
            p.line(x - w - 0.4f, top - t - 1f - lid + tilt, x + w + 0.4f, top - t - 1f - lid - tilt, 0.8f + 0.2f * b, if (b > 0.25f) 4 else 3); p.dot(x, top - t - 2f - lid, 1f, 0)
            val a = h.age[s]; if (a < 0.5f) for (q in 0..2) p.pt(x + (q - 1) * w * 0.7f, top - t - 0.5f - a * 7f * (1f + 0.3f * q), (1f - a * 2f) * h.vel[s], 4)
        }
    }

    /** On the shelf: the egg timer (bell) and the toaster (FX). Under it, the oven gloves (clap). */
    private fun shelf() {
        val p = pen; p.h(1f, 40f, 12f, 0.45f, 1)
        p.dim = h.awake(Pad.BELL); val b = Pad.BELL; val g = h.glow(b, 0.3f); val j = h.shake(b, 15f, 0.2f) * 0.9f; val x = 6f + j
        p.ring(x, 8f, 3f, 0.75f + 0.25f * g, if (g > 0.3f) 4 else 3); val a = (h.pos * PI / 32.0).toFloat() - 1.57f; p.line(x, 8f, x + cos(a) * 2f, 8f + sin(a) * 2f, 1f, 0); p.dot(x - 2f, 4.4f, 0.8f, 3); p.dot(x + 2f, 4.4f, 0.8f, 3)
        if (g > 0.05f) { val r = 5f + h.age[b] * 8f; p.arc(x, 8f, r, 3.6f, 4.3f, g, 4); p.arc(x, 8f, r, 5.1f, 5.8f, g, 4) }
        val s = Pad.FX; p.dim = h.awake(s); val t = h.age[s]; val f = if (t < 0.7f) 4f * (t / 0.7f) * (1f - t / 0.7f) else 0f
        p.box(14f, 6f, 23f, 11f, 0.65f, 2); p.dot(24.4f, 7f + (if (t > 0.7f) h.up[s] * 3f else 0f), 0.9f, 3)
        val ty = 5.4f - f * (3f + 5f * h.vel[s]) + (if (t > 0.7f) h.up[s] * 2f else 0f); if (ty < 6f) for (i in 0..1) { val o = f * (if (i == 0) -1.4f else 1.4f); p.block(15.4f + i * 4f + o, ty - 1.4f, 17.6f + i * 4f + o, minOf(5.4f, ty + 1f), if (f > 0f) 1f else 0.6f + 0.4f * h.up[s], if (f > 0f) 4 else 3) }
        // gloves on a string
        val c = Pad.CLAP; p.dim = h.awake(c); val hit = h.snap(c, 0.07f); val open = if (h.age[c] < 0.07f) 0f else 0.5f + 0.7f * h.up[c] + h.shake(c, 3f, 0.25f) * 0.35f
        for (i in 0..1) { val m = if (i == 0) -1f else 1f; val gx = 34f + m * (1.4f + 3.6f * open); p.line(34f + m * 2.4f, 12f, gx, 14.4f, 0.35f, 1); p.oval(gx, 17.4f, 1.4f, 2.4f, 0.8f + 0.2f * hit, if (hit > 0.2f) 4 else 3); p.dot(gx - m * 1.6f, 16.4f, 0.8f, 3) }
        p.bits(34f, 17f, h.age[c], 7f, 6 + (h.dust * 8f).toInt(), 3.6f, 5.8f, 0.35f, h.vel[c], 0, salt + 60, 0.3f)
    }

    /** On the rail: a lid (cymbal), a ladle (ride), the salt (shaker). */
    private fun rail() {
        val p = pen; p.h(46f, 95f, 2f, 0.45f, 1)
        val c = Pad.CYMBAL; p.dim = h.awake(c); val g = h.glow(c, 0.6f); val a = h.shake(c, 1.7f, 0.6f) * 0.45f; val cx = 85f + sin(a) * 7f; val cy = 2f + cos(a) * 6.6f; val r = 4.6f
        p.line(85f, 2f, cx, cy - r, 0.4f, 1); p.ring(cx, cy, r, 0.65f + 0.35f * g, if (g > 0.35f) 4 else 3); p.dot(cx, cy, 1f, 0)
        if (g > 0.06f) { val q = r + 1.6f + (h.age[c] * 9f) % 5f; p.ring(cx, cy, q, g * 0.6f, 3) }
        val d = Pad.RIDE; p.dim = h.awake(d); val b = h.shake(d, 1.1f, 0.9f) * 0.55f; val lx = 72f + sin(b) * 9f; val ly = 2f + cos(b) * 9f; val dg = h.glow(d, 0.4f)
        p.line(72f, 2f, lx, ly, 0.65f, 2); p.arc(lx + 0.4f, ly, 1.9f, 0f, 3.14f, 0.7f + 0.3f * dg, if (dg > 0.3f) 4 else 3); if (dg > 0.07f) { p.pt(lx + 3.6f + h.age[d] * 3f, ly - 1f, dg, 4); p.pt(lx - 3.6f - h.age[d] * 3f, ly - 1f, dg, 4) }
        val s = Pad.SHAKER; p.dim = h.awake(s); val side = if (h.count[s] % 2 == 0) 1f else -1f; val q = min(1f, h.age[s] * 12f * h.rate); val o = side * (2f * q - 1f) * (if (p.big) 1.6f else 3f) * (0.4f + 0.6f * (if (h.age[s] > 9f) 0f else h.vel[s])); val sx = 60f + o
        p.block(sx - 1.2f, 7f, sx + 1.2f, 10.4f, 0.75f, 0); p.h(sx - 1.2f, sx + 1.2f, 11.4f, 0.9f, 3)
        val n = if (p.big) 6 else 3; if (h.age[s] < 0.35f) for (i in 0 until n) { val t = h.age[s] - i * 0.012f; if (t > 0f) p.pt(sx + (speck(salt + i + h.count[s] * 7) - 0.5f) * 3.4f, 12f + t * 26f, (0.4f + 0.6f * h.vel[s]) * (1f - t / 0.35f), 0) }
    }

    /** Below the counter: the pedal bin (pedal hat), the drawer that slams (ghost snare), the oven. */
    private fun below() {
        val p = pen
        val s = Pad.PEDAL; p.dim = h.awake(s); val lid = h.up[s] * 1.1f + h.hop(s, 0.12f, 0.4f) * 0.25f; val hit = h.snap(s, 0.05f)
        p.v(3.6f, 35f, 39f, 0.5f, 2); p.v(10.4f, 35f, 39f, 0.5f, 2); p.h(3.6f, 10.4f, 39f, 0.5f, 2); p.line(3.6f, 34f, 3.6f + cos(lid) * 7f, 34f - sin(lid) * 7f * 0.45f, 0.75f + 0.25f * hit, if (hit > 0.2f) 4 else 3); p.dot(12f, 39f - h.up[s], 0.9f, 0)
        if (hit > 0.08f) { p.dot(2f, 33f, hit, 4); p.dot(11.6f, 32.6f, hit, 4); p.dot(7f, 36.6f, hit, 3) }
        val d = Pad.SNARE2; p.dim = h.awake(d); val o = h.up[d] * 5f + h.hop(d, 0.12f, 0.4f) * 0.7f; val dg = h.snap(d, 0.06f)
        p.box(30f, 33f, 46f, 39f, 0.28f, 1); p.box(31f - o * 0.3f, 34f + o * 0.35f, 45f + o * 0.3f, 37f + o * 0.35f, 0.5f + 0.5f * dg, if (dg > 0.2f) 4 else 2); p.h(36f, 40f, 35.5f + o * 0.35f, 1f, 0)
        p.dim = 1f; p.box(70f, 33f, 92f, 39f, 0.4f, 1); val warm = 0.22f + 0.3f * h.glow(Pad.KICK, 0.3f); var x = 73f; while (x < 90f) { p.dot(x, 36f + (if (x.toInt() % 4 == 1) 1f else 0f), warm, 2); x += if (p.big) 2f else 4f }
        p.v(20f, 33f, 39f, 0.2f, 1); p.v(58f, 33f, 39f, 0.2f, 1); p.dot(56f, 35f, 0.4f, 2)
    }

    /** The surprise: a mouse, along the skirting, with a piece of the carrot. */
    private fun mouse() {
        if (h.still) return
        val every = 49f + salt % 23; val t = (h.time + salt % 27) % every; if (t > 5f) return
        // it stops halfway to listen
        val q = if (t < 1.8f) t / 1.8f * 0.5f else if (t < 3.2f) 0.5f else 0.5f + (t - 3.2f) / 1.8f * 0.5f; val x = -4f + q * 104f; val p = pen; p.dy = 0f
        p.block(x - 1.4f, 37.6f, x + 1f, 38.6f, 1f, 0); p.dot(x + 1.8f, 38f, 1f, 0); p.dot(x + 0.8f, 36.6f, 1f, 0); p.line(x - 2f, 38.4f, x - 5f, 37.6f + abs(sin(t * 9f)), 0.6f, 0); p.dot(x + 3f, 38f, 1f, 2)
    }
}
