// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui.phosphor

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope

/**
 * Pollo Asada as a small still picture: the FM synth's card in the instrument picker, its starting
 * points, and the mixer strip of a synth track in FM mode. The same drawing as his stage (PolloPoses),
 * dot for dot, with the same colours, drawn in one batch of points per colour so it's cheap to redraw
 * every frame on the mixer.
 */
private object PolloDots {
    private val colors = linkedMapOf(
        'B' to Color(0xFFECE8DE), 's' to Color(0xFFECE8DE).copy(alpha = 0.62f), 'w' to Color(0xFFECE8DE).copy(alpha = 0.8f),
        'f' to Color(0xFFECE8DE).copy(alpha = 0.85f), 'i' to Color(0xFFFFFFFF),
        'h' to Color(0xFFFFDE8C), 't' to Color(0xFF5AC8B2).copy(alpha = 0.7f), 'T' to Color(0xFF5AC8B2),
        'C' to Color(0xFFE8343C), 'c' to Color(0xFFE8343C).copy(alpha = 0.55f), 'k' to Color(0xFFFF8A1E).copy(alpha = 0.9f),
        'l' to Color(0xFFFF8A1E).copy(alpha = 0.8f),
    )

    /** One pose, cropped to its lit dots: (colour, dot positions in cells) groups, and the crop's size in cells. */
    class Baked(val groups: List<Pair<Color, List<Offset>>>, val w: Int, val h: Int)

    private fun bake(pose: Array<String>): Baked {
        var r0 = Int.MAX_VALUE; var r1 = -1; var c0 = Int.MAX_VALUE; var c1 = -1
        pose.forEachIndexed { r, row -> row.forEachIndexed { c, ch -> if (ch != '.') { r0 = minOf(r0, r); r1 = maxOf(r1, r); c0 = minOf(c0, c); c1 = maxOf(c1, c) } } }
        if (r1 < 0) return Baked(emptyList(), 1, 1)
        val by = LinkedHashMap<Char, MutableList<Offset>>()
        pose.forEachIndexed { r, row -> row.forEachIndexed { c, ch -> if (ch != '.') by.getOrPut(ch) { ArrayList() } += Offset((c - c0) + 0.5f, (r - r0) + 0.5f) } }
        return Baked(by.map { (ch, pts) -> (colors[ch] ?: Color(0x80ECE8DE)) to pts }, c1 - c0 + 1, r1 - r0 + 1)
    }

    val idle by lazy { bake(PolloPoses.IDLE) }
    val peck by lazy { bake(PolloPoses.PECK) }
}

/** Draw Pollo fitted and centred in this scope. [k] dims him (0..1); [peck] uses his pecking pose; [dy] lifts him (cells). */
fun DrawScope.drawPollo(k: Float, peck: Boolean = false, dy: Float = 0f) {
    val b = if (peck) PolloDots.peck else PolloDots.idle
    val cell = minOf(size.width / (b.w + 2), size.height / (b.h + 2))
    if (cell <= 0f) return
    val ox = (size.width - b.w * cell) / 2f
    val oy = (size.height - b.h * cell) / 2f - dy * cell
    val dot = cell * 0.8f
    for ((color, pts) in b.groups) {
        drawPoints(pts.map { Offset(ox + it.x * cell, oy + it.y * cell) }, PointMode.Points,
            color.copy(alpha = color.alpha * k.coerceIn(0f, 1f)), strokeWidth = dot, cap = StrokeCap.Round)
    }
}

@Composable
fun PolloIcon(k: Float, modifier: Modifier, peck: Boolean = false) {
    Canvas(modifier) { drawPollo(k, peck) }
}
