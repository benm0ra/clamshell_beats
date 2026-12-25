// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.sampler

import com.thorbox.model.PlayMode
import kotlin.math.abs

/**
 * The LOOP editor's maths, free of Android so it's unit-tested: where the two handles may go, how far a
 * crossfade reaches, the nearest zero crossing, and what INFINITE makes of the engine's answer.
 * Loop points are fractions of the pad's slice (0 … 1), like [PadSlot.loopStart].
 */
object LoopMath {
    /** The crossfade a pad gets when you switch it to LOOP by hand (a hard wrap clicks on almost anything). */
    const val DEFAULT_XFADE = 0.1f
    /** The shortest loop the handles allow, in frames (~3 ms: a buzz, but still a loop). */
    const val MIN_LOOP_FRAMES = 128L

    /** The shortest loop as a fraction of a slice [frames] long. */
    fun minGap(frames: Long): Float = if (frames <= 0) 0.01f else (MIN_LOOP_FRAMES.toDouble() / frames).toFloat().coerceIn(0.0005f, 0.5f)

    /** The START handle dragged to [to]: it stays in the slice and can't cross END. */
    fun dragStart(end: Float, to: Float, gap: Float): Float = to.coerceIn(0f, (end - gap).coerceAtLeast(0f))
    /** The END handle dragged to [to]: it stays in the slice and can't cross START. */
    fun dragEnd(start: Float, to: Float, gap: Float): Float = to.coerceIn((start + gap).coerceAtMost(1f), 1f)

    /** Loop points made safe: both inside the slice, in order, at least [gap] apart. */
    fun ordered(start: Float, end: Float, gap: Float): Pair<Float, Float> {
        val s = (if (start.isFinite()) start else 0f).coerceIn(0f, 1f - gap)
        val e = (if (end.isFinite()) end else 1f).coerceIn(s + gap, 1f)
        return s to e
    }

    /**
     * How much of the slice the crossfade covers, as a fraction of the slice: [xfade] of the longest that fits, half the
     * loop (as the engine does it). Across the loop's last stretch of that length, what leads into START fades in.
     */
    fun xfadeSpan(start: Float, end: Float, xfade: Float): Float {
        val half = (end - start).coerceAtLeast(0f) / 2f
        return half * xfade.coerceIn(0f, 1f)
    }

    /**
     * The sample (index into [wave]) nearest to [centre] where the signal crosses zero going up, so a handle let
     * go there joins without a step; any crossing if none rises, [centre] itself in silence or when there's none.
     */
    fun nearestZero(wave: FloatArray, centre: Int): Int {
        if (wave.isEmpty()) return centre
        val c = centre.coerceIn(0, wave.size - 1)
        var rising = -1; var any = -1
        for (i in 1 until wave.size) {
            val a = wave[i - 1]; val b = wave[i]
            if (a == 0f && b == 0f) continue
            val up = a <= 0f && b > 0f
            val down = a >= 0f && b < 0f
            if (!up && !down) continue
            val at = if (abs(a) < abs(b)) i - 1 else i
            if (up && (rising < 0 || abs(at - c) < abs(rising - c))) rising = at
            if (any < 0 || abs(at - c) < abs(any - c)) any = at
        }
        return if (rising >= 0) rising else if (any >= 0) any else c
    }

    /** Loop frames [from, to) of the audio in [a, b), as fractions of it (null when they make no loop). */
    fun toFractions(from: Long, to: Long, a: Long, b: Long): Pair<Float, Float>? {
        val len = b - a
        if (len < 2 * MIN_LOOP_FRAMES || from < a || to > b || to - from < MIN_LOOP_FRAMES) return null
        return ((from - a).toDouble() / len).toFloat() to ((to - a).toDouble() / len).toFloat()
    }

    /** The crossfade for a join the engine scored [score]: a perfect one barely needs any, a rough one needs a lot. */
    fun xfadeFor(score: Float): Float = when {
        score >= 0.97f -> 0.08f
        score >= 0.9f -> 0.2f
        score >= 0.75f -> 0.4f
        else -> 0.7f
    }

    /** One word for how a loop joins. */
    fun joinWord(score: Float): String = when {
        score >= 0.97f -> "SEAMLESS"
        score >= 0.9f -> "SMOOTH"
        score >= 0.75f -> "GOOD"
        else -> "ROUGH"
    }

    /** What INFINITE tells you, in a sentence. */
    fun joinLine(score: Float): String {
        val pc = "${(score.coerceIn(0f, 1f) * 100).toInt()}% join"
        return when {
            score >= 0.9f -> "$pc. Hold the pad, or turn LATCH on to let it run."
            score >= 0.75f -> "$pc, with a longer crossfade to hide it."
            else -> "$pc: this sound keeps changing, so the crossfade is long. A steadier slice loops better."
        }
    }

    /** [s] switched to play mode [m]; a pad that becomes a LOOP gets a small crossfade unless it has one. */
    fun withMode(s: PadSlot, m: PlayMode): PadSlot =
        if (m == PlayMode.LOOP && s.mode != PlayMode.LOOP && s.loopXfade <= 0f) s.copy(mode = m, loopXfade = DEFAULT_XFADE) else s.copy(mode = m)

    /** [s] looping between the points INFINITE found, or (no [points]) over its whole slice with a long crossfade. */
    fun infinite(s: PadSlot, points: Pair<Float, Float>?, score: Float): PadSlot =
        if (points != null) s.copy(mode = PlayMode.LOOP, loopStart = points.first, loopEnd = points.second, loopXfade = xfadeFor(score))
        else s.copy(mode = PlayMode.LOOP, loopStart = 0f, loopEnd = 1f, loopXfade = 0.5f)
}

/** The waveform's zoom window, as fractions of the sample: [start, start + span). */
data class WaveView(val start: Double, val span: Double)

/** Where the waveform looks, free of Android. */
object WaveMath {
    val WHOLE = WaveView(0.0, 1.0)

    /** The window that shows frames [from, to) of a sample [frames] long with a little air either side. */
    fun window(from: Long, to: Long, frames: Long, air: Double = 0.05): WaveView {
        if (frames <= 0 || to <= from) return WHOLE
        val len = (to - from).toDouble() / frames
        val a = (from.toDouble() / frames - len * air).coerceIn(0.0, 1.0)
        val b = (to.toDouble() / frames + len * air).coerceIn(a, 1.0)
        return WaveView(a, (b - a).coerceAtLeast(1e-9))
    }

    /**
     * Which of the flags at [xs] (left to right, off-screen ones as null) have room to be drawn [w] wide without
     * touching the one before; [keep] (the selected one) always is, and its neighbours give way.
     */
    fun flags(xs: List<Float?>, w: Float, keep: Int): BooleanArray {
        val out = BooleanArray(xs.size)
        val k = xs.getOrNull(keep)
        if (k != null) out[keep] = true
        var right = Float.NEGATIVE_INFINITY
        for (i in xs.indices) {
            val x = xs[i] ?: continue
            if (i == keep) { right = x + w; continue }
            if (x < right || (k != null && x < k + w && x + w > k)) continue
            out[i] = true; right = x + w
        }
        return out
    }
}
