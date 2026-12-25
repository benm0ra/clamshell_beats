// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import com.thorbox.app.synth.FM_RATIOS
import com.thorbox.app.synth.SynthParams
import com.thorbox.app.synth.WaveMath
import com.thorbox.app.ui.phosphor.DotSink
import com.thorbox.app.ui.phosphor.blob
import com.thorbox.app.ui.phosphor.dotsAcross
import com.thorbox.app.ui.phosphor.dotsDown
import com.thorbox.app.ui.phosphor.hash01
import com.thorbox.app.ui.phosphor.trace
import com.thorbox.app.ui.phosphor.vrun
import com.thorbox.model.Adsr
import com.thorbox.model.SynthPatch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * One picture per synth page, as pure functions onto a dot grid (SynthViz.kt puts them on screen with their words).
 * Each has a single thing to read, drawn thick, with the live note riding on it. All the curves are the engine's
 * (WaveMath), so what you see is what the knob does. [on] is how loud the newest note is, 0 when nothing sounds.
 */

private const val DEEP = 2          // ice slots: at rest,
private const val MID = 4           // the picture,
private const val BRIGHT = 6        // its key point,
private const val TWO_PI = 2f * PI.toFloat()
private val DotSink.bold get() = max(1.4f, rows / 15f)

/** OSC (analog): both oscillators, one above the other, each as tall as MIX makes it; [drift] slides the second one along. */
fun DotSink.paintOsc(p: SynthPatch, drift: Float) {
    val low = min(p.osc1.octave, p.osc2.octave)
    val a = cos(p.oscMix * PI.toFloat() / 2f); val b = sin(p.oscMix * PI.toFloat() / 2f)
    val h = rows * 0.215f
    fun turns(oct: Int) = 1.5f * 2f.pow(min(3, oct - low))
    val y1 = rows * 0.25f; val y2 = rows * 0.75f
    dotsAcross(y1.roundToInt(), 0, cols - 1, 0.4f, IceSlot.GREY); dotsAcross(y2.roundToInt(), 0, cols - 1, 0.4f, IceSlot.GREY)
    val n1 = turns(p.osc1.octave); val n2 = turns(p.osc2.octave)
    if (a > 0.02f) trace(0, cols - 1, bold, 0.45f + 0.55f * a, { MID }) { c -> y1 - h * a * SynthParams.shapeSample(p.osc1.shape, frac(c * n1 / cols)) }
    if (b > 0.02f) trace(0, cols - 1, bold, 0.45f + 0.55f * b, { BRIGHT }) { c -> y2 - h * b * SynthParams.shapeSample(p.osc2.shape, frac(c * n2 / cols + drift)) }
}

/** OSC (FM): who bends whom. Each operator is a cell with its own wave; dots run along the wires at the depth TONE gives them. */
fun DotSink.paintFm(p: SynthPatch, t: Float) {
    val depth = p.fm.tone.pow(0.6f)
    val cw = cols * 0.26f; val full = rows * 0.36f; val half = rows * 0.18f
    val ra = FM_RATIOS[p.fm.ratioA.coerceIn(0, 11)]; val rb = FM_RATIOS[p.fm.ratioB.coerceIn(0, 11)]
    fun op(x: Float, y: Float, h: Float, ratio: Float, level: Float, slot: Int) {
        val c0 = (x * (cols - 1)).roundToInt(); val c1 = min(cols - 1, (c0 + cw).toInt())
        val turns = min(ratio, cw / 5f)                        // more than that is a blur at this size
        trace(c0, c1, max(1.2f, bold * 0.75f), 0.55f + 0.45f * level, { slot }) { c -> y * (rows - 1) - h * (0.18f + 0.82f * level) * sin(TWO_PI * turns * (c - c0) / (c1 - c0 + 1f)) }
    }
    fun wire(x0: Float, y0: Float, x1: Float, y1: Float) {
        val n = (abs(x1 - x0) * cols / 2f).toInt().coerceAtLeast(2)
        for (i in 0..n) { val f = i / n.toFloat(); val run = if (frac(f * 1.5f - t * 1.2f) < 0.3f) 1f else 0.6f
            lift(((x0 + (x1 - x0) * f) * (cols - 1)).roundToInt(), ((y0 + (y1 - y0) * f) * (rows - 1)).roundToInt(), run * (0.35f + 0.65f * depth), if (run == 1f) BRIGHT else DEEP + 1) }
    }
    when (p.fm.algo) {
        0 -> { op(0f, 0.5f, full, rb, depth * 0.6f, DEEP + 1); wire(0.28f, 0.5f, 0.35f, 0.5f); op(0.37f, 0.5f, full, ra, depth, MID); wire(0.65f, 0.5f, 0.72f, 0.5f); op(0.74f, 0.5f, full, 1f, 1f, BRIGHT) }
        1 -> { op(0f, 0.25f, half, ra, depth, MID); op(0f, 0.75f, half, rb, depth * 0.7f, DEEP + 1); wire(0.29f, 0.25f, 0.69f, 0.46f); wire(0.29f, 0.75f, 0.69f, 0.54f); op(0.74f, 0.5f, full, 1f, 1f, BRIGHT) }
        else -> { op(0f, 0.25f, half, ra, depth, MID); wire(0.29f, 0.25f, 0.69f, 0.25f); op(0.74f, 0.25f, half, 1f, 1f, BRIGHT); op(0.74f, 0.75f, half, rb, 0.62f, BRIGHT - 1) }
    }
}

