// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.take

import com.thorbox.app.take.OpenSets.Outcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OpenSetsTest {
    private var kept = emptySet<String>()
    /** A list as the next launch finds it. */
    private fun launch() = OpenSets({ kept }, { kept = it })
    private val a = "content://media/external/audio/media/1"
    private val b = "content://media/external/audio/media/2"

    @Test fun oneThatFailedIsStillKnownAfterTheNextRecording() {
        val s = launch()
        s.add(a, 44100); s.leave(a)                                       // KEEP couldn't finish it, and said so
        s.add(b, 48000); s.remove(b)                                      // the next set went well
        val seen = ArrayList<OpenSets.Entry>()
        val r = launch().rescue { seen += it; Outcome.Saved(12.0) }
        assertEquals(listOf(OpenSets.Entry(a, 44100, 1)), seen); assertEquals(OpenSets.Report(12.0, 0, 0), r); assertTrue(kept.isEmpty())
    }

    @Test fun aRescueLeavesTheRecordingThatIsBeingMadeAlone() {
        val s = launch(); s.add(a, 48000)
        s.rescue { error("it's being written") }.let { assertEquals(OpenSets.Report(0.0, 0, 0), it) }
        s.leave(a); assertEquals(5.0, s.rescue { Outcome.Saved(5.0) }.seconds)
    }

    @Test fun aRescueInARescueDoesntTakeTheSameFile() {
        launch().add(a, 48000); val s = launch(); var n = 0
        s.rescue { n++; s.rescue { n++; Outcome.Failed }; Outcome.Saved(1.0) }
        assertEquals(1, n); assertTrue(kept.isEmpty())
    }

    @Test fun aFailureIsToldOnceAndTriedAgain() {
        launch().add(a, 48000); launch().add(b, 48000)
        val fail = { _: OpenSets.Entry -> throw java.io.IOException("full") }
        assertEquals(OpenSets.Report(0.0, 2, 0), launch().rescue(fail))
        assertEquals(OpenSets.Report(0.0, 0, 0), launch().rescue(fail), "not a second time")
        assertEquals(OpenSets.Report(6.0, 0, 0), launch().rescue { Outcome.Saved(3.0) }); assertTrue(kept.isEmpty())
    }

    @Test fun oneThatIsBrokenForGoodEnds() {
        launch().add(a, 48000); var tries = 0; var told = 0; var ended = 0
        repeat(50) { launch().rescue { tries++; Outcome.Failed }.let { told += it.failed; ended += it.givenUp } }
        assertEquals(OpenSets.MAX_TRIES, tries); assertEquals(1, told); assertEquals(1, ended); assertTrue(kept.isEmpty())
    }

    @Test fun oneThatIsGoneIsForgottenWithoutAWord() {
        launch().add(a, 48000)
        assertEquals(OpenSets.Report(0.0, 0, 0), launch().rescue { Outcome.Nothing }); assertTrue(kept.isEmpty())
        kept = setOf("nonsense", "0 48000 "); launch().rescue { error("nothing to open") }
    }

    @Test fun theRoomLeavesTheReserveOut() {
        val hour = 48000L * 4 * 3600
        assertEquals(3600L, SetWords.secondsIn(SetWords.RESERVE + hour, 48000))
        assertEquals(0L, SetWords.secondsIn(SetWords.RESERVE, 48000)); assertEquals(0L, SetWords.secondsIn(5, 48000))
        assertEquals(listOf("less than a minute", "1 minute", "59 minutes", "1 h 40 min"), listOf(59L, 119L, 3599L, 6000L).map(SetWords::lasting))
    }

    @Test fun itSaysWhatHappenedToTheSet() {
        fun say(saved: String?, why: String? = null, unfinished: Int = 0, gone: Int = 0, left: Boolean = false) = SetWords.ended(saved, why, unfinished, gone, left)
        assertEquals("SET SAVED" to false, say("1:00").let { it.first to it.third })
        assertTrue("Nothing was recorded" in say(null).second)
        for (w in listOf(null, "The storage gave an error, so the recording stopped.")) say(null, w, unfinished = 1).let {
            assertTrue("Nothing" !in it.second && "tries again" in it.second && it.third, it.second); assertEquals("SET NOT FINISHED", it.first) }
        assertTrue("1:00 saved" in say("1:00", unfinished = 1).second && "The rest" in say("1:00", unfinished = 1).second)
        assertTrue("deleted" in say(null, gone = 1).second)
        assertTrue("Leaving the app" in say("1:00", left = true).second)
    }
}
