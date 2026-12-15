// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.project

import com.thorbox.model.Clip
import com.thorbox.model.ClipId
import com.thorbox.model.NoteEvent
import com.thorbox.model.PatternSlot
import com.thorbox.model.ProjectFile
import com.thorbox.model.SongStep
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SessionContentTest {
    private val empty = Clip(ClipId("t0"), "T1", 0)
    private val blank = ProjectFile(clips = listOf(empty), patterns = List(16) { PatternSlot() })

    @Test fun blankDoesNotCreateAProject() = assertTrue(isEmptySession(blank))

    @Test fun otherPatternStillCountsWhenCurrentPatternIsEmpty() {
        val beat = empty.copy(notes = listOf(NoteEvent(0, 12, 1, 0.8f)))
        val slots = listOf(PatternSlot(), PatternSlot(clips = listOf(beat)))
        assertFalse(isEmptySession(blank.copy(patterns = slots)))
    }

    @Test fun arrangementCountsEvenWithEmptyPads() {
        assertFalse(isEmptySession(blank.copy(song = listOf(SongStep(2)))))
    }
}
