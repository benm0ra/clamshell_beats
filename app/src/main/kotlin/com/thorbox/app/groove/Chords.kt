// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.groove

import com.thorbox.model.MusicalKey
import com.thorbox.model.ScaleMode
import kotlin.math.abs

/*
 * The theory behind the KEYS deck's CHORDS layout (in the spirit of a chord synth like the Orchid):
 * one finger picks a root, chord buttons pick its type and colour, and KEY mode does the theory for
 * you: every key plays the chord that belongs to the song's key. Also: names ("Am7"), roman
 * numerals and what each chord does in the key, which chords usually come next, and voicings that
 * move to the nearest notes like a pianist's hands. Pure Kotlin, unit-tested on the JVM.
 */

private val NAMES = arrayOf("C", "C♯", "D", "E♭", "E", "F", "F♯", "G", "A♭", "A", "B♭", "B")

/** The four chord types (left-hand buttons, top row). */
enum class ChordType(val label: String) { DIM("DIM"), MIN("MIN"), MAJ("MAJ"), SUS("SUS") }

/** Colours added on top (left-hand buttons, bottom row); several can be held together. */
enum class ChordExt(val label: String) { SIX("6"), MIN7("m7"), MAJ7("M7"), NINE("9") }

/** How a held chord is played. [mode] matches seq::PerfMode in the engine. */
enum class PlayStyle(val label: String, val mode: Int, val hint: String) {
    CHORD("BLOCK", 0, "all the notes at once"),
    STRUM("STRUM", 1, "low to high, like a guitar"),
    SLOP("SLOP", 2, "loose, human timing"),
    ARP("ARP", 3, "one note at a time, in time"),
    ARP2("ARP ×2", 4, "arp over two octaves"),
}

/** What a chord does in the key, in plain words. */
enum class ChordRole(val word: String) { HOME("HOME"), AWAY("AWAY"), TENSION("TENSION"), COLOUR("COLOUR") }

/** A chord to play: its root (pitch class), its intervals above the root, and how to talk about it. */
data class ChordInfo(
    val root: Int,
    val intervals: List<Int>,
    val name: String,
    val roman: String?,          // null in free mode with no key to relate to
    val role: ChordRole?,
    val about: String,           // one line: what it does ("tension: wants to go home to I")
    val inKey: Boolean,
)

/** A suggested next chord. */
data class NextChord(val root: Int, val roman: String, val name: String)

object Chords {
    fun noteName(pc: Int) = NAMES[Math.floorMod(pc, 12)]

    /** The seven-note scale the chords come from (pentatonic and chromatic borrow the nearest). */
    fun harmonyMode(mode: ScaleMode) = when (mode) {
        ScaleMode.PENTATONIC_MAJOR, ScaleMode.CHROMATIC -> ScaleMode.MAJOR
        ScaleMode.PENTATONIC_MINOR -> ScaleMode.MINOR
        else -> mode
    }

    private fun scale(key: MusicalKey) = Scales.steps(harmonyMode(key.mode))

    /** The scale degree (0..6) of pitch class [pc] in [key], or −1 when it's outside the key. */
    fun degree(key: MusicalKey, pc: Int): Int = scale(key).indexOf(Math.floorMod(pc - key.root.ordinal, 12))

    /** The pitch class (0..11 from C) of scale degree [d] (0..6) in [key]. */
    fun rootOf(key: MusicalKey, d: Int): Int = Math.floorMod(key.root.ordinal + scale(key)[Math.floorMod(d, 7)], 12)

    /** A chord from the buttons: [type] (null = major) plus [exts]. */
    fun build(type: ChordType?, exts: Set<ChordExt>): List<Int> {
        val iv = when (type ?: ChordType.MAJ) {
            ChordType.MAJ -> mutableListOf(0, 4, 7)
            ChordType.MIN -> mutableListOf(0, 3, 7)
            ChordType.DIM -> mutableListOf(0, 3, 6)
            ChordType.SUS -> mutableListOf(0, 5, 7)
        }
        if (ChordExt.SIX in exts) iv += 9
        if (ChordExt.MIN7 in exts) iv += 10
        if (ChordExt.MAJ7 in exts) iv += 11
        if (ChordExt.NINE in exts) iv += 14
        return iv.distinct().sorted()
    }

