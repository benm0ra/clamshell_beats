// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.groove

import com.thorbox.model.SongStep
import kotlin.test.Test
import kotlin.test.assertEquals

class JamOrderTest {
    @Test fun recordsOnlyPlayedLoopsAndFreezesTheResult() {
        val take = JamOrder()
        fun frame(pattern: Int, tick: Double, playing: Boolean = true) =
            take.observe(pattern, tick, playing) { 384 }
        frame(5, 0.0, false)
        frame(1, 150.0)
        frame(1, 200.0)
        frame(1, 385.0)
        frame(3, 1.0)
        val result = take.freeze()
        frame(3, 0.0, false)
        frame(3, 0.0)
        assertEquals(listOf(SongStep(1, 2), SongStep(3, 1)), result)
        assertEquals(SongStep(3, 2), take.freeze().last())
    }

    @Test fun splitsLongRepeats() {
        val take = JamOrder()
        repeat(17) { take.observe(0, it * 384.0, true) { 384 } }
        assertEquals(listOf(SongStep(0, 16), SongStep(0, 1)), take.freeze())
    }
}
