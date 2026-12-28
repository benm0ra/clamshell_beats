// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui.dots

import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** Where the landscape's dots go: a place, a radius, how far up the gradient (0..1) and how bright. */
fun interface LandDots { fun dot(x: Float, y: Float, r: Float, heat: Float, alpha: Float, glow: Boolean) }

/**
 * The landscape's dots, gathered so each row costs a few draw calls instead of one or two per dot. A row's dots share their
 * radius, and within a row colour and brightness both climb with the music: dots within one of [LEVELS] steps of it are drawn
 * together, a step too small to see. Rows come out in the order they went in (far to near). Reused: a frame allocates nothing.
 */
internal class LandBatch(private val cols: Int, rows: Int = LandField.ROWS) : LandDots {
    fun interface Out { fun points(pts: FloatArray, n: Int, r: Float, heat: Float, alpha: Float, glow: Boolean) }

    private val pts = Array(rows * KINDS) { FloatArray(0) }      // each made the first time it's needed
    private val counts = IntArray(rows * KINDS)
    private val alphas = FloatArray(rows * KINDS)
    private val radius = FloatArray(rows)
    private var row = -1

    override fun dot(x: Float, y: Float, r: Float, heat: Float, alpha: Float, glow: Boolean) {
        if ((row < 0 || r != radius[row]) && row < radius.size - 1) radius[++row] = r
        val k = row * KINDS + min(LEVELS - 1, (heat * LEVELS).toInt()) * 2 + (if (glow) 1 else 0)
        val n = counts[k]
        if (pts[k].size < n + 2) pts[k] = pts[k].copyOf(max(n + 2, cols * 2))
        pts[k][n] = x; pts[k][n + 1] = y; counts[k] = n + 2; alphas[k] += alpha
    }

    /** Everything gathered since the last time, then empty again. */
    fun flush(out: Out) {
        for (k in 0..<(row + 1) * KINDS) {
            val n = counts[k]
            if (n == 0) continue
            out.points(pts[k], n, radius[k / KINDS], (k % KINDS / 2 + 0.5f) / LEVELS, alphas[k] / (n / 2), k % 2 == 1)
            counts[k] = 0; alphas[k] = 0f
        }
        row = -1
    }

    companion object { const val LEVELS = 24; private const val KINDS = LEVELS * 2 }
}

/**
 * The landscape's memory and shape, as plain numbers ([Landscape] puts it on screen, LandFieldTest looks at it without one).
 * The newest row stands at the front and is always now; the rows behind it roll to the horizon without a step between
 * them, each carrying the swell and the beat it was born with, so a kick is a line of light that travels away from you.
 */
class LandField(private val cols: Int) {
    private val hist = Array(ROWS) { FloatArray(cols) }
    private val beats = FloatArray(ROWS)
    private var head = 0
    private var born = 0                                         // rows so far: a row's own number is its place in the swell
    private var last = -1f
    private var clock = 0f
    private var scroll = 0f
    var energy = 0f; private set

    /** Once per frame. [calm] (Remove animations): the field changes in steps, and nothing rolls or rises. */
    fun step(now: Float, playing: Boolean, bands: FloatArray, beat: Float, calm: Boolean = false) {
        val dt = if (last < 0f) 0f else (now - last).coerceIn(0f, 0.1f); last = now
        val want = if (playing) 1f else 0f
        energy = if (calm) want else want + (energy - want) * exp(-dt * (if (playing) 2.5f else 1.2f))
        if (energy < 0.01f && !playing) { energy = 0f; return }
        clock += dt
        while (clock >= ROW_SEC) { clock -= ROW_SEC; head = (head + 1) % ROWS; born++; if (!calm) beats[head] = 0f; write(bands, beat, calm) }
        if (!calm) write(bands, beat, false)
        scroll = if (calm) 0f else clock / ROW_SEC
    }
    private fun write(bands: FloatArray, beat: Float, calm: Boolean) {
        val row = hist[head]
        for (i in 0 until cols) row[i] = bands.getOrElse(i) { 0f }
        beats[head] = if (calm) 0f else max(beats[head], beat)
    }

    fun draw(w: Float, h: Float, density: Float, now: Float, out: LandDots) {
        val horizon = h * 0.42f
        // far rows first, so near dots sit on top
        for (k in ROWS - 1 downTo 0) {
            val row = hist[(head - k + ROWS) % ROWS]; val kick = beats[(head - k + ROWS) % ROWS]
            val near = 1f - (k + scroll) / ROWS                  // 1 = the newest row, at the front; the last one leaves at 0
            val depth = near.pow(1.7f)
            val baseY = horizon + (h * 1.02f - horizon) * depth
            val spread = w * (0.85f + 0.95f * depth)
            val lift = h * 0.30f * (0.35f + 0.65f * depth)
            val r = (0.7f + 1.9f * depth) * density
            val fade = energy * (0.18f + 0.82f * depth) * min(1f, near * 6f)      // the horizon takes them in, one by one
            val lit = kick * (0.35f + 0.65f * near)                               // and the beat wears off on the way there
            val turn = (born - k) * 0.37f
            for (i in 0 until cols) {
                // the music, plus a slow swell so a quiet passage is still a landscape, not a floor
                val swell = 0.07f * (sin(now * 0.9f + i * 0.21f - turn) + 1f)
                val v = (row[i] + swell).coerceIn(0f, 1.2f)
                val x = w / 2f + (i / (cols - 1f) - 0.5f) * spread
                if (x < -r || x > w + r) continue
                val a = (fade * (0.45f + 0.55f * min(1f, v * 1.6f + 0.5f * lit))).coerceIn(0f, 1f)
                out.dot(x, baseY - v * lift, r * (1f + 0.25f * lit), min(1f, 0.12f + 0.85f * v + 0.45f * lit), a, v > 0.4f || lit > 0.3f)
            }
        }
    }

    companion object {
        const val ROWS = 24
        /** A new row this often: the field rolls back at a walking pace, whatever the frame rate. */
        const val ROW_SEC = 0.06f
    }
}

/**
 * Changing screen or deck: the new one appears through a screen of dots that opens from the side you're heading to.
 * Pure timing, shared by [switchFade] and its test.
 */
object DotSweep {
    /** Seconds from the press until everything shows. */
    const val SEC = 0.24f
    private const val LINE = 0.11f                               // each line of dots takes this long to open
    /** How much of a line [d] (0..1 along the way of the sweep) is still covered [t] seconds in, 1 … 0. */
    fun cover(d: Float, t: Float): Float {
        val u = ((t - d.coerceIn(0f, 1f) * (SEC - LINE)) / LINE).coerceIn(0f, 1f)
        return (1f - u) * (1f - u)
    }
    /** The light on the sweep's edge at that line: only while it opens. */
    fun edge(d: Float, t: Float): Float { val c = cover(d, t); return if (c <= 0f || c >= 1f) 0f else 4f * c * (1f - c) }
    /** Lines across a side [px] long, [pitch] apart. */
    fun lines(px: Float, pitch: Float) = floor(px / pitch).toInt() + 2
}
