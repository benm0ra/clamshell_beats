// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.live

import com.thorbox.model.LiveMixDto
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LiveLogicTest {
    @Test fun linesForTheEngine() {
        assertEquals(listOf(0, 960, 3840, 15360), Quant.entries.map { it.line(4 * 3840) })
        assertEquals(3840, Quant.END.line(0))                     // never shorter than a bar
        assertEquals(Quant.NOW, Quant.END.next())
        assertEquals(Quant.BAR, Quant.parse("nonsense", Quant.BAR))
    }

    @Test fun tapStaysHoldPutsBack() {
        assertFalse(HoldRule.putsBack(100, landed = true))        // a tap just before the line
        assertTrue(HoldRule.putsBack(900, landed = true))
        assertFalse(HoldRule.putsBack(5000, landed = false))      // let go while it was still waiting: it's a launch
    }

    @Test fun selectStartsAJamAndTakesTwoTapsToKeepIt() {
        val t = JamTap()
        assertEquals(JamTap.Does.START, t.tap(0, recording = false, saving = false))
        assertEquals(JamTap.Does.ASK, t.tap(100, recording = true, saving = false))      // right after the start: still asks
        assertEquals(JamTap.Does.ASK, t.tap(9000, recording = true, saving = false))     // too late: it asks again
        assertEquals(JamTap.Does.KEEP, t.tap(9400, recording = true, saving = false))
        assertEquals(JamTap.Does.WAIT, t.tap(9500, recording = false, saving = true))
        assertEquals(JamTap.Does.START, t.tap(12000, recording = false, saving = false))
        assertEquals(JamTap.Does.ASK, t.tap(12100, recording = true, saving = false))
    }

    @Test fun countsLikeAPerformer() {
        assertEquals(listOf(4, 4, 3, 1, 1, 0), listOf(3840.0, 3000.0, 2880.0, 960.0, 1.0, 0.0).map(::beatsLeft))
        assertEquals("3 BARS", waitWords(9 * 960.0))
        assertEquals("8 BEATS", waitWords(8 * 960.0)); assertEquals("1 BEAT", waitWords(500.0)); assertEquals("NOW", waitWords(0.0))
    }

    @Test fun mutesAndSolos() {
        val m = MixWant(0, 0).toggleMute(1).toggleMute(2).toggleMute(1)
        assertEquals(MixWant(4, 0), m)
        assertTrue(m.audible(0)); assertFalse(m.audible(2))
        val s = m.toggleSolo(2).toggleSolo(3)
        assertFalse(s.audible(0)); assertFalse(s.audible(2)); assertTrue(s.audible(3))   // muted beats soloed
        assertEquals(0xFA, dropCut(0b101))
    }

    @Test fun triggerRolls() {
        assertEquals(listOf("", "1/4", "1/8", "1/16", "1/32"), listOf(0f, 0.2f, 0.5f, 0.8f, 1f).map { rollLabel(rollFromTrigger(it)) })
    }

    @Test fun morphMovesInLoudness() {
        val a = LiveMixDto(set = true, volDb = List(8) { 0f }, pan = List(8) { -1f }, mutes = 0b10)
        val b = LiveMixDto(set = true, volDb = listOf(0f, 0f) + List(6) { -60f }, pan = List(8) { 1f }, mutes = 0)
        val m = Morph(a, b, 1000.0, 2000.0)
        assertEquals(0f, m.progress(0.0)); assertEquals(0.5f, m.progress(1500.0)); assertEquals(1f, m.progress(9000.0))
        assertEquals(0f, m.volDb(0, 0.5f), 0.01f)                 // the same in both: it doesn't dip
        assertEquals(-6.02f, m.volDb(1, 0.5f), 0.05f)             // coming in from muted
        assertEquals(-60f, m.volDb(1, 0f)); assertEquals(0f, m.volDb(1, 1f), 0.01f)
        assertEquals(-60f, m.volDb(2, 1f))                        // going out
        assertEquals(0f, m.pan(0, 0.5f)); assertEquals(0xFF, m.open)
        assertEquals(1f, Morph(a, b, 5.0, 5.0).progress(5.0))
    }

    @Test fun cursorField() {
        assertEquals(16, LiveCursor.move(12, 0, 1)); assertEquals(12, LiveCursor.move(16, 0, -1))
        assertEquals(3, LiveCursor.move(0, -1, 0)); assertEquals(0, LiveCursor.move(20, 0, 1))
        assertEquals(18, LiveCursor.hop(6)); assertEquals(2, LiveCursor.hop(22))
    }
}
