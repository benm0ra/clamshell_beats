// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

/**
 * How a panel's controls share the width they get: one row when they all fit, else as few rows as it takes, with
 * the controls spread so no row is more crowded than it has to be. Pure, so it's unit-tested.
 */
object PanelFit {
    /**
     * [mins] is each control's narrowest width (in order), [gap] the space between two, [width] the room there is.
     * Returns the rows as index ranges. A control wider than the whole width still gets a row of its own.
     */
    fun rows(mins: List<Float>, width: Float, gap: Float): List<IntRange> {
        if (mins.isEmpty()) return emptyList()
        val fewest = split(mins, width, gap).size
        // the tightest width that still needs no more rows: that's the most even split
        var lo = 0f; var hi = width
        repeat(20) { val mid = (lo + hi) / 2f; if (split(mins, mid, gap).size <= fewest) hi = mid else lo = mid }
        return split(mins, hi, gap)
    }

    private fun split(mins: List<Float>, width: Float, gap: Float): List<IntRange> {
        val out = ArrayList<IntRange>()
        var from = 0; var used = 0f
        for (i in mins.indices) {
            val need = if (i == from) mins[i] else used + gap + mins[i]
            if (i > from && need > width + 0.01f) { out += from until i; from = i; used = mins[i] } else used = need
        }
        out += from until mins.size
        return out
    }
}
