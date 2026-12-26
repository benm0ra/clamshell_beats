// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.synth

import com.thorbox.model.FactoryPresets
import com.thorbox.model.FmMod
import com.thorbox.model.KeysMod
import com.thorbox.model.Lfo
import com.thorbox.model.Lfo2
import com.thorbox.model.ModDest
import com.thorbox.model.ModSlot
import com.thorbox.model.ModSource
import com.thorbox.model.SynthPatch
import com.thorbox.model.SynthPreset
import com.thorbox.model.VoiceMod
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The SYNTH screen's stages, the macros, LFO 2 and the matrix, on the Kotlin side (the engine's half is mod_test.cpp). */
class MotionTest {
    private fun params(p: SynthPatch) = FloatArray(SynthId.COUNT).also { SynthParams.toEngine(p, it) }
    private val engines = listOf(SynthPatch(), SynthPatch(fm = FmMod(on = true)), SynthPatch(keys = KeysMod(on = true)))

    // ---------------- stages

    private val shown = SynthPage.entries - SynthPage.VOX

    @Test fun everyPageIsOnTheScreenExactlyOnce() {
        assertEquals(shown.toSet(), SynthStage.order.toSet(), "every page but the retired one")
        assertEquals(shown.size, SynthStage.order.size)
        shown.forEach { assertTrue(it in SynthStage.bankOf(it) && SynthStage.bankOf(it).size <= 2) }
    }

    @Test fun savedPageNumbersNeverMove() {
        val old = listOf("OSC", "FILTER", "AMP", "FENV", "LFO", "PITCH", "VOICE", "WIDE", "TAPE", "VOX")
        assertEquals(old, SynthPage.entries.take(old.size).map { it.name })
        assertEquals(listOf("LFO2", "MOD", "MACRO"), SynthPage.entries.drop(old.size).map { it.name })
    }

    @Test fun pressingAStageOpensItAndPressingAgainGoesOn() {
        assertEquals(SynthPage.OSC, SynthStage.press(SynthStage.SOURCE, SynthPage.MACRO))
        assertEquals(SynthPage.PITCH, SynthStage.press(SynthStage.SOURCE, SynthPage.OSC))
        assertEquals(SynthPage.OSC, SynthStage.press(SynthStage.SOURCE, SynthPage.PITCH))
        assertEquals(SynthPage.MACRO, SynthStage.press(SynthStage.PLAY, SynthPage.MACRO))
        var p = SynthPage.MACRO
        repeat(shown.size) { p = SynthStage.step(p, 1) }
        assertEquals(SynthPage.MACRO, p, "the D-pad walks every page and comes round")
        assertEquals(SynthPage.TAPE, SynthStage.step(SynthPage.MACRO, -1))
    }

    @Test fun everyPageHasFourKnobsInTheFourColours() {
        for (p in engines) for (page in shown) assertEquals(EncoderColor.entries.toList(), SynthParams.knobs(page, p).map { it.color }, "$page")
    }

    @Test fun theRetiredVoiceKeepsItsPlaceAndDoesNothing() {
        for (p in engines) assertEquals(emptyList(), SynthParams.knobs(SynthPage.VOX, p), "an old lane on its page finds no knob")
        assertEquals(54, SynthId.LFO_SYNC, "p-locks are saved by id: the ones after it stay put")
        assertEquals(3, ModDest.VOWEL.ordinal); assertTrue(ModDest.VOWEL !in MOD_DESTS)
        // a PLAY macro saved by an older version may still name it
        val old = SynthPatch(macros = List(4) { com.thorbox.model.Macro("MOUTH", "OOH", "MM", listOf(com.thorbox.model.MacroMove("vowel", 0f, 1f)), pos = 1f) })
        assertEquals(params(SynthPatch()).toList(), params(old).toList())
    }

    // ---------------- macros

    @Test fun atRestEverySoundIsExactlyAsSaved() {
        for (pr in FactoryPresets.synth) {
            val p = pr.patch
            assertTrue(p === Macros.effective(p), pr.name)
            assertEquals(4, Macros.of(p).size, pr.name)
            assertTrue(Macros.of(p).all { it.pos == Macros.HOME }, pr.name)
        }
    }

    @Test fun noMacroIsDead() {
        for (pr in FactoryPresets.synth) for ((k, m) in Macros.of(pr.patch).withIndex()) {
            val base = params(pr.patch)
            fun moved(pos: Float) = params(Macros.turn(pr.patch, k, pos)).withIndex().any { (i, v) -> abs(v - base[i]) > 1e-3f }
            assertTrue(moved(1f), "${pr.name}: ${m.name} does nothing turned right (${m.more})")
            m.moves.forEach { assertTrue(it.param in SynthParams.byKey, "${pr.name}: ${m.name} moves an unknown ${it.param}") }
        }
    }

