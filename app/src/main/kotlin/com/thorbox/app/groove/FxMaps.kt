// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.groove

import com.thorbox.engine.NativeEngine.Fx
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

/*
 * The punch-in FX parameter maps, mirrored from MasterFx.h so every pad can say exactly what it is
 * doing ("1/16 · REV ×0.7", "LP 820 Hz", "D#3"). Keep in step with the engine.
 */

private val DIVS = listOf("1/4", "1/8", "1/8T", "1/16", "1/16T", "1/32", "1/32T")
private val ECHO_DIVS = listOf("1/16", "1/8T", "1/8", "1/8D", "1/4", "1/4D", "1/2")
private val NOTE_NAMES = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

fun resonatorNote(x: Float) = 36f + 48f * x.coerceIn(0f, 1f)
fun looperSpeed(y: Float) = when { y >= 0.6f -> 1f + (y - 0.6f) / 0.4f; y > 0.4f -> 1f; else -> -(0.5f + 0.5f * y / 0.4f) }
fun looperDivIndex(x: Float) = (x * 7f).toInt().coerceIn(0, 6)
fun echoDivIndex(x: Float) = (x * 7f).toInt().coerceIn(0, 6)
fun slicerPattern(x: Float) = (x * 8f).toInt().coerceIn(0, 7)
/** SLICER patterns, bit i = step i open (same table as the engine). */
val SLICE_PATTERNS = intArrayOf(0xFFFF, 0x5555, 0x6DB6, 0x4925, 0x7777, 0x3333, 0x1111, 0xEDB7)
fun noteName(midi: Int) = "${NOTE_NAMES[Math.floorMod(midi, 12)]}${midi / 12 - 1}"

private fun pct(v: Float) = "${(v * 100).roundToInt()}%"
private fun hz(f: Float) = if (f >= 1000f) String.format(Locale.US, "%.1fk", f / 1000f) else "${f.roundToInt()}"

/** Name + the two axes, for the idle pad. */
data class FxInfo(val name: String, val xLabel: String, val yLabel: String)

val FX_INFO: Map<Int, FxInfo> = mapOf(
    Fx.LOOPER to FxInfo("LOOPER", "LEN", "SPEED"),
    Fx.FILTER to FxInfo("FILTER", "LP·HP", "RES"),
    Fx.TAPE_STOP to FxInfo("TAPE STOP", "STOP·SPIN", "TIME"),
    Fx.LOFI to FxInfo("LO-FI", "RATE", "BITS"),
    Fx.VINYL to FxInfo("VINYL", "WOW", "DUST"),
    Fx.SCATTER to FxInfo("SCATTER", "TYPE", "DEPTH"),
    Fx.SLICER to FxInfo("SLICER", "PTN", "DUTY"),
    Fx.REVERB to FxInfo("REVERB", "SIZE", "TONE"),
    Fx.ECHO to FxInfo("ECHO", "TIME", "FDBK"),
    Fx.ISOLATOR to FxInfo("ISOLATOR", "BAND", "CUT"),
    Fx.CASSETTE to FxInfo("CASSETTE", "AGE", "DRIVE"),
    Fx.RESONATOR to FxInfo("RESONATOR", "NOTE", "RING"),
)

/** The engine's usual sample rate: the few readouts that depend on it (LO-FI rate, REVERB tone) assume it. */
const val FX_READOUT_SR = 48000f

/** FILTER cutoff in Hz at [x] (null = the transparent centre), exactly as MasterFx.setupFilter computes it. */
fun filterCutoff(x: Float): Float? {
    val d = (x.coerceIn(0f, 1f) - 0.5f) * 2f; val a = abs(d)
    if (a * 6f < 0.1f) return null                          // the engine's mix is under 10 %: you hear it open
    return if (d > 0f) 20f * 400f.pow(a) else 20000f * (80f / 20000f).pow(a)
}
/** TAPE STOP time in seconds (80 ms … ~2 s), as the engine computes it. */
fun tapeStopSec(y: Float) = 0.08f + 1.9f * y * y
/** REVERB low-frequency decay (RT60, s): the comb feedback 0.70 … 0.97 over the combs' mean loop (29.7 ms). */
fun reverbDecaySec(x: Float): Float {
    val fb = 0.70f + 0.27f * x.coerceIn(0f, 1f)
    return -3f * 0.029666f / log10(fb)
}
/** REVERB damping corner in Hz (the in-loop one-pole), at the engine's usual rate. */
fun reverbToneHz(y: Float): Float {
    val damp = 0.55f - 0.45f * y.coerceIn(0f, 1f)
    return (-ln(damp) * FX_READOUT_SR / (2.0 * PI)).toFloat()
}
/** Tempo-synced lengths (ms) for LOOPER and ECHO at [bpm]. */
fun looperMs(x: Float, bpm: Float) = LOOP_BEATS[looperDivIndex(x)] * 60000f / bpm.coerceAtLeast(30f)
fun echoMs(x: Float, bpm: Float) = ECHO_BEATS[echoDivIndex(x)] * 60000f / bpm.coerceAtLeast(30f)
private val LOOP_BEATS = floatArrayOf(1f, 0.5f, 1f / 3f, 0.25f, 1f / 6f, 0.125f, 1f / 12f)
private val ECHO_BEATS = floatArrayOf(0.25f, 1f / 3f, 0.5f, 0.75f, 1f, 1.5f, 2f)

