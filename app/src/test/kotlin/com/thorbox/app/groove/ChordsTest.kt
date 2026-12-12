// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.groove

import com.thorbox.model.MusicalKey
import com.thorbox.model.PitchClass
import com.thorbox.model.ScaleMode
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChordsTest {
    private val cMaj = MusicalKey(PitchClass.C, ScaleMode.MAJOR)
    private val aMin = MusicalKey(PitchClass.A, ScaleMode.MINOR)
    private fun nm(root: Int, t: ChordType?, vararg e: ChordExt) = Chords.name(root, Chords.build(t, e.toSet()))

    @Test fun buttonsBuildTheRightChords() {
        assertEquals(listOf(0, 4, 7), Chords.build(ChordType.MAJ, emptySet()))
        assertEquals(listOf(0, 3, 7, 10), Chords.build(ChordType.MIN, setOf(ChordExt.MIN7)))
        assertEquals(listOf(0, 4, 7, 11, 14), Chords.build(ChordType.MAJ, setOf(ChordExt.MAJ7, ChordExt.NINE)))
        assertEquals(listOf(0, 4, 7), Chords.build(null, emptySet()))
    }

    @Test fun namesReadLikeAChart() {
        assertEquals("C", nm(0, ChordType.MAJ)); assertEquals("Dm", nm(2, ChordType.MIN))
        assertEquals("Bdim", nm(11, ChordType.DIM)); assertEquals("Gsus4", nm(7, ChordType.SUS))
        assertEquals("G7", nm(7, ChordType.MAJ, ChordExt.MIN7)); assertEquals("Fmaj7", nm(5, ChordType.MAJ, ChordExt.MAJ7))
        assertEquals("Am7", nm(9, ChordType.MIN, ChordExt.MIN7)); assertEquals("Bm7♭5", nm(11, ChordType.DIM, ChordExt.MIN7))
        assertEquals("C6", nm(0, ChordType.MAJ, ChordExt.SIX)); assertEquals("Cadd9", nm(0, ChordType.MAJ, ChordExt.NINE))
        assertEquals("Dm9", nm(2, ChordType.MIN, ChordExt.MIN7, ChordExt.NINE)); assertEquals("Cmaj9", nm(0, ChordType.MAJ, ChordExt.MAJ7, ChordExt.NINE))
        assertEquals("G7sus4", nm(7, ChordType.SUS, ChordExt.MIN7)); assertEquals("Bdim7", nm(11, ChordType.DIM, ChordExt.SIX))
        assertEquals("E♭", nm(3, ChordType.MAJ)); assertEquals("F♯m", nm(6, ChordType.MIN))
    }

    @Test fun keyModePlaysTheKeysOwnChords() {
        // C major: C Dm Em F G Am Bdim
        val want = mapOf(0 to "C", 2 to "Dm", 4 to "Em", 5 to "F", 7 to "G", 9 to "Am", 11 to "Bdim")
        for ((pc, n) in want) assertEquals(n, Chords.name(pc, Chords.diatonic(cMaj, pc, emptySet())!!))
        assertNull(Chords.diatonic(cMaj, 1, emptySet()))                        // C♯ isn't in C major
        // the colours come from the key too: G + 7 = G7, C + 7 = Cmaj7, D + 7 = Dm7, B + 7 = Bm7♭5
        assertEquals("G7", Chords.name(7, Chords.diatonic(cMaj, 7, setOf(ChordExt.MIN7))!!))
        assertEquals("Cmaj7", Chords.name(0, Chords.diatonic(cMaj, 0, setOf(ChordExt.MAJ7))!!))
        assertEquals("Dm7", Chords.name(2, Chords.diatonic(cMaj, 2, setOf(ChordExt.MAJ7))!!))
        assertEquals("Bm7♭5", Chords.name(11, Chords.diatonic(cMaj, 11, setOf(ChordExt.MIN7))!!))
        assertEquals("Am9", Chords.name(9, Chords.diatonic(cMaj, 9, setOf(ChordExt.MIN7, ChordExt.NINE))!!))
        // A minor: Am Bdim C Dm Em F G
        assertEquals("Em", Chords.name(4, Chords.diatonic(aMin, 4, emptySet())!!))
        assertEquals("Bdim", Chords.name(11, Chords.diatonic(aMin, 11, emptySet())!!))
    }

    @Test fun romanNumeralsAndRoles() {
        fun rn(k: MusicalKey, pc: Int, vararg e: ChordExt) = Chords.roman(k, pc, Chords.diatonic(k, pc, e.toSet())!!)
        assertEquals(listOf("I", "ii", "iii", "IV", "V", "vi", "vii°"), listOf(0, 2, 4, 5, 7, 9, 11).map { rn(cMaj, it) })
        assertEquals("V7", rn(cMaj, 7, ChordExt.MIN7)); assertEquals("Imaj7", rn(cMaj, 0, ChordExt.MAJ7))
        assertEquals(listOf("i", "ii°", "III", "iv", "v", "VI", "VII"), listOf(9, 11, 0, 2, 4, 5, 7).map { rn(aMin, it) })
        // borrowed: B♭ major in C major is ♭VII
        assertEquals("♭VII", Chords.roman(cMaj, 10, Chords.build(ChordType.MAJ, emptySet())))
        // borrowed in a minor key: A major in C minor is ♯VI, B major ♯VII (the raised steps)
        val cMin = MusicalKey(PitchClass.C, ScaleMode.MINOR)
        assertEquals("♯VI", Chords.roman(cMin, 9, Chords.build(ChordType.MAJ, emptySet())))
        assertEquals("♯VII", Chords.roman(cMin, 11, Chords.build(ChordType.MAJ, emptySet())))
        assertEquals("♭III", Chords.roman(cMaj, 3, Chords.build(ChordType.MAJ, emptySet())))
        val g = Chords.info(cMaj, 7, Chords.diatonic(cMaj, 7, emptySet())!!)
        assertEquals(ChordRole.TENSION, g.role); assertTrue(g.inKey); assertTrue("home" in g.about)
        val bb = Chords.info(cMaj, 10, Chords.build(ChordType.MAJ, emptySet()))
        assertEquals(ChordRole.COLOUR, bb.role); assertTrue(!bb.inKey)
        assertNull(Chords.info(null, 0, listOf(0, 4, 7)).roman)
    }

    @Test fun whatComesNext() {
        assertEquals(listOf("C", "Am"), Chords.next(cMaj, 7).map { it.name })        // V → I, vi
        assertEquals(listOf("IV", "V", "vi"), Chords.next(cMaj, 0).map { it.roman })
        assertEquals(listOf("Dm", "F", "G"), Chords.next(aMin, 9).map { it.name })   // i → iv, VI, VII
        assertTrue(Chords.next(cMaj, 1).isEmpty())
    }

    @Test fun voicingsMoveLikeAHand() {
        val c = Chords.voice(0, listOf(0, 4, 7), null, 60)
        assertEquals(listOf(0, 4, 7), c.map { it % 12 }.sorted())
        assertTrue(abs(c.average() - 60) < 5, "near the centre: ${c.toList()}")
        // C → F: the nearest voicing keeps C and moves E→F, G→A (C F A), not a jump up to F A C
        val f = Chords.voice(5, listOf(0, 4, 7), intArrayOf(60, 64, 67), 60)
        val moved = f.sumOf { x -> intArrayOf(60, 64, 67).minOf { abs(it - x) } }
        assertTrue(moved <= 3, "C → F moves at most 3 semitones in total: ${f.toList()}")
        assertTrue(60 in f, "keeps the common C: ${f.toList()}")
        // VOICING up: higher notes
        val up = Chords.voice(0, listOf(0, 4, 7), null, 72)
        assertTrue(up.average() > c.average() + 6)
        // ninths and sevenths still voice inside the range
        val big = Chords.voice(2, listOf(0, 3, 7, 10, 14), null, 60)
        assertEquals(5, big.size); assertTrue(big.first() >= 40 && big.last() <= 96)
        assertEquals(43, Chords.bass(7)); assertEquals(55, Chords.bass(7, 1))
    }
}