/** KEYS, the organ: its nine drawbars, as far out as TONE pulls them. */
fun DotSink.paintDrawbars(tone: Float, on: Float) {
    val slot = cols / 9f
    val w = max(1, (slot * 0.55f).toInt())
    for (i in 0 until 9) {
        val v = WaveMath.drawbar(tone, i); val x0 = (slot * i + (slot - w) / 2f).roundToInt(); val y = ((rows - 1) * (0.04f + 0.92f * v)).roundToInt()
        for (c in x0 until x0 + w) {
            dotsDown(c, 0, rows - 1, 0.3f, IceSlot.GREY, 2)
            for (r in 0..y) lift(c, r, 0.55f + 0.45f * on * v, IceSlot.of(0.2f + 0.6f * r / rows))
            lift(c, y, 1f, BRIGHT + 1)
        }
    }
}

/** KEYS, tine and reed: how the held note rings down, with the hammer's bell on its attack. [x] of the last hit, −1 for none. */
fun DotSink.paintRing(tone: Float, ringSec: Float, bellSec: Float, spanSec: Float, x: Float) {
    val base = rows - 1f; val h = rows * 0.92f
    val bell = 0.25f + 0.6f * tone
    fun body(c: Int) = exp(-(c / (cols - 1f)) * spanSec / ringSec)
    fun ping(c: Int) = bell * exp(-(c / (cols - 1f)) * spanSec / bellSec)
    for (c in 0 until cols) vrun(c, base, base - h * body(c), 0f, 0.26f, DEEP + 1)
    trace(0, cols - 1, bold, 0.9f, { MID }) { c -> base - h * body(c) }
    trace(0, cols - 1, bold * 0.7f, 0.9f, { BRIGHT }) { c -> base - h * ping(c) }
    if (x in 0f..1f) { val c = (x * (cols - 1)).roundToInt(); blob(c.toFloat(), base - h * body(c), bold * 1.1f, 1f, IceSlot.HOT) }
}

/** FILTER: what gets through. The knob's own curve is the outline, the lit one is where the envelope and LFO have it now. */
fun DotSink.paintFilter(kind: Int, reso: Float, base: Float, now: Float, peak: Float, on: Float) {
    val foot = rows - 1f; val zero = rows * 0.30f; val perDb = (foot - zero) / 42f
    fun y(db: Float) = (zero - db * perDb).coerceIn(0f, foot + 3f)
    fun f(c: Int) = WaveMath.xFreq(c / (cols - 1f))
    fun col(hz: Float) = (WaveMath.freqX(hz) * (cols - 1)).roundToInt().coerceIn(0, cols - 1)
    dotsAcross(zero.roundToInt(), 0, cols - 1, 0.45f, IceSlot.GREY, 4)
    for (hz in DECADES) dotsDown(col(hz), 0, rows - 1, 0.45f, IceSlot.GREY)
    for (c in 0 until cols) { val yy = y(WaveMath.filterDb(kind, f(c), now, reso)); if (yy < foot) vrun(c, foot, yy, 0f, 0.24f + 0.2f * on, DEEP + 1) }
    if (abs(WaveMath.freqX(now) - WaveMath.freqX(base)) > 0.01f) trace(0, cols - 1, 1f, 0.75f, { DEEP + 1 }) { c -> y(WaveMath.filterDb(kind, f(c), base, reso)) }
    trace(0, cols - 1, bold, 1f, { BRIGHT }) { c -> y(WaveMath.filterDb(kind, f(c), now, reso)) }
    // how far the envelope throws it, along the top
    val a = col(base); val b = col(peak)
    if (abs(a - b) > 1) { dotsAcross(1, min(a, b), max(a, b), 1f, MID, 2); blob(b.toFloat(), 1.2f, bold * 0.7f, 1f, BRIGHT) }
    blob(col(now).toFloat(), y(WaveMath.filterDb(kind, now, now, reso)).coerceIn(bold, foot), bold * 1.15f, 1f, IceSlot.HOT)
}
private val DECADES = floatArrayOf(100f, 1000f, 10000f)

