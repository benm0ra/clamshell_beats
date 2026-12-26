// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app

import com.thorbox.app.FirstRun.Setup
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FirstRunTest {
    @Test fun showsOnceAndNeverInScratch() {
        assertTrue(FirstRun.shouldShow(welcomed = false, scratch = false))
        assertFalse(FirstRun.shouldShow(welcomed = true, scratch = false))
        assertFalse(FirstRun.shouldShow(welcomed = false, scratch = true))
        assertFalse(FirstRun.shouldShow(welcomed = true, scratch = true))
    }

    @Test fun setupFollowsTheScreensAndTheLayout() {
        assertEquals(Setup.TWO_SCREENS, FirstRun.setup(twoScreens = true, layout = "PAGES", phone = true))
        assertEquals(Setup.PAGES, FirstRun.setup(false, "AUTO", phone = true))
        assertEquals(Setup.SPLIT, FirstRun.setup(false, "AUTO", phone = false))
        assertEquals(Setup.PAGES, FirstRun.setup(false, "PAGES", phone = false))
        assertEquals(Setup.SPLIT, FirstRun.setup(false, "SPLIT", phone = true))
    }

    @Test fun pagesStepAndStopAtTheEnds() {
        assertEquals(1 + FirstRun.TOUR.size, FirstRun.PAGES)
        assertEquals(0, FirstRun.back(0))
        assertEquals(1, FirstRun.next(0))
        assertEquals(FirstRun.LAST, FirstRun.next(FirstRun.LAST))
        assertEquals(FirstRun.LAST, FirstRun.next(99))
        assertEquals("TOUR", FirstRun.forwardLabel(0))
        assertEquals("DONE", FirstRun.forwardLabel(FirstRun.LAST))
        if (FirstRun.LAST > 1) assertEquals("NEXT", FirstRun.forwardLabel(1))
    }

    @Test fun theDemoIsNamedAndOtherProjectsToo() {
        val (title, sub) = FirstRun.headline("Velvet Crates", "Velvet Crates")
        assertEquals("VELVET CRATES IS LOADED", title)
        assertTrue(sub.contains("demo"))
        val (mine, _) = FirstRun.headline("A very long project name that goes on", "Velvet Crates")
        assertTrue(mine.endsWith(" IS OPEN"))
        assertTrue(mine.length <= 30, mine)
    }

    @Test fun everyHintSaysWhereTheDeckIs() {
        for (s in Setup.entries) for (swapped in listOf(false, true)) {
            val place = FirstRun.deckPlace(s, swapped)
            for (t in FirstRun.Try.entries) assertTrue(FirstRun.tryHint(t, place).contains(place), "$t $s")
        }
    }

    /** MAKE A BEAT says how to record: with the key, with the button, and where the key is when it's on the other page. */
    @Test fun theBeatSaysHowToRecord() {
        for (s in Setup.entries) for (sw in listOf(false, true)) {
            val l = FirstRun.beatHint(s, sw)
            assertTrue("REC" in l && "SELECT" in l, l); assertTrue("REC" in FirstRun.beatCoach(s))
            if (s == Setup.PAGES) assertTrue("SHAPE" in l && "SHAPE" in FirstRun.beatCoach(s)) else assertTrue(FirstRun.deckPlace(s, sw) in l, l)
        }
        assertTrue(com.thorbox.model.ProjectTemplates.all.any { it.name == "BOOM BAP" })
    }

    /** Text is never cut off: every line fits two lines of the card at its narrowest, every coach the status strip. */
    @Test fun everyLineFits() {
        val lines = buildList {
            FirstRun.TOUR.forEach { add(it.title); addAll(it.lines) }
            add(FirstRun.AGAIN)
            for (s in Setup.entries) for (sw in listOf(false, true)) {
                add(FirstRun.screensLine(s, sw))
                for (t in FirstRun.Try.entries) add(FirstRun.tryHint(t, FirstRun.deckPlace(s, sw)))
                add(FirstRun.beatHint(s, sw))
            }
            add(FirstRun.headline("Velvet Crates", "Velvet Crates").second)
        }
        for (l in lines) assertTrue(l.length <= FirstRun.MAX_LINE, "too long (${l.length}): $l")
        for (t in FirstRun.Try.entries) {
            assertTrue(t.coach.length <= FirstRun.MAX_COACH, t.coach)
            assertTrue(t.label.length <= 8, t.label)
        }
        for (s in Setup.entries) assertTrue(FirstRun.beatCoach(s).length <= if (s == Setup.PAGES) FirstRun.MAX_COACH_WIDE else FirstRun.MAX_COACH, FirstRun.beatCoach(s))
        assertTrue(FirstRun.TOUR.all { it.lines.size in 1..3 })
    }
}
