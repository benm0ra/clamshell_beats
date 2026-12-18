// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SoundShelfTest {
    private fun p(name: String, cat: SynthCategory, user: Boolean = false, patch: SynthPatch = SynthPatch()) =
        SynthPreset(name, cat, patch.copy(name = name), user)

    private val bank = listOf(
        p("ACID LINE", SynthCategory.BASS), p("808 CLASSIC", SynthCategory.SUB808), p("WARM PAD", SynthCategory.PAD),
        p("FM PIANO", SynthCategory.FM, patch = SynthPatch(fm = FmMod(on = true, tone = 0.8f))),
        p("MY BASS", SynthCategory.BASS, user = true),
    )

    @Test fun shelvesComeFromTheData() {
        val s = SoundShelf.shelves(bank)
        assertEquals(listOf(Shelf.All, Shelf.Favorites, Shelf.Recent), s.take(3))
        // families in enum order, only the ones with sounds, then YOURS
        assertEquals(listOf(SynthCategory.BASS, SynthCategory.SUB808, SynthCategory.PAD, SynthCategory.FM),
            s.filterIsInstance<Shelf.Family>().map { it.category })
        assertEquals(Shelf.User, s.last())
        assertFalse(Shelf.User in SoundShelf.shelves(bank.filterNot { it.user }))
    }

    @Test fun everyFactoryFamilyGetsAShelf() {
        val fams = SoundShelf.shelves(FactoryPresets.synth).filterIsInstance<Shelf.Family>().map { it.category }.toSet()
        assertEquals(FactoryPresets.synth.map { it.category }.toSet(), fams)
    }

    @Test fun shelvesFilter() {
        val favs = setOf("WARM PAD", "GONE")
        assertEquals(listOf("WARM PAD"), SoundShelf.list(bank, Shelf.Favorites, favs, emptyList()).map { it.name })
        assertEquals(listOf("ACID LINE", "MY BASS"), SoundShelf.list(bank, Shelf.Family(SynthCategory.BASS), favs, emptyList()).map { it.name })
        assertEquals(listOf("MY BASS"), SoundShelf.list(bank, Shelf.User, favs, emptyList()).map { it.name })
        // recent keeps its own order (newest first) and drops sounds that are gone
        assertEquals(listOf("FM PIANO", "ACID LINE"), SoundShelf.list(bank, Shelf.Recent, favs, listOf("FM PIANO", "DELETED", "ACID LINE")).map { it.name })
    }

    @Test fun searchMatchesWordStartsAndTags() {
        fun find(q: String) = SoundShelf.list(bank, Shelf.All, emptySet(), emptyList(), q).map { it.name }
        assertEquals(listOf("ACID LINE"), find("li"))
        assertEquals(listOf("WARM PAD"), find("pad"))                // the name, and the family too
        assertEquals(listOf("FM PIANO"), find("bright"))             // a tag
        assertEquals(listOf("808 CLASSIC"), find("808"))
        assertEquals(listOf("ACID LINE", "MY BASS"), find("bass"))   // ACID LINE by family
        assertTrue(find("zzz").isEmpty())
        assertEquals(bank.size, find("  ").size)
    }

    @Test fun lettersJump() {
        val names = bank.map { it.name }
        assertEquals('#', SoundShelf.initialOf("808 CLASSIC"))
        assertEquals(listOf('#', 'A', 'F', 'M', 'W'), SoundShelf.initials(names))
        assertEquals('#', SoundShelf.stepInitial(names, null))
        assertEquals('F', SoundShelf.stepInitial(names, 'A'))
        assertNull(SoundShelf.stepInitial(names, 'W'))               // past Z: every letter again
        assertEquals('W', SoundShelf.stepInitial(names, null, -1))
        assertEquals('M', SoundShelf.stepInitial(names, 'G'))        // a letter with no sounds goes to the next that has some
        assertEquals(listOf("ACID LINE"), SoundShelf.list(bank, Shelf.All, emptySet(), emptyList(), initial = 'A').map { it.name })
    }

    @Test fun favouritesAndRecent() {
        assertEquals(setOf("A"), SoundShelf.toggle(emptySet(), "A"))
        assertEquals(emptySet(), SoundShelf.toggle(setOf("A"), "A"))
        var r = listOf<String>()
        for (n in listOf("A", "B", "C", "A")) r = SoundShelf.pushRecent(r, n)
        assertEquals(listOf("A", "C", "B"), r)
        r = (1..40).fold(r) { acc, i -> SoundShelf.pushRecent(acc, "S$i") }
        assertEquals(SoundShelf.RECENT_MAX, r.size)
        assertEquals("S40", r.first())
        assertEquals(listOf("B"), SoundShelf.forget(listOf("A", "B"), "A"))
    }

    @Test fun prefsRoundTrip() {
        val names = listOf("WARM PAD", "808 CLASSIC", "MY SOUND 2")
        assertEquals(names, SoundShelf.decode(SoundShelf.encode(names)))
        assertTrue(SoundShelf.decode(null).isEmpty())
        assertTrue(SoundShelf.decode("").isEmpty())
        assertEquals(listOf("A"), SoundShelf.decode("A\n\nA\n "))
    }

    @Test fun tagsReadThePatch() {
        assertEquals("ANALOG", SoundShelf.tags(SynthPatch()).first())
        assertEquals("KEYS", SoundShelf.tags(SynthPatch(keys = KeysMod(on = true))).first())
        assertTrue("BRIGHT" in SoundShelf.tags(SynthPatch(cutoffHz = 9000f)))
        assertTrue("DARK" in SoundShelf.tags(SynthPatch(cutoffHz = 400f, filterEnvAmount = 0f)))
        assertTrue("WIDE" in SoundShelf.tags(SynthPatch(voice = VoiceMod(unison = 4))))
        assertTrue("SLOW" in SoundShelf.tags(SynthPatch(ampEnv = Adsr(900f, 100f, 1f, 900f))))
        assertFalse("BRIGHT" in SoundShelf.tags(SynthPatch(cutoffHz = 9000f, voice = VoiceMod(filterType = 2))))
        // every factory sound gets a line, and the engine always leads it
        for (pr in FactoryPresets.synth) assertEquals(SoundShelf.engine(pr.patch), SoundShelf.tags(pr.patch).first(), pr.name)
    }

    @Test fun tagLineFits() {
        val t = listOf("ANALOG", "BRIGHT", "WIDE")
        assertEquals("ANALOG · BRIGHT · WIDE", SoundShelf.tagLine(t, 40))
        assertEquals("ANALOG · BRIGHT", SoundShelf.tagLine(t, 18))
        assertEquals("ANALOG", SoundShelf.tagLine(t, 3))            // the engine always shows
        assertEquals("", SoundShelf.tagLine(emptyList(), 10))
    }

    @Test fun shelvesParse() {
        assertEquals(Shelf.Family(SynthCategory.FM), Shelf.parse("fm"))
        assertEquals(Shelf.Family(SynthCategory.SUB808), Shelf.parse("808"))
        assertEquals(Shelf.Family(SynthCategory.SUB808), Shelf.parse("SUB808"))
        assertEquals(Shelf.Favorites, Shelf.parse("FAVS"))
        assertEquals(Shelf.User, Shelf.parse("YOURS"))
        for (s in SoundShelf.shelves(bank)) assertEquals(s, Shelf.parse(s.id))
        assertNull(Shelf.parse("NOPE"))
    }
}