/** AMP / F·ENV: the envelope's real curve; the sounding note is the ball, at its true level. [stage] 0 = none. */
fun DotSink.paintEnv(e: Adsr, spans: FloatArray, stage: Int, sec: Float, level: Float) {
    val base = rows - 1f; val h = rows * 0.90f
    fun x(c: Int) = c / (cols - 1f)
    var at = 0f
    for (i in 0 until 3) { at += spans[i]; dotsDown((at * (cols - 1)).roundToInt(), 0, rows - 1, 0.5f, IceSlot.GREY) }
    val here = if (stage != 0) WaveMath.envX(e, spans, stage, sec) else -1f
    for (c in 0 until cols) vrun(c, base, base - h * WaveMath.envAt(e, spans, x(c)), 0f, if (x(c) <= here) 0.55f else 0.24f, DEEP + 1)
    trace(0, cols - 1, bold, 1f, { c -> val f = x(c); if (f < spans[0]) BRIGHT else if (f < spans[0] + spans[1]) BRIGHT - 1 else if (f < 1f - spans[3]) MID else DEEP + 1 }) { c -> base - h * WaveMath.envAt(e, spans, x(c)) }
    if (here >= 0f) {
        val c = here * (cols - 1); val y = base - h * level.coerceIn(0f, 1f)
        dotsDown(c.roundToInt(), y.roundToInt(), rows - 1, 0.8f, BRIGHT, 2)
        blob(c, y, bold * 1.4f, 1f, IceSlot.HOT)
    }
}

/** LFO: its wave over [beats] beats, as tall as DEPTH. [ball] is where it is now, in turns from the left (−1: at rest). */
fun DotSink.paintLfo(shape: Int, depth: Float, turns: Float, beats: Int, ball: Float) {
    val mid = (rows - 1) / 2f; val h = mid - bold / 2f - 0.5f
    for (k in 0..4) dotsDown((k / 4f * (cols - 1)).roundToInt(), 0, rows - 1, if (beats == 1 && k in 1..3) 0.3f else 0.6f, IceSlot.GREY)
    dotsAcross(mid.roundToInt(), 0, cols - 1, 0.5f, IceSlot.GREY)
    val d = max(depth, 0.02f)
    // quicker than the dots can follow: draw the band it sweeps
    if (turns * 5f > cols) { for (c in 0 until cols) vrun(c, mid - h * d, mid + h * d, 0f, if (c % 2 == 0) 0.7f else 0.35f, MID); return }
    for (c in 0 until cols) vrun(c, mid, mid - h * d * WaveMath.lfo(shape, c / (cols - 1f) * turns), 0f, 0.3f, DEEP + 1)
    trace(0, cols - 1, bold, 1f, { MID + 1 }) { c -> mid - h * d * WaveMath.lfo(shape, c / (cols - 1f) * turns) }
    if (ball >= 0f && ball <= turns) blob(ball / turns * (cols - 1), mid - h * d * WaveMath.lfo(shape, ball), bold * 1.4f, 1f, IceSlot.HOT)
}

