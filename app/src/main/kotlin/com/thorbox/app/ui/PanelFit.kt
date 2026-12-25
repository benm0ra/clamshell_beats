// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

/**
 * How a panel's controls share the width they get: one row when they all fit, else as few rows as it takes, broken
 * between groups where that's possible, and with no row more crowded than it has to be. Pure, so it's unit-tested.
 */
object PanelFit {
    /**
     * [mins] is each control's narrowest width (in order), [gap] the space between two, [width] the room there is, and
     * [starts] which controls begin a group. Returns the rows as index ranges. A control wider than the whole width
     * still gets a row of its own.
     */
    fun rows(mins: List<Float>, width: Float, gap: Float, starts: List<Boolean> = emptyList()): List<IntRange> {
        if (mins.isEmpty()) return emptyList()
        fun wide(a: Int, b: Int): Float { var w = 0f; for (i in a until b) w += mins[i]; return w + gap * (b - a - 1) }
        fun fits(a: Int, b: Int) = b - a == 1 || wide(a, b) <= width + 0.01f
        // the fewest rows: fill each as far as it goes
        var fewest = 0; var i = 0
        while (i < mins.size) { var j = i + 1; while (j < mins.size && fits(i, j + 1)) j++; i = j; fewest++ }
        // of all the ways to make that many, the one that splits the fewest groups, then the one whose widest row is narrowest
        var best: List<IntRange> = emptyList(); var bestSplits = Int.MAX_VALUE; var bestWide = Float.MAX_VALUE
        fun place(from: Int, left: Int, done: List<IntRange>, splits: Int, widest: Float) {
            if (from == mins.size) {
                if (left == 0 && (splits < bestSplits || (splits == bestSplits && widest < bestWide))) { best = done; bestSplits = splits; bestWide = widest }
                return
            }
            if (left == 0) return
            for (to in from + 1..mins.size) {
                if (!fits(from, to)) break
                place(to, left - 1, done + listOf(from until to), splits + if (to < mins.size && starts.isNotEmpty() && !starts[to]) 1 else 0, maxOf(widest, wide(from, to)))
            }
        }
        place(0, fewest, emptyList(), 0, 0f)
        return best
    }
}