    @Test fun aMacroComesBackHome() {
        for (pr in FactoryPresets.synth) for (k in 0..3) {
            val out = Macros.turn(Macros.turn(Macros.turn(pr.patch, k, 1f), (k + 1) % 4, 0.2f), k, 0.5f)
            assertNotEquals(emptyList(), out.macros, "the other one is still turned")
            assertEquals(pr.patch, Macros.turn(out, (k + 1) % 4, 0.503f), "${pr.name}: back in the middle is the patch itself")
        }
    }

    @Test fun macrosBendWithoutWriting() {
        val p = FactoryPresets.synth.first { it.name == "ACID LINE" }.patch
        val hot = Macros.turn(p, 0, 1f)
        assertEquals("SQUELCH", Macros.of(p)[0].name)
        assertEquals("SCREAM 100", Macros.label(hot.macros[0]))
        assertEquals(p.cutoffHz, hot.cutoffHz, "the patch's own cutoff stays put")
        assertTrue(Macros.effective(hot).cutoffHz > p.cutoffHz * 1.5f && params(hot)[SynthId.CUTOFF] > params(p)[SynthId.CUTOFF] * 1.5f, "the engine hears it")
        val half = Macros.effective(Macros.turn(p, 0, 0.75f))
        assertTrue(half.cutoffHz > p.cutoffHz && half.cutoffHz < Macros.effective(hot).cutoffHz, "halfway is in between")
        assertEquals(params(hot).toList(), params(Macros.bake(hot)).toList(), "baked in, it's the same sound")
    }

    @Test fun aSavedPositionKeepsItsMeaning() {
        // the ranges travel with the patch, so editing it (or a newer app with other defaults) doesn't move them
        val p = Macros.turn(SynthPatch(), 0, 0.9f)
        val edited = p.copy(ampEnv = p.ampEnv.copy(attackMs = 900f))
        assertEquals(p.macros, Macros.of(edited))
    }

    @Test fun macroKnobsAreKnobs() {
        val p = SynthPatch(); val k = SynthParams.knobs(SynthPage.MACRO, p)
        assertEquals(Macros.of(p).map { it.name }, k.map { it.label })
        val q = k[2].set(p, 0.8f)
        assertEquals(0.8f, k[2].get(q)); assertEquals(0.5f, k[2].get(p)); assertEquals("AS IS", k[2].format(p))
        assertEquals(0.5f, k[1].get(q), "turning one leaves the others")
    }

    @Test fun macroNamesFitTheirKnobs() {
        for (pr in FactoryPresets.synth) for (m in Macros.of(pr.patch)) {
            assertTrue(m.name.length <= 8, m.name); assertTrue(m.less.length <= 8 && m.more.length <= 8, "${m.less} / ${m.more}")
        }
    }

    // ---------------- LFO 2, sync, the matrix

    @Test fun olderPatchesHaveNoMotion() {
        val a = params(SynthPatch())
        assertEquals(0f, a[SynthId.LFO_SYNC]); assertEquals(0f, a[SynthId.LFO2_SYNC]); assertEquals(0f, a[SynthId.LFO2_FADE]); assertEquals(1f, a[SynthId.LFO2_DEPTH])
        for (k in 0..3) { assertEquals(0f, a[SynthId.MOD1_SRC + 3 * k]); assertEquals(0f, a[SynthId.MOD1_SRC + 3 * k + 2]) }
        assertEquals(SynthId.COUNT, SynthId.WHEEL, "the wheel comes right after what a patch sets")
    }

    @Test fun theMatrixReachesTheEngine() {
        val a = params(SynthPatch(mods = listOf(ModSlot(), ModSlot(ModSource.LFO2, ModDest.PAN, -0.4f), ModSlot(ModSource.WHEEL, ModDest.LEVEL, 7f)),
            lfo2 = Lfo2(sync = 99, fadeMs = 9999f)))
        assertEquals(listOf(2f, 4f, -0.4f), (3..5).map { a[SynthId.MOD1_SRC + it] })
        assertEquals(listOf(5f, 5f, 1f), (6..8).map { a[SynthId.MOD1_SRC + it] }, "depth clamped")
        assertEquals(13f, a[SynthId.LFO2_SYNC]); assertEquals(5000f, a[SynthId.LFO2_FADE])
    }

    @Test fun slotsStayTidy() {
        val p = SynthPatch().withSlot(2, ModSlot(ModSource.VELOCITY, ModDest.CUTOFF, 0.5f))
        assertEquals(3, p.mods.size); assertEquals(ModSlot(), p.slot(0)); assertEquals(ModSlot(), p.slot(3))
        assertEquals(SynthPatch(), p.withSlot(2, ModSlot()), "nothing assigned is always the same patch")
        assertEquals(p, p.withSlot(9, ModSlot()))
    }

