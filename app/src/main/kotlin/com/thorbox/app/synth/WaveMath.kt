// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.synth

import com.thorbox.model.Adsr
import com.thorbox.model.SynthPatch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * The maths behind the synth's pictures, pure and unit-tested. Every formula here is Synth.h's own (the numbers in
 * WaveMathTest were measured from the C++ engine), so a curve on screen is the curve you hear.
 */
object WaveMath {
    private const val TWO_PI = 2f * PI.toFloat()

    // ---------------------------------------------------------------- the filter

    /** How much the filter passes at [hz], in dB. [kind]: 0 LP12, 1 LP24, 2 HP, 3 BP, 4 NOTCH; [reso] 0..1. */
    fun filterDb(kind: Int, hz: Float, cutoff: Float, reso: Float, sr: Float = 48000f): Float {
        val fc = cutoff.coerceIn(20f, 0.45f * sr)
        val x = tan(PI.toFloat() * hz.coerceIn(1f, 0.499f * sr) / sr) / tan(PI.toFloat() * fc / sr)
        val k = 2f - 1.96f * reso.coerceIn(0f, 1f)
        val x2 = x * x
        val den = (1f - x2) * (1f - x2) + k * k * x2
        val num = when (kind) { 2 -> x2 * x2; 3 -> k * k * x2; 4 -> (1f - x2) * (1f - x2); else -> 1f }
        var p = num / den
        if (kind == 1) p /= (1f - x2) * (1f - x2) + 1.414f * 1.414f * x2      // the second stage
        return 10f * log10(max(p, 1e-12f))
    }

    /** Where the filter stands for a note: the knob, moved by the envelope at [env] (0..1) and by KEY TRK. */
    fun cutoffAt(p: SynthPatch, note: Int, env: Float, vel: Float = 0.85f): Float =
        (p.cutoffHz * 2f.pow(p.filterEnvAmount * 5f * env * (0.6f + 0.4f * vel) + p.keyTracking * (note - 60) / 12f)).coerceIn(20f, 20000f)

    /** A frequency's place on the 20 Hz to 20 kHz axis, 0..1. */
    fun freqX(hz: Float) = ln(max(hz, 1f) / 20f) / ln(1000f)
    fun xFreq(x: Float) = 20f * 1000f.pow(x)

    fun noteHz(note: Float) = 440f * 2f.pow((note - 69f) / 12f)
    private val NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
    /** "C3" for 48, as the keys deck names them. */
    fun noteName(note: Int) = NAMES[((note % 12) + 12) % 12] + (floor(note / 12f).toInt() - 1)

    // ---------------------------------------------------------------- envelopes and the LFO

    /** The attack's level [ms] in: it aims past the top, so it bows upward and lands in exactly [attackMs]. */
    fun attackLevel(ms: Float, attackMs: Float): Float =
        min(1f, 1.25f * (1f - exp(-ms / tau(attackMs * 2.486f))))
    /** A decay or release [ms] in, falling from [from] to [to]: 98 % of the way after [timeMs]. */
    fun fallLevel(ms: Float, timeMs: Float, from: Float, to: Float): Float = to + (from - to) * exp(-ms / tau(timeMs))
    private fun tau(ms: Float) = max(0.5f, ms) / 4f

    /** The four stages' shares of the picture's width (log time, so 2 ms and 4 s both show), out of 1. */
    fun envSpans(e: Adsr, out: FloatArray) {
        fun s(ms: Float) = 0.08f + 0.24f * (log10(1f + ms) / 4f)
        out[0] = s(e.attackMs); out[1] = s(e.decayMs); out[2] = 0.16f; out[3] = s(e.releaseMs)
        val sum = out[0] + out[1] + out[2] + out[3]
        for (i in 0..3) out[i] /= sum
    }
    /** The envelope's level at [x] (0..1) of that picture. [spans] from [envSpans]. */
    fun envAt(e: Adsr, spans: FloatArray, x: Float): Float {
        var t = x
        if (t < spans[0]) return attackLevel(t / spans[0] * e.attackMs, e.attackMs)
        t -= spans[0]
        // the falls are drawn a little past their knob time's 98 %, so they visibly land
        if (t < spans[1]) return fallLevel(t / spans[1] * e.decayMs, e.decayMs, 1f, e.sustain)
        t -= spans[1]
        if (t < spans[2]) return e.sustain
        return fallLevel((t - spans[2]) / spans[3] * e.releaseMs, e.releaseMs, e.sustain, 0f)
    }
    /** Where a sounding note is on that picture, 0..1: [stage] and seconds into it, as the engine reports them. */
    fun envX(e: Adsr, spans: FloatArray, stage: Int, sec: Float): Float {
        val ms = sec * 1000f
        fun part(len: Float) = (ms / max(len, 1f)).coerceIn(0f, 1f)
        return when (stage) {
            1 -> spans[0] * part(e.attackMs)
            2 -> spans[0] + spans[1] * part(e.decayMs)
            3 -> spans[0] + spans[1] + spans[2] * (1f - exp(-sec / 1.5f))      // walks the plateau, slower and slower
            else -> spans[0] + spans[1] + spans[2] + spans[3] * part(e.releaseMs)
        }
    }

