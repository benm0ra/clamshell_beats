// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.input

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sqrt

/*
 * The maths behind TILT, kept free of Android so it can be unit-tested: which way is "left" and
 * "toward you" on the screen, how far the device has leaned from where you held it, the dead zone
 * and range, and the one-euro filter that keeps it still at rest without lagging when you move.
 */
object TiltMath {
    /**
     * Sensor axes are in the device's natural orientation; turn a vector's x/y into screen right / screen up
     * for a display rotated by [rotation] quarter turns (Surface.ROTATION_0..270 are 0..3).
     * Writes (screenX, screenY) into [out].
     */
    fun screenAxes(rotation: Int, x: Float, y: Float, out: FloatArray) {
        when (rotation and 3) {
            1 -> { out[0] = -y; out[1] = x }
            2 -> { out[0] = -x; out[1] = -y }
            3 -> { out[0] = y; out[1] = -x }
            else -> { out[0] = x; out[1] = y }
        }
    }

    /**
     * Lean angles (radians) of the device from the "up" vector in device coordinates (what the gravity
     * sensor reports, or the last row of the game rotation vector's matrix), on a display rotated by
     * [rotation]. Writes [roll, pitch] into [out]:
     *  roll  = lean left / right: positive when the right edge goes down,
     *  pitch = rotation about the screen's horizontal axis: positive when the top edge tips away from you
     *          (like pushing a stick forward).
     * Pitch is an atan2 in the screen's y/z plane, so it keeps its sign and full sensitivity whether the
     * device lies flat or stands upright (an asin of the y component goes blind and sign-less upright).
     */
    fun leanAngles(rotation: Int, upX: Float, upY: Float, upZ: Float, out: FloatArray) {
        screenAxes(rotation, upX, upY, out)
        val sx = out[0]; val sy = out[1]
        out[0] = atan2(-sx, sqrt(sy * sy + upZ * upZ))
        out[1] = atan2(-sy, upZ)
    }

    /** An angle difference folded into −π…π (so a pose near ±180° doesn't jump a whole turn). */
    fun wrapPi(a: Float): Float {
        var r = a
        val tau = (2 * PI).toFloat()
        while (r > PI) r -= tau
        while (r < -PI) r += tau
        return r
    }

    /**
     * Lean angle → pad offset (−0.5…0.5, added to the X or Y your finger set). Inside ±[dead] it is 0;
     * from there it rises linearly (no jump at the dead zone's edge) to ±0.5 at ±[range], and stays there.
     */
    fun offset(angle: Float, range: Float, dead: Float): Float {
        val a = abs(angle)
        if (a <= dead || range <= dead) return 0f
        val v = min(1f, (a - dead) / (range - dead)) * 0.5f
        return if (angle < 0f) -v else v
    }
}

/**
 * One-euro filter (Casiez, Roussel, Vogel 2012): a low-pass whose cutoff rises with speed. At rest the
 * cutoff sits at [minCutoff] Hz and jitter is smoothed away; moving, it opens up by [beta] Hz per unit/s
 * so the output keeps up. [dCutoff] smooths the speed estimate. Times in seconds.
 */
class OneEuro(var minCutoff: Float = 1.2f, var beta: Float = 6f, var dCutoff: Float = 2f) {
    private var x = 0f
    private var dx = 0f
    private var t = 0.0
    private var primed = false

    fun reset() { primed = false; dx = 0f }

    /** The latest filtered value (the raw value before the first sample). */
    val value get() = x

    fun filter(v: Float, tSec: Double): Float {
        if (!primed) { primed = true; x = v; dx = 0f; t = tSec; return v }
        val dt = (tSec - t).toFloat()
        t = tSec
        if (dt <= 0f) return x                                    // duplicate / out-of-order sample
        val rawD = (v - x) / dt
        dx += (rawD - dx) * alpha(dCutoff, dt)
        val cut = minCutoff + beta * abs(dx)
        x += (v - x) * alpha(cut, dt)
        return x
    }

    private fun alpha(cutoff: Float, dt: Float): Float {
        // exact one-pole for a sampled low-pass at [cutoff]; equals 1/(1+τ/dt) for small dt
        return 1f - exp(-2f * PI.toFloat() * cutoff * dt)
    }
}
