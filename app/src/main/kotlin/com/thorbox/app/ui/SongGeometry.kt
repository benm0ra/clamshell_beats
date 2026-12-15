// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

/** In PHOSPHOR each part has a spare cell between it and its neighbour. Split the gap evenly. */
internal class SongGeometry(val bars: List<Int>, dots: Boolean) {
    val gap = if (dots) 1 else 0
    val cells = bars.sum() + gap * (bars.size - 1).coerceAtLeast(0)

    fun pick(fraction: Float): Int {
        if (fraction !in 0f..1f || cells == 0) return -1
        val at = fraction * cells
        var end = 0
        for (i in bars.indices) {
            end += bars[i]
            if (at < end + gap * 0.5f) return i
            end += gap
        }
        return bars.lastIndex
    }
}
