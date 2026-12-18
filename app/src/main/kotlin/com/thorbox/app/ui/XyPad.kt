// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

/*
 * XY pad geometry, shared by the drawing and the touch handling so the marker sits exactly under the
 * finger. All in pixels; pure (no Android / Compose) so it can be unit-tested.
 */

/** The live field of an XY pad: X runs left → right, Y bottom → top (0…1 each). */
data class XyField(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top

    /** Finger (px) → value. Clamped: anywhere past an edge is that edge, so the extremes are easy to hit. */
    fun valueX(px: Float): Float = if (width <= 0f) 0.5f else ((px - left) / width).coerceIn(0f, 1f)
    fun valueY(py: Float): Float = if (height <= 0f) 0.5f else ((bottom - py) / height).coerceIn(0f, 1f)

    /** Value → px (where to draw the marker). */
    fun pxX(x: Float): Float = left + x.coerceIn(0f, 1f) * width
    fun pxY(y: Float): Float = bottom - y.coerceIn(0f, 1f) * height
}

/**
 * The FX deck's tiles: a grid of [cols] × [rows] cells over a canvas of [w] × [h] px. Each tile is its cell
 * inset by [gap]; its XY field is the tile inset by [pad] at the sides, [head] at the top (name) and [foot]
 * at the bottom (readout). The margins around the field still play: they clamp to the nearest edge.
 */
class FxTileGrid(
    val cols: Int, val rows: Int, val w: Float, val h: Float,
    val gap: Float, val pad: Float, val head: Float, val foot: Float,
) {
    val cellW get() = w / cols
    val cellH get() = h / rows

    /** Which cell a touch lands in (row-major). */
    fun cellAt(px: Float, py: Float): Int {
        val c = (px / cellW.coerceAtLeast(1f)).toInt().coerceIn(0, cols - 1)
        val r = (py / cellH.coerceAtLeast(1f)).toInt().coerceIn(0, rows - 1)
        return r * cols + c
    }

    /** The XY field of cell [k], exactly as it's drawn. */
    fun field(k: Int): XyField {
        val ox = (k % cols) * cellW + gap; val oy = (k / cols) * cellH + gap
        val sw = cellW - 2 * gap; val sh = cellH - 2 * gap
        val top = oy + head
        val bottom = (oy + sh - foot).coerceAtLeast(top + 1f)
        return XyField(ox + pad, top, (ox + sw - pad).coerceAtLeast(ox + pad + 1f), bottom)
    }
}
