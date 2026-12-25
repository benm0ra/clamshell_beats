// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui.scenes

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin

/**
 * THE NEIGHBOURS. The house cut open: sixteen flats in the same 4 × 4 as the pads (pad 1 bottom left), one noisy habit
 * each. Whoever makes the noise has the light on. TUNE is how quick (high) or lumbering (low) everybody is, DECAY how
 * long the lights and noises stay, TONE how bright they are, DIRT how hard the house shakes and what comes off the ceilings.
 */
internal class NeighboursScene(cols: Int, rows: Int, seed: Int) : Scene {
    private val pen = Pen(cols, rows)
    private val h = DrumHands()
    private val salt: Int
    private val paper = IntArray(16)             // each flat's wallpaper
    private var bx = 0f; private var by = 0f     // the flat being drawn: its left wall and its floor

    init { val r = SceneRandom(seed); salt = r.int(9999); for (i in 0 until 16) paper[i] = r.int(4) }

    private fun x(v: Float) = bx + v
    private fun y(v: Float) = by - v             // up from the floor

    override fun frame(input: SceneInput, out: SceneCanvas) {
        h.hear(input)
        val p = pen; p.begin(out, h)
        p.dy = h.jolt()
        for (r in 0 until 4) {
            // the kick runs up the house: each landing feels it a moment after the one below
            val a = h.age[Pad.KICK] - r * 0.045f
            val thud = if (a in 0f..1f) h.vel[Pad.KICK] * exp(-a / 0.09f) * (1f - r * 0.14f) else 0f
            for (c in 0 until 4) {
                val s = r * 4 + c
                bx = c * 24f; by = 39f - r * 10f
                val lamp = min(1f, maxOf(h.glow(s, 0.2f) * 1.15f, insomnia(s)))
                p.h(x(0f), x(if (c == 3) 23f else 24f), by, min(1f, 0.3f + 0.45f * lamp + 0.6f * thud), if (thud > 0.45f) 3 else if (lamp > 0.25f || thud > 0.15f) 2 else 1)
                p.dim = h.awake(s); room(s, lamp); p.dim = 1f
            }
        }
        for (c in 0..4) p.v(min(95f, c * 24f), 0f, 39f, 0.24f, 1)
        ceilings()
        cat()
    }

    /** A quiet house: one flat at a time still has the light on. */
    private fun insomnia(s: Int): Float {
        if (h.idle <= 0f) return 0f
        val t = h.time / 6f; val n = t.toInt(); val q = t - n
        return if ((speck(salt + n) * 16f).toInt() == s) h.idle * 0.5f * min(1f, min(q, 1f - q) * 6f) else 0f
    }

