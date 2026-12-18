// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.input

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TiltMathTest {
    private val deg = (PI / 180).toFloat()
    private fun near(a: Float, b: Float, tol: Float = 1e-4f, msg: String = "") = assertTrue(abs(a - b) <= tol, "$msg: $a vs $b")

    @Test fun axesFollowTheDisplayRotation() {
        val o = FloatArray(2)
        TiltMath.screenAxes(0, 1f, 2f, o); near(o[0], 1f); near(o[1], 2f)
        TiltMath.screenAxes(1, 1f, 2f, o); near(o[0], -2f); near(o[1], 1f)
        TiltMath.screenAxes(2, 1f, 2f, o); near(o[0], -1f); near(o[1], -2f)
        TiltMath.screenAxes(3, 1f, 2f, o); near(o[0], 2f); near(o[1], -1f)
    }

    /** "Up" in device axes for a device in natural orientation, pitched by [p] about x then rolled by [r] about y. */
    private fun up(r: Float, p: Float): FloatArray {
        // flat: up = (0,0,1). Rolling right edge down by r: up x = -sin r. Tipping the top edge away by p: up y = -sin p.
        val x = -sin(r); val y = -sin(p) * cos(r); val z = cos(p) * cos(r)
        val n = sqrt(x * x + y * y + z * z); return floatArrayOf(x / n, y / n, z / n)
    }

    @Test fun leanRightAndTipAwayArePositiveInEveryRotation() {
        val o = FloatArray(2)
        // natural orientation
        val u = up(10 * deg, 0f); TiltMath.leanAngles(0, u[0], u[1], u[2], o)
        near(o[0], 10 * deg, 1e-3f, "roll"); near(o[1], 0f, 1e-3f, "pitch")
        val v = up(0f, 12 * deg); TiltMath.leanAngles(0, v[0], v[1], v[2], o)
        near(o[1], 12 * deg, 1e-3f, "pitch")
        // the same physical lean seen through a display turned 90°: the device's "screen right" is device −y
        for (rot in 0..3) {
            // build a device-axis up vector whose screen components are (-sin 8°, 0)
            val sx = -sin(8 * deg); val z = cos(8 * deg)
            val dev = when (rot) { 1 -> floatArrayOf(0f, -sx); 2 -> floatArrayOf(-sx, 0f); 3 -> floatArrayOf(0f, sx); else -> floatArrayOf(sx, 0f) }
            TiltMath.leanAngles(rot, dev[0], dev[1], z, o)
            near(o[0], 8 * deg, 1e-3f, "roll at rotation $rot")
        }
    }

    @Test fun pitchKeepsItsSignWhenHeldUpright() {
        // upright (screen facing you, up = device +y), leaned back / forward by 10°
        val o = FloatArray(2)
        TiltMath.leanAngles(0, 0f, cos(10 * deg), sin(10 * deg), o); val away = o[1]
        TiltMath.leanAngles(0, 0f, cos(10 * deg), -sin(10 * deg), o); val toward = o[1]
        TiltMath.leanAngles(0, 0f, 1f, 0f, o); val upright = o[1]
        near(away - upright, 10 * deg, 1e-3f, "top away")
        near(toward - upright, -10 * deg, 1e-3f, "top toward")
    }

    @Test fun wrapKeepsDifferencesSmall() {
        near(TiltMath.wrapPi((PI + 0.1).toFloat()), (-PI + 0.1).toFloat(), 1e-5f)
        near(TiltMath.wrapPi((-PI - 0.1).toFloat()), (PI - 0.1).toFloat(), 1e-5f)
        near(TiltMath.wrapPi(0.3f), 0.3f)
    }

    @Test fun deadZoneAndRange() {
        val range = 30 * deg; val dead = 1.5f * deg
        assertEquals(0f, TiltMath.offset(1.4f * deg, range, dead))
        assertEquals(0f, TiltMath.offset(-1.4f * deg, range, dead))
        near(TiltMath.offset(30 * deg, range, dead), 0.5f)
        near(TiltMath.offset(-30 * deg, range, dead), -0.5f)
        near(TiltMath.offset(60 * deg, range, dead), 0.5f, msg = "clamped past the range")
        assertTrue(TiltMath.offset(1.6f * deg, range, dead) in 0f..0.005f, "no jump at the dead zone's edge")
        near(TiltMath.offset(15.75f * deg, range, dead), 0.25f, 1e-3f, "linear in between")
    }

    @Test fun oneEuroCutsJitterAtRest() {
        val f = OneEuro(); val rnd = Random(7)
        var inVar = 0.0; var outVar = 0.0
        for (i in 0 until 2000) {
            val noise = (rnd.nextFloat() - 0.5f) * 2f * 0.004f
            val y = f.filter(0.2f + noise, i * 0.01)
            if (i > 200) { inVar += noise * noise; outVar += (y - 0.2f) * (y - 0.2f) }
        }
        assertTrue(sqrt(outVar / inVar) < 0.4, "jitter ×${sqrt(outVar / inVar)}")
    }

    @Test fun oneEuroKeepsUpWithARealLean() {
        val f = OneEuro()
        val speed = 60 * deg                                   // 60°/s
        var y = 0f
        for (i in 0..100) y = f.filter(speed * i * 0.01f, i * 0.01)
        val lagSec = (speed * 1.0f - y) / speed
        assertTrue(lagSec < 0.04f, "lag ${lagSec * 1000} ms")
        // and a step settles within 150 ms
        val g = OneEuro(); var z = 0f
        g.filter(0f, 0.0)
        for (i in 1..15) z = g.filter(0.3f, i * 0.01)
        near(z, 0.3f, 0.3f * 0.05f, "step settled")
    }
}
