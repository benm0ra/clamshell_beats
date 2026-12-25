// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app

import com.thorbox.model.Deck
import com.thorbox.model.TrackKind

/**
 * Where the player is: the top screen, the deck under it and the one selected track both follow.
 * [pinned]: the deck isn't the track's own (FX, STEP) and the player picked it, so it stays until they pick another.
 */
data class Place(val top: TopView, val deck: Deck, val track: Int, val pinned: Boolean = false)

/**
 * How the screens connect: pure rules, no Android, so they're unit-tested (FlowTest). [AppState] owns the state and
 * carries these out. docs/ARCHITECTURE.md, "Selection and navigation", says the same in words:
 *
 *  1. One track is selected. An instrument screen or deck on show is always that track's.
 *  2. Picking a track moves an instrument screen to that track's instrument. STEPS, SONG, MIXER, DUCK and VISUAL stay.
 *  3. The deck plays the selected track. FX stays put when you change track; so does STEP if it can edit the new one.
 *  4. Opening a screen brings the deck you last used with it, or [pairFor] it. A deck you picked yourself stays.
 *  5. Walking the screens or decks with the buttons never changes the track.
 */
object Flow {
    /**
     * A track's notes when it changes instrument. Pads are notes 0 to 15 and become 48 and up on a synth (and back); a sampler's
     * KEYS notes are already pitches, so a synth plays them as they are, and drums have no use for them.
     */
    fun notesFor(notes: List<com.thorbox.model.NoteEvent>, from: TrackKind, to: TrackKind): List<com.thorbox.model.NoteEvent> = when {
        from == to -> notes
        to == TrackKind.SYNTH -> notes.map { if (it.note < 16) it.copy(note = 48 + it.note) else it }
        from == TrackKind.SYNTH -> notes.map { it.copy(note = ((it.note - 48) % 16 + 16) % 16) }
        to == TrackKind.DRUMS -> notes.filter { it.note < 16 }
        else -> notes
    }

    /** The kinds of track the STEP deck can write (for any other, STEP would open STEPS over the track's own deck). */
    val STEP_DECK_KINDS: Set<TrackKind> = setOf(TrackKind.SYNTH, TrackKind.SAMPLER, TrackKind.DRUMS)

    fun viewOf(kind: TrackKind): TopView = when (kind) {
        TrackKind.SYNTH -> TopView.SYNTH; TrackKind.DRUMS -> TopView.DRUM; else -> TopView.SAMPLER
    }
    fun deckOf(kind: TrackKind): Deck = when (kind) {
        TrackKind.SYNTH -> Deck.KEYS; TrackKind.DRUMS -> Deck.DRUMS; else -> Deck.PADS
    }
    /** The instrument a screen edits (null: it isn't an instrument's screen). */
    fun kindOf(v: TopView): TrackKind? = when (v) {
        TopView.SAMPLER -> TrackKind.SAMPLER; TopView.SYNTH -> TrackKind.SYNTH; TopView.DRUM -> TrackKind.DRUMS; else -> null
    }
    /** The instrument a deck plays (null: STEP, FX and other decks that aren't one instrument's). */
    fun kindOf(d: Deck): TrackKind? = when (d) {
        Deck.PADS -> TrackKind.SAMPLER; Deck.KEYS -> TrackKind.SYNTH; Deck.DRUMS -> TrackKind.DRUMS; else -> null
    }

    /**
     * The deck that goes with a screen until the player picks another there. null: the selected track's own (PADS, KEYS, DRUMS).
     * Under STEPS a synth gets the STEP deck; pads and drums keep their pads, so you can play the sound you're placing.
     */
    fun pairFor(v: TopView, kind: TrackKind): Deck? = if (v == TopView.SEQ && kind == TrackKind.SYNTH) Deck.STEP else null

    /** What to remember a deck as: null for "the track's own", so it still fits after the track changes. */
    fun role(d: Deck): Deck? = if (kindOf(d) != null) null else d
    /** The deck for [role] with a [kind] track selected. */
    fun resolve(role: Deck?, kind: TrackKind): Deck = when {
        role == null || kindOf(role) != null -> deckOf(kind)
        role == Deck.STEP && kind !in STEP_DECK_KINDS -> deckOf(kind)
        else -> role
    }

    /** Both screens show the selected track (rule 1), given its [kind]. */
    fun agrees(p: Place, kind: TrackKind): Boolean =
        (kindOf(p.top) == null || kindOf(p.top) == kind) && (kindOf(p.deck) == null || kindOf(p.deck) == kind) &&
            (p.deck != Deck.STEP || kind in STEP_DECK_KINDS)

    /** Which deck the player last used with each screen, and with each track on STEPS. */
    class Decks {
        private val byView = HashMap<TopView, Deck?>()
        private val byTrack = HashMap<Int, Deck?>()
        fun want(v: TopView, track: Int, kind: TrackKind): Deck? = when {
            v == TopView.SEQ && byTrack.containsKey(track) -> byTrack[track]
            byView.containsKey(v) -> byView[v]
            else -> pairFor(v, kind)
        }
        /** The player picked [d] with [v] on top. */
        fun picked(v: TopView, track: Int, d: Deck) {
            if (kindOf(v) != null) return            // an instrument screen's deck is its own, or a pinned one
            byView[v] = role(d)
            if (v == TopView.SEQ) byTrack[track] = role(d)
        }
        fun forget(track: Int) { byTrack.remove(track) }
        fun clear() { byView.clear(); byTrack.clear() }
    }

