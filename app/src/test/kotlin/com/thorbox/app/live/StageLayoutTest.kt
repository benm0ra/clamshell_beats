// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.live

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StageLayoutTest {
    private fun width(n: Int) = if (n > 9) 11 else 5              // DotFont.width

    /** The Thor's top screen, a split pane and a phone, in dots, with the size the numbers have without a record. */
    private val stages = listOf(Triple("thor", 121, 4), Triple("split", 96, 4), Triple("phone", 118, 3), Triple("rounded down", 95, 4), Triple("low", 96, 2))

    @Test fun theRecordNeverTouchesANumber() {
        for ((name, cols, k0) in stages) for (pattern in 1..16) for (count in listOf(0, 5, 11)) for (next in listOf(0, 5, 11)) {
            if (next > 0 && count == 0) continue
            val n = width(pattern); val k = StageMiddle.scale(cols, k0, n)
            val s = StageMiddle.slot(cols, k, n, count, next) ?: continue
            val says = "$name pattern $pattern count $count next $next"
            assertTrue(s.from >= 2 + n * k + 3, says)
            assertTrue(s.to - s.from >= StageMiddle.LEAST, says)
            val end = cols - 2 - if (count > 0) count * k + 3 else 0
            if (s.nextScale > 0) { assertTrue(s.nextAt >= s.to + 3, says); assertEquals(end, s.nextAt + next * s.nextScale, says) } else assertTrue(s.to <= end, says)
        }
    }

    @Test fun thereIsARecordOnEveryStage() {
        for ((name, cols, k0) in stages) for (pattern in 1..16) for (count in listOf(0, 5, 11)) {
            val n = width(pattern)
            assertNotNull(StageMiddle.slot(cols, StageMiddle.scale(cols, k0, n), n, count, 0), "$name $pattern $count")
        }
    }

    @Test fun theNumbersStayBig() {
        assertEquals(4, StageMiddle.scale(121, 4, 5))
        assertEquals(3, StageMiddle.scale(121, 4, 11))
        assertEquals(3, StageMiddle.scale(96, 4, 5))
        assertEquals(3, StageMiddle.scale(96, 4, 11))
        assertEquals(2, StageMiddle.scale(96, 2, 11))
        // the next pattern stands beside the record wherever the playing one has a single digit
        for ((name, cols, k0) in stages.take(4)) for (next in listOf(5, 11)) {
            val s = StageMiddle.slot(cols, StageMiddle.scale(cols, k0, 5), 5, 11, next)
            assertTrue(s != null && s.nextScale > 0, "$name $next")
        }
    }

    @Test fun theMovesTakeWhatTheRecordLeaves() {
        // the Thor's deck: a column at its side, and the record as big as it was
        val thor = assertNotNull(MovesRoom.of(343f, 274f))
        assertTrue(thor.column); assertEquals(274f, thor.record); assertTrue(thor.size >= MovesRoom.KEY_W)
        // a split pane: a row under it
        val split = assertNotNull(MovesRoom.of(176f, 252f))
        assertTrue(!split.column); assertEquals(176f, split.record); assertTrue(split.size >= MovesRoom.KEY_H)
        // a phone's PLAY page: a wide column
        val phone = assertNotNull(MovesRoom.of(572f, 235f))
        assertTrue(phone.column); assertEquals(235f, phone.record); assertEquals(200f, phone.size)
        assertNull(MovesRoom.of(150f, 150f))
    }

    @Test fun theMovesNeverOverflow() {
        for (w in 40..800 step 7) for (h in 40..500 step 7) {
            val r = MovesRoom.of(w.toFloat(), h.toFloat()) ?: continue
            assertTrue(r.record >= MovesRoom.LEAST_RECORD && r.size >= if (r.column) MovesRoom.KEY_W else MovesRoom.KEY_H, "$w $h")
            assertTrue(r.record + MovesRoom.GAP + r.size <= (if (r.column) w else h) + 0.01f && r.record <= (if (r.column) h else w), "$w $h")
        }
    }
}
