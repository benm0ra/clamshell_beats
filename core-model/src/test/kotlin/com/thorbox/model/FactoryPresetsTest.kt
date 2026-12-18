// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The factory synth bank: names, ids, levels and ranges that the browser, the save format and the engine rely on.
 *  (The engine's host test, preset_test.cpp, renders every one of these and checks the loudness.) */
class FactoryPresetsTest {
    private val all = FactoryPresets.synth

    @Test fun namesAndIdsAreUnique() {
        assertEquals(all.size, all.map { it.name }.toSet().size, "duplicate preset names")
        assertEquals(all.size, all.map { it.patch.id }.toSet().size, "duplicate preset ids")
        all.forEach { assertEquals(it.name, it.patch.name, "preset and patch name differ") }
    }

    @Test fun namesFitTheBrowser() {
        all.forEach {
            assertTrue(it.name.length in 3..16, "${it.name}: 3..16 characters")
            assertTrue(it.name == it.name.uppercase() && it.name.trim() == it.name, "${it.name}: upper case, no padding")
        }
    }

    @Test fun noArtistOrProductNames() {
        val banned = listOf("ORCHID", "NITROUS", "TAME", "IMPALA", "PARKER", "TOLIVER", "TELEPATHIC", "RHODES", "WURLITZER", "MOOG", "MELLOTRON", "PROPHET")
        all.forEach { p -> banned.forEach { b -> assertTrue(b !in p.name, "${p.name} uses a name ($b)") } }
    }

    @Test fun levelsAndRangesAreSane() {
        all.forEach { p ->
            val v = p.patch.voice
            assertTrue(p.patch.gainDb in -16f..0f, "${p.name}: gain ${p.patch.gainDb} dB")
            assertTrue(v.wow in 0f..1f && v.flutter in 0f..1f && v.chorus in 0f..1f && v.drive in 0f..1f && v.noise in 0f..1f, p.name)
            assertTrue(v.unison in 1..4 && v.filterType in 0..4, p.name)
            assertTrue(p.patch.cutoffHz in 20f..20000f && p.patch.resonance in 0f..1f, p.name)
        }
    }

    @Test fun theBankIsBigAndCoversEveryFamily() {
        assertTrue(all.size >= 110, "only ${all.size} presets")
        SynthCategory.entries.forEach { c -> assertTrue(all.count { it.category == c } >= 5, "$c has fewer than 5 presets") }
        assertTrue(all.count { it.patch.voice.wow > 0f } >= 50, "the psych bank leans on TAPE")
    }

    @Test fun olderPatchesKeepSteadyPitch() = assertEquals(0f to 0f, SynthPatch().voice.let { it.wow to it.flutter })
}
