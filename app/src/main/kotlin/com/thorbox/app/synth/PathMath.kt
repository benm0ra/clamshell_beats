// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.synth

import com.thorbox.model.Adsr
import com.thorbox.model.SynthPatch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** The shapes of the signal path (ui/SignalPath.kt): each stage as a height, about −1..1, over [u] 0..1. Pure, and nothing allocates. */
object PathMath {
    private const val TAU = 2f * PI.toFloat()

    /** 0 at both ends of a stage and 1 inside, so every picture ties into the line on either side. */
    fun window(u: Float): Float { val e = minOf(u, 1f - u) / 0.16f; val t = e.coerceIn(0f, 1f); return t * t * (3f - 2f * t) }

    /** A soft bump that runs along the line about twice a second. */
    fun pulse(x: Float, t: Float): Float { val s = sin(TAU * (x * 1.2f - t * 1.6f)); return if (s > 0f) s * s else 0f }

    /** SOURCE: two and a bit cycles of what the engine makes. */
    fun source(p: SynthPatch, u: Float): Float {
        val ph = u * 2.5f
        val raw = when {
            p.keys.on -> {                                                 // a struck note: bright at first, then round
                val ring = 1f - 0.55f * u
                (sin(TAU * ph) + (0.2f + 0.5f * p.keys.tone) * (1f - u) * sin(TAU * ph * (if (p.keys.model == 2) 2f else 4f))) * ring * 0.7f
            }
            p.fm.on -> sin(TAU * ph + (0.6f + 5f * p.fm.tone) * sin(TAU * ph * FM_RATIOS[p.fm.ratioA.coerceIn(0, FM_RATIOS.size - 1)].coerceAtMost(4f)) * (1f - 0.5f * u))
            else -> {
                val a = SynthParams.shapeSample(p.osc1.shape, ph - ph.toInt())
                val b = (ph * (1f + p.osc2.detuneCents * 0.004f)).let { SynthParams.shapeSample(p.osc2.shape, it - kotlin.math.floor(it)) }
                a * (1f - 0.7f * p.oscMix) + b * 0.7f * p.oscMix
            }
        }
        val voice = (sin(TAU * ph) + 0.5f * sin(2f * TAU * ph) + 0.35f * sin(3f * TAU * ph)) * 0.55f
        return (raw * (1f - p.vox.level) + voice * p.vox.level).coerceIn(-1f, 1f)
    }

    /** FILTER: its response over 20 Hz .. 20 kHz, −36 dB at the bottom, 0 dB a little above the middle. */
    fun filter(kind: Int, reso: Float, cutoffHz: Float, u: Float): Float {
        val f = 20f * 1000f.pow(((u - 0.12f) / 0.76f).coerceIn(0f, 1f)) / max(20f, cutoffHz)
        val k = 2f - 1.96f * reso.coerceIn(0f, 1f)
        val re = 1f - f * f; val d = max(1e-4f, sqrt(re * re + k * k * f * f))
        val mag = when (kind) {
            1 -> 1f / d / max(1e-4f, sqrt(re * re + 2f * f * f))
            2 -> f * f / d
            3 -> k * f / d
            4 -> abs(re) / d
            else -> 1f / d
        }
        val db = 20f * log10(max(1e-4f, mag))
        return (0.35f + db / 26f).coerceIn(-1f, 1f)
    }

    // the envelope's corners along u: attack, decay, a stretch of sustain, release (longer times get more room)
    private fun xA(e: Adsr) = 0.1f + 0.04f + 0.18f * SynthParams.nFromMs(e.attackMs)
    private fun xD(e: Adsr) = xA(e) + 0.05f + 0.2f * SynthParams.nFromMs(e.decayMs)
    private fun xS(e: Adsr) = xD(e) + 0.1f
    private fun xR(e: Adsr) = (xS(e) + 0.05f + 0.2f * SynthParams.nFromMs(e.releaseMs)).coerceAtMost(0.96f)

    /** AMP: the volume envelope, 0..1. */
    fun env(e: Adsr, u: Float): Float {
        val a = xA(e); val d = xD(e); val s = xS(e); val r = xR(e)
        return when {
            u <= 0.1f || u >= r -> 0f
            u < a -> (u - 0.1f) / (a - 0.1f)
            u < d -> { val t = 1f - (u - a) / (d - a); e.sustain + (1f - e.sustain) * t * t }
            u < s -> e.sustain
            else -> { val t = 1f - (u - s) / (r - s); e.sustain * t * t }
        }
    }
    /** Where on that curve a note at [level] in engine [stage] (1 A, 2 D, 3 S, 4 R) is. */
    fun envAt(e: Adsr, stage: Int, level: Float): Float = when (stage) {
        1 -> 0.1f + (xA(e) - 0.1f) * level
        2 -> xA(e) + (xD(e) - xA(e)) * (1f - sqrt(((level - e.sustain) / max(0.01f, 1f - e.sustain)).coerceIn(0f, 1f)))
        3 -> (xD(e) + xS(e)) / 2f
        else -> xS(e) + (xR(e) - xS(e)) * (1f - sqrt((level / max(0.01f, e.sustain)).coerceIn(0f, 1f)))
    }.coerceIn(0f, 1f)

    private fun wave(shape: Int, ph: Float): Float {
        val t = ph - kotlin.math.floor(ph)
        return when (shape) { 0 -> sin(TAU * t); 1 -> 1f - 4f * abs(t - 0.5f); 2 -> 2f * t - 1f; 3 -> if (t < 0.5f) 1f else -1f
            else -> { val h = (kotlin.math.floor(ph).toInt() * 374761393) xor 668265263; (((h ushr 8) and 255) / 127.5f) - 1f } }
    }
    /** MOTION: the LFOs that move this sound, sweeping at their real phase; a flat line when nothing does. */
    fun motion(p: SynthPatch, u: Float, phase1: Float, phase2: Float): Float {
        var d1 = p.lfo.depth; var d2 = 0f
        for (i in p.mods.indices) { val m = p.mods[i]
            if (m.source == com.thorbox.model.ModSource.LFO1) d1 = max(d1, abs(m.depth))
            if (m.source == com.thorbox.model.ModSource.LFO2) d2 = max(d2, abs(m.depth) * p.lfo2.depth) }
        val a = if (d1 > 0.001f) (0.25f + 0.75f * d1) * wave(p.lfo.shape.ordinal, u * 1.5f + phase1) else 0f
        val b = if (d2 > 0.001f) (0.25f + 0.75f * d2) * wave(p.lfo2.shape.ordinal, u * 3f + phase2) else 0f
        return if (d1 > 0.001f && d2 > 0.001f) 0.6f * a + 0.4f * b else a + b
    }

    /** SPACE: how wide the sound is, 0..1. */
    fun width(p: SynthPatch): Float {
        val stack = if (p.voice.unison > 1) p.voice.spread else 0f
        val pan = p.mods.any { it.source != com.thorbox.model.ModSource.OFF && it.dest == com.thorbox.model.ModDest.PAN && it.depth != 0f }
        return maxOf(stack, p.voice.chorus * 0.9f, if (p.keys.on && p.keys.model != 1) p.keys.trem * 0.7f else 0f, if (pan) 0.5f else 0f).coerceIn(0f, 1f)
    }
    /** The line opening into two: together where it comes in, all the way apart by the end. */
    fun opening(u: Float): Float { val t = ((u - 0.1f) / 0.6f).coerceIn(0f, 1f); return t * t * (3f - 2f * t) }
}
