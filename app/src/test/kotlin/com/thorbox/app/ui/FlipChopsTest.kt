// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import com.thorbox.model.Clip
import com.thorbox.model.ClipId
import com.thorbox.model.NoteEvent
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class FlipChopsTest {
    private val clip = Clip(ClipId("flip"), "Beat", 0, notes = listOf(0, 1, 2, 2, 9).mapIndexed { i, pad ->
        NoteEvent(i * 24, 12, pad, 0.7f, ratchet = 2)
    })

    @Test fun keepsLockedAndUnmappedHits() {
        val result = flipChops(clip, 3, 1)
        assertEquals(listOf(2, 1, 0, 0, 9), result.notes.map { it.note })
        assertEquals(clip, flipChops(result, 3, 1))
        assertEquals(clip, flipChops(clip, 2, 1))
    }

    @Test fun keepsTimingAndRepeatedHits() {
        repeat(64) { seed ->
            val hits = flipChops(clip, 10, -1, Random(seed)).notes
            assertEquals(hits[2].note, hits[3].note)
            assertEquals(4, hits.map { it.note }.distinct().size)
            hits.forEachIndexed { i, hit ->
                assertNotEquals(clip.notes[i].note, hit.note)
                assertEquals(clip.notes[i], hit.copy(note = clip.notes[i].note))
            }
        }
    }
}
