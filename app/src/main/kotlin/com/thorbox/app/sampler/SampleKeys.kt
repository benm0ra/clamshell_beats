// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.sampler

import androidx.compose.runtime.mutableIntStateOf
import com.thorbox.app.AppState
import com.thorbox.app.ui.Info
import com.thorbox.engine.NativeEngine
import com.thorbox.model.Deck
import com.thorbox.model.TrackKind

/**
 * KEYS for samples: the KEYS deck playing one pad of a sampler track chromatically (scale, chords and octave work as
 * on a synth), recorded into that track's pattern as notes 24 and up ([KeyNotes]). [track] says whose pad the deck
 * plays; -1 means it plays the synth, as always. Leaving for the pads keeps the pad, so what you recorded plays on.
 */
class SampleKeys(private val app: AppState) {
    /** The sampler track the KEYS deck plays, or -1 for the synth. */
    val track = mutableIntStateOf(-1)
    val on get() = track.intValue >= 0

    // keys held down, by the KEYBOARD's note: how many fingers, and which sampler note (on which track) each started,
    // so a change of key, octave or pad in between always lets go of the right one
    private val refs = IntArray(128)
    private val started = IntArray(128)
    private val startedOn = IntArray(128) { -1 }
    /** The sampler notes last played together: what tapping an empty step in the pattern lane writes. */
    var lastPlayed = IntArray(0); private set

    /** The key's root while the keys are locked to a scale: the pad is heard as that note (see [KeyNotes.toSampler]). */
    fun tonic() = if (app.keyLock.value) app.lockKey().root.ordinal else 0
    /** The sampler note keyboard note [n] plays, or null when it's out of range. */
    fun noteFor(n: Int) = KeyNotes.toSampler(n, tonic())

    // which tracks show KEYS instead of their pads (what the player last picked for each)
    private val wanted = BooleanArray(com.thorbox.model.TRACK_COUNT)
    /** Track [t] has a pad the KEYS deck can play. */
    fun canPlay(t: Int) = app.trackKind(t) == TrackKind.SAMPLER && app.samplerFor(t).keysPad.intValue >= 0
    fun wants(t: Int) = wanted.getOrElse(t) { false }
    fun want(t: Int, on: Boolean) { if (t in wanted.indices) wanted[t] = on }
    /** A new project: every track back to its pads. */
    fun forget() { wanted.fill(false); show(-1) }

    /** Point the KEYS deck at sampler track [t] (-1: the synth). Held notes stop first. */
    fun show(t: Int) {
        if (t == track.intValue) return
        app.releaseAllKeys()
        track.intValue = t
    }

    /** KEYS on: play pad [pad] of the sampler track you're on, on the KEYS deck. */
    fun open(pad: Int) {
        val t = app.samplerTrack.intValue
        val sm = app.samplerFor(t)
        if (sm.regionOf(pad) == null) { Info.toast("KEYS", "Pad ${pad + 1} is empty. Pick a pad with a sound."); return }
        app.releaseAllKeys()
        sm.setKeysPad(pad)
        if (app.selectedTrack != t) app.pickTrack(t)
        if (!on) app.selectDeck(Deck.KEYS)
        Info.toast("KEYS · PAD ${pad + 1}", "The keys play this pad. REC writes them into this track's pattern.")
    }

    /** The PADS deck's KEYS key: back to the pad the track already plays if its pattern uses it, else the selected one. */
    fun openFromPads() {
        val sm = app.sampler
        val used = sm.keysPad.intValue >= 0 && app.groove.clips.value[sm.track].notes.any { KeyNotes.isKey(it.note) }
        open(if (used) sm.keysPad.intValue else sm.selected.intValue)
    }

    /** KEYS off for the track: the deck goes back to the pads, and any key notes in the pattern fall silent. */
    fun off() {
        val sm = app.sampler
        val notes = app.groove.clips.value[sm.track].notes.count { KeyNotes.isKey(it.note) }
        if (on) app.selectDeck(Deck.PADS)
        sm.setKeysPad(-1)
        Info.toast("KEYS OFF", if (notes > 0) "$notes key notes in this pattern are silent until KEYS is on again." else "The keys play the synth again.")
    }

    /** Which pad the keys play, a step at a time, skipping empty ones. */
    fun stepPad(d: Int) {
        val sm = app.samplerFor(track.intValue.takeIf { it >= 0 } ?: return)
        var p = sm.keysPad.intValue.coerceAtLeast(0)
        repeat(ChopLogic.PADS) {
            p = (p + d + ChopLogic.PADS) % ChopLogic.PADS
            if (sm.regionOf(p) != null) { app.releaseAllKeys(); sm.setKeysPad(p); sm.selected.intValue = p; return }
        }
    }

    /** Keys down. False when the deck is playing the synth. */
    fun down(notes: IntArray, velocity: Float): Boolean {
        val t = track.intValue
        if (t < 0) return false
        val fresh = refs.all { it == 0 }
        val played = ArrayList<Int>(notes.size)
        for (n in notes) {
            if (n !in 0..127) continue
            val s = noteFor(n) ?: continue
            played += s
            if (refs[n]++ > 0) continue
            started[n] = s; startedOn[n] = t
            if (!app.groove.liveDown(t, s, velocity)) NativeEngine.samplerKeyOn(t, s, velocity)
        }
        if (played.isNotEmpty()) lastPlayed = (if (fresh) played else lastPlayed.toList() + played).distinct().sorted().toIntArray()
        return true
    }

    /** Keys up. True when they were the sampler's, whatever the deck plays by now. */
    fun up(notes: IntArray): Boolean {
        var mine = on
        for (n in notes) {
            if (n !in 0..127 || refs[n] == 0) continue
            mine = true
            if (--refs[n] == 0) stop(n)
        }
        return mine
    }

    fun releaseHeld() { for (n in refs.indices) if (refs[n] > 0) { refs[n] = 0; stop(n) } }

    private fun stop(n: Int) {
        val t = startedOn[n]
        if (t >= 0 && !app.groove.liveUp(t, started[n])) NativeEngine.samplerKeyOff(t, started[n])
        startedOn[n] = -1
    }

    /** Keyboard note [n] is held (for lighting its key; read while drawing). */
    fun held(n: Int) = n in 0..127 && refs[n] > 0
}
