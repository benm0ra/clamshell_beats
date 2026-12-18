// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.groove

import kotlin.math.PI
import kotlin.math.cos

/**
 * SCRATCH's mixer and turntable settings, as plain maths (unit-tested; the deck and GrooveController use it).
 *
 * The crossfader's CURVE, like the curve knob and cut-in screw of a scratch mixer. The fader runs from the
 * open end (0) to the closed end (1); the record is silent in the last [cutIn] of the travel (the gap before
 * the sound "cuts in"):
 *  - SMOOTH: a cosine fade across the whole travel (mixing);
 *  - DIP: full level to halfway, then a cosine fade (a blend that still cuts);
 *  - SHARP: full level until 2 % before the cut-in, then off: a scratch cut, with a 4 % gap;
 *  - HAIR: a razor cut 1 % from the closed end, over 0.5 % of travel: the tightest scratch fader.
 */
object ScratchMixer {
    const val SMOOTH = 0
    const val DIP = 1
    const val SHARP = 2
    const val HAIR = 3
    val CURVES = listOf("SMOOTH", "DIP", "SHARP", "HAIR")

    /** How much of the closed end is silent, per curve. */
    fun cutIn(curve: Int): Float = when (curve) { HAIR -> 0.01f; else -> 0.04f }

    /** The record's level (0..1) for fader position [p] (0 = open end .. 1 = closed end) on [curve]. */
    fun level(p: Float, curve: Int): Float {
        val x = p.coerceIn(0f, 1f)
        val closed = 1f - cutIn(curve)
        return when (curve) {
            SMOOTH -> cos((x / closed).coerceIn(0f, 1f) * (PI.toFloat() / 2f))
            DIP -> cos(((x - 0.5f) / (closed - 0.5f)).coerceIn(0f, 1f) * (PI.toFloat() / 2f))
            HAIR -> ((closed - x) / 0.005f).coerceIn(0f, 1f)
            else -> ((closed - x) / 0.02f).coerceIn(0f, 1f)
        }
    }

    /** The motor's torque: the label, seconds from standstill to 33⅓ (START), seconds from 33⅓ to standstill (STOP). */
    data class Torque(val label: String, val startSec: Float, val stopSec: Float)
    val TORQUES = listOf(
        Torque("TORQ HI", 0.2f, 0.3f),      // a modern high-torque scratch deck
        Torque("TORQ MID", 0.45f, 0.8f),    // the classic direct drive (the default)
        Torque("TORQ LO", 1.2f, 2.0f),      // a belt drive: lazy starts, long power-downs
    )
    const val TORQUE_DEFAULT = 1
    fun torque(i: Int): Torque = TORQUES[i.coerceIn(0, TORQUES.size - 1)]

    /** One haptic notch per this many radians of platter (an eighth of a turn). */
    const val NOTCH_RAD = PI / 4
    /** The notch index for [turned] radians from the touch-down point (0 is the cue point itself). */
    fun notch(turned: Double): Int = kotlin.math.floor(turned / NOTCH_RAD).toInt()
}