/** PITCH: where the note starts and how it falls home, over a ladder of semitones; both oscillators' octaves on the right. */
fun DotSink.paintPitch(semis: Float, decayMs: Float, spanMs: Float, oct1: Int, oct2: Int, atMs: Float) {
    val edge = (cols * 0.76f).toInt()
    val reach = max(12f, abs(semis))
    val home = if (semis >= 0f) rows * 0.90f else rows * 0.10f; val per = rows * 0.80f / reach
    for (o in 0..(reach / 12f).toInt()) { val y = home - (if (semis >= 0f) o * 12f else -o * 12f) * per; dotsAcross(y.roundToInt(), 0, edge, if (o == 0) 0.8f else 0.5f, IceSlot.GREY, if (o == 0) 2 else 3) }
    fun y(ms: Float) = home - semis * exp(-4f * ms / max(1f, decayMs)) * per
    for (c in 0..edge) vrun(c, home, y(spanMs * c / edge), 0f, 0.28f, DEEP + 1)
    trace(0, edge, bold, 1f, { MID + 1 }) { c -> y(spanMs * c / edge) }
    if (atMs in 0f..spanMs) blob(atMs / spanMs * edge, y(atMs), bold * 1.4f, 1f, IceSlot.HOT)
    ladder((cols * 0.82f).toInt(), (cols * 0.89f).toInt(), oct1, 3, MID); ladder((cols * 0.92f).toInt(), cols - 1, oct2, 3, BRIGHT)
}
/** Octave rungs, −[reach] at the bottom; the one in use is thick and lit. */
private fun DotSink.ladder(c0: Int, c1: Int, oct: Int, reach: Int, slot: Int) {
    for (o in -reach..reach) {
        val y = (0.5f - o / (2f * reach + 1f)) * (rows - 1)
        if (o == oct) for (c in c0..c1) vrun(c, y, y, bold * 1.2f, 1f, slot) else dotsAcross(y.roundToInt(), c0, c1, 0.6f, IceSlot.GREY, 2)
    }
}

/** TONE (FM): how bright the note starts and how that fades to what HOLD keeps. */
fun DotSink.paintTone(tone: Float, hold: Float, decayMs: Float, spanMs: Float, atMs: Float) {
    val base = rows - 1f; val h = rows * 0.92f * tone.pow(0.6f)
    fun v(ms: Float) = WaveMath.fallLevel(ms, decayMs, 1f, hold)
    dotsAcross((base - h * hold).roundToInt(), 0, cols - 1, 0.7f, IceSlot.GREY)
    for (c in 0 until cols) { val k = v(spanMs * c / (cols - 1f)); vrun(c, base, base - h * k, 0f, 0.2f + 0.35f * k, IceSlot.of(0.2f + 0.6f * k)) }
    trace(0, cols - 1, bold, 1f, { c -> IceSlot.of(0.35f + 0.55f * v(spanMs * c / (cols - 1f))) }) { c -> base - h * v(spanMs * c / (cols - 1f)) }
    if (atMs in 0f..spanMs) blob(atMs / spanMs * (cols - 1), base - h * v(atMs), bold * 1.4f, 1f, IceSlot.HOT)
}

/** TREM (KEYS): the level of the left and the right side over one second. The tine and the rotor swing against each other. */
fun DotSink.paintTrem(model: Int, depth: Float, hz: Float, scroll: Float) {
    fun lane(y0: Float, h: Float, sign: Float, slot: Int) {
        val deep = when (model) { 0 -> depth; 1 -> 0.6f * depth; else -> 0.35f * depth }
        val base = y0 + h
        fun lv(c: Int) = 1f - deep * (0.5f + 0.5f * sign * sin(TWO_PI * (hz * c / (cols - 1f) + scroll)))
        for (c in 0 until cols) vrun(c, base, base - h * lv(c), 0f, 0.28f, DEEP + 1)
        trace(0, cols - 1, bold * 0.9f, 1f, { slot }) { c -> base - h * lv(c) }
    }
    val h = rows * 0.42f
    if (model == 1) lane(rows * 0.08f, rows * 0.84f, 1f, MID + 1) else { lane(rows * 0.04f, h, 1f, MID); lane(rows * 0.54f, h, -1f, BRIGHT) }
}

