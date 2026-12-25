// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app

import com.thorbox.model.Deck
import com.thorbox.model.TrackKind
import com.thorbox.model.TrackKind.DRUMS
import com.thorbox.model.TrackKind.EMPTY
import com.thorbox.model.TrackKind.SAMPLER
import com.thorbox.model.TrackKind.SYNTH
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FlowTest {
    private val kinds = listOf(SAMPLER, SYNTH, DRUMS, SAMPLER, SYNTH, EMPTY, EMPTY, EMPTY)
    private val at: (Int) -> TrackKind = { kinds.getOrElse(it) { EMPTY } }
    private val first: (TrackKind) -> Int = { k -> kinds.indexOf(k) }
    private val decks = Flow.Decks()
    private val playable = listOf(Deck.PADS, Deck.KEYS, Deck.DRUMS, Deck.STEP, Deck.FX)

    private fun pick(p: Place, t: Int) = Flow.pickTrack(p, t, at(t), decks)
    private fun view(p: Place, v: TopView) = Flow.openView(p, v, at, first, decks)
    private fun deck(p: Place, d: Deck) = Flow.openDeck(p, d, at, first).also { if (it.deck == d) decks.picked(it.top, it.track, d) }

    @Test fun pickingATrackFollowsOnInstrumentScreens() {
        val p = pick(Place(TopView.SAMPLER, Deck.PADS, 0), 4)
        assertEquals(Place(TopView.SYNTH, Deck.KEYS, 4), p)
    }

    @Test fun pickingATrackNeverLeavesTheScreensYouChose() {
        for (v in listOf(TopView.SEQ, TopView.SONG, TopView.MIX, TopView.DUCK, TopView.VIZ)) for (t in 0..4)
            assertEquals(v, pick(Place(v, Deck.PADS, 0), t).top)
    }

    @Test fun fxStaysWhenTheTrackChanges() {
        val p = pick(deck(Place(TopView.SAMPLER, Deck.PADS, 0), Deck.FX), 2)
        assertEquals(Place(TopView.DRUM, Deck.FX, 2, pinned = true), p)
        assertEquals(Deck.FX, view(p, TopView.MIX).deck)
    }

    @Test fun anEmptySlotCantBePicked() {
        val p = Place(TopView.SEQ, Deck.PADS, 0)
        assertEquals(p, pick(p, 6))
    }

    @Test fun everyScreenHasADeckThatPlaysTheTrack() {
        assertEquals(Deck.DRUMS, view(Place(TopView.SONG, Deck.DRUMS, 2), TopView.MIX).deck)
        assertEquals(Deck.STEP, view(Place(TopView.SYNTH, Deck.KEYS, 1), TopView.SEQ).deck)
        assertEquals(Deck.PADS, view(Place(TopView.SAMPLER, Deck.PADS, 0), TopView.SEQ).deck)
        // a deck that only came with STEPS doesn't follow you out of it
        assertEquals(Deck.KEYS, view(view(Place(TopView.SYNTH, Deck.KEYS, 1), TopView.SEQ), TopView.SYNTH).deck)
    }

    @Test fun aScreenRemembersTheDeckYouPickedThere() {
        var p = deck(Place(TopView.MIX, Deck.KEYS, 1), Deck.FX)
        p = deck(p.copy(top = TopView.SYNTH), Deck.KEYS)
        assertEquals(Deck.FX, view(p, TopView.MIX).deck)
        // that FX came with the mixer: SYNTH gets its keys back
        assertEquals(Deck.KEYS, view(view(p, TopView.MIX), TopView.SYNTH).deck)
    }

    @Test fun stepsRemembersTheDeckPerTrack() {
        var p = deck(view(Place(TopView.SYNTH, Deck.KEYS, 1), TopView.SEQ), Deck.KEYS)
        p = deck(pick(p, 4), Deck.STEP)
        assertEquals(Deck.KEYS, pick(p, 1).deck)
        assertEquals(Deck.STEP, pick(pick(p, 1), 4).deck)
    }

    @Test fun stepNeverChangesTheTrack() {
        assertEquals(Place(TopView.SEQ, Deck.STEP, 2, pinned = true), deck(Place(TopView.DRUM, Deck.DRUMS, 2), Deck.STEP))
        assertEquals(Place(TopView.SEQ, Deck.STEP, 4, pinned = true), deck(Place(TopView.SYNTH, Deck.KEYS, 4), Deck.STEP))
    }

    @Test fun walkingTheScreensKeepsTheTrack() {
        var p = Place(TopView.SAMPLER, Deck.PADS, 3)
        val seen = ArrayList<TopView>()
        repeat(6) { p = view(p, Flow.stepView(p.top, 1, at(p.track))); seen += p.top; assertEquals(3, p.track) }
        assertEquals(listOf(TopView.SEQ, TopView.SONG, TopView.MIX, TopView.DUCK, TopView.VIZ, TopView.SAMPLER), seen)
        assertEquals(TopView.VIZ, Flow.stepView(TopView.SAMPLER, -1, SAMPLER))
        assertEquals(listOf(Deck.STEP, Deck.FX, Deck.KEYS), generateSequence(Deck.KEYS) { Flow.stepDeck(it, 1, SYNTH, playable) }.drop(1).take(3).toList())
        assertEquals(Deck.STEP, Flow.stepDeck(Deck.DRUMS, 1, DRUMS, playable))      // drums and pads can be written on STEP too
    }

    /** Whatever you press, in any order, the two screens show the selected track. */
    @Test fun theScreensAlwaysAgree() {
        val r = Random(7)
        val last = intArrayOf(-1, 0, 1, 2)                       // by TrackKind.ordinal, like AppState's per-kind tracks
        val trail = Trail()
        var p = Place(TopView.SAMPLER, Deck.PADS, 0)
        repeat(20_000) { n ->
            val from = p
            p = when (r.nextInt(6)) {
                0 -> pick(p, r.nextInt(8))
                1 -> Flow.openView(p, TopView.entries.random(r), at, { last[it.ordinal] }, decks)
                2 -> Flow.openDeck(p, playable.random(r), at) { last[it.ordinal] }.also { decks.picked(it.top, it.track, it.deck) }
                3 -> view(p, Flow.stepView(p.top, 1, at(p.track)))
                4 -> Flow.openDeck(p, Flow.stepDeck(p.deck, 1, at(p.track), playable), at) { last[it.ordinal] }
                else -> trail.back(p, 0, linksOnly = r.nextBoolean(), kindAt = at)?.place ?: p
            }
            if (p.top != from.top) trail.leave(from, 0, link = r.nextBoolean(), walk = r.nextBoolean())
            last[at(p.track).ordinal] = p.track
            assertTrue(at(p.track) != EMPTY && Flow.agrees(p, at(p.track)), "step $n: $from -> $p")
        }
    }

    @Test fun backReturnsToTheMixerOnTheTrackYouEdited() {
        val t = Trail()
        t.leave(Place(TopView.MIX, Deck.PADS, 0), 0, link = true)
        val s = t.back(Place(TopView.SYNTH, Deck.KEYS, 4), 0, linksOnly = true, kindAt = at)!!
        assertEquals(Place(TopView.MIX, Deck.KEYS, 4), s.place)
        assertNull(t.back(s.place, 0, linksOnly = false, kindAt = at))
    }

    @Test fun inNavBackFollowsLinksOnly() {
        val t = Trail()
        t.leave(Place(TopView.SAMPLER, Deck.PADS, 0), 0)
        val now = Place(TopView.MIX, Deck.PADS, 0)
        assertNull(t.back(now, 0, linksOnly = true, kindAt = at))
        assertEquals(TopView.SAMPLER, t.back(now, 0, linksOnly = false, kindAt = at)!!.place.top)
    }

    @Test fun aWalkIsOneStep() {
        val t = Trail()
        t.leave(Place(TopView.SAMPLER, Deck.PADS, 0), 0, walk = true)
        t.leave(Place(TopView.SEQ, Deck.PADS, 0), 0, walk = true)
        t.leave(Place(TopView.SONG, Deck.PADS, 0), 0, walk = true)
        assertEquals(TopView.SAMPLER, t.back(Place(TopView.MIX, Deck.PADS, 0), 0, false, at)!!.place.top)
        assertEquals(0, t.size)
    }

    @Test fun backSkipsTracksThatAreGone() {
        val t = Trail()
        t.leave(Place(TopView.SONG, Deck.PADS, 0), 0)
        t.leave(Place(TopView.DRUM, Deck.DRUMS, 6), 0)           // 6 is empty now
        assertEquals(TopView.SONG, t.back(Place(TopView.MIX, Deck.PADS, 0), 0, false, at)!!.place.top)
    }

    @Test fun theLitTileGoesBetweenSoundAndSteps() {
        assertEquals(Flow.Tap.SELECT, Flow.tap(TopView.MIX, 0, 1))
        assertEquals(Flow.Tap.STEPS, Flow.tap(TopView.SYNTH, 1, 1))
        assertEquals(Flow.Tap.SOUND, Flow.tap(TopView.SEQ, 1, 1))
        assertEquals(Flow.Tap.SOUND, Flow.tap(TopView.SONG, 1, 1))
    }

    @Test fun shortNamesFitAndKeepTheirNumber() {
        assertEquals("DRUMS", Flow.shortName("DRUMS", 6))
        assertEquals("SMPLR2", Flow.shortName("SAMPLER 2", 6))
        assertEquals("SYN3", Flow.shortName("SYNTH 3", 4))
        assertEquals("RESMPL", Flow.shortName("RESAMPLE", 6))
        assertEquals("DRM2", Flow.shortName("Drums 2", 4))
        for (n in listOf("SOFT BRASS 12", "AEIOU", "VOCALS", "X", "", "12345678")) for (m in 2..8)
            assertTrue(Flow.shortName(n, m).length <= m, "$n in $m")
    }

    @Test fun notesFollowTheInstrument() {
        fun n(vararg x: Int) = x.map { com.thorbox.model.NoteEvent(0, 24, it, 1f) }
        assertEquals(n(48, 63, 60), Flow.notesFor(n(0, 15, 60), TrackKind.SAMPLER, TrackKind.SYNTH))      // pads move up, KEYS stay in tune
        assertEquals(n(0, 15, 12), Flow.notesFor(n(48, 63, 60), TrackKind.SYNTH, TrackKind.DRUMS))
        assertEquals(n(0, 15), Flow.notesFor(n(0, 15, 60), TrackKind.SAMPLER, TrackKind.DRUMS))
        assertEquals(n(0, 15), Flow.notesFor(n(0, 15), TrackKind.DRUMS, TrackKind.SAMPLER))
    }
}
