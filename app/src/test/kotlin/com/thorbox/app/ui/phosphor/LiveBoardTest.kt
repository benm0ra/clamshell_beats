// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui.phosphor

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LiveBoardTest {
    @Test fun levelScaleIsEvenInDecibels() {
        assertEquals(0f, levelUnit(0f))
        assertEquals(0f, levelUnit(0.001f))                              // −60 dBFS: below the board
        assertEquals(1f, levelUnit(2f))                                  // +6: pinned at the top
        val m6 = levelUnit(0.5012f); val m1 = levelUnit(0.8913f); val z = levelUnit(1f)
        assertTrue(m6 < m1 && m1 < z && z < 1f)
        assertEquals(45f / 51f, z, 1e-4f)                                // 0 dBFS sits 45 of 51 dB up
        assertEquals(6f / 51f, z - m6, 1e-3f)                             // −6 → 0 dBFS spans 6 dB of the 51
    }
}
