// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import com.thorbox.app.synth.Harmonics
import com.thorbox.app.synth.WaveMath
import com.thorbox.app.ui.phosphor.DotSink
import com.thorbox.app.ui.phosphor.blob
import com.thorbox.app.ui.phosphor.dotsAcross
import com.thorbox.app.ui.phosphor.dotsDown
import com.thorbox.app.ui.phosphor.vrun
import com.thorbox.app.ui.phosphor.trace
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** The synth display's three pictures. */
enum class ScopeView(val label: String) { WAVE("WAVE"), SHAPE("SHAPE"), SPECTRUM("SPECTRUM") }

/** The dots' colour slots on every synth picture: 0 is the grey of axes and ghosts, 1..7 climb the ice gradient. */
object IceSlot {
    const val GREY = 0
    const val HOT = 7
    fun of(t: Float) = 1 + (t.coerceIn(0f, 1f) * 6f).roundToInt()
}

/*
 * The three pictures as pure functions: numbers in, dots out. SynthScope.kt gives them the live sound (or the
 * preview) and puts the dots on screen; ScopePaintTest checks them without one.
 */

/**
 * WAVE: [post], the sound itself, thick and hot over [pre], the oscillators before the drive and filter. Both are on one
 * scale: [scale] turns a sample into a share of half the height. [lift] is how brightly the sound burns (its level);
 * [hotPre] / [hotPost] 0..1 light the part a knob just moved. [glow]: the light running along the sound ([WaveLight]).
 */
fun DotSink.paintWave(pre: FloatArray, post: FloatArray, cycles: Float, scale: Float, lift: Float, hotPre: Float = 0f, hotPost: Float = 0f, glow: FloatArray? = null) {
    val n = post.size
    val mid = (rows - 1) / 2f; val half = mid - 1f
    val thick = max(1.3f, rows / 19f)
    dotsAcross(mid.roundToInt(), 0, cols - 1, 0.55f, IceSlot.GREY, 3)
    val turns = cycles.roundToInt().coerceAtLeast(1)
    for (k in 1 until turns) dotsDown((k * (cols - 1f) / turns).roundToInt(), 0, rows - 1, 0.5f, IceSlot.GREY, 3)
    fun at(w: FloatArray, i: Int) = (w[i.coerceIn(0, n - 1)] * scale).coerceIn(-1f, 1f)
    // the body: from the middle line out to the sound, brighter the further out, so the wave has weight
    for (c in 0 until cols) {
        val s = at(post, (c + 0.5f).times(n).div(cols).toInt())
        val g = if (glow == null) 0f else WaveLight.at(glow, c, cols)
        val y = (mid - s * half).roundToInt(); val m = mid.roundToInt()
        for (r in min(y, m)..max(y, m)) { val t = abs(r - mid) / half; lift(c, r, (0.12f + 0.4f * t) * lift + 0.3f * g, IceSlot.of(0.12f + 0.4f * t + 0.15f * g)) }
    }
    strand(pre, scale, mid, half, if (hotPre > 0.05f) thick * 0.8f else 1.15f, 0.6f + 0.4f * hotPre, hotPre, lift, ghost = true, null)
    strand(post, scale, mid, half, thick * (1f + 0.25f * hotPost), 0.55f + 0.45f * lift, hotPost, lift, ghost = false, glow)
}

/** One wave across the whole width. Each column takes in every sample it covers, so no edge or spike is ever skipped. */
private fun DotSink.strand(w: FloatArray, scale: Float, mid: Float, half: Float, thick: Float, v: Float, hot: Float, lift: Float, ghost: Boolean, glow: FloatArray?) {
    val n = w.size
    var last = w[0]
    for (c in 0 until cols) {
        val a = c * n / cols; val b = max(a + 1, (c + 1) * n / cols)
        var lo = last; var hi = last
        for (i in a until min(b, n)) { if (w[i] < lo) lo = w[i]; if (w[i] > hi) hi = w[i] }
        last = w[min(b, n) - 1]
        val ya = (mid - lo * scale * half).coerceIn(0f, rows - 1f); val yb = (mid - hi * scale * half).coerceIn(0f, rows - 1f)
        val g = if (glow == null) 0f else WaveLight.at(glow, c, cols)
        val slot = if (ghost) IceSlot.of(0.26f + 0.6f * hot) else IceSlot.of(0.3f + 0.2f * lift + (0.2f + 0.2f * lift) * max(abs(lo), abs(hi)) * scale + 0.4f * hot + 0.45f * g)
        vrun(c, ya, yb, thick * (1f + 0.45f * g), min(1f, v + 0.45f * g), slot)
    }
}

