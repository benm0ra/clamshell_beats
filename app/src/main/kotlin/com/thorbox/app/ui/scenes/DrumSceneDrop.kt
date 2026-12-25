// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui.scenes

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/**
 * DROP TEST. Sixteen things over two springy floors: heavy ones fall the whole height on the lower, tin and glass on the
 * upper. A string winds each one up before its beat, lets go, and it lands on the hit; the floor takes the dent and
 * passes a wave along. TUNE is how big they are and how fast the floor springs, DECAY how long it wobbles, TONE the lights
 * and the sparks, DIRT how deep the floor gives and what the kick shakes loose.
 */
internal class DropScene(cols: Int, rows: Int, seed: Int) : Scene {
    private val pen = Pen(cols, rows)
    private val h = DrumHands()
    private val salt: Int
    // where each pad's thing lands, how heavy it is, how wide a dent
    private val at = floatArrayOf(14f, 42f, 61f, 45f, 57f, 71.5f, 91f, 88f, 30f, 52f, 63f, 50.5f, 81.5f, 70f, 78f, 39f)
    private val heft = floatArrayOf(4.6f, 2.4f, 1.8f, 0.7f, 0.9f, 2.4f, 1.1f, 1.5f, 3f, 1.4f, 0.8f, 0.7f, 1.7f, 0.9f, 1f, 1f)
    private val wide = floatArrayOf(9f, 6f, 6f, 2.5f, 3f, 6f, 3f, 6f, 7f, 4f, 3.5f, 2.5f, 5f, 3f, 4f, 3f)
    private val weight: Int
    private val sag = FloatArray(cols)
    private val sagUp = FloatArray(cols)
    private val low = 35f
    private val high = 16f
    private val edge = 34f                       // where the upper floor starts

    init {
        val r = SceneRandom(seed)
        salt = r.int(9999); weight = r.int(3)
        for (i in at.indices) at[i] += r.range(-0.7f, 0.7f)
    }

    private fun upstairs(s: Int) = s == Pad.CHAT || s == Pad.OHAT || s == Pad.PEDAL || s == Pad.SHAKER || s == Pad.BELL ||
        s == Pad.RIDE || s == Pad.CYMBAL || s == Pad.FX

    /** The dent at stage x now: under the thing that fell, with a wave running out of it. */
    private fun bend(line: FloatArray, upper: Boolean) {
        line.fill(0f)
        for (s in 0 until 16) {
            if (upstairs(s) != upper) continue
            val a = h.age[s]
            if (a > 2.2f * h.ring) continue
            val amp = heft[s] * h.vel[s] * h.size * (0.6f + 0.8f * h.drive) * exp(-a / (0.2f * h.ring))
            if (amp < 0.05f) continue
            val dip = amp * cos(6.2832f * 5.5f * h.rate * a)
            val run = a * 95f                    // the wave's front, in dots
            for (c in line.indices) {
                val d = abs(c / pen.sx - at[s])
                val w = wide[s] * h.size
                val near = d / w
                if (near < 3f) line[c] += dip * exp(-near * near)
                val f = (d - run) / 3.2f
                if (f in -2.5f..2.5f && d > w) line[c] -= amp * 0.4f * exp(-f * f)
            }
        }
        // both ends are nailed down
        for (c in line.indices) {
            val x = c / pen.sx
            val e = min(x - (if (upper) edge else 0f), 95f - x) / 6f
            // left alone, the floors breathe
            line[c] = (line[c] + h.idle * 0.45f * sin(x * 0.11f - h.time * 0.9f)) * e.coerceIn(0f, 1f)
        }
    }

    private fun floorAt(s: Int): Float {
        val l = if (upstairs(s)) sagUp else sag
        val c = (at[s] * pen.sx + 0.5f).toInt().coerceIn(0, l.size - 1)
        return (if (upstairs(s)) high else low) - 0.6f + l[c]
    }

