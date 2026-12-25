// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.sampler

import com.thorbox.model.PlayMode
import com.thorbox.model.StretchAlgo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PadOpsTest {
    private val pads = List(16) { PadSlot(pitch = it) }

    @Test fun copyTakesTheSoundAndTheSettings() {
        val p = PadOps.copy(pads, 4, 9, 16)
        assertEquals(4, p[9].slice); assertEquals(4, p[9].pitch)
        assertEquals(pads[4], p[4])                                      // the source stays as it was
        assertEquals(4, PadOps.sliceOf(p, 9, 16)); assertEquals(4, PadOps.sliceOf(p, 4, 16))
        assertEquals(4, PadOps.copy(p, 9, 2, 16)[2].slice)               // a copy of a copy plays the same slice
    }

    @Test fun copyBackIsThePadsOwnSliceAgain() {
        val p = PadOps.copy(PadOps.copy(pads, 4, 9, 16), 9, 4, 16)
        assertEquals(-1, p[4].slice)
    }

    @Test fun swapTwiceIsWhereYouStarted() {
        val once = PadOps.swap(pads, 0, 5, 16)
        assertEquals(5, PadOps.sliceOf(once, 0, 16)); assertEquals(0, PadOps.sliceOf(once, 5, 16)); assertEquals(5, once[0].pitch)
        assertEquals(pads, PadOps.swap(once, 0, 5, 16))
    }

    @Test fun aPadNeverCutsItself() {
        val p = pads.toMutableList().also { it[3] = PadSlot(muteA = 7, muteB = 1) }
        assertEquals(-1, PadOps.copy(p, 3, 7, 16)[7].muteA)
        assertEquals(1, PadOps.copy(p, 3, 7, 16)[7].muteB)
    }

    @Test fun nonsenseIsIgnored() {
        assertEquals(pads, PadOps.copy(pads, 3, 3, 16)); assertEquals(pads, PadOps.swap(pads, -1, 3, 16)); assertEquals(pads, PadOps.copy(pads, 3, 16, 16))
        assertEquals(12, PadOps.sliceOf(List(16) { PadSlot(slice = 14) }, 12, 8))     // that slice is gone since the last chop
    }

    @Test fun cutsToggleAndTheOldestMakesRoom() {
        var s = PadSlot()
        s = PadOps.toggleCut(s, 3); s = PadOps.toggleCut(s, 5); assertEquals(3 to 5, s.muteA to s.muteB)
        s = PadOps.toggleCut(s, 8); assertEquals(5 to 8, s.muteA to s.muteB)
        s = PadOps.toggleCut(s, 5); assertEquals(-1 to 8, s.muteA to s.muteB)
    }

    @Test fun summaryFitsWholeWords() {
        val w = PadOps.summary(PadSlot(pitch = 3, mode = PlayMode.LOOP, reverse = true), 0.374)
        assertEquals("LOOP", PadOps.fit(w, 6))
        assertEquals("LOOP · +3 st", PadOps.fit(w, 14))
        assertEquals("LOOP · +3 st · 0.37 s · REVERSE", PadOps.fit(w, 60))
        assertEquals("MUTED", PadOps.summary(PadSlot(mute = true), null).first())
        assertEquals("", PadOps.fit(emptyList(), 9))
    }

    @Test fun aDragIsOneUndoStep() {
        val h = EditHistory<Int>(limit = 3, windowMs = 500)
        assertTrue(h.note("pad 1", 1000) { 1 }); assertFalse(h.note("pad 1", 1400) { 2 }); assertFalse(h.note("pad 1", 1800) { 3 })
        assertTrue(h.note("pad 2", 1900) { 4 })                          // another control
        assertTrue(h.note("pad 2", 2900) { 5 })                          // the same one, later
        assertEquals(5, h.pop()); assertEquals(4, h.pop()); assertEquals(1, h.pop()); assertNull(h.pop())
        repeat(9) { h.note("k$it", 0) { it } }
        assertEquals(3, h.size)
    }

    @Test fun afterAnUndoTheNextChangeIsANewStep() {
        val h = EditHistory<Int>()
        h.note("a", 0) { 1 }; h.pop()
        assertTrue(h.note("a", 10) { 2 })
    }

    @Test fun keysMapOntoThePad() {
        assertEquals(60, KeyNotes.toSampler(60, 0)); assertEquals("0", KeyNotes.label(60))
        assertEquals(60, KeyNotes.toSampler(65, 5))                       // locked to F: the pad is heard as F
        assertEquals("+7", KeyNotes.label(67)); assertEquals("-12", KeyNotes.label(48))
        assertNull(KeyNotes.toSampler(24, 3)); assertFalse(KeyNotes.isKey(15)); assertTrue(KeyNotes.isKey(24))
    }

    @Test fun classicOnlyShowsWhereItIsUsed() {
        assertEquals(listOf(StretchAlgo.AUTO, StretchAlgo.BEATS, StretchAlgo.TONES, StretchAlgo.VOCAL, StretchAlgo.TEXTURE), AlgoInfo.choices(StretchAlgo.AUTO))
        assertTrue(StretchAlgo.CLASSIC in AlgoInfo.choices(StretchAlgo.CLASSIC))
    }

    @Test fun everyMethodHasAShortLineAndItsOwnPicture() {
        for (a in StretchAlgo.entries) {
            assertTrue(AlgoInfo.line(a).length in 10..60, a.name)
            assertTrue(AlgoInfo.picture(a).all { it in 0..AlgoInfo.ROWS })
        }
        assertEquals(StretchAlgo.entries.size, StretchAlgo.entries.map { AlgoInfo.picture(it).toList() }.distinct().size)
    }
}
