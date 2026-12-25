// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.synth

import com.thorbox.model.LfoTarget
import com.thorbox.model.ModDest
import com.thorbox.model.ModSource
import com.thorbox.model.SynthPatch

/**
 * How the SYNTH screen groups its pages: PLAY (the macros), then the signal path, left to right. The screen shows the
 * whole path at once; pressing a stage opens its first page, so every knob is at most two presses away. A bank is one
 * or two pages: side by side where there's room (the Thor's top screen), one at a time where there isn't.
 *
 * This is only a grouping. [SynthPage]'s order is saved in automation and never changes.
 */
enum class SynthStage(val label: String, val banks: List<List<SynthPage>>) {
    PLAY("PLAY", listOf(listOf(SynthPage.MACRO))),
    SOURCE("SOURCE", listOf(listOf(SynthPage.OSC, SynthPage.PITCH), listOf(SynthPage.VOX))),
    FILTER("FILTER", listOf(listOf(SynthPage.FILTER, SynthPage.FENV))),
    AMP("AMP", listOf(listOf(SynthPage.AMP, SynthPage.VOICE))),
    MOTION("MOTION", listOf(listOf(SynthPage.LFO, SynthPage.LFO2), listOf(SynthPage.MOD))),
    SPACE("SPACE", listOf(listOf(SynthPage.WIDE, SynthPage.TAPE)));

    val pages: List<SynthPage> get() = banks.flatten()

    companion object {
        /** Every page in the order the screen shows them (the D-pad's order in PLAY mode). */
        val order: List<SynthPage> = entries.flatMap { it.pages }
        fun of(page: SynthPage): SynthStage = entries.first { page in it.pages }
        fun bankOf(page: SynthPage): List<SynthPage> = of(page).banks.first { page in it }
        /** Where pressing [stage] goes from [page]: to its first page, or, already in it, on to its next page (round). */
        fun press(stage: SynthStage, page: SynthPage): SynthPage {
            val list = stage.pages; val i = list.indexOf(page)
            return if (i < 0) list.first() else list[(i + 1) % list.size]
        }
        fun step(page: SynthPage, delta: Int): SynthPage = order[(order.indexOf(page) + delta).mod(order.size)]
    }
}

/** Which matrix destination knob [i] of [page] stands for (turning it with a source armed sets that route), or null. */
fun modDestOf(page: SynthPage, i: Int, p: SynthPatch): ModDest? {
    val analog = !p.fm.on && !p.keys.on
    return when (page) {
        SynthPage.FILTER -> if (i == 0) ModDest.CUTOFF else null
        SynthPage.OSC -> when { analog && i <= 1 -> ModDest.SHAPE; analog && i == 2 -> ModDest.PITCH; p.keys.on && i == 1 -> ModDest.SHAPE; else -> null }
        SynthPage.PITCH -> when { analog -> if (i == 1) null else ModDest.PITCH; i == 3 -> ModDest.PITCH; p.fm.on && !p.keys.on && i == 0 -> ModDest.SHAPE; else -> null }
        SynthPage.VOX -> when (i) { 1 -> ModDest.VOWEL; 2 -> ModDest.PITCH; else -> null }
        SynthPage.AMP -> if (i == 2) ModDest.LEVEL else null
        SynthPage.WIDE -> if (i == 1) ModDest.PAN else null
        else -> null
    }
}

/** The names on the matrix's keys. SHAPE is the engine's own tone control, and says so. */
fun sourceLabel(s: ModSource) = when (s) {
    ModSource.OFF -> "OFF"; ModSource.LFO1 -> "LFO 1"; ModSource.LFO2 -> "LFO 2"; ModSource.FILTER_ENV -> "F.ENV"; ModSource.VELOCITY -> "VEL"; ModSource.WHEEL -> "WHEEL"
}
fun destLabel(d: ModDest, p: SynthPatch) = if (d == ModDest.SHAPE && (p.fm.on || p.keys.on)) "TONE" else d.name