/** One line of the wake: where the sound was a moment ago ([w], shares of half the height), [v] bright. */
fun DotSink.paintWake(w: FloatArray, v: Float) {
    if (v <= 0.02f) return
    val mid = (rows - 1) / 2f; val half = mid - 1f
    trace(0, cols - 1, 1f, v, { IceSlot.of(0.12f + 0.4f * v) }) { c -> mid - w[(c * w.size / cols).coerceAtMost(w.size - 1)].coerceIn(-1f, 1f) * half }
}

/**
 * SPECTRUM: every harmonic as a column of light at its pitch (20 Hz left, 20 kHz right). The dim cap on each is where it
 * stood before the filter, the lit part is what got through, and the filter's curve is drawn over them.
 * [ref] is the loudest harmonic lately (the 0 dB line), [lift] how brightly the sound burns.
 */
fun DotSink.paintSpectrum(pre: Harmonics, post: Harmonics, hz: Float, cycles: Float, ref: Float, lift: Float, kind: Int, cutoff: Float, reso: Float,
                          hotSource: Float = 0f, hotFilter: Float = 0f) {
    val base = rows - 1f; val top = rows * 0.16f
    val perDb = (base - top) / RANGE_DB
    fun y(db: Float) = (top - db * perDb).coerceIn(0f, base)
    fun yFree(db: Float) = (top - db * perDb).coerceIn(0f, base + 4f)
    for (i in 0 until TICKS.size) dotsDown(col(TICKS[i]), 0, rows - 1, 0.5f, IceSlot.GREY, 3)
    dotsAcross(top.roundToInt(), 0, cols - 1, 0.4f, IceSlot.GREY, 4)
    if (hz > 0f && ref > 0f) {
        val bins = post.amp.size
        for (b in 1 until bins) {
            val f = hz * b / cycles
            if (f < 20f) continue
            if (f > 20000f) break
            val before = 20f * log10(max(pre.amp[b], 1e-9f) / ref); val after = 20f * log10(max(post.amp[b], 1e-9f) / ref)
            if (before < -RANGE_DB && after < -RANGE_DB) continue
            val c = col(f)
            // as wide as there's room for: fat columns low down, single ones where they crowd together
            val gap = col(f + hz) - c
            val wide = if (gap >= 9) 3 else if (gap >= 5) 2 else 1
            val yp = y(before); val yq = y(after)
            for (k in 0 until wide) {
                val cc = c + k - wide / 2
                if (before > -RANGE_DB) { lift(cc, yp.roundToInt(), 0.55f + 0.45f * hotSource, IceSlot.of(0.3f + 0.6f * hotSource)); if (yp < yq) dotsDown(cc, yp.roundToInt() + 2, yq.toInt(), 0.24f, IceSlot.of(0.15f), 2) }
                if (after > -RANGE_DB) for (r in yq.roundToInt()..base.toInt()) { val t = 1f - r / base; lift(cc, r, 0.4f + 0.25f * lift + 0.3f * t, IceSlot.of(0.16f + (0.45f + 0.3f * lift) * t)) }
            }
        }
    }
    val thick = max(1f, rows / 32f) * (1f + 0.6f * hotFilter)
    // where the filter lets nothing more through, the curve leaves the picture instead of running along its floor
    trace(0, cols - 1, thick, 0.85f + 0.15f * hotFilter, { IceSlot.HOT }) { c -> yFree(WaveMath.filterDb(kind, WaveMath.xFreq(c / (cols - 1f)), cutoff, reso)) }
    val cc = col(cutoff)
    dotsDown(cc, 0, rows - 1, 0.55f + 0.45f * hotFilter, IceSlot.HOT, 2)
    blob(cc.toFloat(), y(WaveMath.filterDb(kind, cutoff, cutoff, reso)).coerceAtLeast(1f), max(1.4f, rows / 26f) * (1f + 0.5f * hotFilter), 1f, IceSlot.HOT)
}