    /** Track [track] (a [kind]) is picked. */
    fun pickTrack(from: Place, track: Int, kind: TrackKind, decks: Decks): Place {
        if (kind == TrackKind.EMPTY) return from
        val top = if (kindOf(from.top) != null) viewOf(kind) else from.top
        val deck = when {
            role(from.deck) != null && from.deck != Deck.STEP -> resolve(from.deck, kind)
            top == TopView.SEQ -> resolve(decks.want(top, track, kind), kind)
            from.pinned -> resolve(from.deck, kind)
            else -> deckOf(kind)
        }
        return Place(top, deck, track, from.pinned && deck == from.deck)
    }

    /** Screen [v] is opened. [last]: the track last used of a kind. */
    fun openView(from: Place, v: TopView, kindAt: (Int) -> TrackKind, last: (TrackKind) -> Int, decks: Decks): Place {
        val k = kindOf(v)
        val track = if (k == null || kindAt(from.track) == k) from.track else last(k)
        val kind = kindAt(track)
        if (kind == TrackKind.EMPTY) return from.copy(top = v)
        val deck = when {
            from.pinned -> resolve(from.deck, kind)
            k != null -> deckOf(kind)
            else -> resolve(decks.want(v, track, kind), kind)
        }
        return Place(v, deck, track, from.pinned && deck == from.deck)
    }

    /** Deck [d] is picked. PADS, KEYS and DRUMS go to the last track of their kind; STEP opens STEPS; FX changes nothing else. */
    fun openDeck(from: Place, d: Deck, kindAt: (Int) -> TrackKind, last: (TrackKind) -> Int): Place {
        val k = kindOf(d)
        if (k != null) {
            val track = if (kindAt(from.track) == k) from.track else last(k)
            if (track < 0) return from
            return Place(if (kindOf(from.top) != null) viewOf(k) else from.top, d, track)
        }
        if (d == Deck.STEP) {
            val deck = resolve(d, kindAt(from.track))
            return Place(TopView.SEQ, deck, from.track, deck == d)
        }
        return from.copy(deck = d, pinned = true)
    }

    /** Previous / next screen for the buttons. The three instrument screens are one stop: the selected track's (rule 5). */
    fun stepView(top: TopView, d: Int, kind: TrackKind, all: List<TopView> = TopView.entries): TopView {
        val stops = listOf(viewOf(kind)) + all.filter { kindOf(it) == null }
        return stops[(stops.indexOf(top).coerceAtLeast(0) + d).mod(stops.size)]
    }
    /** Previous / next deck for the buttons: the track's own, then the decks of [all] that work with it. */
    fun stepDeck(deck: Deck, d: Int, kind: TrackKind, all: List<Deck>): Deck {
        val stops = listOf(deckOf(kind)) + all.filter { role(it) != null && resolve(it, kind) == it }
        return stops[(stops.indexOf(deck).coerceAtLeast(0) + d).mod(stops.size)]
    }

    /** What a tap on a track's tile does. */
    enum class Tap { SELECT, SOUND, STEPS }
    fun tap(top: TopView, selected: Int, tapped: Int): Tap = when {
        tapped != selected -> Tap.SELECT
        kindOf(top) != null -> Tap.STEPS
        else -> Tap.SOUND
    }

    /** The track bar shows everywhere but the MIXER, whose strips are the tracks. */
    fun showsTrackBar(v: TopView): Boolean = v != TopView.MIX

    /**
     * A track's name in at most [max] characters: a trailing number is kept (SAMPLER 2 → SMPLR2), then spaces go,
     * then vowels from the end, and only then letters.
     */
    fun shortName(name: String, max: Int): String {
        val n = name.trim().uppercase()
        if (n.length <= max) return n
        val num = n.takeLastWhile { it.isDigit() }.takeLast((max - 1).coerceAtLeast(0))
        val room = max - num.length
        val base = StringBuilder(n.dropLastWhile { it.isDigit() }.filter { it != ' ' })
        var i = base.length - 1
        while (base.length > room && i > 0) { if (base[i] in "AEIOU") base.deleteCharAt(i); i-- }
        return base.take(room).toString() + num
    }
}

/**
 * B: the way back. Each change of screen leaves a stop. [Stop.link]: it was a jump from one thing to a related one (a
 * mixer strip to its sound, a sound to its steps); in NAV, B follows only those, so it can still leave NAV after them.
 * Walking the screens with the buttons leaves one stop, where the walk began.
 */
class Trail(private val cap: Int = 16) {
    class Stop(val place: Place, val page: Int, val link: Boolean)
    private val stops = ArrayDeque<Stop>()
    private var walking = false
    val size get() = stops.size

    fun leave(from: Place, page: Int, link: Boolean = false, walk: Boolean = false) {
        if (walk && walking) return
        walking = walk
        stops.addLast(Stop(from, page, link))
        if (stops.size > cap) stops.removeFirst()
    }

    /**
     * Where B goes from [now], or null. An instrument screen comes back with its track; the others keep the track
     * selected now (back in the MIXER you're on the strip you were just editing). Stops whose track is gone are skipped.
     */
    fun back(now: Place, page: Int, linksOnly: Boolean, kindAt: (Int) -> TrackKind): Stop? {
        while (true) {
            val s = stops.lastOrNull() ?: return null
            if (linksOnly && !s.link) return null
            stops.removeLast(); walking = false
            val to = if (Flow.kindOf(s.place.top) != null) s.place else {
                val deck = Flow.resolve(Flow.role(s.place.deck), kindAt(now.track))
                s.place.copy(track = now.track, deck = deck, pinned = s.place.pinned && deck == s.place.deck)
            }
            val kind = kindAt(to.track)
            if (kind == TrackKind.EMPTY || !Flow.agrees(to, kind)) continue
            if (to.top == now.top && to.track == now.track && s.page == page) continue
            return Stop(to, s.page, s.link)
        }
    }

    fun clear() { stops.clear(); walking = false }
}
