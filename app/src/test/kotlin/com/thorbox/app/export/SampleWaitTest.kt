// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.export

import com.thorbox.app.export.SampleWait.Now
import kotlin.test.Test
import kotlin.test.assertEquals

class SampleWaitTest {
    private val frame = 16_000_000L
    private val second = 1_000_000_000L

    @Test fun nothingPendingGoesAtOnce() = assertEquals(Now.READY, SampleWait().step(5, 0))

    @Test fun waitsUntilReady() {
        val w = SampleWait(second)
        for (i in 0 until 30) assertEquals(Now.WAIT, w.step(i * frame, 2))
        assertEquals(Now.READY, w.step(30 * frame, 0))
    }

    @Test fun givesUpWhenNothingMoves() {
        val w = SampleWait(second)
        var i = 0L
        while (w.step(i * frame, 1) == Now.WAIT) { i++; if (i > 1000) break }
        assertEquals(63L, i)                                     // 63 frames of 16 ms are the first to reach a second
    }

    @Test fun eachOneThatGetsReadyStartsTheClockAgain() {
        val w = SampleWait(second)
        var t = 0L
        for (left in 4 downTo 1) for (k in 0 until 60) { assertEquals(Now.WAIT, w.step(t, left)); t += frame }
        assertEquals(Now.READY, w.step(t, 0))
    }

    @Test fun moreToWaitForIsNoProgress() {
        val w = SampleWait(second)
        var t = 0L; var got = Now.WAIT; var n = 0
        while (got == Now.WAIT && n < 1000) { got = w.step(t, 1 + n / 10); t += frame; n++ }
        assertEquals(Now.GIVE_UP, got)
    }

    @Test fun timeInTheBackgroundDoesntCount() {
        val w = SampleWait(second)
        assertEquals(Now.WAIT, w.step(0, 1))
        assertEquals(Now.WAIT, w.step(600 * second, 1))
        assertEquals(Now.WAIT, w.step(600 * second + frame, 1))
    }
}