    private fun room(s: Int, lamp: Float) {
        val p = pen
        // lamp light: the wallpaper shows while somebody is up to something
        if (lamp > 0.05f) {
            val step = if (p.big) 3 else 4
            var j = 2
            while (j < 9) {
                var i = 2 + (if (paper[s] == 0) 0 else (j / 2 * paper[s]) % step)
                while (i < 23) { p.dot(x(i.toFloat()), y(j.toFloat()), 0.3f * lamp, if (lamp > 0.6f) 2 else 1); i += step }
                j += 2
            }
        }
        val on = min(1f, 0.5f + 0.5f * lamp + 0.25f * h.up[s]); val lead = min(1f, on + 0.2f)
        val up = h.up[s]; val hit = h.snap(s, 0.06f); val hot = if (hit > 0.3f) 4 else 3
        when (s) {
            Pad.KICK -> {                        // the weightlifter drops it
                val bar = 1.6f * h.size + maxOf(up * 6.6f, h.hop(s, 0.2f / h.rate, 0.5f) * 1.6f); val squat = if (up > 0.05f) 0f else 1f
                man(11.5f, 0f, squat, on)
                p.line(x(9.8f), y(4.2f - squat), x(8f), y(bar), on * 0.8f, 0); p.line(x(13.2f), y(4.2f - squat), x(15f), y(bar), on * 0.8f, 0)
                p.line(x(4f), y(bar), x(19f), y(bar), on, 3)
                for (i in 0..1) { val c = if (i == 0) 3.4f else 19.6f; p.oval(x(c), y(bar), 1.5f, 1.9f * h.size, min(1f, on + 0.1f), if (hit > 0.2f) 4 else 2) }
                p.bits(x(3.4f), y(0.5f), h.age[s], 5f, 4 + (h.drive * 4f).toInt(), 3.4f, 5.6f, 0.3f, h.vel[s], 4, salt); p.bits(x(19.6f), y(0.5f), h.age[s], 5f, 4 + (h.drive * 4f).toInt(), 3.8f, 6f, 0.3f, h.vel[s], 4, salt + 9)
            }
            Pad.SNARE -> {                       // hanging a picture
                val a = 0.05f - up * 1.9f - (if (h.age[s] < 0.3f) h.hop(s, 0.16f, 0.5f) * 0.5f else if (up < 0.02f) 0.5f else 0f)
                man(8f, 0f, 0f, on)
                val sx = 9.6f; val sy = 4.6f; val ex = sx + cos(a) * 8f; val ey = sy - sin(a) * 8f
                p.line(x(sx), y(sy), x(ex), y(ey), on, 0)
                val nx = sin(a); val ny = cos(a); p.line(x(ex + nx * 1.6f), y(ey + ny * 1.6f), x(ex - nx * 1.6f), y(ey - ny * 1.6f), lead, hot); p.line(x(ex + nx * 1.6f + cos(a)), y(ey + ny * 1.6f - sin(a)), x(ex - nx * 1.6f + cos(a)), y(ey - ny * 1.6f - sin(a)), lead, hot)
                val nail = 1f - (h.count[s] % 8) / 8f
                p.line(x(20f + 2f * (1f - nail)), y(4.4f), x(22.5f), y(4.4f), on, 4)
                p.bits(x(20f), y(4.4f), h.age[s], 5f, 5 + (h.drive * 4f).toInt(), 2f, 4.3f, 0.18f, h.vel[s], 4, salt + h.count[s], 0.3f)
            }
            Pad.CLAP -> {                        // applause for the television
                val open = if (h.age[s] < 0.08f) 0f else min(1f, 0.6f + up * 0.6f)
                man(14f, 0f, 1.2f, on)
                p.line(x(12.8f), y(3.4f), x(9.4f - 2.5f * open), y(5.2f + 0.6f * open), on, 0); p.line(x(15.2f), y(3.4f), x(10.4f + 6.5f * open), y(5.2f + 0.6f * open), on, 0)
                p.v(x(9.2f - 2.8f * open), y(4f), y(7f), lead, hot); p.v(x(10.4f + 7f * open), y(4f), y(7f), lead, hot)
                p.box(x(1.5f), y(4.5f), x(5f), y(1.5f), 0.45f, 2)
                if (hit > 0.1f) { p.line(x(9.8f), y(8f), x(9.8f), y(9f), hit * 1.3f, 4); p.line(x(7.6f), y(7.6f), x(6.6f), y(8.6f), hit * 1.3f, 4); p.line(x(12f), y(7.6f), x(13f), y(8.6f), hit * 1.3f, 4) }
            }
            Pad.CHAT -> {                        // a haircut
                val gape = if (h.age[s] < 0.045f) 0f else 0.32f + 0.25f * up
                p.oval(x(5.5f), y(3.2f), 2.6f, 2.9f, on * 0.5f, 2); for (i in 0..3) p.v(x(3.8f + i * 1.2f), y(6.2f), y(7f + speck(salt + i + h.count[s] / 4) * 1.4f), on, 3)
                for (i in 0..1) {
                    val a = 3.14f + (if (i == 0) gape else -gape); p.line(x(13f), y(6.4f), x(13f + cos(a) * 5f), y(6.4f + sin(a) * 5f), lead, 0)
                    p.line(x(13f), y(6.4f), x(16f), y(6.4f + (if (i == 0) -1f else 1f) * (0.5f + gape * 2.6f)), on * 0.8f, 0); p.ring(x(17.3f), y(6.4f + (if (i == 0) -1f else 1f) * (1f + gape * 2.6f)), 1.1f, on, hot)
                }
                p.bits(x(8f), y(6f), h.age[s], 3.5f, 3, 1f, 2.4f, 0.3f, h.vel[s], 4, salt + h.count[s] * 3)
            }
            Pad.OHAT -> {                        // ironing, a long hiss
                p.h(x(3f), x(17f), y(2.6f), on * 0.7f, 2); p.line(x(6f), y(2f), x(12f), y(0.4f), 0.35f, 1); p.line(x(14f), y(2f), x(8f), y(0.4f), 0.35f, 1)
                val slide = sin(h.count[s] * 2.1f + min(1f, h.age[s] * 5f)) * 2.5f; val lift = up * 2.2f; val ix = 9f + slide
                p.line(x(ix - 2.6f), y(3.6f + lift), x(ix + 2.6f), y(3.6f + lift), lead, 0); p.line(x(ix - 1.4f), y(4.6f + lift), x(ix + 2.4f), y(4.6f + lift), lead, 0); p.line(x(ix - 0.4f), y(6f + lift), x(ix + 2.4f), y(6f + lift), on, hot)
                p.steam(x(ix - 2.6f), y(4.4f), h.age[s], 0.3f * h.ring, 6f, 0.4f + 0.6f * h.vel[s], 4, salt)
                man(20f, 0f, 0f, on * 0.75f)
            }
            Pad.TOM -> {                         // the ball goes on bouncing indoors
                val sq = h.swing(s, 8f, 0.06f) * 0.8f; val r = 2f * min(1.25f, h.size); val b = maxOf(up * 4f, h.hop(s, 0.36f / h.rate, 0.7f) * 3f)
                p.oval(x(13f), y(r + 0.4f + b - sq * 0.4f), r + sq * 0.6f, r - sq, min(1f, on + 0.1f), hot)
                man(7f, 0f, 0f, on); p.line(x(8.4f), y(4.4f), x(11.6f), y(3.8f + b * 0.55f), on, 0)
            }
            Pad.PERC -> {                        // the grandfather clock: the bob knocks the case
                p.box(x(8f), y(8.6f), x(15f), y(1f), on * 0.6f, 2); p.ring(x(11.5f), y(6.8f), 1.3f, on, 3)
                val side = if (h.count[s] % 2 == 0) 1f else -1f; val a = side * (h.swing(s, 0.9f, 0.7f).let { if (h.age[s] > 6f) 0f else it }) - side * up * 0.9f + h.idle * 0.7f * sin(h.time * 2.6f)
                val lx = 11.5f + (if (h.age[s] < 0.05f) side * 2.6f else a * 2.6f)
                p.line(x(11.5f), y(5f), x(lx), y(2.4f), on, 0); p.dot(x(lx), y(2f), lead, hot)
                if (hit > 0.15f) { p.dot(x(11.5f + side * 5f), y(2f), hit, 4); p.dot(x(11.5f + side * 6f), y(3.4f), hit, 4) }
            }
            Pad.CYMBAL -> {                      // the good plates
                val a = h.age[s]; p.h(x(4f), x(13f), y(6.6f), on * 0.55f, 2)
                for (i in 0..2) p.v(x(5f + i * 1.4f), y(7f), y(8.4f), on * 0.7f, 3)
                if (up > 0.02f) p.oval(x(13f + up * 2.4f), y(1.2f + 6f * min(1f, up * 1.6f)), 1.8f, 0.7f, lead, 0)
                else if (a > 1.6f) p.oval(x(12f), y(7.6f), 1.6f, 0.7f, on, 0)
                val g = h.glow(s, 0.5f)
                if (g > 0.04f) { p.bits(x(15.5f), y(0.8f), a, 9f, 9, 3.4f, 6.1f, 0.55f, 0.5f + 0.5f * h.vel[s], 0, salt, 0.7f)
                    for (i in 0 until 7) { val d = (speck(salt + i) - 0.5f) * 13f * min(1f, a * 6f); p.dot(x(15f + d), y(1f), g, 4) } }
                man(20.5f, 0f, 0f, on * 0.75f)
            }
            Pad.KICK2 -> {                       // jumping on the bed
                val b = maxOf(up * 3f, h.hop(s, 0.3f / h.rate, 0.6f) * 2.6f); val dip = if (b < 0.1f) h.swing(s, 8f, 0.1f) * 1.4f else 0f
                p.v(x(3f), y(4.5f), y(0.5f), on * 0.6f, 2); p.v(x(19f), y(3f), y(0.5f), on * 0.6f, 2)
                p.line(x(3f), y(2.4f), x(11f), y(2.2f - dip), on, 3); p.line(x(11f), y(2.2f - dip), x(19f), y(2.4f), on, 3)
                kid(11f, 2.8f + b - dip * 0.6f, on); p.line(x(10f), y(5f + b), x(8f), y(5.4f + b * 1.25f), on, 0); p.line(x(12f), y(5f + b), x(14f), y(5.4f + b * 1.25f), on, 0)
            }
            Pad.SNARE2 -> {                      // somebody at the door
                val r = h.shake(s, 15f, 0.06f) * 1f; p.box(x(12f + r), y(8.4f), x(18f + r), y(1f), min(1f, on), if (hit > 0.25f) 4 else 2); p.dot(x(13.4f + r), y(4.4f), lead, 0)
                man(6f, 0f, 0f, on); val reach = if (h.age[s] < 0.07f) 11f else 9.4f - up * 2.6f
                p.line(x(7.4f), y(4.4f), x(reach), y(5.6f), on, 0); p.dot(x(reach), y(5.6f), lead, 0)
                if (hit > 0.12f) { p.dot(x(10.6f), y(7.6f), hit * 1.2f, 4); p.dot(x(9.4f), y(6.8f), hit, 4) }
            }
            Pad.SHAKER -> {                      // cocktails
                val side = if (h.count[s] % 2 == 0) 1f else -1f; val q = min(1f, h.age[s] * 11f * h.rate); val j = side * (1f - 2f * (1f - (1f - q) * (1f - q))) * min(1f, 0.35f + h.vel[s])
                man(8f, 0f, 0f, on); val cx = 14f + j * 1.2f; val cy = 5.4f + j * 1.6f
                p.line(x(9.4f), y(4.4f), x(cx), y(cy - 1f), on, 0); p.block(x(cx - 1f), y(cy + 1.6f), x(cx + 1f), y(cy - 1.4f), lead, hot); p.dot(x(cx), y(cy + 2.6f), lead, 0)
                p.h(x(16f), x(21f), y(2f), on * 0.6f, 2); p.v(x(18.5f), y(3f), y(4f), on * 0.6f, 3)
                if (hit > 0.2f) { p.dot(x(cx - 3f), y(cy + 1.4f), hit, 4); p.dot(x(cx + 3f), y(cy + 1.4f), hit, 4) }
            }
            Pad.PEDAL -> {                       // a foot that can't keep still, behind the newspaper
                p.v(x(4f), y(6f), y(0.5f), on * 0.5f, 2); p.h(x(4f), x(9f), y(2.4f), on * 0.5f, 2); p.oval(x(6.4f), y(7.4f), 1f, 1f, on, 0)
                p.box(x(8.6f), y(7.8f), x(13f), y(3.8f), on * 0.7f, 2); p.h(x(9.6f), x(12f), y(6.4f), on * 0.5f, 2); p.h(x(9.6f), x(12f), y(5.2f), on * 0.5f, 2)
                p.line(x(9f), y(2.6f), x(13f), y(2.6f), on * 0.8f, 0); p.line(x(13f), y(2.6f), x(14f), y(0.8f), on * 0.8f, 0)
                val toe = up * 3.2f + (if (h.age[s] > 0.05f && h.age[s] < 0.2f) h.vel[s] * 0.8f else 0f); p.line(x(14f), y(0.8f), x(18.6f), y(0.8f + toe), lead, if (hit > 0.2f) 4 else 0)
                if (hit > 0.15f) { p.dot(x(20f), y(1f), hit, 4); p.dot(x(20.6f), y(2.4f), hit, 4) }
            }
            Pad.TOMHI -> {                       // juggling: each hit is a catch, and straight up again
                man(11.5f, 0f, 0f, on); val t = min(1f, h.age[s] * 1.9f * h.rate); val side = if (h.count[s] % 2 == 0) 1f else -1f
                val f = if (h.age[s] > 6f) 0f else 4f * t * (1f - t) * (0.4f + 0.6f * h.vel[s]); val bxx = 11.5f + side * (4f - 8f * t)
                p.line(x(10f), y(4.4f), x(7.6f), y(3.6f + up), on, 0); p.line(x(13f), y(4.4f), x(15.4f), y(3.6f + up), on, 0)
                p.oval(x(bxx), y(4.8f + f * 3.6f), 1.05f, 1.05f, lead, hot); p.oval(x(11.5f - side * 4f), y(4.8f + up), 1.05f, 1.05f, on, 2)
            }
            Pad.BELL -> {                        // the telephone nobody answers
                val g = h.glow(s, 0.3f); val j = if (g > 0.05f) h.shake(s, 16f, 0.25f) * 1.4f else 0f; val l = up * 1.2f
                p.h(x(6f), x(17f), y(1.6f), on * 0.55f, 2); p.v(x(7.4f), y(1f), y(0f), 0.35f, 1); p.v(x(15.6f), y(1f), y(0f), 0.35f, 1)
                p.block(x(9f), y(4.2f), x(14f), y(2.4f), on * 0.8f, hot); p.dot(x(11.5f), y(3.4f), lead, 0)
                p.line(x(8f), y(5.8f + l + j), x(15f), y(5.8f + l - j), lead, 0); p.dot(x(8f), y(5f + l + j), lead, 0); p.dot(x(15f), y(5f + l - j), lead, 0)
                if (g > 0.05f) { p.arc(x(11.5f), y(5f), 6.6f + h.age[s] * 5f, 3.4f, 4.1f, g, 4); p.arc(x(11.5f), y(5f), 6.6f + h.age[s] * 5f, 5.3f, 6f, g, 4) }
            }
            Pad.RIDE -> {                        // a bicycle upside down: spin the wheel, watch it run down
                val a = h.age[s]; val turn = h.count[s] * 1.3f + h.vel[s] * 5f * h.ring * (1f - exp(-min(a, 9f) / (0.6f * h.ring)))
                p.ring(x(11f), y(4.6f), 3.7f, on, hot); for (i in 0..2) { val q = turn + i * 1.047f; p.line(x(11f + cos(q) * 3f), y(4.6f - sin(q) * 3f), x(11f - cos(q) * 3f), y(4.6f + sin(q) * 3f), on * 0.55f, 2) }
                p.line(x(11f), y(4.6f), x(16f), y(1f), on * 0.6f, 0); p.line(x(11f), y(4.6f), x(6.4f), y(0.6f), on * 0.6f, 0); p.dot(x(11f), y(4.6f), lead, 0)
            }
            else -> {                            // the student upstairs has built something
                for (i in 0..1) { val c = if (i == 0) 6f else 17f; p.v(x(c), y(5f), y(1f), on * 0.6f, 2); p.oval(x(c), y(6.4f), 1.4f, 1.4f, on, 0) }
                val g = maxOf(h.glow(s, 0.16f), 0f); val t = floor(h.age[s] * 24f).toInt()
                if (g > 0.05f) { var px = 7.6f; var py = 6.4f; for (i in 1..5) { val nx = 7.6f + i * 1.6f; val ny = if (i == 5) 6.4f else 6.4f + (speck(salt + t * 7 + i) - 0.5f) * 5f; p.line(x(px), y(py), x(nx), y(ny), min(1f, g * 1.7f), 4); px = nx; py = ny } }
                else if (up > 0.05f) { p.pt(x(7.6f + up * 2f), y(6.4f + sin(h.time * 40f)), up, 4); p.pt(x(15.4f - up * 2f), y(6.4f - sin(h.time * 40f)), up, 4) }
            }
        }
    }

