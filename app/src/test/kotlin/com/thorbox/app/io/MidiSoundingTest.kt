// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.io

import kotlin.test.Test
import kotlin.test.assertEquals

class MidiSoundingTest {
    private val s = MidiSounding()
    private val out = mutableListOf<List<Int>>()
    private fun letGo() = s.letGo { a, b, c, n -> out += listOf(a, b, c).take(n) }

    @Test fun onlyWhatStillSoundsIsEnded() {
        s.sent(0x90, 60, 100); s.sent(0x92, 36, 90); s.sent(0x90, 64, 80)
        s.sent(0x80, 60, 0); s.sent(0x90, 64, 0)           // both kinds of note-off
        assertEquals(1, letGo())
        assertEquals(listOf(listOf(0x82, 36, 0)), out)
        assertEquals(0, letGo())                           // said once
    }

    @Test fun allNotesOffClearsItsChannelOnly() {
        s.sent(0x90, 60, 100); s.sent(0x91, 61, 100); s.sent(0xB0, 123, 0)
        letGo()
        assertEquals(listOf(listOf(0x81, 61, 0)), out)
    }

    @Test fun aRunningClockIsStopped() {
        s.sent(0xFA, 0, 0); s.sent(0xF8, 0, 0)
        assertEquals(1, letGo()); assertEquals(listOf(listOf(0xFC)), out)
        s.sent(0xFB, 0, 0); s.sent(0xFC, 0, 0)
        assertEquals(0, letGo())
    }
}
