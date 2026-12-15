// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.groove

import com.thorbox.model.SongStep

/** Observe audible patterns, never queued pad presses. Partial loops become whole editable plays. */
internal class JamOrder {
    private val parts = mutableListOf<SongStep>()
    private var previous = -1
    private var cycle = -1
    private var lastTick = -1.0
    private var length = 1

    fun observe(pattern: Int, tick: Double, playing: Boolean, ticks: (Int) -> Int) {
        if (!playing) {
            previous = -1
            return
        }
        if (pattern != previous || tick < lastTick) {
            length = ticks(pattern).coerceAtLeast(1)
            cycle = -1
        }
        val now = (tick / length).toInt()
        if (cycle != now) {
            val last = parts.lastOrNull()
            if (last != null && last.pattern == pattern && last.repeats < 16) {
                parts[parts.lastIndex] = last.copy(repeats = last.repeats + 1)
            } else if (parts.size <= 64) parts.add(SongStep(pattern, 1))
        }
        cycle = now
        previous = pattern
        lastTick = tick
    }

    fun freeze(): List<SongStep> = parts.toList()
}
