// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui.phosphor

import android.graphics.Paint
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * A dot field: a fixed grid of cells, each lit from 0 to 1. Everything that moves in PHOSPHOR is one.
 * Dots never travel; brightness does:
 *
 *  - each frame the caller [clear]s the targets and writes new ones ([lift], [splat] for a position that
 *    falls between dots, which lights both neighbours in proportion: sub-dot anti-aliasing);
 *  - [step] moves what's shown toward the targets: a rise lands at once, a fall decays with [tauMs]
 *    (phosphor afterglow), timed by the real frame dt so 60 / 90 / 120 Hz look the same;
 *  - [draw] groups the lit dots into [BUCKETS] brightness steps per colour and draws each group with one
 *    drawPoints call, so a field of any size costs a handful of draw calls and allocates nothing.
 *
 * Each cell also carries a colour slot (0 = the field's base colour, 1..7 = [colors]), so a sprite's eyes
 * can go accent or record red inside the same field (and a character can have more than four colours).
 */
class DotField(override val cols: Int, override val rows: Int, var tauMs: Float = 120f) : DotSink {
    val target = FloatArray(cols * rows)
    val shown = FloatArray(cols * rows)
    val slot = ByteArray(cols * rows)
    /** Colour per slot; [0] is the lit dot colour. */
    val colors = arrayOf(Ph.DotOn, Ph.Accent, Ph.Record, Ph.Caution, Ph.DotOn, Ph.DotOn, Ph.DotOn, Ph.DotOn)
    /** Slots that glow (a second, wider, faint disc). */
    val bloom = booleanArrayOf(false, true, true, false, false, false, false, false)
    /** Slots 1..7 are one gradient, deep to hot: a dot that's fading cools down it, as phosphor does, instead of greying out. */
    var cools = false
    var animating = false; private set

    private val pts = arrayOfNulls<FloatArray>(SLOTS * BUCKETS)   // made on first use: most fields use 2–4 slots
    private val counts = IntArray(SLOTS * BUCKETS)

    fun clear() { target.fill(0f) }

    /** Raise cell (c, r) to at least [v] (in [colorSlot]). Out-of-range cells are ignored. */
    override fun lift(c: Int, r: Int, v: Float, colorSlot: Int) {
        if (c < 0 || c >= cols || r < 0 || r >= rows || v <= 0f) return
        val i = r * cols + c
        if (v >= target[i]) { target[i] = min(1f, v); slot[i] = colorSlot.toByte() }
    }

    /**
     * Light a point at fractional (x, y): the four nearest cells share [v] by distance, so a point moving a
     * fraction of a dot per frame glides instead of jumping a column every few frames.
     */
    fun splat(x: Float, y: Float, v: Float, colorSlot: Int = 0) {
        val c0 = floor(x).toInt(); val r0 = floor(y).toInt()
        val fx = x - c0; val fy = y - r0
        lift(c0, r0, v * (1f - fx) * (1f - fy), colorSlot)
        lift(c0 + 1, r0, v * fx * (1f - fy), colorSlot)
        lift(c0, r0 + 1, v * (1f - fx) * fy, colorSlot)
        lift(c0 + 1, r0 + 1, v * fx * fy, colorSlot)
    }

    /** Shown = max(target, shown × e^(−dt/τ)); [animating] stays true until every cell is within 1/255. */
    fun step(dtMs: Float) {
        val k = if (tauMs <= 0f) 0f else exp(-max(0f, dtMs) / tauMs)
        var moving = false
        for (i in shown.indices) {
            val v = max(target[i], shown[i] * k)
            if (abs(v - shown[i]) > EPS || v > EPS && v != target[i]) moving = true
            shown[i] = if (v < EPS) 0f else v
            if (cools && v > target[i] && slot[i] > 1) slot[i] = min(slot[i].toInt(), 1 + (v * 6f).toInt()).toByte()
        }
        animating = moving
    }

    /** Jump straight to the targets (reduced motion, first frame). */
    fun snap() { System.arraycopy(target, 0, shown, 0, shown.size); animating = false }

    /**
     * Draw at [origin] with [pitch] px between dot centres; dots are [ratio] × pitch wide. [alpha] scales
     * the whole field (a dimmed sprite); [ghost] draws the unlit grid behind it.
     */
    fun draw(scope: DrawScope, origin: Offset, pitch: Float, paints: DotPaints, alpha: Float = 1f, ghost: Boolean = true) {
        counts.fill(0)
        for (r in 0 until rows) for (c in 0 until cols) {
            val i = r * cols + c
            val v = shown[i] * alpha
            if (v < EPS) continue
            val s = (slot[i].toInt() and 7)
            val b = min(BUCKETS - 1, (v * BUCKETS).toInt())
            val k = s * BUCKETS + b
            val n = counts[k]
            val a = pts[k] ?: FloatArray(cols * rows * 2).also { pts[k] = it }
            a[n] = origin.x + (c + 0.5f) * pitch; a[n + 1] = origin.y + (r + 0.5f) * pitch
            counts[k] = n + 2
        }
        paints.prepare(pitch, colors)
        scope.drawIntoCanvas { cv ->
            val nc = cv.nativeCanvas
            if (ghost) {
                paints.ghostRow(cols, pitch)
                for (r in 0 until rows) {
                    nc.save(); nc.translate(origin.x, origin.y + (r + 0.5f) * pitch)
                    nc.drawPoints(paints.ghostPts, 0, cols * 2, paints.ghost)
                    nc.restore()
                }
            }
            for (s in 0 until SLOTS) for (b in 0 until BUCKETS) {
                val k = s * BUCKETS + b
                if (counts[k] == 0) continue
                val a = pts[k] ?: continue
                if (bloom[s]) nc.drawPoints(a, 0, counts[k], paints.glow(s, b))
                nc.drawPoints(a, 0, counts[k], paints.dot(s, b))
            }
        }
    }

    companion object {
        const val BUCKETS = 8
        const val SLOTS = 8
        const val EPS = 1f / 255f
    }
}

/** The Paints a field draws with: built once per pitch / colour set, reused every frame. */
class DotPaints(var ratio: Float = 0.62f) {
    private var pitch = -1f
    private val colorsNow = IntArray(DotField.SLOTS)
    private val dots = Array(DotField.SLOTS * DotField.BUCKETS) { round() }
    private val glows = Array(DotField.SLOTS * DotField.BUCKETS) { round() }
    val ghost = round()
    var ghostPts = FloatArray(0); private set
    private var ghostCols = -1; private var ghostPitch = -1f

    private fun round() = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; style = Paint.Style.STROKE }

    fun prepare(p: Float, colors: Array<Color>) {
        var changed = p != pitch
        for (s in 0 until DotField.SLOTS) { val c = colors[s].toArgb(); if (c != colorsNow[s]) { colorsNow[s] = c; changed = true } }
        if (!changed) return
        pitch = p
        for (s in 0 until DotField.SLOTS) for (b in 0 until DotField.BUCKETS) {
            val a = (b + 1f) / DotField.BUCKETS
            val base = colorsNow[s] and 0xFFFFFF
            dots[s * DotField.BUCKETS + b].apply { strokeWidth = p * ratio; color = base or ((a * 255).toInt() shl 24) }
            glows[s * DotField.BUCKETS + b].apply { strokeWidth = p * ratio * 1.6f; color = base or ((a * 0.18f * 255).toInt() shl 24) }
        }
        ghost.strokeWidth = p * ratio
        ghost.color = Ph.DotOff.toArgb()
    }
    fun dot(s: Int, b: Int) = dots[s * DotField.BUCKETS + b]
    fun glow(s: Int, b: Int) = glows[s * DotField.BUCKETS + b]
    /** One row of ghost dots at y = 0 (the field translates it down each row). */
    fun ghostRow(cols: Int, p: Float) {
        if (cols == ghostCols && p == ghostPitch) return
        ghostCols = cols; ghostPitch = p
        ghostPts = FloatArray(cols * 2) { i -> if (i % 2 == 0) ((i / 2) + 0.5f) * p else 0f }
    }
}
