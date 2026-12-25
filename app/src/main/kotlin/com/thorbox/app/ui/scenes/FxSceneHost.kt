// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui.scenes

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.DrawScope
import com.thorbox.app.groove.FX_INFO
import com.thorbox.app.ui.dots.Dot
import com.thorbox.app.ui.dots.Hue
import com.thorbox.app.ui.phosphor.DotField
import com.thorbox.app.ui.phosphor.DotPaints
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A [SceneCanvas] that lights a [DotField]. */
private class FieldCanvas(val field: DotField) : SceneCanvas {
    override val cols get() = field.cols
    override val rows get() = field.rows
    override fun dot(c: Int, r: Int, v: Float, slot: Int) = field.lift(c, r, v, slot)
    override fun point(x: Float, y: Float, v: Float, slot: Int) = field.splat(x, y, v, slot)
}

/**
 * Draws the FX scenes for the FX deck: the twelve tiles, or the big ones behind the XY surface. One per Canvas, and one
 * frame loop: the Canvas calls [begin] once per frame, then [draw] for each effect it shows.
 *
 * Only an effect that is on (or still ringing out) runs. The others are drawn once in their still pose and then just
 * repainted, so twelve tiles cost about as much as the ones being played. With the system's Remove animations on,
 * nothing runs: each scene shows its still pose for the X and Y it has.
 *
 * [pitchDp] is the dot pitch to aim for, [ghost] draws the unlit grid behind an effect that's on.
 */
internal class FxSceneHost(private val pitchDp: Float, private val minRows: Int, private val maxRows: Int, private val maxAspect: Float) {
    private class Cell(val id: Int, val cols: Int, val rows: Int) {
        val field = DotField(cols, rows, tauMs = 42f).also { f ->
            f.colors[0] = Dot.White
            for (s in 1..4) f.colors[s] = Hue.NEON.at((s - 1) / 3f)
            f.bloom.fill(false)
        }
        val canvas = FieldCanvas(field)
        val scene = FX_SCENES.first { it.id == FX_INFO[id]?.name }.make(cols, rows, id * 7919 + 101)
        val input = SceneInput()
        var awake = 0f                                         // seconds left to run after it's switched off
        var posed = false; var poseOn = false; var poseX = -1f; var poseY = -1f
        var fading = 0f
    }

    private val cells = arrayOfNulls<Cell>(FX_INFO.keys.max() + 1)
    private val paints = DotPaints()
    private var last = -1f
    private var dt = 0f
    private var beats = 0.0
    private var bpm = 90f
    private var playing = false

    /** Once per frame, before any [draw]. [songBeats] comes from the audio thread in blocks: it's followed smoothly. */
    fun begin(timeSec: Float, songBeats: Double, bpm: Float, playing: Boolean) {
        dt = if (last < 0f) 1f / 60f else (timeSec - last).coerceIn(0f, 0.05f)
        last = timeSec
        this.bpm = bpm; this.playing = playing
        beats += dt * bpm / 60.0
        val off = songBeats - beats
        if (!playing || abs(off) > 0.12) beats = songBeats else beats += off * 0.12
    }

    /** Draw effect [id] inside [area] (px): as large as fits, centred. */
    fun draw(d: DrawScope, id: Int, area: Rect, on: Boolean, tail: Boolean, x: Float, y: Float, alpha: Float = 1f, ghost: Boolean = false) {
        if (area.width < 8f || area.height < 8f) return
        val h = min(area.height, area.width * 0.6f)
        val rows = (h / (pitchDp * d.density)).roundToInt().coerceIn(minRows, maxRows)
        val pitch = min(h / rows, area.width / 24f)
        val cols = min((area.width / pitch).toInt(), (rows * maxAspect).toInt()).coerceAtLeast(24)
        val c = cells[id]?.takeIf { it.cols == cols && it.rows == rows } ?: Cell(id, cols, rows).also { cells[id] = it }

        val still = !android.animation.ValueAnimator.areAnimatorsEnabled()
        if (on || tail) c.awake = 0.4f else c.awake = max(0f, c.awake - dt)
        val run = !still && (on || tail || c.awake > 0f)
        if (run) {
            if (dt > 0f) {                                     // the same frame drawn twice (a relayout): only repaint
                fill(c.input, dt, on, x, y)
                c.field.clear(); c.scene.frame(c.input, c.canvas); c.field.step(dt * 1000f)
            }
            c.posed = false; c.fading = 0.3f
        } else {
            if (!c.posed || c.poseOn != on || c.poseX != x || c.poseY != y) {
                fill(c.input, 0f, on, x, y)
                c.field.clear(); c.scene.frame(c.input, c.canvas)
                c.posed = true; c.poseOn = on; c.poseX = x; c.poseY = y
                if (still || c.fading <= 0f) c.field.snap()
            }
            if (c.fading > 0f && dt > 0f) { c.field.step(dt * 1000f); c.fading -= dt; if (c.fading <= 0f) c.field.snap() }
        }
        val o = Offset(area.left + (area.width - cols * pitch) / 2f, area.top + (area.height - rows * pitch) / 2f)
        c.field.draw(d, o, pitch, paints, alpha, ghost = ghost && on)
    }

    private fun fill(i: SceneInput, dt: Float, on: Boolean, x: Float, y: Float) {
        i.dt = dt; i.time += dt; i.beats = beats; i.bpm = bpm; i.playing = playing
        i.hits = 0; i.x = x; i.y = y; i.on = on
    }
}