/** Where the modulated knobs really are, frame by frame (telemetry layout: NativeEngine.synthTelemetry). Nothing here allocates. */
object ModLive {
    /** What the newest note is getting, per [ModDest]: pitch (semitones), cutoff (octaves), shape, vowel, pan, level. */
    private fun sounding(v: FloatArray, d: ModDest) = when (d) {
        ModDest.PITCH -> v[14]; ModDest.CUTOFF -> v[19]; ModDest.SHAPE -> v[15]; ModDest.VOWEL -> v[16]; ModDest.PAN -> v[17]; ModDest.LEVEL -> v[18]
    }
    /** With no note sounding: what the LFOs would do, so a ring moves the moment you assign one. */
    private fun idle(p: SynthPatch, v: FloatArray, d: ModDest): Float {
        val raw1 = if (p.lfo.depth > 0.001f) (v[0] / p.lfo.depth).coerceIn(-1f, 1f) else 0f
        var out = if (d == ModDest.LEVEL) 1f else 0f
        for (i in p.mods.indices) {
            val s = p.mods[i]
            if (s.dest != d) continue
            val x = when (s.source) { ModSource.LFO1 -> raw1; ModSource.LFO2 -> v[12]; else -> continue }
            when (d) {
                ModDest.PITCH -> out += 12f * s.depth * kotlin.math.abs(s.depth) * x
                ModDest.CUTOFF -> out += 5f * s.depth * x
                ModDest.VOWEL -> out += 2f * s.depth * x
                ModDest.LEVEL -> { val w = if (s.source == ModSource.LFO2) p.lfo2.depth else 1f; out *= 1f - kotlin.math.abs(s.depth) * 0.5f * (if (s.depth >= 0f) w - x else w + x) }
                else -> out += s.depth * x
            }
        }
        out += when {
            d == ModDest.PITCH && p.lfo.target == LfoTarget.PITCH -> 2f * v[0]
            d == ModDest.CUTOFF && p.lfo.target == LfoTarget.CUTOFF -> 4f * v[0]
            d == ModDest.SHAPE && p.lfo.target == LfoTarget.SHAPE -> 0.5f * v[0]
            else -> 0f
        }
        return out
    }

    /** True if something moves knob [i] of [page]: its ring then shows where it really is. */
    fun moves(page: SynthPage, i: Int, p: SynthPatch): Boolean {
        val d = modDestOf(page, i, p) ?: return false
        if (p.mods.any { it.source != ModSource.OFF && it.depth != 0f && it.dest == d }) return true
        return when (d) {
            ModDest.CUTOFF -> p.lfo.depth > 0f && p.lfo.target == LfoTarget.CUTOFF || kotlin.math.abs(p.filterEnvAmount) > 0.02f
            ModDest.PITCH -> p.lfo.depth > 0f && p.lfo.target == LfoTarget.PITCH
            ModDest.SHAPE -> p.lfo.depth > 0f && p.lfo.target == LfoTarget.SHAPE
            ModDest.LEVEL -> p.lfo.depth > 0f && p.lfo.target == LfoTarget.AMP
            else -> false
        }
    }

    /** Where knob [i] of [page] really is right now, 0..1. [base] is its position after the macros; [v] the telemetry. */
    fun position(page: SynthPage, i: Int, p: SynthPatch, base: Float, v: FloatArray): Float {
        val d = modDestOf(page, i, p) ?: return base
        val on = v[9] > 0f
        if (d == ModDest.CUTOFF && on) return SynthParams.nFromHz(v[8].coerceAtLeast(20f))
        val x = if (on) sounding(v, d) else idle(p, v, d)
        return when (d) {
            ModDest.CUTOFF -> base + x / LOG2_1000
            ModDest.SHAPE -> base + x
            ModDest.VOWEL, ModDest.PAN -> base + x / 2f
            ModDest.LEVEL -> base * x
            ModDest.PITCH -> base + when (page) {
                SynthPage.OSC -> x / 2f                                      // DETUNE: its whole range is two semitones
                SynthPage.VOX -> x / 48f
                else -> if (page == SynthPage.PITCH && i == 0) x / 96f else x / 72f
            }
        }.coerceIn(0f, 1f)
    }
    private const val LOG2_1000 = 9.965784f                                  // the CUTOFF knob spans 20 Hz … 20 kHz
}