    private fun man(cx: Float, foot: Float, crouch: Float, v: Float) {
        val p = pen; val f = foot
        p.oval(x(cx), y(f + 6.6f - crouch), 0.95f, 0.95f, v, 0); p.line(x(cx), y(f + 5f - crouch), x(cx), y(f + 2.6f - crouch), v * 0.85f, 0)
        if (p.big) { p.line(x(cx), y(f + 2.6f - crouch), x(cx - 1.2f - crouch * 0.4f), y(f + 0.7f), v * 0.7f, 0); p.line(x(cx), y(f + 2.6f - crouch), x(cx + 1.2f + crouch * 0.4f), y(f + 0.7f), v * 0.7f, 0) }
        else p.line(x(cx), y(f + 2.6f - crouch), x(cx), y(f + 0.7f), v * 0.7f, 0)
    }
    private fun kid(cx: Float, foot: Float, v: Float) { val p = pen; p.oval(x(cx), y(foot + 3.8f), 0.95f, 0.95f, v, 0); p.line(x(cx), y(foot + 2.4f), x(cx), y(foot + 0.6f), v, 0) }

    /** DIRT: the kick upstairs of you brings some down, floor by floor. */
    private fun ceilings() {
        val a = h.age[Pad.KICK]; val n = (h.dust * 20f * h.vel[Pad.KICK]).toInt()
        if (a < 1.2f) for (i in 0 until n) {
            val r = i % 4; val t = a - r * 0.05f - speck(salt + i + 50) * 0.15f; if (t <= 0f) continue
            val d = t * (4f + 7f * speck(i + 3)); if (d < 8f) pen.pt(speck(salt + i) * 94f + 1f, r * 10f + 0.5f + d, 0.6f * (1f - a / 1.2f), 2)
        }
        pen.motes(h.dust * 0.6f, h.time, 1, salt)
    }

    /** Every minute or so the cat goes home, along one of the landings, straight through everybody's evening. */
    private fun cat() {
        if (h.still) return
        val every = 58f + salt % 17; val t = (h.time + 20f + salt % 29) % every
        if (t > 8f) return
        val cx = -5f + t * 13.4f; bx = 0f; by = 39f - ((h.time / every).toInt() + salt) % 4 * 10f
        val leg = sin(t * 14f) * 0.8f
        pen.line(x(cx - 2f), y(2.2f), x(cx + 1.4f), y(2.2f), 1f, 0); pen.dot(x(cx + 2.4f), y(3f), 1f, 0); pen.dot(x(cx + 2.4f), y(4f), 0.8f, 0); pen.dot(x(cx + 3.2f), y(3f), 1f, 0)
        pen.line(x(cx - 2f), y(2.2f), x(cx - 3f + sin(t * 3f) * 0.6f), y(5f), 0.8f, 0); pen.pt(x(cx - 1.4f + leg), y(1f), 1f, 0); pen.pt(x(cx + 1f - leg), y(1f), 1f, 0)
    }

}
