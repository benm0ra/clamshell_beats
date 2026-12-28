// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.sampler

import com.thorbox.model.MusicalKey
import com.thorbox.model.PitchClass
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/** The sums behind the PITCH + TIME page: keys, tempos and how far one is from another. No Android, so it's unit-tested. */
object PitchTime {
    const val MIN_SPEED = 0.25f
    const val MAX_SPEED = 4f
    const val MAX_SHIFT = 24

    /** A speed that can be rendered (anything that isn't a number is "as recorded"). */
    fun speed(v: Float) = if (v.isFinite()) v.coerceIn(MIN_SPEED, MAX_SPEED) else 1f

    /** How far playing at [speed] moves the pitch on a turntable, in semitones (what LINK adds). */
    fun turntable(speed: Double): Double = 12.0 * ln(speed) / ln(2.0)

    /** The root [semis] semitones away from [root]. */
    fun moved(root: PitchClass, semis: Int): PitchClass = PitchClass.entries[Math.floorMod(root.ordinal + semis, 12)]
    fun moved(key: MusicalKey, semis: Int): MusicalKey = key.copy(root = moved(key.root, semis))

    /** The smallest move (−5 … +6) that takes [from] to [to]. */
    fun nearest(from: PitchClass, to: PitchClass): Int = Math.floorMod(to.ordinal - from.ordinal, 12).let { if (it > 6) it - 12 else it }

    /** [steps] tempo steps on from [speed]: half a BPM each when the sample's tempo is known, else one percent. */
    fun step(speed: Float, bpm: Float?, steps: Int): Float {
        val unit = if (bpm != null && bpm > 0f) bpm / 0.5f else 100f               // steps in "as recorded"
        return speed(((speed * unit).roundToInt() + steps) / unit)
    }

    /** The speed when the end of the wave is pulled by [pull] of the page's width: right is longer, so slower. On a step. */
    fun pulled(from: Float, bpm: Float?, pull: Float): Float = step(speed(from * 2f.pow(-2f * pull)), bpm, 0)

    /** A pad's SPEED settings, in percent: every 5, and every 2 near 100, where it's a matter of feel. */
    val PAD_SPEEDS = ((25..75 step 5) + (80..120 step 2) + (125..200 step 5) + (210..400 step 10)).toList()
    fun padStep(speed: Float, steps: Int): Float {
        val at = PAD_SPEEDS.indices.minBy { kotlin.math.abs(PAD_SPEEDS[it] - speed * 100f) }
        return PAD_SPEEDS[(at + steps).coerceIn(0, PAD_SPEEDS.size - 1)] / 100f
    }

    /** RUN ON: from the pad's cut to the end of the sample, for a pad that plays forwards and doesn't loop. */
    fun runOn(slice: Region, frames: Long, on: Boolean, s: PadSlot): Region =
        if (on && s.mode != com.thorbox.model.PlayMode.LOOP && !s.reverse && frames > slice.end) slice.copy(end = frames) else slice
}