private fun ms(v: Float) = if (v >= 1000f) String.format(Locale.US, "%.2fs", v / 1000f) else "${v.roundToInt()}ms"
private fun sec(v: Float) = if (v >= 10f) "${v.roundToInt()}s" else String.format(Locale.US, "%.1fs", v)

/**
 * What the effect is doing at (x, y), in a few characters each side: shown on the pad while held.
 * The values are the engine's own (MasterFx.h): Hz, ms, dB, % of the range. With [bpm] > 0 the
 * tempo-synced effects also say how long their division is (the deck's wider readout uses that).
 */
fun fxReadout(id: Int, x: Float, y: Float, bpm: Float = 0f): Pair<String, String> = when (id) {
    Fx.LOOPER -> (DIVS[looperDivIndex(x)] + if (bpm > 0f) " ${ms(looperMs(x, bpm))}" else "") to looperSpeed(y).let { s ->
        if (s < 0f) String.format(Locale.US, "REV ×%.1f", -s) else String.format(Locale.US, "×%.1f", s) }
    Fx.FILTER -> {
        val fc = filterCutoff(x)
        (if (fc == null) "OPEN" else if (x > 0.5f) "HP ${hz(fc)}" else "LP ${hz(fc)}") to
            (if (y > 0.5f) "DRV ${pct((y - 0.5f) * 2f)}" else "RES ${pct(y)}")
    }
    Fx.TAPE_STOP -> (if (x >= 0.5f) "SPIN" else "STOP") to ms(tapeStopSec(y) * 1000f)
    Fx.LOFI -> "${(FX_READOUT_SR / 1000f / (1 + (x * x * 30f).toInt())).let { if (it >= 10f) it.roundToInt().toString() else String.format(Locale.US, "%.1f", it) }}k" to
        "${(16f - 12f * y).roundToInt()} BIT"
    Fx.VINYL -> String.format(Locale.US, "WOW %.1fms", 0.4f + 2.6f * x) to "DUST ${pct(y)}"
    Fx.SCATTER -> (if (x < 0.5f) "1/16" else "1/8 WILD") to pct(0.15f + 0.8f * y)
    Fx.SLICER -> "PTN ${slicerPattern(x) + 1}" to "DUTY ${pct(0.15f + 0.8f * y)}"
    Fx.REVERB -> sec(reverbDecaySec(x)) to "TONE ${hz(reverbToneHz(y))}"
    Fx.ECHO -> (ECHO_DIVS[echoDivIndex(x)] + if (bpm > 0f) " ${ms(echoMs(x, bpm))}" else "") to "FB ${pct((0.25f + 0.8f * y).coerceAtMost(1.05f))}"
    Fx.ISOLATOR -> (x * 2f).let { p -> when { p < 0.25f -> "LOW"; p < 0.75f -> "LO+MID"; p < 1.25f -> "MID"; p < 1.75f -> "MID+HI"; else -> "HIGH" } } to
        (y * 1.15f).coerceAtMost(1f).let { d ->
            if (d >= 0.999f) "−∞ dB" else "${(20f * log10((1f - d).coerceAtLeast(1e-3f))).roundToInt()} dB" }
    Fx.CASSETTE -> "AGE ${pct(x)}" to "DRIVE ${pct(y)}"
    Fx.RESONATOR -> noteName(resonatorNote(x).roundToInt()) to "RING ${pct(y)}"
    else -> "" to ""
}
