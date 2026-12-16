// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui.phosphor

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CrewArtTest {
    @Test fun everyPlayerHasACompletePortrait() {
        assertEquals(Character.entries.toSet() - Character.GOAT, CrewArt.byCharacter.keys)
        for ((ch, art) in CrewArt.byCharacter) {
            assertEquals(32, art.rows.size, ch.name)
            for (row in art.rows) {
                assertEquals(40, row.length, ch.name)
                assertTrue(row.all { it in ".awgp" }, ch.name)
            }
            val field = DotField(40, 32)
            art.paint(field, Pose(), 1f)
            assertEquals(art.rows.sumOf { row -> row.count { it != '.' } }, field.target.count { it > 0f }, ch.name)
            assertTrue(field.slot.any { it.toInt() == 4 }, ch.name)
        }
    }

    @Test fun aMoveKeepsTheDeckStillAndHonoursMute() {
        for ((ch, art) in CrewArt.byCharacter) {
            val field = DotField(40, 32)
            val pose = Pose()
            art.paint(field, pose, 1f)
            val rest = field.target.copyOf()
            var changed = false
            for (beat in listOf(0.05, 0.58, 1.08, 1.74)) {
                Moves.pose(pose, ch, beat, true, 0f, 0f)
                field.clear()
                art.paint(field, pose, 0.24f)
                assertTrue(field.target.all { it <= 0.24f }, ch.name)
                for (i in field.target.indices) {
                    val same = (field.target[i] > 0f) == (rest[i] > 0f)
                    if (i >= 21 * field.cols) assertTrue(same, ch.name)
                    if (!same) changed = true
                }
            }
            assertTrue(changed, ch.name)
        }
    }

    @Test fun blinkingMovesWithTheRat() {
        val field = DotField(Character.W, Character.H)
        val pose = Pose().apply { dy = 1f; blink = true }
        Moves.paint(field, Character.RAT, Accessory.NONE, null, pose, Eyes.NORMAL, 1f)
        assertEquals(0f, field.target[7 * field.cols + 6])
        assertEquals(5, field.slot[9 * field.cols].toInt())
    }
}