/** VOICE: GLIDE (top left), how many voices (top right), DRIVE on a sine (bottom left), NOISE (bottom right). */
fun DotSink.paintVoice(p: SynthPatch, voices: Int, on: Float, t: Float) {
    val cx = cols / 2; val cy = rows / 2
    dotsDown(cx, 0, rows - 1, 0.45f, IceSlot.GREY); dotsAcross(cy, 0, cols - 1, 0.45f, IceSlot.GREY)
    val w = cx - 3; val thin = max(1.3f, bold * 0.8f)
    // glide: the way from one key to the next, half a second across
    val g = p.voice.glideMs
    trace(0, w, thin, 1f, { MID }) { c -> val ms = (c / (w + 0f) - 0.25f) * 667f
        val k = if (ms < 0f) 0f else if (g <= 0f) 1f else 1f - exp(-4f * ms / g); rows * (0.38f - 0.28f * k) }
    // voices: one big light, or sixteen
    val vx0 = cx + 4; val vw = cols - 1 - vx0
    if (p.voice.mono) blob(vx0 + vw / 2f, rows * 0.23f, rows * 0.17f, 0.45f + 0.55f * on, BRIGHT)
    else for (i in 0 until 16) blob(vx0 + vw * ((i % 8) + 0.5f) / 8f, rows * (if (i < 8) 0.13f else 0.33f), min(vw / 22f, rows / 20f), if (i < voices) 1f else 0.5f, if (i < voices) BRIGHT else IceSlot.GREY)
    // drive: the sine it was, the shape it is
    val my = rows * 0.77f; val mh = rows * 0.19f
    trace(0, w, 1f, 0.6f, { DEEP }) { c -> my - mh * 0.8f * sin(TWO_PI * 2f * c / (w + 1f)) }
    trace(0, w, thin, 1f, { MID + 1 }) { c -> my - mh * WaveMath.drive(sin(TWO_PI * 2f * c / (w + 1f)), p.voice.drive) * (1f + 1.6f * p.voice.drive) }
    grains(cx + 3, cy + 2, cols - 1, rows - 1, p.voice.noise, t)
}
/** Static: more grains, and brighter, with more of it. */
private fun DotSink.grains(c0: Int, r0: Int, c1: Int, r1: Int, amount: Float, t: Float) {
    val seed = (t * 24f).toInt() * 7919
    for (r in r0..r1) for (c in c0..c1) { val h = hash01(seed + r * 613 + c * 131); if (h < amount * 0.75f) lift(c, r, 0.35f + 0.65f * hash01(seed + r * 97 + c), IceSlot.of(0.25f + 0.6f * h / max(0.01f, amount * 0.75f))) }
    if (amount < 0.01f) dotsAcross((r0 + r1) / 2, c0, c1, 0.6f, IceSlot.GREY, 2)
}

/** WIDE: every UNISON voice where it stands between left and right, higher when it's tuned higher; CHORUS and SUB beside it. */
fun DotSink.paintWide(p: SynthPatch, on: Float, t: Float) {
    val n = p.voice.unison.coerceIn(1, 4); val s = p.voice.spread
    val edge = (cols * 0.62f).toInt(); val mid = (rows - 1) / 2f; val cx = edge / 2f
    dotsAcross(mid.roundToInt(), 0, edge, 0.6f, IceSlot.GREY); dotsDown(cx.roundToInt(), 0, rows - 1, 0.6f, IceSlot.GREY)
    for (k in 0 until n) {
        val ct = WaveMath.unisonCents(k, n, s); val x = cx + WaveMath.unisonPan(k, n, s) * cx * 0.9f; val y = mid - ct / 30f * rows * 0.34f
        // each voice is a stretch of its own wave, sliding past the others at the speed its detune makes it
        val w = max(3f, edge * 0.11f); val h = rows * 0.15f; val slide = t * ct * 0.045f
        val slot = if (k % 2 == 0) MID else BRIGHT
        trace((x - w).roundToInt().coerceAtLeast(0), (x + w).roundToInt().coerceAtMost(edge), bold * 0.9f, 0.7f + 0.3f * on, { slot }) { c -> y - h * SynthParams.shapeSample(p.osc1.shape, frac((c - x + w) / (2f * w + 1f) + slide)) }
        dotsDown(x.roundToInt(), min(mid, y).roundToInt(), max(mid, y).roundToInt(), 0.7f, slot, 2)
    }
    dotsDown(edge + 2, 0, rows - 1, 0.45f, IceSlot.GREY)
    val x0 = edge + 5; val w = cols - 1 - x0
    if (w < 6) return
    val ch = p.voice.chorus; val sway = sin(TWO_PI * t * (0.45f + 0.4f * ch)) * 0.16f * ch + 0.10f * ch
    if (ch > 0f) trace(x0, cols - 1, 1.2f, 0.4f + 0.6f * ch, { DEEP + 1 }) { c -> rows * 0.25f - rows * 0.17f * sin(TWO_PI * ((c - x0) * 1.5f / w - sway)) }
    trace(x0, cols - 1, max(1.2f, bold * 0.7f), if (ch > 0f) 1f else 0.5f, { if (ch > 0f) BRIGHT else IceSlot.GREY }) { c -> rows * 0.25f - rows * 0.17f * sin(TWO_PI * ((c - x0) * 1.5f / w + sway)) }
    val sub = p.voice.sub
    trace(x0, cols - 1, max(1.2f, bold * 0.7f), if (sub > 0f) 1f else 0.5f, { if (sub > 0f) MID else IceSlot.GREY }) { c -> rows * 0.75f - rows * 0.19f * sub * (if (frac((c - x0) * 1f / w + 0.02f) < 0.5f) 1f else -1f) }
}

