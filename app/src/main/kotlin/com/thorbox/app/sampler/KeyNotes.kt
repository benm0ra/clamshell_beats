// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.sampler

/**
 * KEYS on a sampler track: how the keyboard's notes become the pad's. In a sampler pattern, notes 0 … 15 are the pads and
 * 24 … 127 play the KEYS pad, with [ROOT] the pad exactly as it sounds and every step up a semitone.
 * No Android here, so it's unit-tested.
 */
object KeyNotes {
    const val ROOT = 60
    const val LOW = 24

    fun isKey(note: Int) = note in LOW..127

    /**
     * The keyboard's [note] as a sampler note. [tonic] is the key's root (0 = C … 11 = B) while the keys are locked to a
     * scale: the pad is then heard as the key's root note, so the scale and its chords fall on the right steps
     * whatever the sample is tuned to. 0 when they aren't: C4 is the pad as it is. Null when it's out of range.
     */
    fun toSampler(note: Int, tonic: Int): Int? = (note - tonic).takeIf { isKey(it) }

    /** How far a sampler note is from the pad's own pitch, in semitones. */
    fun offset(note: Int) = note - ROOT

    /** The offset as the pattern and the keys show it: "0", "+3", "-12". */
    fun label(note: Int): String = offset(note).let { if (it > 0) "+$it" else "$it" }
}
