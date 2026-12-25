// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui.scenes

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/**
 * THE LEAKS. An attic on a wet night, a pot under every drip. A drop swells on the rafter, lets go, and lands on the
 * hit: a bathtub for the kick, a tray for the snare, an oil heater that spits for the hats, an umbrella for the cymbal.
 * TUNE is how full the pots are (low: big and full), DECAY how long the water rocks and the steam hangs, TONE the
 * lights and the splashes, DIRT how hard it is raining, and the cobwebs.
 */
internal class LeaksScene(cols: Int, rows: Int, seed: Int) : Scene {
    private val pen = Pen(cols, rows)
    private val h = DrumHands()
    private val salt: Int
    private val floor = 38f
    private val drip = 0.42f                     // seconds a drop takes to fall the whole height

    init { val r = SceneRandom(seed); salt = r.int(9999) }

    private fun roof(x: Float) = 1f + abs(x - 40f) * 0.115f

    override fun frame(input: SceneInput, out: SceneCanvas) {
        h.hear(input); val p = pen; p.begin(out, h); p.dy = h.jolt() * 0.45f
        p.line(0f, roof(0f), 40f, roof(40f), 0.5f, 1); p.line(40f, roof(40f), 95f, roof(95f), 0.5f, 1)
        p.h(0f, 95f, 39f, 0.42f, 1)
        for (i in 0 until 6) { val x = 6f + i * 17f; p.line(x, roof(x) + 1f, x + 1.5f, roof(x) + 2.2f, 0.4f, 2) }
        rainOnRoof()
        tub(); bucket(); tray(); mugs(); window(); umbrella(); lampshade(); jars(); shelf()
        p.dim = 1f; cobweb(); p.motes(h.dust * 0.7f, h.time, 1, salt)
    }

    /** The drop for pad [s] from (x, y0) to y1: swelling, falling, there on the hit. [r] is its size. */
    private fun drop(s: Int, x: Float, y0: Float, y1: Float, r: Float) {
        val p = pen; val fall = drip * (0.55f + 0.45f * (y1 - y0) / 36f); val e = h.eta[s]
        if (e < fall) {
            val q = 1f - e / fall; val y = y0 + (y1 - y0) * q * q; val big = r * (0.7f + 0.4f * h.due[s])
            if (big > 1f) p.oval(x, y - big * 0.4f, big * 0.8f, big * (1f + 0.3f * q), 1f, 0) else p.line(x, y - 1.2f * q - 0.4f, x, y, 1f, 0)
            if (big > 1f) p.line(x, y - big * 1.4f - 2f * q, x, y - big, 0.7f, 0)
        } else {
            // the next one gathers; with nothing expected there is still a little damp
            val wet = if (h.still) 0.4f else min(1f, h.age[s] * 0.5f) * (0.5f + 0.5f * exp(-(e - fall) * 3f))
            p.dot(x, y0, 0.35f + 0.5f * wet, 0)
            if (e - fall < 0.35f) p.oval(x, y0 + 0.6f, 0.5f + 0.4f * r * (1f - (e - fall) / 0.35f), 0.5f + 0.5f * r * (1f - (e - fall) / 0.35f), 0.9f, 0)
        }
    }

    /** Water in a pot, rocking after the hit. */
    private fun water(s: Int, x0: Float, x1: Float, y: Float, deep: Float) {
        val p = pen; val n = ((x1 - x0) * p.sx).toInt().coerceAtLeast(1); val a = h.age[s]; val g = h.glow(s, 0.45f)
        val hue = if (g > 0.35f) 4 else 3
        for (i in 0..n) {
            val q = i.toFloat() / n; val m = q * 2f - 1f
            val wave = if (g > 0.01f) g * deep * cos(m * 5f - 6.28f * 2.2f * h.rate * a) * cos(6.2832f * 2.4f * h.rate * a) else 0f
            p.pt(x0 + (x1 - x0) * q, y + wave, 0.55f + 0.45f * g, hue)
        }
    }

    private fun full() = (h.size - 0.75f) / 0.6f   // 0 nearly empty … 1 to the brim

