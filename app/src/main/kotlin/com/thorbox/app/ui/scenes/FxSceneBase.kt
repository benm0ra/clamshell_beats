// SPDX-License-Identifier: GPL-3.0-or-later
// What the FX scenes share: the stage, the dimmer, the clock, the still pose and a few drawing helpers. Pure Kotlin.
package com.thorbox.app.ui.scenes

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

internal const val TAU = (2 * PI).toFloat()
internal fun sq(v: Float) = v * v
internal fun lerp(a: Float, b: Float, k: Float) = a + (b - a) * k
internal fun smooth(k: Float): Float { val x = k.coerceIn(0f, 1f); return x * x * (3f - 2f * x) }
internal fun mod(a: Int, n: Int): Int { val m = a % n; return if (m < 0) m + n else m }
internal fun Double.frac(): Float = (this - floor(this)).toFloat()
/** This clock folded to one turn (0 … 2π) every ~6 s, for slow drifts fed to a sine. */
internal fun Double.frac64(): Float = (this / 6.283185307179586).frac() * TAU
/** This position folded into 0 … [n] (belts and other things that repeat). */
internal fun Double.frac64f(n: Float): Float = (this / n).frac() * n
/** 0 … 1 for a whole number: the same every time, on every device. */
internal fun hash01(i: Int, salt: Int): Float {
    var h = i * -1640531535 + salt * 668265263; h = (h xor (h ushr 15)) * -2048144777; h = h xor (h ushr 13)
    return (h and 0xFFFFFF) / 16777216f
}

/** A weight on a spring: [hz]-ish quick, [damp] below 1 overshoots. Small fixed steps, so any frame rate gives the same swing. dt 0 = be there. */
internal class Spring(var v: Float) {
    var vel = 0f; private set
    fun to(goal: Float, dt: Float, hz: Float, damp: Float) {
        if (dt <= 0f) { v = goal; vel = 0f; return }
        val n = ceil(dt * 480f).toInt().coerceIn(1, 48); val h = dt / n
        for (i in 0 until n) { vel += ((goal - v) * hz * hz - 2f * damp * hz * vel) * h; v += vel * h }
    }
}

/**
 * The base of the FX scenes.
 *
 * - **Off is quiet:** everything is drawn at [QUIET] of its light, and nothing needs to move. On, the light comes up in
 *   about 150 ms; released, it goes down faster.
 * - **Still pose:** `dt == 0` means "don't move, just show it": every part snaps to where X and Y put it and the clock
 *   stands at one telling moment. Idle tiles are drawn once this way, and so is everything when the system's
 *   Remove animations is on (X and Y still steer the picture; nothing runs by itself).
 * - **Clock:** the song's beats while it plays; stopped, it runs on at the tempo, exactly as the engine's effects do.
 * - **Stage:** up to 0.58 as high as it's wide, centred, so a scene keeps its shape on a tall XY surface. [u] is one unit
 *   of size: 1 in the tile, about 2 on a big display.
 */
internal abstract class FxScene(cols: Int, private val fullRows: Int, seed: Int) : Scene, SceneCanvas {
    final override val cols = cols
    final override val rows = min(fullRows, max(16, (cols * 0.58f).toInt()))
    private val lift = (fullRows - rows) / 2
    protected val u = min(cols / 46f, rows / 20f).coerceIn(0.8f, 3f)
    protected val rnd = SceneRandom(seed * 31 + 17)
    private var out: SceneCanvas? = null
    private var gain = QUIET
    protected var on = false; private set
    protected var still = false; private set
    protected var dt = 0f; private set
    /** Seconds this scene has run, and the clock in beats. */
    protected var t = 0.0; private set
    protected var clk = 0.0; private set
    /** X and Y, taking about 50 ms to arrive. */
    protected var sx = 0.5f; private set
    protected var sy = 0.5f; private set
    private val rareAt = rnd.next()

    /** The effect was just switched on ([clk] is set). */
    protected open fun engaged(inp: SceneInput) {}
    protected abstract fun draw(inp: SceneInput)