    /** The LFO's shape at [t] turns (any value). Sample and hold draws a fixed run of steps. */
    fun lfo(shape: Int, t: Float): Float {
        val f = t - floor(t)
        return when (shape) {
            0 -> sin(TWO_PI * f)
            1 -> 1f - 4f * abs(f - 0.5f)
            2 -> 2f * f - 1f
            3 -> if (f < 0.5f) 1f else -1f
            else -> { val h = floor(t).toInt() * 374761393 + 668265263; (((h xor (h ushr 13)) * 1274126177) ushr 16 and 0xFFFF) / 32767.5f - 1f }
        }
    }
    /** How long a stretch the LFO's picture covers: one beat when it's quick, a bar when it's slow. */
    fun lfoBeats(rateHz: Float, bpm: Float) = if (rateHz * 60f / bpm >= 2.5f) 1 else 4

    /** The engine's clip: what DRIVE pushes the sound into, level made up (Synth.h drive / driveComp). */
    fun drive(x: Float, amount: Float): Float {
        val c = (x * 1.2f * 2f.pow(amount * 4f)).coerceIn(-3f, 3f)
        return c * (27f + c * c) / (27f + 9f * c * c) / (1f + 1.6f * amount)
    }
    /** UNISON voice [k] of [n]: its detune in cents and its place, −1 left .. 1 right. */
    fun unisonCents(k: Int, n: Int, spread: Float) = if (n <= 1) 0f else (k / (n - 1f) * 2f - 1f) * (6f + 24f * spread)
    fun unisonPan(k: Int, n: Int, spread: Float) = if (n <= 1) 0f else (k / (n - 1f) * 2f - 1f) * spread
    /** TAPE: how far WOW and FLUTTER can pull a note, in cents. */
    fun wowCents(wow: Float) = wow * (6f + 30f * wow)
    fun flutterCents(f: Float) = f * 8f
    /** TAPE: the pitch of one note's drift at [t] seconds, in cents. Voices share half of it and wander the rest alone. */
    fun driftCents(wow: Float, flutter: Float, voice: Int, t: Float): Float {
        val w = wowCents(wow); val f = flutterCents(flutter)
        val a = voice * 0.37f; val rate = 0.8f + 0.2f * voice
        return 0.5f * w * sin(TWO_PI * 0.42f * t) + 0.6f * f * sin(TWO_PI * 7.1f * t) +
            w * (0.32f * sin(TWO_PI * (0.61f * rate * t + a)) + 0.18f * sin(TWO_PI * (1.37f * rate * t + a * 2f))) +
            0.4f * f * sin(TWO_PI * ((5.3f + 2f * rate) * t + a))
    }

    /** TONEWHEEL: the nine drawbars TONE pulls out (0..1 each): jazz, gospel, rock, all of them. */
    fun drawbar(tone: Float, i: Int): Float {
        val x = tone.coerceIn(0f, 1f) * 3f; val a = min(2, x.toInt()); val f = x - a
        return (REG[a][i] * (1f - f) + REG[a + 1][i] * f) / 8f
    }
    private val REG = arrayOf(intArrayOf(8, 8, 8, 0, 0, 0, 0, 0, 0), intArrayOf(8, 8, 8, 6, 0, 0, 0, 0, 4),
        intArrayOf(8, 8, 8, 8, 4, 4, 0, 0, 6), intArrayOf(8, 8, 8, 8, 8, 8, 8, 8, 8))

    // ---------------------------------------------------------------- level

    /** A peak as a share of the picture's height: −48 dB and under is half (always worth looking at), −9 dB (a loud single note) fills it. */
    fun levelHeight(peak: Float): Float = ((20f * log10(max(peak, 1e-6f)) + 48f) / 39f).coerceIn(0f, 1f) * 0.5f + 0.5f
}

/**
 * The harmonics of one picture of the wave. The picture is a whole number of cycles, so a plain FFT of it (no window)
 * puts each harmonic exactly on one bin: bin b is at pitch × b / cycles. Allocates nothing after construction.
 */