    private fun tub() {
        val p = pen; val s = Pad.KICK; p.dim = h.awake(s); val r = h.shake(s, 7f, 0.1f) * (0.8f + h.drive); val y = 33.5f - 3.5f * full(); val g = h.glow(s, 0.12f)
        p.line(3f, 28f + r, 5f, 37f, 0.75f, 2); p.line(26f, 28f - r, 24f, 37f, 0.75f, 2); p.h(5f, 24f, 37f, 0.75f, 2); p.h(1.6f, 3.4f, 28f, 0.8f, 2); p.h(25.6f, 27.4f, 28f, 0.8f, 2)
        p.dot(6f, 38f, 0.7f, 2); p.dot(23f, 38f, 0.7f, 2)
        // a tap, by seed
        if (salt % 2 == 0) { p.v(28.5f, 24f, 28f, 0.4f, 1); p.h(26f, 28.5f, 24f, 0.4f, 1) }
        water(s, 4.6f, 24.4f, y, 2.6f)
        drop(s, 14.5f, roof(14.5f) + 1f, y, 2.3f)
        p.bits(14.5f, y, h.age[s], 13f + 4f * h.drive, if (p.big) 11 else 6, 3.75f, 5.67f, 0.5f, 0.35f + 0.65f * h.vel[s], 0, salt, 1.5f)
        if (g > 0.05f) { p.v(14.5f, y - 7f * g, y, g, 0); p.v(13f, y - 4f * g, y, g, 4); p.v(16f, y - 4f * g, y, g, 4) }
        boat(y)
    }

    private fun bucket() {
        val p = pen; val s = Pad.KICK2; p.dim = h.awake(s); val r = h.shake(s, 9f, 0.09f)
        p.line(31f + r * 0.6f, 31f, 32.4f, 38f, 0.7f, 2); p.line(39f + r * 0.6f, 31f, 37.6f, 38f, 0.7f, 2); p.h(32.4f, 37.6f, 38f, 0.7f, 2); p.arc(35f + r, 31f, 4f, 3.4f, 6.02f, 0.3f, 1)
        val y = 34.4f - 2f * full(); water(s, 32.2f, 37.8f, y, 1.6f); drop(s, 35f, 22f, y, 1.5f)
        p.bits(35f, y, h.age[s], 8f, 6, 3.9f, 5.5f, 0.38f, 0.3f + 0.7f * h.vel[s], 0, salt + 5, 1.4f)
    }

    /** The snare: a tin tray on a stool. Flat, hard, sideways. */
    private fun tray() {
        val p = pen; val s = Pad.SNARE; p.dim = h.awake(s); val j = h.shake(s, 13f, 0.08f) * 1.5f; val hit = h.snap(s, 0.06f); val x = 49f
        p.line(x - 6f, 31f + j, x + 6f, 31f - j, 0.8f + 0.2f * hit, if (hit > 0.25f) 4 else 3); p.line(x - 6f, 31f + j, x - 7f, 30f + j, 0.8f, 3); p.line(x + 6f, 31f - j, x + 7f, 30f - j, 0.8f, 3)
        p.h(x - 4f, x + 4f, 33f, 0.4f, 1); p.line(x - 3.4f, 33f, x - 4.4f, 38f, 0.4f, 1); p.line(x + 3.4f, 33f, x + 4.4f, 38f, 0.4f, 1)
        drop(s, x, roof(x) + 1f, 30.4f, 1.4f)
        p.bits(x, 30f, h.age[s], 11f + 4f * h.drive, 8, 3.25f, 3.75f, 0.26f, 0.3f + 0.7f * h.vel[s], 0, salt + 11, 0.7f); p.bits(x, 30f, h.age[s], 11f + 4f * h.drive, 8, 5.67f, 6.17f, 0.26f, 0.3f + 0.7f * h.vel[s], 0, salt + 21, 0.7f)
        // the ghost: a saucer on the floor
        val g = Pad.SNARE2; p.dim = h.awake(g); val k = h.shake(g, 15f, 0.06f); val gh = h.snap(g, 0.06f); p.line(57f, 37.6f + k * 0.8f, 62f, 37.6f - k * 0.8f, 0.7f + 0.3f * gh, if (gh > 0.2f) 4 else 3)
        drop(g, 59.5f, 19f, 37f, 0.9f); p.bits(59.5f, 37f, h.age[g], 5f, 4, 3.5f, 5.9f, 0.2f, 0.3f + 0.7f * h.vel[g], 0, salt + 31, 0.6f)
    }

