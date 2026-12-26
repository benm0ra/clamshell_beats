// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.input

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HeldButtonsTest {
    private val held = HeldButtons()
    /** What sounds, as the engine would have it. */
    private val sounding = mutableListOf<String>()
    private val A = 96; private val R1 = 103; private val L1 = 102

    private fun hold(key: Int, what: String) { sounding += what; held.press(key) { sounding -= what } }

    @Test fun releaseLetsGo() {
        hold(A, "C4")
        assertTrue(A in held)
        assertTrue(held.release(A))
        assertEquals(emptyList(), sounding)
        assertFalse(held.release(A))                       // nothing left: the key goes on to whoever wants it
    }

    @Test fun releaseIsTheOneWrittenAtThePress() {
        // the pad cursor (and the screen) moves on while the button is down
        var cursor = 3
        val pad = cursor
        sounding += "pad $pad"; held.press(A) { sounding -= "pad $pad" }
        cursor = 7
        held.release(A)
        assertEquals(emptyList(), sounding); assertEquals(7, cursor)
    }

    @Test fun modeSwitchLetsGoOnceAndTheLateReleaseDoesNothing() {
        hold(R1, "note"); hold(L1, "repeat")
        held.releaseAll()                                  // SELECT + A: NAV
        assertEquals(emptyList(), sounding)
        sounding += "note"                                 // a finger plays the same note meanwhile
        assertFalse(held.release(R1)); assertFalse(held.release(L1))
        assertEquals(listOf("note"), sounding)             // the button's release mustn't end it
    }

    @Test fun twoButtonsOnOneNoteAreTwoHolds() {
        var refs = 0
        for (k in listOf(A, R1)) { refs++; held.press(k) { refs-- } }
        held.release(A); assertEquals(1, refs)
        held.release(R1); assertEquals(0, refs)
    }

    @Test fun aLostReleaseIsMadeUpForAtTheNextPress() {
        hold(A, "old")
        held.press(A) { sounding -= "new" }
        assertEquals(emptyList(), sounding)
    }

    @Test fun deviceLossReleasesEverythingInOrder() {
        val order = mutableListOf<Int>()
        for (k in listOf(L1, A, R1)) held.press(k) { order += k }
        held.releaseAll()
        assertEquals(listOf(L1, A, R1), order)
        held.releaseAll(); assertEquals(3, order.size)
    }

    @Test fun aReleaseMayLetGoOfTheRest() {
        // leaving LIVE from inside a release: no hold is let go twice, and none is missed
        var n = 0
        held.press(A) { n++; held.releaseAll() }
        held.press(R1) { n++ }
        held.release(A)
        assertEquals(2, n); assertFalse(R1 in held)
    }
}

class TriggerHoldTest {
    private val r2 = TriggerHold(0.08f)
    private fun pull(v: Float, may: Boolean = true) = r2.pull(v, may)

    @Test fun pullMoveRelease() {
        assertEquals(TriggerHold.Does.NOTHING, pull(0.05f))
        assertEquals(TriggerHold.Does.DOWN, pull(0.3f))
        assertEquals(TriggerHold.Does.MOVE, pull(0.9f))
        assertEquals(TriggerHold.Does.UP, pull(0f))
        assertEquals(TriggerHold.Does.NOTHING, pull(0f))
    }

    @Test fun itEndsWithTheTriggerWhateverHasOpenedSince() {
        // FX deck: R2 punches LOOPER in, SCRATCH opens (R2 may not punch there), R2 comes up
        pull(1f)
        assertEquals(TriggerHold.Does.MOVE, pull(0.8f, may = false))
        assertEquals(TriggerHold.Does.UP, pull(0f, may = false))
        assertFalse(r2.on)
    }

    @Test fun theOtherOnlyStartsOnAFreshPull() {
        // the same pull, seen by SCRATCH's fader: it wasn't its to take, so it stays out until the next one
        val fader = TriggerHold(0.08f)
        assertEquals(TriggerHold.Does.NOTHING, fader.pull(1f, false))
        assertEquals(TriggerHold.Does.NOTHING, fader.pull(0.7f, true))
        assertEquals(TriggerHold.Does.NOTHING, fader.pull(0f, true))
        assertEquals(TriggerHold.Does.DOWN, fader.pull(0.5f, true))
        // SELECT goes down with it held, and it comes up: it still ends
        assertEquals(TriggerHold.Does.UP, fader.pull(0f, false))
    }

    @Test fun lettingGoTakesAFreshPull() {
        pull(1f); r2.letGo()
        assertEquals(TriggerHold.Does.NOTHING, pull(0.9f))
        assertEquals(TriggerHold.Does.NOTHING, pull(0f))
        assertEquals(TriggerHold.Does.DOWN, pull(0.9f))
    }

    @Test fun deviceLossIsAReleaseToZero() {
        pull(0.6f)
        assertEquals(TriggerHold.Does.UP, pull(0f, may = false))
    }
}

class FocusedWindowsTest {
    private val f = FocusedWindows(); private val top = Any(); private val bottom = Any()

    @Test fun handoverEitherWayRound() {
        f.set(top, true); assertFalse(f.none)
        f.set(top, false); assertTrue(f.none)              // (the controller waits a moment before it believes this)
        f.set(bottom, true); assertFalse(f.none)
        f.set(top, true); f.set(bottom, false); assertFalse(f.none)
    }

    @Test fun repeatsCountOnce() {
        f.set(top, true); f.set(top, true); f.set(top, false)
        assertTrue(f.none)
        f.set(top, true); f.clear(); assertTrue(f.none)
    }
}
