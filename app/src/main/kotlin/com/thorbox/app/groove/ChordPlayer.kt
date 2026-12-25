// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.groove

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import com.thorbox.app.AppState
import com.thorbox.engine.NativeEngine

/**
 * The KEYS deck's CHORDS layout, in the spirit of a chord synth like the Orchid: the left hand holds
 * a chord type (DIM MIN MAJ SUS) and colours (6 m7 M7 9), the right hand picks the root on a
 * one-octave keyboard, and the engine's chord performer plays it (CHORD, STRUM, SLOP, ARP, ARP ×2)
 * with a bass note under it. In KEY mode a key with no buttons held plays the chord that belongs to
 * the song's key, so anyone can play a progression that works. What's playing (its name, roman
 * numeral, its job in the key, what usually comes next) is published for the top screen.
 */
class ChordPlayer(private val app: AppState) {
    /** The KEYS deck shows the chord layout (true) or the 4×4 scale pads. */
    val layoutChords = mutableStateOf(false)
    /** Keys play the key's own chords when no type button is held. */
    val keyMode = mutableStateOf(true)
    val types = mutableStateOf<List<ChordType>>(emptyList())     // held / latched, newest last
    val exts = mutableStateOf<Set<ChordExt>>(emptySet())
    val style = mutableStateOf(PlayStyle.CHORD)
    val arpRate = mutableStateOf(RepeatRate.SIXTEENTH)
    val bass = mutableStateOf(true)
    /** VOICING: −6..6, moves the chord's notes down / up through its inversions. */
    val voicing = mutableIntStateOf(0)
    /** The keyboard's octave (−2..2): where the chords and the bass sit. */
    val octave = mutableIntStateOf(0)

    /** The chord being held, or the last one played (for the top screen). */
    val current = mutableStateOf<ChordInfo?>(null)
    /** The notes sounding now (bass included), empty when nothing's held. */
    val sounding = mutableStateOf(IntArray(0))
    /** The keyboard key (0..11 from C) that's down, −1 none. */
    val heldKey = mutableIntStateOf(-1)

    private val down = ArrayList<Int>()          // keys held, in press order
    private var lastVel = 0.85f
    private var prev: IntArray? = null           // the last voicing, so the next one moves smoothly
    private var heldTrack = -1
    private var styleSent = false                // the engine may not be running yet at first

    fun setStyle(s: PlayStyle) { style.value = s; pushStyle(); replay() }
    fun setArpRate(r: RepeatRate) { arpRate.value = r; pushStyle(); replay() }
    private fun pushStyle() { styleSent = NativeEngine.performConfig(style.value.mode, arpRate.value.ticks, if (style.value == PlayStyle.SLOP) 45f else 28f) }

    fun setTypes(t: List<ChordType>) { types.value = t; replay() }
    fun setExts(e: Set<ChordExt>) { exts.value = e; replay() }
    fun setVoicing(v: Int) { voicing.intValue = v.coerceIn(-6, 6); prev = null; replay() }
    fun setOctave(o: Int) { octave.intValue = o.coerceIn(-2, 2); prev = null; replay() }
    fun setBass(on: Boolean) { bass.value = on; replay() }
    fun setKeyMode(on: Boolean) { keyMode.value = on; replay() }

    /** The setup, for the project file. Held type buttons aren't saved; latched colours are. */
    fun toDto() = com.thorbox.model.ChordsDto(layoutChords.value, keyMode.value, style.value.name, arpRate.value.name,
        bass.value, voicing.intValue, octave.intValue, exts.value.map { it.name })

    /** Back to a project's setup (null: an older project, so the defaults). */
    fun restore(d: com.thorbox.model.ChordsDto?) {
        stop()
        val s = d ?: com.thorbox.model.ChordsDto()
        layoutChords.value = s.layout; keyMode.value = s.keyMode; bass.value = s.bass
        style.value = runCatching { PlayStyle.valueOf(s.style) }.getOrDefault(PlayStyle.CHORD)
        arpRate.value = runCatching { RepeatRate.valueOf(s.arpRate) }.getOrDefault(RepeatRate.SIXTEENTH)
        voicing.intValue = s.voicing.coerceIn(-6, 6); octave.intValue = s.octave.coerceIn(-2, 2)
        exts.value = s.exts.mapNotNull { n -> runCatching { ChordExt.valueOf(n) }.getOrNull() }.toSet()
        types.value = emptyList(); prev = null
        pushStyle()
    }

    /** A keyboard key went down ([key] 0..11, C to B). */
    fun press(key: Int, velocity: Float) {
        down.remove(key); down.add(key)
        lastVel = velocity
        play(key, velocity)
    }

    /** A keyboard key came up: the chord stops, or goes back to a key still held. */
    fun release(key: Int) {
        down.remove(key)
        if (down.isEmpty()) stop() else play(down.last(), lastVel)
    }

    /** Stop everything (deck closed, track changed, project loaded). */
    fun stop() {
        down.clear()
        if (heldTrack >= 0) NativeEngine.performOff(heldTrack)
        heldTrack = -1
        heldKey.intValue = -1
        sounding.value = IntArray(0)
        app.groove.onKeysReleased()
    }

    /** What a key plays right now, without playing it (the keyboard's labels). */
    fun preview(key: Int): ChordInfo? {
        val iv = intervalsFor(key) ?: return null
        return Chords.info(app.lockKey(), key, iv)
    }

    private fun intervalsFor(key: Int): List<Int>? {
        val t = types.value.lastOrNull()
        return when {
            t != null -> Chords.build(t, exts.value)
            keyMode.value -> Chords.diatonic(app.lockKey(), key, exts.value) ?: Chords.build(ChordType.MAJ, exts.value)
            exts.value.isNotEmpty() -> Chords.build(ChordType.MAJ, exts.value)
            else -> null                                           // FREE with nothing held: single notes
        }
    }

    private fun replay() { if (down.isNotEmpty()) play(down.last(), lastVel) }

    private fun play(key: Int, velocity: Float) {
        val sampled = app.sampleKeys.on                                // KEYS on a sampler track: the chords play its pad
        val track = if (sampled) app.sampleKeys.track.intValue else app.synthTrack.intValue
        if (!styleSent) pushStyle()
        if (heldTrack >= 0 && heldTrack != track) NativeEngine.performOff(heldTrack)
        val iv = intervalsFor(key)
        val notes: IntArray
        val bassNote: Int
        if (iv == null) {
            notes = intArrayOf((60 + 12 * octave.intValue + key).coerceIn(0, 127))
            bassNote = -1
            current.value = Chords.info(app.lockKey(), key, listOf(0)).copy(name = Chords.noteName(key), about = "a single note", roman = null, role = null)
        } else {
            notes = Chords.voice(key, iv, prev, 60 + 12 * octave.intValue + 3 * voicing.intValue)
            prev = notes
            bassNote = if (bass.value) Chords.bass(key, octave.intValue) else -1
            current.value = Chords.info(app.lockKey(), key, iv)
        }
        if (sampled) NativeEngine.performOn(track, notes.toList().mapNotNull(app.sampleKeys::noteFor).toIntArray(),
            if (bassNote >= 0) app.sampleKeys.noteFor(bassNote) ?: -1 else -1, velocity)
        else NativeEngine.performOn(track, notes, bassNote, velocity)
        heldTrack = track
        heldKey.intValue = key
        val all = if (bassNote >= 0) intArrayOf(bassNote) + notes else notes
        sounding.value = all
        if (!sampled) app.chordPlayed(all, velocity)
    }
}