    override fun frame(input: SceneInput, out: SceneCanvas) {
        val p = pen
        h.hear(input); p.begin(out, h)
        bend(sag, false); bend(sagUp, true)
        // the floors
        for (c in sag.indices) {
            val x = c / p.sx
            val lit = min(1f, abs(sag[c]) * 0.35f)
            p.pt(x, low + sag[c], 0.55f + 0.45f * lit, if (lit > 0.3f) 3 else 2)
            if (x >= edge) { val l2 = min(1f, abs(sagUp[c]) * 0.5f); p.pt(x, high + sagUp[c], 0.45f + 0.5f * l2, if (l2 > 0.3f) 3 else 2) }
        }
        p.v(edge - 1f, high - 2f, high + 2f, 0.4f, 1)
        p.v(0f, low - 2f, 39f, 0.4f, 1); p.v(95f, 0f, 39f, 0.3f, 1)
        for (s in 0 until 16) { p.dim = h.awake(s); thing(s) }
        p.dim = 1f
        // the kick shakes dust out of the ceiling
        val a = h.age[Pad.KICK]
        val fall = (h.dust * 16f * h.vel[Pad.KICK]).toInt()
        if (a < 1.6f) for (i in 0 until fall) {
            val x = speck(salt + i) * 95f; val t = a - speck(salt + i + 30) * 0.3f
            if (t > 0f) p.pt(x + sin(t * 4f + i) * 0.8f, t * (9f + 9f * speck(i)), 0.4f * (1f - a / 1.6f), 2)
        }
        p.motes(h.dust, h.time, 1, salt)
        moth()
    }

