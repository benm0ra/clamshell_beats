// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.synth

import com.thorbox.model.FactoryPresets
import com.thorbox.model.KeysMod
import com.thorbox.model.SynthCategory
import com.thorbox.model.SynthPatch
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class KeysEngineTest {
    private fun params(p: SynthPatch) = FloatArray(SynthId.COUNT).also { SynthParams.toEngine(p, it) }

    @Test fun engineNumberFollowsThePatch() {
        assertEquals(0f, params(SynthPatch())[SynthId.ENGINE])
        val fm = FactoryPresets.synth.first { it.category == SynthCategory.FM }.patch
        assertEquals(1f, params(fm)[SynthId.ENGINE])
        val keys = SynthPatch(keys = KeysMod(on = true, model = 2, tone = 0.4f, tremHz = 6.5f))
        val k = params(keys)
        assertEquals(2f, k[SynthId.ENGINE]); assertEquals(2f, k[SynthId.KEYS_MODEL]); assertEquals(6.5f, k[SynthId.KEYS_TREM_HZ])
        assertEquals(2f, params(keys.copy(fm = fm.fm))[SynthId.ENGINE], "KEYS wins over FM")
    }

    @Test fun electricPresetsAreKeysPatches() {
        val ep = FactoryPresets.synth.filter { it.category == SynthCategory.ELECTRIC }
        assertEquals(13, ep.size)
        assertEquals(setOf(0, 1, 2), ep.map { it.patch.keys.model }.toSet(), "tine, reed and tonewheel all there")
        for (p in ep) {
            val a = params(p.patch)
            assertEquals(2f, a[SynthId.ENGINE], p.name)
            assertTrue(p.patch.cutoffHz >= 4000f && p.patch.ampEnv.sustain == 1f, "${p.name}: the model shapes the tone, the envelope only damps")
            for (i in SynthId.KEYS_MODEL..SynthId.KEYS_DECAY) assertTrue(a[i].isFinite(), "${p.name} param $i")
        }
    }

    @Test fun keysPagesSwapOscAndPitch() {
        val p = SynthPatch(keys = KeysMod(on = true, model = 2, tone = 0.0f, decay = 0f))
        assertEquals(listOf("MODEL", "TONE", "BARK", "DECAY"), SynthParams.knobs(SynthPage.OSC, p).map { it.label })
        assertEquals(listOf("TREM", "SPEED", "DAMPER", "OCTAVE"), SynthParams.knobs(SynthPage.PITCH, p).map { it.label })
        assertEquals("JAZZ", SynthParams.knobs(SynthPage.OSC, p)[1].format(p))
        assertEquals("PERC OFF", SynthParams.knobs(SynthPage.OSC, p)[3].format(p))
        assertEquals("BODY", SynthParams.pageLabel(SynthPage.OSC, p))
        assertEquals("KEYS", engineLabel(p)); assertEquals("ANALOG", engineLabel(SynthPatch()))
        // turning MODEL lands on each model
        val model = SynthParams.knobs(SynthPage.OSC, p)[0]
        assertEquals(listOf(0, 1, 2), listOf(0f, 0.5f, 1f).map { model.set(p, it).keys.model })
    }
}