    final override fun frame(input: SceneInput, out: SceneCanvas) {
        this.out = out
        still = input.dt <= 0f; dt = input.dt.coerceIn(0f, 0.05f)
        val was = on; on = input.on
        if (still) { clk = 1.12; sx = input.x; sy = input.y; gain = if (on) 1f else QUIET }
        else {
            t += dt
            clk = if (input.playing) input.beats else clk + dt * input.bpm / 60.0
            if (on && !was) { sx = input.x; sy = input.y }                          // like the engine: no glide from last time
            val k = 1f - exp(-dt / 0.05f); sx += (input.x - sx) * k; sy += (input.y - sy) * k
            gain += ((if (on) 1f else QUIET) - gain) * (1f - exp(-dt / (if (on) 0.05f else 0.035f)))
        }
        if (on && !was) engaged(input)
        draw(input)
        this.out = null
    }

    /** Where we are in the beat, 0 … 1. */
    protected fun beat() = clk.frac()
    protected fun osc(hz: Float) = sin((t * hz).frac() * TAU)
    /** About once a minute, for four seconds: 0 … 1, else −1. */
    protected fun rare(): Float { if (!on || still) return -1f; val p = (t / 57.0 + rareAt).frac() * 57f; return if (p < 4f) p / 4f else -1f }

    final override fun dot(c: Int, r: Int, v: Float, slot: Int) { out?.dot(c, r + lift, v * gain, slot) }
    /** Crisper than the canvas's own: near a dot's centre it's that dot, whole; only the crossing between two is shared, and evenly bright. */
    final override fun point(x: Float, y: Float, v: Float, slot: Int) {
        val o = out ?: return
        val c = floor(x).toInt(); val r = floor(y).toInt()
        val fx = ((x - c - 0.5f) * 2.6f + 0.5f).coerceIn(0f, 1f); val fy = ((y - r - 0.5f) * 2.6f + 0.5f).coerceIn(0f, 1f)
        val a = v * gain
        if (fx < 1f && fy < 1f) o.dot(c, r + lift, a * sqrt((1f - fx) * (1f - fy)), slot)
        if (fx > 0f && fy < 1f) o.dot(c + 1, r + lift, a * sqrt(fx * (1f - fy)), slot)
        if (fx < 1f && fy > 0f) o.dot(c, r + 1 + lift, a * sqrt((1f - fx) * fy), slot)
        if (fx > 0f && fy > 0f) o.dot(c + 1, r + 1 + lift, a * sqrt(fx * fy), slot)
    }

    /** A small filled disc at a fractional place that never disappears, however small. */
    protected fun blob(x: Float, y: Float, r: Float, v: Float = 1f, slot: Int = 0) = fillOval(x, y, r, r, v, slot)
    protected fun fillOval(cx: Float, cy: Float, rx: Float, ry: Float, v: Float = 1f, slot: Int = 0) {
        point(cx, cy, v, slot)
        for (r in floor(cy - ry).toInt()..ceil(cy + ry).toInt()) {
            val k = (r - cy) / max(0.5f, ry + 0.35f); if (abs(k) > 1f) continue
            val half = (rx + 0.35f) * sqrt(1f - k * k)
            for (c in ceil(cx - half).toInt()..floor(cx + half).toInt()) dot(c, r, v, slot)
        }
    }
    /** An arm or a leg: a line, two dots thick once the figure is big enough to need it. */
    protected fun limb(x0: Float, y0: Float, x1: Float, y1: Float, v: Float = 1f, slot: Int = 0) {
        line(x0, y0, x1, y1, v, slot)
        if (u > 1.5f) { if (abs(x1 - x0) > abs(y1 - y0)) line(x0, y0 + 1f, x1, y1 + 1f, v, slot) else line(x0 + 1f, y0, x1 + 1f, y1, v, slot) }
    }
    /** A filled box between two corners. */
    protected fun bar(x0: Float, y0: Float, x1: Float, y1: Float, v: Float = 1f, slot: Int = 0) {
        for (r in (y0 + 0.5f).toInt()..max((y0 + 0.5f).toInt(), (y1 + 0.5f).toInt())) for (c in (x0 + 0.5f).toInt()..max((x0 + 0.5f).toInt(), (x1 + 0.5f).toInt())) dot(c, r, v, slot)
    }

    companion object { const val QUIET = 0.5f }
}
