// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** When meters and grids redraw: always while there's something to see, seldom when there isn't, and at once on a touch. */
class FrameRestTest {
    private val dt = 1f / 60f
    private fun FrameRest.frames(n: Int, busy: Boolean) = (0 until n).count { draw(busy, dt) }

    @Test fun everyFrameWhileItPlaysAndUntilItHasSettled() {
        val r = FrameRest()
        assertEquals(600, r.frames(600, true))
        assertEquals(290, r.frames(290, false))              // still falling: under five seconds
        assertFalse(r.resting)
    }

    @Test fun thenTenASecond() {
        val r = FrameRest(); r.frames(400, false)
        assertTrue(r.resting)
        assertTrue(r.frames(600, false) in 80..101)
    }

    @Test fun aTouchOrASoundWakesItOnTheNextFrame() {
        val r = FrameRest(); r.frames(400, false)
        while (r.draw(false, dt)) Unit                       // just drawn: the next would wait
        r.stir(); assertTrue(r.draw(false, dt)); assertEquals(60, r.frames(60, false))
        r.frames(400, false); while (r.draw(false, dt)) Unit
        assertTrue(r.draw(true, dt))
    }
}