class Harmonics(private val n: Int = 1024) {
    /** Amplitude per bin, 0 until n / 2. */
    val amp = FloatArray(n / 2)
    private val re = FloatArray(n); private val im = FloatArray(n)
    private val cosT = FloatArray(n / 2) { cos(2.0 * PI * it / n).toFloat() }
    private val sinT = FloatArray(n / 2) { -sin(2.0 * PI * it / n).toFloat() }

    fun analyze(wave: FloatArray) {
        var j = 0
        for (i in 0 until n) {                                  // bit-reversed copy
            re[j] = wave[i]; im[j] = 0f
            var bit = n shr 1
            while (bit != 0 && j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j or bit
        }
        var len = 2
        while (len <= n) {
            val half = len / 2; val step = n / len
            var i = 0
            while (i < n) {
                for (k in 0 until half) {
                    val c = cosT[k * step]; val s = sinT[k * step]; val a = i + k; val b = a + half
                    val xr = re[b] * c - im[b] * s; val xi = re[b] * s + im[b] * c
                    re[b] = re[a] - xr; im[b] = im[a] - xi; re[a] += xr; im[a] += xi
                }
                i += len
            }
            len = len shl 1
        }
        for (b in amp.indices) amp[b] = 2f * sqrt(re[b] * re[b] + im[b] * im[b]) / n
        amp[0] = 0f
    }
}

/** What part of the sound a knob works on: the part of the picture that lights up while it turns. */
enum class WavePart { NONE, SOURCE, FILTER, LEVEL, MOTION, SOUND }

/** The difference between two patches, as the display tells it. */
object WaveChange {
    fun part(id: Int): WavePart = when (id) {
        SynthId.OSC1_SHAPE, SynthId.OSC2_SHAPE, SynthId.OSC2_DETUNE, SynthId.OSC_MIX, SynthId.OSC1_OCT, SynthId.OSC2_OCT,
        SynthId.NOISE, SynthId.SUB, SynthId.FM_ALGO, SynthId.FM_RATIO_A, SynthId.FM_RATIO_B, SynthId.FM_INDEX, SynthId.FM_FEEDBACK,
        SynthId.FM_DECAY, SynthId.FM_SUSTAIN, SynthId.KEYS_MODEL, SynthId.KEYS_TONE, SynthId.KEYS_BARK, SynthId.KEYS_DECAY,
        SynthId.VOX_LEVEL, SynthId.VOX_VOWEL, SynthId.VOX_OCT -> WavePart.SOURCE
        SynthId.CUTOFF, SynthId.RESO, SynthId.FENV_AMT, SynthId.KEYTRACK, SynthId.FILTER_TYPE, SynthId.DRIVE,
        SynthId.FENV_A, SynthId.FENV_D, SynthId.FENV_S, SynthId.FENV_R -> WavePart.FILTER
        SynthId.AMP_A, SynthId.AMP_D, SynthId.AMP_S, SynthId.AMP_R, SynthId.GAIN -> WavePart.LEVEL
        SynthId.LFO_RATE, SynthId.LFO_DEPTH, SynthId.LFO_SHAPE, SynthId.LFO_TARGET, SynthId.PENV_AMT, SynthId.PENV_DECAY, SynthId.GLIDE,
        SynthId.MONO, SynthId.UNISON, SynthId.SPREAD, SynthId.CHORUS, SynthId.KEYS_TREM, SynthId.KEYS_TREM_HZ, SynthId.WOW, SynthId.FLUTTER,
        SynthId.VOX_VIBRATO -> WavePart.MOTION
        SynthId.ENGINE -> WavePart.SOUND
        else -> WavePart.MOTION                                 // anything newer moves the sound (LFOs, routings)
    }

    /** From the engine values of the old patch and the new one: which part changed ([WavePart.SOUND]: a different sound). */
    fun between(old: FloatArray, new: FloatArray): WavePart {
        var found = WavePart.NONE
        for (id in new.indices) if (old[id] != new[id]) {
            val p = part(id)
            if (found == WavePart.NONE) found = p else if (found != p) return WavePart.SOUND
        }
        return found
    }

    /** The one knob that moved between two patches, as "CUTOFF" to "1.2k"; null when none or several did. */
    fun knob(old: SynthPatch, new: SynthPatch): Pair<String, String>? {
        if (old.name.removeSuffix("*") != new.name.removeSuffix("*") || old.fm.on != new.fm.on || old.keys.on != new.keys.on) return null
        var hit: Knob? = null
        for (page in SynthPage.entries) for (k in SynthParams.knobs(page, new)) if (k.get(old) != k.get(new)) {
            val h = hit
            // some knobs sit on two pages (DRIVE; NOISE is TAPE's HISS): the same value is the same knob
            if (h == null) hit = k else if (h.get(new) != k.get(new) || h.get(old) != k.get(old)) return null
        }
        return hit?.let { it.label to it.format(new) }
    }
}
