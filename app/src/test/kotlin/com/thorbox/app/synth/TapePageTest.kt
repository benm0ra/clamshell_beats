// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.synth

import com.thorbox.model.SynthPatch
import com.thorbox.model.VoiceMod
import kotlin.test.Test
import kotlin.test.assertEquals

class TapePageTest {
    private fun params(p: SynthPatch) = FloatArray(SynthId.COUNT).also { SynthParams.toEngine(p, it) }

    @Test fun wowAndFlutterReachTheEngine() {
        val a = params(SynthPatch(voice = VoiceMod(wow = 0.4f, flutter = 2f)))
        assertEquals(0.4f, a[SynthId.WOW]); assertEquals(1f, a[SynthId.FLUTTER], "clamped")
        val d = params(SynthPatch())
        assertEquals(0f, d[SynthId.WOW]); assertEquals(0f, d[SynthId.FLUTTER])
    }

    @Test fun tapePageIsLastAndShowsItsKnobs() {
        assertEquals(SynthPage.WIDE.ordinal + 1, SynthPage.TAPE.ordinal, "new pages go at the end (automation is saved by page index)")
        val p = SynthPatch(voice = VoiceMod(wow = 0.5f))
        val k = SynthParams.knobs(SynthPage.TAPE, p)
        assertEquals(listOf("WOW", "FLUTTER", "HISS", "DRIVE"), k.map { it.label })
        assertEquals("50%", k[0].format(p)); assertEquals("OFF", k[1].format(p))
        assertEquals(0f, k[0].set(p, 0.01f).voice.wow, "the bottom of the knob is off")
        assertEquals(0.7f, k[1].set(p, 0.7f).voice.flutter)
    }
}
