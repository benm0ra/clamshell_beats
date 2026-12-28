// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui.scenes

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** The sampler's machines. Pads are 0…15; the controls are [SceneKnobs.sampler]. */
val SAMPLER_SCENES: List<SceneSpec> = listOf(
    SceneSpec("splicer", "THE SPLICER", "One tape, sixteen pieces. Every pad is a cut.") { c, r, s -> SplicerScene(c, r, s) },
)

/**
 * THE SPLICER. The sample is one length of tape between two reels, cut into sixteen pieces, a piece for each pad. The
 * splicer runs along it to the pad that's next and brings the blade down: the piece jumps out of the row, lit, and a
 * white line reads across it for as long as it lasts. PITCH is how fast the reels turn, LENGTH how long a piece stays
 * up and is read, CUTOFF how much of the wave is left, and REVERSE turns the reels backwards.
 */
internal class SplicerScene(cols: Int, rows: Int, seed: Int) : Scene {
    private val pen = Pen(cols, rows)
    private val h = DrumHands()
    private val salt: Int
    private val spokes: Int
    private val hat: Int
    /** How much tape is on the left reel, 0…1; the right one has the rest. */
    private val wound: Float
    /** The wave on the tape: [FINE] heights to a piece, and each once more with the top rolled off. */
    private val wave = FloatArray(16 * FINE)
    private val dull = FloatArray(16 * FINE)
    private var turn = 0f
    private var lastPos = 0.0
    private var x = 48f
    private var target = 48f
    private var landed = 0

    init {
        val r = SceneRandom(seed)
        salt = r.int(9999); spokes = 3 + r.int(3); hat = r.int(3); wound = r.range(0.25f, 0.8f)
        for (s in 0 until 16) {
            val loud = r.range(0.5f, 1f); val fall = r.range(0.5f, 3f)
            for (i in 0 until FINE) wave[s * FINE + i] = (loud * exp(-fall * i / FINE) * r.range(0.5f, 1.1f)).coerceIn(0.15f, 1f)
        }
        for (i in wave.indices) {
            var sum = 0f; var n = 0
            for (k in max(0, i - 3)..min(wave.size - 1, i + 3)) { sum += wave[k]; n++ }
            dull[i] = 0.35f * sum / n
        }
        landed = r.int(16); x = middle(landed); target = x
    }

    private fun left(s: Int) = LEFT + s * PIECE
    private fun middle(s: Int) = left(s) + PIECE / 2f - 0.5f

    override fun frame(input: SceneInput, out: SceneCanvas) {
        h.hear(input); val p = pen; p.begin(out, h)
        val pitch = input.knob[0].coerceIn(0f, 1f); val length = input.knob[1].coerceIn(0f, 1f)
        val open = input.knob[2].coerceIn(0f, 1f); val way = 1f - 2f * input.knob[3].coerceIn(0f, 1f)
        // the reels: with the song, or barely when it's stopped
        val moved = if (input.playing) (h.pos - lastPos).toFloat().let { if (it in 0f..4f) it else 0f } else input.dt * 0.5f
        lastPos = h.pos
        if (h.still) turn = 0f else turn += moved * 0.32f * way * (0.35f + 1.9f * pitch)
        reel(LEFT + 4f, wound); reel(RIGHT - 4f, 1f - wound)
        // the tape from the reels, round a roller, to the row
        p.line(LEFT - 4.5f, 10f, LEFT - 3f, ROW, 0.5f, 2); p.line(RIGHT + 4.5f, 10f, RIGHT + 3f, ROW, 0.5f, 2)
        p.oval(LEFT - 3f, ROW, 1.4f, 1.4f, 0.7f, 3); p.oval(RIGHT + 3f, ROW, 1.4f, 1.4f, 0.7f, 3)
        // the bench
        p.h(LEFT - 5f, RIGHT + 5f, 37f, 0.4f, 2); p.v(LEFT, 37f, 39f, 0.3f, 1); p.v(RIGHT, 37f, 39f, 0.3f, 1)
        val stay = 0.12f + 1.3f * length * length
        for (s in 0 until 16) piece(s, stay, open)
        splicer(input, stay)
    }

    private fun reel(cx: Float, tape: Float) {
        val p = pen; val cy = 10f
        p.ring(cx, cy, 9f, 0.5f, 2)
        if (p.big) { p.ring(cx, cy, 4f + 3.6f * tape, 0.34f, 1); p.ring(cx, cy, 3.2f + 3.6f * tape, 0.26f, 1) }
        val n = if (p.big) spokes else 3                                    // more would blur on the mixer's few dots
        for (i in 0 until n) {
            val a = turn + i * 2f * PI.toFloat() / n; val c = cos(a); val d = sin(a)
            p.line(cx + c * 2f, cy + d * 2f, cx + c * 8f, cy + d * 8f, 0.8f, 3)
        }
        if (p.big) p.oval(cx, cy, 1.6f, 1.6f, 0.9f, 3)
    }