    /**
     * KEY mode: the chord built on [pc] from the key's own notes (stacked thirds), with the colours
     * also taken from the key: 6 adds the scale's 6th, either 7 button its 7th, 9 its 9th. Null when
     * [pc] isn't in the key.
     */
    fun diatonic(key: MusicalKey, pc: Int, exts: Set<ChordExt>): List<Int>? {
        val d = degree(key, pc)
        if (d < 0) return null
        val s = scale(key)
        fun above(k: Int): Int {                      // semitones from the chord's root to degree d + k
            val idx = d + k
            return s[idx % 7] + 12 * (idx / 7) - s[d]
        }
        val iv = mutableListOf(0, above(2), above(4))
        if (ChordExt.SIX in exts) iv += above(5)
        if (ChordExt.MIN7 in exts || ChordExt.MAJ7 in exts) iv += above(6)
        if (ChordExt.NINE in exts) iv += above(8)
        return iv.distinct().sorted()
    }

    /** The usual name: C, Cm, Cdim, Csus4, C7, Cmaj7, Cm7, Cm7♭5, Cdim7, C6, Cadd9, Cm9… */
    fun name(root: Int, iv: List<Int>): String {
        val pcs = iv.map { Math.floorMod(it, 12) }.toSet()
        val r = noteName(root)
        val maj3 = 4 in pcs; val min3 = 3 in pcs && !maj3
        val dim5 = 6 in pcs && !(7 in pcs); val aug5 = 8 in pcs && !(7 in pcs) && maj3
        val sus4 = 5 in pcs && !maj3 && !min3; val sus2 = 2 in pcs && !maj3 && !min3 && !sus4
        val b7 = 10 in pcs; val maj7 = 11 in pcs
        val sixth = 9 in pcs; val ninth = iv.any { it >= 13 && Math.floorMod(it, 12) == 2 } || (2 in pcs && (maj3 || min3))
        val seventh = b7 || maj7
        val base = when {
            min3 && dim5 && sixth && !seventh -> return "${r}dim7"
            min3 && dim5 && b7 -> "m7♭5"
            min3 && dim5 -> "dim"
            aug5 -> "aug"
            min3 -> "m"
            sus4 -> "sus4"
            sus2 && !ninth -> "sus2"
            else -> ""
        }
        if (base == "m7♭5") return r + base + if (ninth) "(9)" else ""
        val sus = base.startsWith("sus")
        val stem = if (sus) "" else base
        val susTag = if (sus) base else ""
        val ext = when {
            maj7 && ninth -> if (stem == "m") "(maj9)" else "maj9"
            maj7 -> if (stem == "m") "(maj7)" else "maj7"
            b7 && ninth -> "9"
            b7 -> "7"
            sixth && ninth -> "6/9"
            sixth -> "6"
            ninth -> "add9"
            else -> ""
        }
        return r + stem + ext + susTag
    }

    private val UPPER = arrayOf("I", "II", "III", "IV", "V", "VI", "VII")

    /** Roman numeral in [key]: case by quality (V, ii, vii°), a ♭ / ♯ for a chord borrowed from outside. */
    fun roman(key: MusicalKey, root: Int, iv: List<Int>): String {
        val pcs = iv.map { Math.floorMod(it, 12) }.toSet()
        val minor = 3 in pcs && 4 !in pcs
        val dim = minor && 6 in pcs && 7 !in pcs
        val s = scale(key)
        val rel = Math.floorMod(root - key.root.ordinal, 12)
        var d = s.indexOf(rel)
        var acc = ""
        if (d < 0) {
            // outside the key: a raised step when the one below is a lowered degree (A in C minor = ♯VI,
            // B = ♯VII), else a lowered step of the one above (B♭ in C major = ♭VII)
            val below = s.indexOf(Math.floorMod(rel - 1, 12))
            val major = Scales.steps(ScaleMode.MAJOR)
            if (below >= 0 && s[below] < major[below]) { d = below; acc = "♯" }
            else {
                val above = s.indexOf(Math.floorMod(rel + 1, 12))
                if (above >= 0) { d = above; acc = "♭" } else { d = below.coerceAtLeast(0); acc = "♯" }
            }
        }
        val num = UPPER[d.coerceIn(0, 6)].let { if (minor) it.lowercase() else it }
        val tail = when {
            dim && 10 in pcs -> "ø7"
            dim -> "°"
            11 in pcs -> "maj7"
            10 in pcs -> "7"
            else -> ""
        }
        return acc + num + tail
    }