    /** The clap: two mugs and a pair of drops that go together. */
    private fun mugs() {
        val p = pen; val s = Pad.CLAP; p.dim = h.awake(s); val hit = h.snap(s, 0.08f)
        for (i in 0..1) {
            val x = 67f + i * 6.4f; val r = (if (i == 0) -1f else 1f) * h.shake(s, 10f, 0.08f) * 0.8f
            p.v(x - 1.6f + r, 35f, 38f, 0.7f, 2); p.v(x + 1.6f + r, 35f, 38f, 0.7f, 2); p.h(x - 1.6f, x + 1.6f, 38f, 0.7f, 2); p.dot(x + (if (i == 0) -2.6f else 2.6f) + r, 36.5f, 0.6f, 2)
            p.h(x - 0.6f, x + 0.6f, 36f, 0.5f + 0.5f * hit, if (hit > 0.2f) 4 else 3)
            drop(s, x, 22f, 35.4f, 1f); p.bits(x, 35f, h.age[s], 5f, 4, 4f, 5.4f, 0.24f, 0.3f + 0.7f * h.vel[s], 0, salt + 41 + i, 1f)
        }
    }

    /** The window: a gust of rain for the shaker, far lightning for the FX pad. */
    private fun window() {
        val p = pen; p.dim = maxOf(h.awake(Pad.SHAKER), h.awake(Pad.FX)); val x0 = 28f; val x1 = 42f; val y0 = 8f; val y1 = 20f
        p.box(x0, y0, x1, y1, 0.5f, 2); p.v(35f, y0, y1, 0.3f, 1); p.h(x0, x1, 14f, 0.3f, 1); p.h(x0 - 1f, x1 + 1f, y1 + 1f, 0.55f, 2)
        val g = h.glow(Pad.SHAKER, 0.09f); val n = if (p.big) 9 else 4
        if (g > 0.04f) for (i in 0 until n) {
            val t = (speck(salt + i + h.count[Pad.SHAKER] * 5) + h.age[Pad.SHAKER] * 4f); val y = y0 + 1f + (t % 1f) * 9f; val x = x1 - 1f - (speck(i + h.count[Pad.SHAKER] * 3) * 11f)
            p.line(x, y, x - 0.8f, y + 1.8f, min(1f, 0.25f + g), 0)
        }
        // a quiet night still runs down the glass
        if (h.idle > 0f) for (i in 0..2) { val y = y0 + 1f + ((h.time * (0.12f + 0.05f * i) + speck(salt + i)) % 1f) * 10f; p.pt(x0 + 3f + i * 4f, y, 0.7f * h.idle, 0) }
        val f = h.glow(Pad.FX, 0.13f)
        if (f > 0.05f) { var a = 37f; var y = y0 + 1f; for (i in 0 until 4) { val b = a + (if (i % 2 == 0) -3f else 1.6f) * (0.6f + speck(salt + i + h.count[Pad.FX])); p.line(a, y, b, y + 2.6f, min(1f, f * 1.6f), 4); a = b; y += 2.6f } }
        else if (h.up[Pad.FX] > 0.05f) p.h(x0 + 1f, x1 - 1f, y0 + 1f, 0.4f * h.up[Pad.FX], 3)
        // roofs across the road
        p.h(x0 + 1f, x0 + 4f, 18f, 0.3f, 1); p.h(x0 + 5f, x0 + 8f, 17f, 0.3f, 1); p.dot(x0 + 6f, 18f, 0.5f, 3)
    }

    /** The cymbal: an umbrella hung in the rafters; it throws the water off all round. */
    private fun umbrella() {
        val p = pen; val s = Pad.CYMBAL; p.dim = h.awake(s); val x = 59f; val r = 7.4f * (0.9f + 0.1f * h.size); val sw = h.shake(s, 1.3f, 0.5f) * 1.2f; val g = h.glow(s, 0.4f)
        p.arc(x + sw, 16f, r, 3.2f, 6.22f, 0.6f + 0.4f * g, if (g > 0.4f) 4 else 3); for (i in 0..3) p.arc(x + sw - r * 0.75f + i * r * 0.5f, 16f, r * 0.25f, 3.3f, 6.1f, 0.45f, 2)
        p.line(x + sw, 16f - r, x, roof(x), 0.35f, 1); p.line(x + sw, 9f, x + sw * 1.4f, 18.5f, 0.35f, 1)
        drop(s, x, roof(x) + 1f, 8.6f, 1.2f)
        if (g > 0.04f) { val a = h.age[s]; val n = if (p.big) 7 else 3; for (i in 0 until n) { val q = a * 1.7f - i * 0.05f; if (q > 0f && q < 1.4f) for (d in 0..1) { val m = if (d == 0) -1f else 1f; val t = min(1f, q) * 1.45f; val ox = x + sw + m * (sin(t) * (r + 1f) + maxOf(0f, q - 1f) * 7f); val oy = 16f - cos(t) * (r + 1f) + maxOf(0f, q - 1f) * 26f; p.pt(ox, oy, min(1f, 0.3f + g), 0) } } }
    }

