// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import com.thorbox.app.AppState
import com.thorbox.app.ui.dots.Dot
import com.thorbox.app.ui.dots.Hue
import com.thorbox.engine.NativeEngine
import com.thorbox.model.PPQN
import com.thorbox.model.TrackKind
import kotlin.math.hypot

/*
 * The record, drawn: its waveform with the needle, and the scratch as notation. The FX deck's SCRATCH shows them on
 * the top screen (ScratchTop), LIVE between the stage's numbers (live/LiveRecord.kt). Draw phase only.
 */

/** The track on the record. The deck picks DRUMS when nothing's been on it yet: the same before it says so. */
fun scratchedTrack(state: AppState): Int = state.groove.scratchTrack.intValue.takeIf { it >= 0 }
    ?: state.tracks.value.indexOfFirst { it.kind == TrackKind.DRUMS }.coerceAtLeast(0)

/** What's on the record, by name: the track, or a built-in scratch sound. */
fun scratchedName(state: AppState): String = when (state.groove.scratchSource.intValue) {
    1 -> "AHH"; 2 -> "STAB"
    else -> state.tracks.value.getOrNull(scratchedTrack(state))?.name.orEmpty().uppercase()
}

/** What the engine says about the record at one moment. Holds its own buffers, so reading and drawing it allocate nothing. */
class ScratchPicture {
    internal val peaks = FloatArray(256)
    /** Where the needle is across [peaks], 0..1 (-1: the track plays on, the record isn't what you hear). */
    internal var needle = -1f; private set
    /** Seconds since the last beat, and a beat's length. No grid while stopped, nor while HOLD has frozen the record (the grid would move on without it). */
    internal var sinceBeat = -1f; private set
    internal var beatSec = 1f; private set
    internal val pos = FloatArray(768); internal val gain = FloatArray(768); internal val on = FloatArray(768)
    internal var points = 0; private set

    fun readWave(state: AppState) {
        val g = state.groove
        needle = NativeEngine.scratchPeaks(peaks, SECONDS)
        beatSec = 60f / g.groove.value.bpm.coerceAtLeast(20f)
        sinceBeat = if (!g.scratchHold.value && g.playing.value) ((g.loopTick / PPQN) % 1.0).toFloat() * beatSec else -1f
    }
    fun readHand() { points = NativeEngine.scratchHistory(pos, gain, on) }

    companion object { /** The waveform's width in time. */ const val SECONDS = 4f }
}

/**
 * The last 4 s of the track as [columns] stacks of dots, newest at the right; what the record has passed burns brighter. The needle is
 * white while it's what you hear. Fills the scope: [pitch] px between a stack's dots, [dot] their radius.
 */
fun DrawScope.scratchWave(p: ScratchPicture, hue: Hue, pitch: Float, dot: Float, columns: Int) {
    val w = size.width; val h = size.height
    val rows = (h / 2f / pitch).toInt(); val down = (h / pitch).toInt()
    if (p.sinceBeat >= 0f) {
        var s = p.sinceBeat; var beat = 0
        while (s < ScratchPicture.SECONDS) {
            val x = w - s / ScratchPicture.SECONDS * w
            for (r in 0 until down step 2) drawCircle(if (beat % 4 == 0) Dot.Low else Dot.Dim, dot * 0.8f, Offset(x, r * pitch + pitch / 2))
            s += p.beatSec; beat++
        }
    }
    val rest = hue.at(0.55f); val played = hue.at(0.75f); val ahead = hue.at(0.3f)
    val n = columns.coerceIn(1, p.peaks.size)
    for (c in 0 until n) {
        // the loudest of the samples it stands for, so a hit never falls between two columns
        var loud = 0f
        for (i in c * p.peaks.size / n until (c + 1) * p.peaks.size / n) loud = maxOf(loud, p.peaks[i])
        val x = (c + 0.5f) / n * w
        val col = when { p.needle < 0f -> rest; c / n.toFloat() <= p.needle -> played; else -> ahead }
        drawCircle(col, dot, Offset(x, h / 2))
        for (j in 1..((loud * 1.6f).coerceIn(0f, 1f) * rows).toInt()) {
            drawCircle(col, dot, Offset(x, h / 2 - j * pitch)); drawCircle(col, dot, Offset(x, h / 2 + j * pitch))
        }
    }
    val nx = if (p.needle >= 0f) p.needle * w else w - 2.dp.toPx()
    for (r in 0 until down) drawCircle(if (p.needle >= 0f) Dot.White else Dot.Mid, dot * 1.2f, Offset(nx, r * pitch + pitch / 2))
}

/**
 * The scratch as turntablists write it. Up is forwards on the record, across is time (the last 3 s, now at the right); a solid line where
 * you heard it, faint dots where the fader cut it. Fills the scope: [pitch] px between the staff's dots, [dot] the line's radius.
 */
fun DrawScope.scratchNotation(p: ScratchPicture, hue: Hue, pitch: Float, dot: Float) {
    val w = size.width; val h = size.height
    for (k in 0..4) { val y = h * (0.1f + 0.2f * k); var x = 0f; while (x < w) { drawCircle(Dot.Dim, dot * 0.7f, Offset(x, y)); x += pitch * 2 } }
    val n = p.points
    if (n < 2) return
    var lo = Float.MAX_VALUE; var hi = -Float.MAX_VALUE
    for (i in 0 until n) if (p.on[i] > 0.02f) { lo = minOf(lo, p.pos[i]); hi = maxOf(hi, p.pos[i]) }
    if (lo > hi) return
    val span = maxOf(hi - lo, 0.35f); val mid = (hi + lo) / 2f
    fun yOf(v: Float) = h * 0.5f - (v - mid) / span * h * 0.8f
    val line = hue.at(0.75f)
    var px = -1f; var py = 0f; var was = false
    for (i in 0 until n) {
        if (p.on[i] <= 0.02f) { px = -1f; continue }
        val x = i / (n - 1f) * w; val y = yOf(p.pos[i])
        val heard = p.gain[i] > 0.5f
        val col = if (heard) line else Dot.Dim
        val r = if (heard) dot * 1.4f else dot
        if (px >= 0f) {
            val far = hypot(x - px, y - py)
            if (heard == was && far < pitch * 0.25f && i < n - 1) continue          // lands inside the dot before it
            val steps = (far / (pitch * 0.5f)).toInt()
            for (k in 1..steps) { val t = k / (steps + 1f); drawCircle(col, r, Offset(px + (x - px) * t, py + (y - py) * t)) }
        }
        drawCircle(col, r, Offset(x, y))
        px = x; py = y; was = heard
    }
    // where the record is now
    if (p.on[n - 1] > 0.02f) drawCircle(Dot.White, dot * 2.2f, Offset(w - dot * 2, yOf(p.pos[n - 1])))
}
