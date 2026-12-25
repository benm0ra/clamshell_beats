// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.groove

import com.thorbox.model.SongStep
import kotlin.test.Test
import kotlin.test.assertEquals

class JamOrderTest {
    private val bar = 3840.0
    /** Patterns 0–4 are one bar long, 5 and up are four. */
    private val len = { p: Int -> if (p < 5) 3840 else 4 * 3840 }

    /** Plays [bars] bars of [pattern] from [from] ticks into its scene, about 60 looks a second. */
    private fun JamOrder.play(pattern: Int, bars: Double, from: Double = 0.0, silent: Int = 0) {
        var t = from + 10
        while (t < from + bars * bar) { observe(pattern, t, true, silent, len); t += 24.0 }
    }

    @Test fun writesWhatWasHeard() {
        val j = JamOrder()
        j.observe(7, 0.0, false, ticks = len)
        j.play(1, 2.0); j.play(3, 1.0)
        val got = j.freeze()
        assertEquals(listOf(SongStep(1, 2), SongStep(3, 1)), got)
        j.play(3, 1.0)
        assertEquals(SongStep(3, 2), j.freeze().last()); assertEquals(listOf(SongStep(1, 2), SongStep(3, 1)), got)
    }

    @Test fun partOfAPatternStaysPartOfIt() {
        val j = JamOrder()
        j.play(5, 6.0)                                       // a four-bar pattern left after a play and a half
        j.play(1, 1.0)
        assertEquals(listOf(SongStep(5, 1, bars = 6, from = 0), SongStep(1, 1)), j.freeze())
    }

    @Test fun mutesSplitParts() {
        val j = JamOrder()
        j.play(5, 2.0); j.play(5, 2.0, from = 2 * bar, silent = 0b100); j.play(5, 4.0, from = 4 * bar)
        assertEquals(listOf(SongStep(5, 1, bars = 2), SongStep(5, 1, bars = 2, from = 2, mutes = 4), SongStep(5, 1)), j.freeze())
    }

    @Test fun changesInsideABarRoundToItsLargerPart() {
        val j = JamOrder()
        j.play(0, 0.25); j.play(1, 0.75, from = 0.25 * bar); j.play(1, 0.9, from = bar); j.play(1, 0.1, from = 1.9 * bar, silent = 1)
        assertEquals(listOf(SongStep(1, 2)), j.freeze())
    }

    @Test fun aSliverAtEitherEndIsLeftOut() {
        val j = JamOrder()
        j.play(0, 0.3, from = 0.7 * bar); j.play(0, 1.0, from = bar); j.play(0, 0.2, from = 2 * bar)
        assertEquals(listOf(SongStep(0, 1)), j.freeze()); assertEquals(1, j.count)
    }

    @Test fun splitsLongRepeats() {
        val j = JamOrder(); j.play(0, 17.0)
        assertEquals(listOf(SongStep(0, 16), SongStep(0, 1)), j.freeze())
    }

    @Test fun tracksSilentAllAlongStayWithTheMixer() {
        val (parts, common) = JamOrder.liftCommon(listOf(SongStep(0, 1, mutes = 0b11), SongStep(1, 1, mutes = 0b10)))
        assertEquals(0b10, common); assertEquals(listOf(1, 0), parts.map { it.mutes })
    }
}