    /** The ride: an old lampshade on a cord. It swings for bars. */
    private fun lampshade() {
        val p = pen; val s = Pad.RIDE; p.dim = h.awake(s); val g = h.glow(s, 0.5f); val a = h.shake(s, 0.8f, 1.6f) * 0.5f; val x0 = 80f; val y0 = roof(x0) + 0.6f; val x = x0 + sin(a) * 6f; val y = y0 + cos(a) * 5f
        p.line(x0, y0, x, y, 0.35f, 1); p.line(x - 1f, y, x - 3.2f, y + 3.4f, 0.75f, 3); p.line(x + 1f, y, x + 3.2f, y + 3.4f, 0.75f, 3); p.h(x - 1f, x + 1f, y, 0.7f, 3); p.h(x - 3.4f, x + 3.4f, y + 3.6f, 0.5f + 0.5f * g, if (g > 0.3f) 4 else 3)
        if (g > 0.05f) for (i in -1..1) p.pt(x + i * (2f + h.age[s] * 3f), y + 5.4f + h.age[s] * 2f, g, 4)
        drop(s, x0, y0, y0 + 4.4f, 0.8f)
    }

    private fun jars() {
        val p = pen
        for (i in 0..1) {
            val s = if (i == 0) Pad.TOM else Pad.TOMHI; p.dim = h.awake(s); val x = if (i == 0) 82f else 91.5f; val w = if (i == 0) 3.6f else 2.4f; val t = if (i == 0) 28.5f else 32f; val r = h.shake(s, 8f, 0.1f) * 0.7f
            p.v(x - w + r, t + 1.4f, floor, 0.65f, 2); p.v(x + w + r, t + 1.4f, floor, 0.65f, 2); p.h(x - w, x + w, floor, 0.65f, 2); p.h(x - w + 1f + r, x + w - 1f + r, t, 0.35f, 2)
            val y = floor - 1.6f - (floor - t - 3f) * (0.35f + 0.55f * full()); water(s, x - w + 1f, x + w - 1f, y, 1.3f)
            drop(s, x, 22f, y, 1.2f)
            val a = h.age[s]; if (a < 0.6f) for (k in 0..2) { val by = floor - 1f - a * (9f + k * 4f) - k; if (by > y) p.pt(x + sin(a * 20f + k * 2f), by, 0.9f * h.vel[s], 4) }
            p.bits(x, t, h.age[s], 6f, 4, 4.1f, 5.3f, 0.3f, 0.3f + 0.7f * h.vel[s], 0, salt + 51 + i, 1.3f)
        }
    }

