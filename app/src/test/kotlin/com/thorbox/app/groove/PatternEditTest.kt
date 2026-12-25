// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.groove

import com.thorbox.model.Clip
import com.thorbox.model.ClipId
import com.thorbox.model.MusicalKey
import com.thorbox.model.NoteEvent
import com.thorbox.model.PitchClass
import com.thorbox.model.ScaleMode
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class PatternEditTest {
    private fun n(step: Int, note: Int = 0, vel: Float = 0.8f, len: Int = STEP_TICKS / 2, off: Int = 0) =
        NoteEvent(tick = step * STEP_TICKS + off, lengthTicks = len, note = note, velocity = vel)
    private fun clip(bars: Int, vararg notes: NoteEvent) =
        Clip(ClipId("t"), "T", 0, lengthTicks = bars * BAR_TICKS, notes = notes.toList())
    private fun steps(c: Clip) = c.notes.map { Steps.stepOf(it, c.lengthTicks) }
    private val cMinor = MusicalKey(PitchClass.C, ScaleMode.MINOR)

    @Test fun aBarCopiesOntoAnother() {
        val c = clip(2, n(0), n(4, 1), n(20, 2))
        val out = PatternEdit.pasteBar(c, 1, PatternEdit.copyBar(c, 0))
        assertEquals(listOf(0, 4, 16, 20), steps(out))
        assertEquals(listOf(0, 1, 0, 1), out.notes.map { it.note })             // bar 2's own note was replaced
        assertEquals(listOf(20), steps(PatternEdit.clearBar(c, 0)))
        assertSame(c, PatternEdit.pasteBar(c, 2, PatternEdit.copyBar(c, 0)))      // no such bar: untouched
    }

    @Test fun anEarlyDownbeatTravelsWithItsBar() {
        // pulled 30 ticks ahead of bar 1, so it sits at the very end of the pattern
        val c = clip(2, NoteEvent(tick = 2 * BAR_TICKS - 30, lengthTicks = 60, note = 5, velocity = 1f))
        val bar = PatternEdit.copyBar(c, 0)
        assertEquals(-30, bar.single().tick)
        assertEquals(listOf(BAR_TICKS - 30, 2 * BAR_TICKS - 30), PatternEdit.pasteBar(c, 1, bar).notes.map { it.tick })
        assertEquals(c.notes, PatternEdit.pasteBar(c, 0, bar).notes)
    }

    @Test fun doublePlaysThePatternTwice() {
        val c = PatternEdit.double(clip(1, n(0), n(6)), 1024)
        assertEquals(2 * BAR_TICKS, c.lengthTicks)
        assertEquals(listOf(0, 6, 16, 22), steps(c))
        val long = clip(64, n(0))
        assertSame(long, PatternEdit.double(long, 1024))
    }

    @Test fun lengthsStepThroughHalfABarThenBars() {
        assertEquals(listOf(8, 16, 32, 48), generateSequence(8) { PatternEdit.nextLength(it, 1, 1024) }.take(4).toList())
        assertEquals(listOf(48, 32, 16, 8, 8), generateSequence(48) { PatternEdit.nextLength(it, -1, 1024) }.take(5).toList())
        assertEquals(1024, PatternEdit.nextLength(1024, 1, 1024))
        assertEquals(32, PatternEdit.nextLength(24, 1, 1024)); assertEquals(16, PatternEdit.nextLength(24, -1, 1024))
    }

    @Test fun shiftWrapsAndKeepsOtherSounds() {
        val c = clip(1, n(0, 0), n(15, 0), n(3, 1))
        val out = PatternEdit.shift(c, 1) { it.note == 0 }
        assertEquals(listOf(0 to 0, 1 to 0, 3 to 1), out.notes.map { Steps.stepOf(it, out.lengthTicks) to it.note })
        assertEquals(steps(c).sorted(), steps(PatternEdit.shift(PatternEdit.shift(c, -1), 1)).sorted())
    }

    @Test fun transposeStaysInKeyAndNeverSquashesAChord() {
        val c = clip(1, n(0, 60), n(0, 63), n(0, 67))
        assertEquals(listOf(62, 65, 68), PatternEdit.transpose(c, 1, cMinor).notes.map { it.note })
        assertEquals(listOf(61, 64, 68), PatternEdit.transpose(c, 1, null).notes.map { it.note })
        assertEquals(listOf(72, 75, 79), PatternEdit.transpose(c, 12, cMinor).notes.map { it.note })
        val top = clip(1, n(0, 120), n(0, 100))
        assertSame(top, PatternEdit.transpose(top, 12, null))
        val low = clip(1, n(0, 30), n(1, 3))                                 // a sampler: KEYS note 30 and pad 4
        assertSame(low, PatternEdit.transpose(low, -12, null, KEYS_FROM..127) { it.note >= KEYS_FROM })
        assertEquals(listOf(42, 3), PatternEdit.transpose(low, 12, null, KEYS_FROM..127) { it.note >= KEYS_FROM }.notes.map { it.note })
        // up then down comes back, for every note of the scale
        for (note in listOf(48, 50, 51, 53, 55, 56, 58, 60)) {
            val one = clip(1, n(0, note))
            assertEquals(note, PatternEdit.transpose(PatternEdit.transpose(one, 1, cMinor), -1, cMinor).notes.single().note)
        }
    }

    @Test fun quantizePullsToTheGridAndMergesDoubles() {
        val c = clip(1, n(1, 0, off = 40), n(1, 0, vel = 0.5f, off = -20), n(15, 1, off = 130))
        val out = PatternEdit.quantize(c, STEP_TICKS, 1f)
        assertEquals(listOf(0 to 1, STEP_TICKS to 0), out.notes.map { it.tick to it.note })
        assertEquals(0.8f, out.notes[1].velocity)                             // the louder of the two stayed
        assertEquals(STEP_TICKS + 20, PatternEdit.quantize(clip(1, n(1, off = 40)), STEP_TICKS, 0.5f).notes.single().tick)
    }

    @Test fun humanizeKeepsEveryNoteOnItsStep() {
        var c = clip(2, *Array(32) { n(it, it % 8) })
        val before = steps(c)
        repeat(20) { c = PatternEdit.humanize(c, 1f, Random(it)) }
        assertEquals(before, steps(c))
        assertTrue(c.notes.all { it.tick in 0 until c.lengthTicks && it.velocity in 0.05f..1f })
        assertTrue(c.notes.any { it.tick % STEP_TICKS != 0 })
        assertTrue(c.notes.all { abs(it.tick - Steps.stepOf(it, c.lengthTicks) * STEP_TICKS) <= STEP_TICKS * 2 / 5 })
    }

    @Test fun eraseFollowsThePlayheadRoundTheLoop() {
        val c = clip(1, n(0, 0), n(8, 0), n(15, 0), n(15, 1))
        val end = 5.0 * BAR_TICKS                                          // five bars in: the loop's seam
        val out = PatternEdit.erase(c, end - STEP_TICKS - 5, end + 10) { it.note == 0 }
        assertEquals(listOf(8 to 0, 15 to 1), out.notes.map { Steps.stepOf(it, c.lengthTicks) to it.note })
        assertSame(c, PatternEdit.erase(c, 3.0 * STEP_TICKS, 4.0 * STEP_TICKS))
        assertTrue(PatternEdit.erase(c, 0.0, 2.0 * BAR_TICKS).notes.isEmpty())
    }

    @Test fun rowsFoldPadsAndPitches() {
        val v = RowView.of(clip(1, n(0, 0, 0.5f), n(0, 3, 0.9f), n(4, 1), n(4, 60, len = 3 * STEP_TICKS)), KEYS_FROM, selected = 3)
        assertEquals(2, v.hits[0]); assertEquals(0.9f, v.vel[0]); assertTrue(v.sel[0] && !v.sel[4])
        assertEquals(1, v.hits[4]); assertEquals(4, v.runs.single().from); assertEquals(6, v.runs.single().to)
        val end = RowView.of(clip(1, n(15, 60, len = BAR_TICKS)), 0, 0)
        assertEquals(15, end.runs.single().to)                              // a tail stops at the pattern's end
    }

    @Test fun playheadsLineUpOrDriftHonestly() {
        // a 1-bar track under a 4-bar one: on page 3 its playhead is in the repeat the master is in
        assertEquals(5, RowView.playColumn(32, 16, 16, own = 5, master = 37))
        assertEquals(-1, RowView.playColumn(0, 16, 16, own = 5, master = 37))     // another page is showing
        assertEquals(37, RowView.playColumn(0, 64, 64, own = 37, master = 37))
        // 12 steps against 16, second time round the master: it's 4 behind
        assertEquals(0, RowView.playColumn(0, 16, 12, own = 0, master = 0))
        assertEquals(4, RowView.playColumn(0, 16, 12, own = 4, master = 0))
        assertEquals(-1, RowView.playColumn(0, 16, 16, own = -1, master = -1))
    }

    @Test fun rollShowsNotesOutsideItsRows() {
        val rows = intArrayOf(72, 70, 68, 67, 65, 63, 62, 60)
        assertEquals(0f, RollRows.at(rows, 72)); assertEquals(7f, RollRows.at(rows, 60))
        assertEquals(0.5f, RollRows.at(rows, 71)); assertEquals(-1f, RollRows.at(rows, 84)); assertEquals(8f, RollRows.at(rows, 36))
        assertEquals(-1, RollRows.bestOctave(48, listOf(36, 38, 41)))
        assertEquals(0, RollRows.bestOctave(48, listOf(50, 60, 71))); assertEquals(0, RollRows.bestOctave(48, emptyList()))
    }

    @Test fun aFastSwipeCrossesEveryKeyOnItsWay() {
        val keys = List(8) { floatArrayOf(it * 50f, 0f, it * 50f + 40f, 40f) }
        assertContentEquals(listOf(1, 2, 3, 4), crossed(keys, 60f, 20f, 210f, 30f))
        assertContentEquals(listOf(0), crossed(keys, 10f, 10f, 10f, 10f))
        assertContentEquals(emptyList(), crossed(keys, 10f, 60f, 390f, 60f))
    }

    @Test fun namesLoseWordsNotLetters() {
        val max = { k: Int -> { s: String -> s.length <= k } }
        assertEquals("CRATE DUST", fitWords("CRATE DUST", max(12)))
        assertEquals("DEMO BREAK", fitWords("DEMO BREAK (90 BPM)", max(12)))
        assertEquals("SOUL LOOP 92", fitWords("SOUL LOOP 92 BPM CMIN - RHODES", max(12)))
        assertEquals("SUPERLON", fitWords("SUPERLONGNAME", max(8)))
    }
}