    @Test fun rateIsHertzOrDivisions() {
        val rate = SynthParams.knobs(SynthPage.LFO, SynthPatch())[0]
        val free = rate.set(SynthPatch(), 0.5f)
        assertEquals(0, free.lfo.sync); assertTrue(rate.format(free).endsWith("Hz"))
        val synced = SynthPatch(lfo = Lfo(sync = 9))
        assertEquals("1/8", rate.format(synced))
        for (s in 1..13) { val q = SynthPatch(lfo = Lfo(sync = s)); assertEquals(s, rate.set(synced, rate.get(q)).lfo.sync, SYNC_LABELS[s - 1]) }
        assertEquals("1/32", rate.format(rate.set(synced, 1f))); assertEquals("4 BARS", rate.format(rate.set(synced, 0f)))
        assertEquals(SYNC_BEATS.size, SYNC_LABELS.size); assertEquals(SYNC_BEATS.sortedDescending(), SYNC_BEATS)
    }

    @Test fun switchingSyncKeepsTheSpeed() {
        assertEquals(9, syncFromHz(4f, 120f)); assertEquals(4f, hzFromSync(9, 120f)); assertEquals(6, syncFromHz(1.55f, 90f))
        for (s in 1..13) assertEquals(s, syncFromHz(120f / 60f / SYNC_BEATS[s - 1], 120f))
    }

    @Test fun everyDestinationHasAKnobOnEveryEngine() {
        for (p in engines) {
            val found = SynthPage.entries.flatMap { page -> (0..3).mapNotNull { modDestOf(page, it, p) } }.toSet()
            assertEquals(MOD_DESTS.toSet(), found, "each destination can be assigned by turning a knob")
        }
        assertNull(modDestOf(SynthPage.MACRO, 0, SynthPatch()))
    }

    @Test fun ringsFollowTheEngineAndPreviewWhenSilent() {
        val p = SynthPatch(cutoffHz = 632f, filterEnvAmount = 0f, lfo = Lfo(depth = 0f)).withSlot(0, ModSlot(ModSource.LFO2, ModDest.CUTOFF, 0.4f))
        val base = SynthParams.nFromHz(632f)
        assertTrue(ModLive.moves(SynthPage.FILTER, 0, p)); assertTrue(!ModLive.moves(SynthPage.FILTER, 1, p)); assertTrue(!ModLive.moves(SynthPage.OSC, 0, p))
        val v = FloatArray(20); v[18] = 1f
        assertEquals(base, ModLive.position(SynthPage.FILTER, 0, p, base, v), 1e-4f)
        v[12] = 1f                                                       // LFO 2 at its top, no note: two octaves up
        assertEquals(SynthParams.nFromHz(2528f), ModLive.position(SynthPage.FILTER, 0, p, base, v), 2e-3f)
        v[9] = 1f; v[8] = 5000f                                          // a note: the engine's own cutoff
        assertEquals(SynthParams.nFromHz(5000f), ModLive.position(SynthPage.FILTER, 0, p, base, v), 1e-4f)
    }

    // ---------------- the signal path's pictures

    @Test fun thePathIsOneUnbrokenLine() {
        for (pr in FactoryPresets.synth) for (k in 0..50) {
            val u = k / 50f; val p = pr.patch
            val y = listOf(PathMath.source(p, u), PathMath.filter(p.voice.filterType, p.resonance, p.cutoffHz, u), PathMath.env(p.ampEnv, u),
                PathMath.motion(p, u, 0.3f, 0.7f), PathMath.width(p) * PathMath.opening(u))
            assertTrue(y.all { it.isFinite() && it in -1.001f..1.001f }, "${pr.name} at $u: $y")
        }
        assertEquals(0f, PathMath.window(0f)); assertEquals(0f, PathMath.window(1f)); assertEquals(1f, PathMath.window(0.5f))
        assertEquals(0f, PathMath.opening(0f)); assertEquals(0f, PathMath.env(SynthPatch().ampEnv, 0f)); assertEquals(0f, PathMath.env(SynthPatch().ampEnv, 1f))
    }

    @Test fun theNoteSitsOnItsEnvelope() {
        for (pr in FactoryPresets.synth) {
            val e = pr.patch.ampEnv
            for (l in listOf(0.2f, 0.6f, 0.95f)) assertEquals(l, PathMath.env(e, PathMath.envAt(e, 1, l)), 0.02f, "${pr.name} attack")
            val mid = e.sustain + (1f - e.sustain) * 0.5f
            if (e.sustain < 0.9f) assertEquals(mid, PathMath.env(e, PathMath.envAt(e, 2, mid)), 0.03f, "${pr.name} decay")
        }
    }

    @Test fun theMotionSoundsUseIt() {
        val named = FactoryPresets.synth.associateBy(SynthPreset::name)
        assertTrue(named.getValue("TEMPO WOBBLE").patch.lfo.sync > 0)
        assertTrue(named.getValue("LATE BLOOMER").patch.lfo2.fadeMs > 0f)
        assertEquals(1, FactoryPresets.synth.first { it.name == "WARM PAD" }.patch.copy(voice = VoiceMod()).voice.unison)
    }
}