    private val MAJOR_ABOUT = arrayOf(
        ChordRole.HOME to "home: where the song rests",
        ChordRole.AWAY to "away: leans toward V",
        ChordRole.HOME to "a soft home, half way to vi",
        ChordRole.AWAY to "away: lifts the song up",
        ChordRole.TENSION to "tension: wants to go home to I",
        ChordRole.HOME to "the sad home",
        ChordRole.TENSION to "strong tension: pulls to I",
    )
    private val MINOR_ABOUT = arrayOf(
        ChordRole.HOME to "home: where the song rests",
        ChordRole.TENSION to "restless: leads to v or VII",
        ChordRole.HOME to "the bright home",
        ChordRole.AWAY to "away: dark and heavy",
        ChordRole.TENSION to "gentle tension: back to i",
        ChordRole.AWAY to "away: lifts the song up",
        ChordRole.TENSION to "tension: leads home to i",
    )

    /** Everything to show about a chord ([key] null = free mode with nothing to relate to). */
    fun info(key: MusicalKey?, root: Int, iv: List<Int>): ChordInfo {
        val nm = name(root, iv)
        if (key == null) return ChordInfo(root, iv, nm, null, null, "", false)
        val inKey = iv.all { degree(key, root + it) >= 0 }
        val d = degree(key, root)
        val rn = roman(key, root, iv)
        val minorKey = harmonyMode(key.mode).let { it == ScaleMode.MINOR || it == ScaleMode.DORIAN }
        return if (d >= 0 && inKey) {
            val (role, about) = (if (minorKey) MINOR_ABOUT else MAJOR_ABOUT)[d]
            ChordInfo(root, iv, nm, rn, role, about, true)
        } else ChordInfo(root, iv, nm, rn, ChordRole.COLOUR, "borrowed colour: outside the key", false)
    }

    private val MAJOR_NEXT = arrayOf(intArrayOf(3, 4, 5), intArrayOf(4, 6), intArrayOf(5, 3), intArrayOf(4, 0, 1),
        intArrayOf(0, 5), intArrayOf(3, 1, 4), intArrayOf(0))
    private val MINOR_NEXT = arrayOf(intArrayOf(3, 5, 6), intArrayOf(4, 6), intArrayOf(5, 3), intArrayOf(4, 6, 0),
        intArrayOf(0, 5), intArrayOf(6, 3, 2), intArrayOf(0, 2))

    /** Chords that usually come after the one on [root] in [key] (common progressions). Empty when it's outside the key. */
    fun next(key: MusicalKey, root: Int): List<NextChord> {
        val d = degree(key, root)
        if (d < 0) return emptyList()
        val minorKey = harmonyMode(key.mode).let { it == ScaleMode.MINOR || it == ScaleMode.DORIAN }
        val s = scale(key)
        return (if (minorKey) MINOR_NEXT else MAJOR_NEXT)[d].map { nd ->
            val pc = Math.floorMod(key.root.ordinal + s[nd], 12)
            val iv = diatonic(key, pc, emptySet())!!
            NextChord(pc, roman(key, pc, iv), name(pc, iv))
        }
    }

    /**
     * MIDI notes for the chord: close voicings in every inversion, picked to move as little as
     * possible from [prev] (the last chord, like a pianist's hand) while staying near [center]
     * (the VOICING control moves it up and down). With no [prev], the one nearest [center].
     */
    fun voice(root: Int, iv: List<Int>, prev: IntArray?, center: Int = 60): IntArray {
        val tones = iv.map { Math.floorMod(root + it, 12) }.distinct()
        if (tones.isEmpty()) return IntArray(0)
        var best = IntArray(0); var bestScore = Double.MAX_VALUE
        for (inv in tones.indices) {
            val order = tones.drop(inv) + tones.take(inv)
            for (oct in 2..6) {
                val notes = IntArray(order.size)
                var n = oct * 12 + order[0]
                notes[0] = n
                for (i in 1 until order.size) {
                    var x = (n / 12) * 12 + order[i]
                    while (x <= n) x += 12
                    notes[i] = x; n = x
                }
                if (notes.first() < 40 || notes.last() > 96) continue
                val mean = notes.average()
                var score = abs(mean - center) * (if (prev == null || prev.isEmpty()) 1.0 else 0.2)
                if (prev != null && prev.isNotEmpty()) for (x in notes) score += prev.minOf { abs(it - x) }.toDouble()
                if (score < bestScore) { bestScore = score; best = notes }
            }
        }
        return best
    }

    /** The bass note: the root, low (C2..B2 lifted by [octave]). */
    fun bass(root: Int, octave: Int = 0) = (36 + Math.floorMod(root, 12) + 12 * octave).coerceIn(24, 60)
}