    /** How high piece [s] stands out of the row: up on the hit, held while it's read, then back with a bounce. */
    private fun lift(s: Int, stay: Float): Float {
        val a = h.age[s]; val v = 0.35f + 0.65f * h.vel[s]
        if (a > stay + 0.6f) return 0f
        if (a < stay) return v * (1f - 0.25f * exp(-a / 0.02f) + 0.18f * exp(-a / 0.05f) * cos(a * 40f))
        val q = (a - stay) / 0.12f
        return if (q < 1f) v * (1f - q * q) else { val b = (q - 1f) / 1.2f; if (b < 1f) v * 0.16f * 4f * b * (1f - b) else 0f }
    }

    private fun piece(s: Int, stay: Float, open: Float) {
        val p = pen; val x0 = left(s); val up = lift(s, stay) * RISE; val y = ROW - up
        val a = h.age[s]; val sounding = a < stay
        val hot = if (sounding) 0.55f + 0.45f * h.vel[s] else if (a < 8f) h.vel[s] * exp(-(a - stay) / 0.25f) * 0.6f else 0f
        val soon = h.up[s]
        val slot = if (hot > 0.45f) 4 else if (hot > 0.12f || soon > 0.4f) 3 else 2
        val lit = min(1f, 0.42f + 0.6f * hot + 0.3f * soon)
        // the hole it left
        if (up > 1.5f) p.h(x0, x0 + PIECE - 2f, ROW, 0.24f, 1)
        val tall = 5f + 1f * hot
        for (i in 0 until FINE) {
            val k = s * FINE + i; val high = (dull[k] + (wave[k] - dull[k]) * open) * tall
            val xx = x0 + i * (PIECE - 1.4f) / FINE
            p.v(xx, y - high, y + high, lit, slot)
        }
        if (sounding && !h.still) {                                          // read from end to end, once
            val q = a / stay; val at = x0 + q * (PIECE - 2f)
            p.v(at, y - tall * 0.7f, y + tall * 0.7f, 0.95f, 0)
        }
    }

    private fun splicer(input: SceneInput, stay: Float) {
        val p = pen
        // to the hit that just landed; between hits, to the one that's coming
        var best = -1; var hard = 0f
        for (i in 0 until min(input.hits, 16)) if (input.hitVel[i] >= hard) { hard = input.hitVel[i]; best = input.hitNote[i] and 15 }
        if (best >= 0) { landed = best; target = middle(best) }
        else {
            var soon = 0.45f; var next = -1
            for (s in 0 until 16) if (h.eta[s] < soon) { soon = h.eta[s]; next = s }
            if (next >= 0 && h.age[landed] > 0.09f) target = middle(next)
        }
        val before = x
        if (best >= 0 || h.still) x = target else x += (target - x) * (1f - exp(-input.dt / 0.07f))
        val run = if (input.dt > 0f) min(1f, abs(target - before) / 6f) else 0f
        val chop = if (h.age[landed] < 0.6f) h.vel[landed] * exp(-h.age[landed] / 0.09f) else 0f
        // it stands on the row, and goes up with the piece it's on
        val under = ((x - LEFT) / PIECE).toInt().coerceIn(0, 15)
        val foot = ROW - 6f - lift(under, stay) * RISE - run * 1.5f * abs(sin(x * 0.45f))
        val breath = h.idle * 0.5f * sin(h.time * 1.7f)
        val hip = foot - 3f; val neck = foot - 7f + breath + chop
        val dir = if (target < x - 0.5f) -1f else 1f
        val stride = if (run > 0.05f) 2.2f * run * sin(x * 0.7f) else 1f
        p.line(x, hip, x - stride, foot, 0.95f, 0); p.line(x, hip, x + stride, foot, 0.95f, 0)
        p.line(x, neck, x, hip, 1f, 0)
        p.oval(x, neck - 2f, 1.5f, 1.5f, 1f, 0)
        when (hat) { 0 -> p.h(x - 2f, x + 2f, neck - 4f, 0.8f, 3); 1 -> p.h(x, x + 3f * dir, neck - 3.4f, 0.8f, 3); else -> p.pt(x, neck - 4.6f, 0.9f, 3) }
        // the blade: up while a hit is coming, down on it
        var lifted = 0f; for (s in 0 until 16) if (h.up[s] > lifted) lifted = h.up[s]
        val a = -0.5f - 0.9f * lifted + 1.5f * min(1f, chop * 1.6f)
        val hx = x + dir * cos(a) * 3.4f; val hy = neck + 1f + sin(a) * 3.4f
        p.line(x, neck + 1f, hx, hy, 0.95f, 0)
        p.line(hx, hy, hx + dir * cos(a + 0.35f) * 3f, hy + sin(a + 0.35f) * 3f, 0.7f + 0.3f * chop, 4)
        if (chop > 0.05f) p.bits(x + 3f * dir, foot, h.age[landed], 4f + 5f * h.vel[landed], if (p.big) 5 else 3, 3.6f, 5.8f, 0.3f, h.vel[landed], 4, salt + landed + h.count[landed])
    }

    private companion object {
        const val FINE = 5
        const val PIECE = 5f
        const val LEFT = 8f
        const val RIGHT = LEFT + 16 * PIECE
        const val ROW = 31f
        const val RISE = 5f
    }
}