/** TAPE: the pitch of three notes held together, over four seconds: WOW bends them, FLUTTER shivers them, HISS is the snow behind. */
fun DotSink.paintTape(p: SynthPatch, t: Float) {
    val edge = (cols * 0.74f).toInt(); val mid = (rows - 1) / 2f
    val reach = max(12f, (WaveMath.wowCents(p.voice.wow) + WaveMath.flutterCents(p.voice.flutter)) * 0.85f)
    grains(0, 0, edge, rows - 1, p.voice.noise * 0.6f, t)
    dotsAcross(mid.roundToInt(), 0, edge, 0.6f, IceSlot.GREY)
    val moves = p.voice.wow > 0f || p.voice.flutter > 0f
    for (k in 0 until (if (moves) 3 else 1)) trace(0, edge, max(1.3f, bold * 0.8f), 1f, { DEEP + 1 + 2 * k }) { c ->
        (mid - WaveMath.driftCents(p.voice.wow, p.voice.flutter, k, t - 4f * (1f - c / (edge + 0f))) / reach * mid).coerceIn(0f, rows - 1f) }
    dotsDown(edge + 2, 0, rows - 1, 0.45f, IceSlot.GREY)
    // DRIVE: what goes in along the bottom, what comes out up the side
    val x0 = edge + 5; val w = cols - 1 - x0
    if (w < 6) return
    dotsAcross(mid.roundToInt(), x0, cols - 1, 0.45f, IceSlot.GREY)
    trace(x0, cols - 1, max(1.3f, bold * 0.8f), 1f, { BRIGHT }) { c -> mid - rows * 0.42f * WaveMath.drive((c - x0) * 2f / w - 1f, p.voice.drive) * (1f + 1.6f * p.voice.drive) }
}

/** VOX: the mouth on the vowel it sings (as bright as VOX is up), its octave, and each singer with their own wobble. */
fun DotSink.paintVox(p: SynthPatch, on: Float, t: Float) {
    val v = p.vox.vowel; val up = p.vox.level; val glow = 0.4f + 0.6f * up
    fun mix(a: Float, b: Float, c: Float) = if (v <= 1f) a + (b - a) * v else b + (c - b) * (v - 1f)
    val cx = cols * 0.24f; val cy = (rows - 1) / 2f
    val rx = min(cols * 0.22f, rows * 0.95f) * mix(0.42f, 0.80f, 1f); val ry = rows * 0.42f * mix(0.55f, 1f, 0.2f) * (0.9f + 0.1f * on)
    for (r in 0 until rows) for (c in 0..(cols * 0.48f).toInt()) {
        // how many dots this one is from the edge of the ellipse, so the lips are as thick on a closed mouth as on an open one
        val dx = (c - cx) / rx; val dy = (r - cy) / ry; val d = sqrt(dx * dx + dy * dy)
        val far = if (d < 0.01f) min(rx, ry) else abs(d - 1f) * d / sqrt((dx / rx).pow(2) + (dy / ry).pow(2))
        val lip = 1f - far / (1.5f * bold)
        if (lip > 0f) lift(c, r, min(1f, lip * 1.6f) * glow, if (up > 0f) BRIGHT else IceSlot.GREY) else if (d < 1f) lift(c, r, 0.25f * glow, DEEP + 1)
    }
    ladder((cols * 0.52f).toInt(), (cols * 0.60f).toInt(), p.vox.octave, 2, if (up > 0f) MID else IceSlot.GREY)
    val n = p.voice.unison.coerceIn(1, 4); val x0 = (cols * 0.66f).toInt(); val lane = rows / n.toFloat()
    for (k in 0 until n) {
        val y = lane * (k + 0.5f) - 0.5f; val rate = 1.6f + 0.25f * k
        trace(x0, cols - 1, max(1.2f, bold * 0.8f), glow, { if (up > 0f) (if (k % 2 == 0) MID + 1 else BRIGHT) else IceSlot.GREY }) { c ->
            y - min(lane * 0.4f, rows * 0.2f) * p.vox.vibrato * sin(TWO_PI * (rate * (c - x0) / (cols - x0).toFloat() + k * 0.31f + t * (0.9f + 0.1f * k))) }
    }
}

private fun frac(x: Float) = x - kotlin.math.floor(x)