    /** The shelf: the oil heater that spits (hats), a tin (rim), a bottle (bell), a tiny cup (pedal). */
    private fun shelf() {
        val p = pen; p.dim = maxOf(h.awake(Pad.CHAT), h.awake(Pad.OHAT)); p.h(66f, 95f, 21f, 0.6f, 2); p.dot(68f, 22f, 0.35f, 1); p.dot(93f, 22f, 0.35f, 1)
        val hot = maxOf(h.glow(Pad.CHAT, 0.05f), h.glow(Pad.OHAT, 0.3f))
        p.box(68f, 17f, 73f, 20f, 0.6f, 2); for (i in 0..1) p.dot(69.6f + i * 2f, 18.6f, 0.5f + 0.5f * hot, 1)
        drop(Pad.CHAT, 69f, roof(69f) + 1f, 16f, 0.5f); drop(Pad.OHAT, 72f, roof(72f) + 1f, 16f, 0.8f)
        val c = h.snap(Pad.CHAT, 0.035f); if (c > 0.05f) { p.h(68f, 70f, 16f, min(1f, 0.2f + c), 4); p.dot(68f, 14.6f, c, 4); p.dot(70f, 14.6f, c, 4); if (c > 0.5f || !p.big) { p.dot(67f, 13.6f, c, 4); p.dot(71f, 13.6f, c, 4) } }
        if (h.age[Pad.CHAT] < 0.14f) p.pt(69f, 14f - h.age[Pad.CHAT] * 24f * h.vel[Pad.CHAT], 0.7f * h.vel[Pad.CHAT], 0)
        p.steam(72f, 16f, h.age[Pad.OHAT], 0.3f * h.ring, 9f, 0.35f + 0.65f * h.vel[Pad.OHAT], 0, salt + 3)
        p.dim = h.awake(Pad.PERC); val t = h.shake(Pad.PERC, 11f, 0.07f) * 1.4f; p.box(78.6f + t, 18f, 81.4f + t, 20f, 0.65f + 0.35f * h.snap(Pad.PERC, 0.06f), if (h.snap(Pad.PERC, 0.06f) > 0.2f) 4 else 3); drop(Pad.PERC, 80f, 12.6f, 17.4f, 0.6f)
        p.dim = h.awake(Pad.BELL); val b = h.glow(Pad.BELL, 0.3f); val w = h.shake(Pad.BELL, 4f, 0.2f) * 0.8f; p.v(89f, 16.5f, 20f, 0.6f, 3); p.v(91f, 16.5f, 20f, 0.6f, 3); p.line(90f + w, 14f, 90f, 16f, 0.7f, 3); p.h(89f, 91f, 20f, 0.6f, 3)
        drop(Pad.BELL, 90f, roof(90f) + 0.6f, 13.4f, 0.6f); if (b > 0.05f) { val r = 2.5f + h.age[Pad.BELL] * 9f; p.arc(90f, 14f, r, 3.5f, 4.4f, b, 4); p.arc(90f, 14f, r, 5.1f, 5.9f, b, 4) }
        p.dim = h.awake(Pad.PEDAL); val q = h.snap(Pad.PEDAL, 0.04f); val hop = h.hop(Pad.PEDAL, 0.13f, 0.4f) * 1.8f
        // the thimble: so light it jumps
        p.h(75f, 76.4f, 20f - hop, 0.7f + 0.3f * q, if (q > 0.2f) 4 else 3); p.dot(74.6f, 19f - hop, 0.5f + 0.5f * q, 3); p.dot(77f, 19f - hop, 0.5f + 0.5f * q, 3); drop(Pad.PEDAL, 75.8f, roof(75.8f) + 1f, 19f, 0.4f)
        if (q > 0.06f) { p.dot(74.4f, 17f, q, 4); p.dot(77.2f, 17f, q, 4); p.dot(75.8f, 16f, q, 4) }
    }

    /** DIRT: the weather. */
    private fun rainOnRoof() {
        val p = pen; val n = (h.drive * (if (p.big) 26 else 9)).toInt()
        for (i in 0 until n) { val x = speck(salt + i + 200) * 95f; val t = (h.time * (2.4f + speck(i)) + speck(i + 77)) % 1f; if (roof(x) - 1f > 0.8f) p.pt(x, (roof(x) - 1f) * t, 0.5f, 0) else if (t < 0.12f) p.dot(x, 0f, 0.5f, 0) }
    }

    /** DIRT: a cobweb in the corner grows with it. */
    private fun cobweb() {
        val d = h.dust; if (d < 0.05f) return
        val p = pen; val r = 3f + d * 7f; val y = roof(0f) + 1f
        for (i in 0..3) { val a = i * 0.5f; p.line(0f, y, cos(a) * r, y + sin(a) * r, 0.24f, 1) }
        var k = 2.5f; while (k < r) { p.arc(0f, y, k, 0f, 1.5f, 0.24f, 1); k += 2.4f }
    }

    /** The surprise: every minute or so a paper boat crosses the bath. */
    private fun boat(y: Float) {
        if (h.still) return
        val every = 53f + salt % 21; val t = (h.time + salt % 33) % every; if (t > 14f) return
        val x = 6f + t / 14f * 16.5f; val r = sin(h.time * 2.4f) * 0.4f + h.shake(Pad.KICK, 2.4f, 0.4f) * 1.4f; val p = pen; val by = y - 0.8f + r
        p.line(x - 2.2f, by - 1f, x + 2.2f, by - 1f, 1f, 0); p.h(x - 1.2f, x + 1.2f, by, 0.9f, 0); p.line(x, by - 3.4f, x, by - 1f, 1f, 0); p.pt(x + 0.8f, by - 2.2f, 0.8f, 0)
    }

}
