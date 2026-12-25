// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.synth

import com.thorbox.model.FactoryPresets
import com.thorbox.model.SynthPatch
import com.thorbox.model.VoxMod
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class VoxTest {
    private fun params(p: SynthPatch) = FloatArray(SynthId.COUNT).also { SynthParams.toEngine(p, it) }

    @Test fun voxIsOffByDefaultAndReachesTheEngine() {
        assertEquals(0f, params(SynthPatch())[SynthId.VOX_LEVEL])
        val a = params(SynthPatch(vox = VoxMod(level = 0.7f, vowel = 2.5f, octave = 3, vibrato = 0.4f)))
        assertEquals(0.7f, a[SynthId.VOX_LEVEL]); assertEquals(2f, a[SynthId.VOX_VOWEL], "vowel clamped to MM")
        assertEquals(2f, a[SynthId.VOX_OCT], "octave clamped to +2"); assertEquals(0.4f, a[SynthId.VOX_VIBRATO])
        assertEquals(53, SynthId.VOX_VIBRATO, "ids are saved in p-locks and never move")
        assertEquals(9, SynthPage.VOX.ordinal, "automation is saved by page index")
    }

    @Test fun voxPageKnobsRoundTrip() {
        val knobs = SynthParams.knobs(SynthPage.VOX, SynthPatch())
        assertEquals(listOf("VOX", "VOWEL", "OCTAVE", "VIBRATO"), knobs.map { it.label })
        var p = SynthPatch()
        p = knobs[1].set(p, 0f); assertEquals("OOH", knobs[1].format(p))
        p = knobs[1].set(p, 0.5f); assertEquals("AH", knobs[1].format(p))
        p = knobs[1].set(p, 1f); assertEquals("MM", knobs[1].format(p))
        p = knobs[2].set(p, 0f); assertEquals(-2, p.vox.octave)
        p = knobs[0].set(p, 0.01f); assertEquals("OFF", knobs[0].format(p))
    }

    @Test fun voxPresetsSing() {
        val names = listOf("VOX CHOIR", "OOH PAD", "MM BASS", "AH LEAD")
        for (n in names) {
            val p = FactoryPresets.synth.first { it.name == n }.patch
            assertTrue(p.vox.level > 0.5f, n)
        }
    }
}