private const val RANGE_DB = 54f
private val TICKS = floatArrayOf(100f, 1000f, 10000f)
private fun DotSink.col(hz: Float) = (WaveMath.freqX(hz) * (cols - 1)).roundToInt()

/** Where SHAPE's free-standing dots go: a size (0 = far .. [LandPaint.SIZES] − 1 = near) and an ice slot each. */
fun interface DotCloud { fun dot(x: Float, y: Float, size: Int, slot: Int) }

/**
 * SHAPE: the wave over time. Each line is one moment's cycles, the newest at the front, older ones rolling back to the
 * horizon, so an envelope is a hill, an LFO a swell and two detuned oscillators a slow fold. Nearer lines hide what is
 * behind them. Holds its own scratch: draws without allocating.
 */
class LandPaint {
    private val sky = FloatArray(SKY)

    /**
     * [row] gives a line's samples (0 = newest); null = nothing there. [gain] turns them into shares of full height. [scroll] 0..1 is
     * how far the field has rolled towards its next line. [step] thins the dots along a line on small screens.
     */
    fun paint(w: Float, h: Float, rows: Int, scroll: Float, gain: Float, step: Int, out: DotCloud, row: (Int) -> FloatArray?) {
        sky.fill(Float.MAX_VALUE)
        for (k in 0 until rows) {
            val z = (k + scroll) / rows
            val near = 1f - z
            val depth = near.pow(1.55f)
            val baseY = h * 0.25f + h * 0.51f * depth
            val spread = w * (0.50f + 0.47f * depth)
            val rise = h * 0.225f * (0.55f + 0.45f * depth)
            val size = (near * (SIZES - 1) + 0.5f).toInt().coerceIn(0, SIZES - 1)
            val pts = row(k)
            val n = pts?.size ?: 128
            var px = 0f; var py = 0f
            var i = 0
            while (i < n) {
                val v = if (pts == null) 0f else (pts[i] * gain).coerceIn(-1.15f, 1.15f)
                val x = w / 2f + ((i + 0.5f) / n - 0.5f) * spread; val y = baseY - v * rise
                val s = (x / w * SKY).toInt().coerceIn(0, SKY - 1)
                if (y < sky[s] - 1f) out.dot(x, y, size, IceSlot.of(0.06f + 0.94f * abs(v).pow(0.75f)))
                // on a cliff (a saw's edge) the line needs dots between its two samples, or it falls apart
                if (i > 0 && abs(y - py) > h * 0.035f) {
                    val m = min(5, (abs(y - py) / (h * 0.028f)).toInt())
                    for (j in 1..m) { val f = j / (m + 1f); val yy = py + (y - py) * f; if (yy < sky[s] - 1f) out.dot(px + (x - px) * f, yy, size, IceSlot.of(0.06f + 0.94f * (abs(baseY - yy) / rise).pow(0.75f))) }
                }
                px = x; py = y
                i += step
            }
            // then the line joins the skyline for the ones behind it
            var a = -1; var ya = 0f
            i = 0
            while (i < n) {
                val v = if (pts == null) 0f else (pts[i] * gain).coerceIn(-1.15f, 1.15f)
                val s = ((w / 2f + ((i + 0.5f) / n - 0.5f) * spread) / w * SKY).toInt().coerceIn(0, SKY - 1); val y = baseY - v * rise
                if (a >= 0) for (q in a..s) { val f = if (s == a) 1f else (q - a) / (s - a).toFloat(); val yy = ya + (y - ya) * f; if (yy < sky[q]) sky[q] = yy }
                a = s; ya = y
                i += step
            }
        }
    }

    companion object {
        const val SIZES = 6
        private const val SKY = 256
        /** A dot's radius for each size on a field [w] wide: never so big that neighbours on a line melt together. */
        fun radius(size: Int, w: Float, step: Int): Float {
            val near = size / (SIZES - 1f)
            return (w * (0.50f + 0.47f * near.pow(1.55f)) / 128f * step * (0.30f + 0.09f * near))
        }
        /** Far lines fade into the dark. */
        fun alpha(size: Int) = 0.34f + 0.66f * size / (SIZES - 1f)
    }
}