    /** One pad's thing: wound up, falling, landed, bouncing. */
    private fun thing(s: Int) {
        val p = pen
        val x = at[s]; val ground = floorAt(s)
        val room = if (upstairs(s)) 11f else if (s == Pad.KICK || s == Pad.KICK2) 24f else 10f
        val heavy = 1f / heft[s]
        val bounce = h.hop(s, 0.34f / h.rate, 0.62f) * (2f + 3.4f * heavy)
        val lift = h.up[s] * room
        val y = ground - maxOf(lift, bounce)     // the thing's underside
        val lit = min(1f, 0.42f + 0.3f * h.up[s] + 0.9f * h.glow(s, 0.16f))
        val hit = h.snap(s, 0.05f)
        val hot = if (hit > 0.35f) 4 else 3
        val k = h.size
        val top: Float
        when (s) {
            Pad.KICK -> {                        // a cartoon weight: 1 TON
                val w = 6.5f * k; val t = 8f * k; top = y - t - 2f
                val n = (t * p.sy + 0.5f).toInt().coerceAtLeast(2)
                for (i in 0..n) { val q = i.toFloat() / n; p.line(x - w * (0.62f + 0.38f * q), y - t * (1f - q), x + w * (0.62f + 0.38f * q), y - t * (1f - q), if (i == 0 || i == n) lit else lit * 0.72f, if (hit > 0.3f) 3 else 2) }
                p.arc(x, y - t - 0.6f, 1.6f, 3.14f, 6.28f, lit, 0)
                if (p.big) {                     // its number, by seed
                    p.v(x - 2.5f, y - t * 0.72f, y - t * 0.28f, 1f, 0)
                    if (weight != 1) p.box(x, y - t * 0.72f, x + 2.4f, y - t * 0.28f, 1f, 0) else { p.v(x + 0.6f, y - t * 0.72f, y - t * 0.28f, 1f, 0); p.v(x + 2.6f, y - t * 0.72f, y - t * 0.28f, 1f, 0) }
                }
                p.bits(x, ground, h.age[s], 13f, 4 + (h.drive * 10f).toInt(), 3.3f, 6.1f, 0.4f, 0.9f * h.vel[s], 4, salt)
            }
            Pad.KICK2 -> {                       // a kettlebell
                val r = 3.4f * k; top = y - 2f * r - 2.4f
                p.oval(x, y - r, r, r, lit, if (hit > 0.3f) 3 else 2); p.arc(x, y - 2f * r - 0.4f, 1.9f, 3f, 6.42f, lit, 0)
            }
            Pad.SNARE -> {                       // a crate: it rattles
                val w = 4.2f * k; val t = 6.4f * k; top = y - t; val r = h.shake(s, 14f, 0.07f) * 1.4f
                p.box(x - w + r, y - t, x + w + r, y, lit, if (hit > 0.3f) 4 else 3)
                p.line(x - w + r, y - t, x + w + r, y, lit * 0.75f, 3); p.line(x + w + r, y - t, x - w + r, y, lit * 0.75f, 3)
                p.bits(x, ground - 1f, h.age[s], 8f, 5 + (h.drive * 6f).toInt(), 3.3f, 6.1f, 0.22f, h.vel[s], 0, salt + 3, 0.4f)
            }
            Pad.SNARE2 -> { val w = 2.4f * k; top = y - 4f * k; p.box(x - w, top, x + w, y, lit, hot); p.h(x - w, x + w, y - 2f * k, lit * 0.6f, 2) }
            Pad.CLAP -> {                        // a book held open that slaps shut
                val open = if (h.age[s] < 0.09f) 0f else min(1f, 0.55f + 0.5f * h.up[s]); val t = 7f * k; top = y - t
                p.line(x, y, x - 5f * k * open - 0.6f, y - t, lit, 0); p.line(x, y, x + 5f * k * open + 0.6f, y - t, lit, 0)
                if (h.age[s] < 0.2f) for (i in -1..1) p.line(x + i * 3f, y - t - 1.5f, x + i * 4.5f, y - t - 3.5f, hit * 1.2f, 4)
            }
            Pad.TOM -> { val r = 3.9f * k; val sq = h.swing(s, 7f, 0.09f) * 0.9f; top = y - 2f * r; ball(x, y, r, sq, lit, 2) }
            Pad.TOMHI -> { val r = 2.7f * k; val sq = h.swing(s, 9f, 0.08f) * 0.7f; top = y - 2f * r; ball(x, y, r, sq, lit, 3) }
            Pad.PERC -> {                        // a wooden peg that falls over a little each time and rights itself
                val lean = h.shake(s, 6f, 0.12f) * 2.6f; top = y - 5f * k
                p.line(x, y, x + lean, top, lit, 4); p.line(x + 1f, y, x + 1f + lean, top, lit, 4)
            }
            Pad.CHAT -> { top = y - 1f; p.block(x - 0.5f, y - 1f, x + 0.5f, y, min(1f, lit + 0.2f), if (hit > 0.2f) 0 else 4) }      // a pea
            Pad.PEDAL -> {                       // a coin: lands flat, spins on edge on its way up
                val turn = if (h.up[s] > 0.02f || h.age[s] < 0.25f) abs(cos((h.up[s] * 5f + h.age[s] * 20f))) else 1f
                top = y - 1f; p.line(x - 1.6f * turn, y, x + 1.6f * turn, y, min(1f, lit + 0.1f), hot)
                if (turn < 0.5f) p.v(x, y - 1.5f, y, lit, hot)
            }
            Pad.OHAT -> {                        // a tambourine: it goes on shivering
                val j = h.shake(s, 17f, 0.16f) * 1.1f; top = y - 4.4f
                p.ring(x + j, y - 2.2f, 2.2f * k, lit, hot)
                val g = h.glow(s, 0.3f); if (g > 0.08f) { p.dot(x - 4f, y - 3f - j, g, 4); p.dot(x + 4f, y - 3f + j, g, 4); p.dot(x, y - 6f + j, g, 4) }
            }
            Pad.SHAKER -> {                      // a bag of beans
                top = y - 3f; val fat = 1.6f + h.snap(s, 0.08f) * 1.4f
                p.oval(x, y - 1.2f, fat + 0.6f, 1.6f, lit, 2); p.dot(x, y - 3f, lit, 3)
                p.bits(x, y - 2f, h.age[s], 4.5f, 5, 3.6f, 5.8f, 0.26f, 0.9f * h.vel[s] + 0.1f, 4, salt + h.count[s], 0.9f)
            }
            Pad.BELL -> {
                val j = h.shake(s, 5f, 0.3f) * 1.8f; top = y - 4.6f
                p.line(x + j * 0.2f, y - 4.4f, x - 2.4f + j, y - 0.6f, lit, 3); p.line(x + j * 0.2f, y - 4.4f, x + 2.4f + j, y - 0.6f, lit, 3); p.line(x - 2.6f + j, y - 0.4f, x + 2.6f + j, y - 0.4f, lit, 4)
                val g = h.glow(s, 0.25f); if (g > 0.06f) { val r = 3.5f + h.age[s] * 9f; p.arc(x, y - 3f, r, 3.6f, 4.3f, g, 4); p.arc(x, y - 3f, r, 5.1f, 5.8f, g, 4) }
            }
            Pad.RIDE -> {                        // a hoop on edge, rolling where it stands
                val roll = h.shake(s, 1.4f, 0.7f) * 1.6f; top = y - 6f; val r = 2.9f
                p.ring(x + roll, y - r, r, lit, 3); val a = roll * 1.2f + h.count[s]; p.line(x + roll - cos(a) * r, y - r - sin(a) * r, x + roll + cos(a) * r, y - r + sin(a) * r, lit * 0.7f, 2)
            }
            Pad.CYMBAL -> {                      // a plate, wobbling round its rim until it lies still
                val g = h.glow(s, 0.55f); val spin = h.age[s] * (10f + 14f * (1f - min(1f, g))); val tilt = g * 3f; val w = 5.6f * k; top = y - 1f - tilt
                p.line(x - w, y - 1f - tilt * (0.5f + 0.5f * cos(spin)), x + w, y - 1f - tilt * (0.5f - 0.5f * cos(spin)), min(1f, 0.5f + g), if (g > 0.25f) 4 else 3)
                p.line(x - w * 0.4f, y - 0.3f, x + w * 0.4f, y - 0.3f, 0.4f, 2)
            }
            else -> {                            // FX: a horseshoe magnet that lets a bolt go
                top = y - 4f; p.v(x - 1.6f, y - 3f, y, lit, 1); p.v(x + 1.6f, y - 3f, y, lit, 1); p.h(x - 1.2f, x + 1.2f, y - 4f, lit, 1); p.dot(x - 1.6f, y, 1f, 0); p.dot(x + 1.6f, y, 1f, 0)
                val g = h.glow(s, 0.14f)
                if (g > 0.06f) { var bx = x; var by = y - 5f; for (i in 0 until 4) { val nx = x + (speck(salt + h.count[s] * 9 + i + (h.age[s] * 22f).toInt() * 31) - 0.5f) * 6f; val ny = by - 2.6f; p.line(bx, by, nx, ny, min(1f, g * 1.5f), 4); bx = nx; by = ny } }
            }
        }
        // the string, only while it is holding something
        if (lift > 0.4f && lift >= bounce) p.line(x, if (upstairs(s) || !pen.big && s == Pad.KICK || x < edge) 0f else high + 1f, x, top - 0.6f, 0.2f + 0.12f * h.up[s], 1)
    }

    private fun ball(x: Float, y: Float, r: Float, squash: Float, lit: Float, slot: Int) {
        val p = pen; val ry = r - squash; val rx = r + squash * 0.7f
        p.oval(x, y - ry, rx, ry, lit * 0.75f, slot); p.dot(x - r * 0.35f, y - ry - r * 0.35f, lit, 0)
    }

    /** Now and then a moth crosses the hall. It is in no hurry and it is not on the beat. */
    private fun moth() {
        if (h.still) return
        val every = 47f + salt % 23; val t = (h.time + salt % 31) % every
        if (t > 9f) return
        val x = 98f - t * 11.5f; val y = 7f + sin(t * 2.3f) * 4f + sin(t * 5.1f) * 1.5f; val flap = abs(sin(t * 16f)) * 1.6f
        pen.pt(x, y, 0.9f, 0); pen.pt(x - 1f, y - flap, 0.7f, 0); pen.pt(x + 1f, y - flap, 0.7f, 0)
    }
}
