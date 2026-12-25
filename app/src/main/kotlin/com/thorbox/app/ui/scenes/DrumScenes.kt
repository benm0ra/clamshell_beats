// SPDX-License-Identifier: GPL-3.0-or-later
// The drum kit's scenes: machines and places worked by the beat. Every one of the kit's 16 pads has its own thing to
// do, in its own place, so you can read the pattern with the sound off.
package com.thorbox.app.ui.scenes

import com.thorbox.model.DrumKit
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The drum catalogue. What each is for (its thesis):
 *  - drop: feel how heavy each hit is. The lift shows the hit coming, the fall and the dent show how hard it lands.
 *  - neighbours: sixteen flats laid out like the sixteen pads, so the pattern is a building you know by heart.
 *  - musicbox: see the bar coming. The pattern is pins on a drum, early and late ones really are early and late.
 *  - leaks: patience. Every hit is a drop you watch let go, and the kit's decay is how long the water remembers.
 *  - kitchen: a cook who never misses. Tools go up before the beat and come down on it, the carrot gets shorter.
 *  - fair: how hard was that? Velocity is how high the puck flies, and everything else is showing off around it.
 */
val DRUM_SCENES: List<SceneSpec> = listOf(
    SceneSpec("drop", "DROP TEST", "Sixteen things dropped on a springy floor. The kick weighs a ton.") { c, r, s -> DropScene(c, r, s) },
    SceneSpec("neighbours", "THE NEIGHBOURS", "Sixteen flats, laid out like the pads. Nobody is asleep.") { c, r, s -> NeighboursScene(c, r, s) },
    SceneSpec("musicbox", "MUSIC BOX", "Your beat as pins on a turning drum. You can see it coming.") { c, r, s -> MusicBoxScene(c, r, s) },
    SceneSpec("leaks", "THE LEAKS", "A wet night in the attic. Everything has a pot under it.") { c, r, s -> LeaksScene(c, r, s) },
    SceneSpec("kitchen", "THE KITCHEN", "Dough, a cleaver and a carrot that gets shorter.") { c, r, s -> KitchenScene(c, r, s) },
    SceneSpec("fair", "THE FAIR", "Hit it hard enough and the puck rings the bell.") { c, r, s -> FairScene(c, r, s) },
)

/**
 * The four kit qualities the drum scenes read from [SceneInput.knob], made from the controls on DRUMS → EDIT.
 * The 16 voices each have their own knobs, so a kit's quality is the average over its first 8 pads (the ones pads
 * 9 to 16 are grown from), and the kit bus (the DUST page) counts for the whole kit:
 *  - 0 TUNE: mean TUNE, −12 … +12 semitones → 0…1 (0.5 = as made). Low: bigger, slower things. High: small, quick ones.
 *  - 1 DECAY: mean DECAY against a usual kit's 260 ms, two octaves either way → 0…1. How long things ring, glow and rock.
 *  - 2 DRIVE: mean DRIVE plus the bus TAPE and half its CRUNCH. How hard a hit shakes the place, and how many sparks fly.
 *  - 3 DUST: the bus DUST plus half its MUFFLE. What hangs in the air.
 */
fun drumSceneKnobs(kit: DrumKit, out: FloatArray) {
    val n = min(8, kit.voices.size)
    var tune = 0f; var dec = 0f; var drive = 0f
    for (i in 0 until n) { val v = kit.voices[i]; tune += v.tune; dec += ln(max(5f, v.decayMs)); drive += v.drive }
    val k = 1f / max(1, n)
    out[0] = (0.5f + tune * k / 24f).coerceIn(0f, 1f)
    out[1] = if (n == 0) 0.5f else (0.5f + (dec * k - ln(260f)) / (4f * ln(2f))).coerceIn(0f, 1f)
    out[2] = (drive * k + kit.bus.tape * 0.6f + kit.bus.crunch * 0.3f).coerceIn(0f, 1f)
    out[3] = (kit.bus.dust + kit.bus.muffle * 0.4f).coerceIn(0f, 1f)
}

/** The pads, in the kit's order (DefaultKit in core-model). */
internal object Pad {
    const val KICK = 0; const val SNARE = 1; const val CLAP = 2; const val CHAT = 3
    const val OHAT = 4; const val TOM = 5; const val PERC = 6; const val CYMBAL = 7
    const val KICK2 = 8; const val SNARE2 = 9; const val SHAKER = 10; const val PEDAL = 11
    const val TOMHI = 12; const val BELL = 13; const val RIDE = 14; const val FX = 15
}

/**
 * The kit's hands: what every pad's machine part is doing right now. It listens to the hits and learns the pattern
 * (four bars of it), so a part can wind up BEFORE the hit it expects and land on it to the frame. It never guesses in
 * the first bar, forgets a changed pattern within a bar or two, and a hit it didn't see coming just lands.
 *
 * All poses are functions of the time since a hit, never of the number of frames, so 30 and 120 Hz look the same.
 * [SceneInput.dt] 0 frame after frame means "stand still" (Android's Remove animations): every part is at rest with its
 * tools in place, nothing drifts, and a pad hit this very frame shows its moment of contact. One such frame in the
 * middle of a run is only a repeated frame and changes nothing.
 */
internal class DrumHands {
    /** Seconds since each pad was hit (99: not lately), how hard, and how many times. */
    val age = FloatArray(16) { 99f }
    val vel = FloatArray(16)
    val count = IntArray(16)
    /** Wind-up before an expected hit: 0 rest, up to 1 (higher for a harder hit), back to 0 exactly on it. */
    val up = FloatArray(16)
    /** Seconds until the next expected hit (99: none in sight) and how hard it should be. */
    val eta = FloatArray(16) { 99f }
    val due = FloatArray(16)
    var still = true; private set
    private var stopped = 1
    /** 1 when nothing has been played for a while (never while [still]): time for the small idle movements. */
    val idle: Float get() = if (still) 0f else 1f - busy
    /** The kit's qualities, ready to use: size (1 = as made), speed of springs, length of ringing, drive and dust 0…1. */
    var size = 1f; private set
    var rate = 1f; private set
    var ring = 1f; private set
    var drive = 0f; private set
    var dust = 0f; private set
    /** The song position in 16ths, smooth. Holds its place when stopped. */
    var pos = 0.0; private set
    /** Turns with the beat, or slowly by itself when stopped; for things that never quite stand still. */
    var time = 0f; private set
    private var playing = false
    private var busy = 0f

    // four bars of 16ths: per pad how hard (0 = no hit) and how far off the grid (in 16ths, so swing is learned too)
    private val hard = FloatArray(16 * 64)
    private val off = FloatArray(16 * 64)
    private val heard = IntArray(64)
    private val known = BooleanArray(64)
    // the step we are in: what we expected of it
    private var step = -1
    private val nowHard = FloatArray(16)
    private val nowOff = FloatArray(16)
    private val sinceBeats = FloatArray(16) { 99f }
    // which repeat fits this pattern best: 1, 2 or 4 bars
    private val fit = FloatArray(3)
    private val saw = IntArray(3)
    private var lag = 16
    private var lastPos = 0.0

    /** How long before a hit each pad's part starts to move, in beats: heavy things need a run-up. */
    private val lead = floatArrayOf(0.95f, 0.75f, 0.6f, 0.24f, 0.4f, 0.6f, 0.4f, 1f, 0.7f, 0.5f, 0.24f, 0.3f, 0.5f, 0.45f, 0.45f, 0.75f)

    fun hear(inp: SceneInput) {
        stopped = if (inp.dt <= 0f) min(9, stopped + 1) else 0
        still = stopped >= 2
        time = if (still) 0f else inp.time
        val tune = inp.knob[0].coerceIn(0f, 1f) - 0.5f
        size = 2f.pow(-tune * 0.8f); rate = 2f.pow(tune * 1.6f)
        ring = 0.4f * 6.25f.pow(inp.knob[1].coerceIn(0f, 1f))
        drive = inp.knob[2].coerceIn(0f, 1f); dust = inp.knob[3].coerceIn(0f, 1f)
        playing = inp.playing && !still
        if (still) for (s in 0 until 16) age[s] = 99f
        else for (s in 0 until 16) age[s] = min(99f, age[s] + inp.dt)
        if (playing) {
            pos = inp.beats * 4.0
            val moved = ((pos - lastPos) / 4.0).toFloat()
            for (s in 0 until 16) sinceBeats[s] = if (moved in 0f..2f) min(99f, sinceBeats[s] + moved) else 99f
            lastPos = pos
            val cur = floor(pos + 0.5).toInt()
            if (step < 0 || cur < step || cur > step + 8) enter(cur) else while (step < cur) enter(step + 1)
        }
        val n = min(inp.hits, 16)
        for (i in 0 until n) {
            val s = inp.hitNote[i] and 15
            val v = inp.hitVel[i].coerceIn(0.05f, 1f)
            age[s] = 0f; vel[s] = v; count[s]++; sinceBeats[s] = 0f
            if (playing && step >= 0) {
                val c = s * 64 + (step and 63)
                hard[c] = v; off[c] = (pos - step).toFloat().coerceIn(-0.5f, 0.5f)
                heard[step and 63] = heard[step and 63] or (1 shl s)
                nowHard[s] = 0f
            }
        }
        for (s in 0 until 16) lookAhead(s, inp.bpm)
        var last = 99f; for (s in 0 until 16) last = min(last, age[s])
        // the lights change over a second or so, never on a hit
        busy = if (still) 0f else busy + ((if (last < 4f) 1f else 0f) - busy) * (1f - exp(-inp.dt / 0.7f))
    }

    /** Move into 16th [k]: note what we expect of it, score the three repeats on the one just finished, then relearn it. */
    private fun enter(k: Int) {
        if (step >= 0 && k == step + 1) {
            val was = heard[step and 63]
            var any = was != 0
            for (l in 0..2) if (saw[l] > 0) any = true
            if (any) for (l in 0..2) {
                val both = (was and saw[l].coerceAtLeast(0)).countOneBits()
                val either = (was or saw[l].coerceAtLeast(0)).countOneBits()
                fit[l] = fit[l] * 0.92f + if (saw[l] < 0 || either == 0) 0f else both.toFloat() / either
            }
            lag = if (fit[2] > fit[1] + 0.05f && fit[2] > fit[0] + 0.05f) 64 else if (fit[1] > fit[0] + 0.05f) 32 else 16
        }
        for (l in 0..2) { val i = (k - (16 shl l)) and 63; saw[l] = if (known[i]) heard[i] else -1 }
        val src = source(k)
        val i = k and 63
        for (s in 0 until 16) {
            nowHard[s] = if (src >= 0) hard[s * 64 + src] else 0f
            nowOff[s] = if (src >= 0) off[s * 64 + src] else 0f
            hard[s * 64 + i] = 0f
        }
        heard[i] = 0; known[i] = true; step = k
    }

    /** Where in memory 16th [k] should repeat from; −1 when we haven't heard enough yet. */
    private fun source(k: Int): Int {
        val a = (k - lag) and 63
        if (known[a] && !(lag == 64 && k <= step)) return a
        val b = (k - 16) and 63
        return if (known[b]) b else -1
    }

    private fun lookAhead(s: Int, bpm: Float) {
        up[s] = 0f; eta[s] = 99f; due[s] = 0f
        if (!playing || still || step < 0) return
        var e = 99f; var h = 0f
        if (nowHard[s] > 0f) { e = ((step + nowOff[s] - pos) / 4.0).toFloat(); h = nowHard[s] }
        if (e < -0.02f || h == 0f) {
            e = 99f; h = 0f
            for (k in 1..6) {
                val src = source(step + k)
                if (src >= 0 && hard[s * 64 + src] > 0f) { e = ((step + k + off[s * 64 + src] - pos) / 4.0).toFloat(); h = hard[s * 64 + src]; break }
            }
        }
        if (h <= 0f) return
        eta[s] = max(0f, e) * 60f / max(20f, bpm); due[s] = h
        val run = max(0.05f, min(lead[s], e + sinceBeats[s]))
        if (e > run) return
        val p = 1f - (e / run).coerceIn(0f, 1f)
        // up like a lift (quick, then easing), a breath at the top, down like a weight
        val shape = if (p < 0.62f) sin(p / 0.62f * 1.5708f) else { val q = (p - 0.62f) / 0.38f; 1f - q * q }
        up[s] = shape * (0.4f + 0.6f * h) * min(1f, 0.45f + run)
    }

    /** What the memory expects at 16th [k] for pad [s]: 0 for nothing (for scenes that draw the pattern itself). */
    fun expects(s: Int, k: Int): Float {
        if (step < 0) return 0f
        if (k <= step) return if (k > step - 48 && known[k and 63]) hard[s * 64 + (k and 63)] else 0f
        val src = source(k)
        return if (src >= 0) hard[s * 64 + src] else 0f
    }
    fun offset(s: Int, k: Int): Float {
        if (k <= step) return off[s * 64 + (k and 63)]
        val src = source(k)
        return if (src >= 0) off[s * 64 + src] else 0f
    }
    /** What this 16th still owes: a pad expected now but not heard yet. */
    fun owed(s: Int): Float = nowHard[s]
    fun owedOffset(s: Int): Float = nowOff[s]
    val stepNow: Int get() = step

    /** How lit pad [s] is: its velocity, fading over [tau] seconds (longer with DECAY). */
    fun glow(s: Int, tau: Float): Float { val a = age[s]; return if (a > 8f) 0f else vel[s] * exp(-a / (tau * ring)) }
    /** The same, always this quick whatever the kit's decay: contact flashes. */
    fun snap(s: Int, tau: Float): Float { val a = age[s]; return if (a > 2f) 0f else vel[s] * exp(-a / tau) }
    /** A spring let go at the hit: swings between +vel and −vel at [hz], dying over [tau]. */
    fun swing(s: Int, hz: Float, tau: Float): Float {
        val a = age[s]; return if (a > 8f) 0f else vel[s] * exp(-a / (tau * ring)) * cos(6.2832f * hz * rate * a)
    }
    /** The same spring struck from rest: 0 at the hit, then out and back. */
    fun shake(s: Int, hz: Float, tau: Float): Float {
        val a = age[s]; return if (a > 8f) 0f else vel[s] * exp(-a / (tau * ring)) * sin(6.2832f * hz * rate * a)
    }
    /** Bounces after a landing: height 0…1 (× velocity) of a first hop lasting [t] seconds, each next one [keep] as long. */
    fun hop(s: Int, t: Float, keep: Float): Float {
        var a = age[s]; var d = t; var h = vel[s]
        for (i in 0 until 4) { if (a < d) { val q = a / d; return h * 4f * q * (1f - q) }; a -= d; d *= keep; h *= keep * keep }
        return 0f
    }
    /** While a beat plays, the pads that aren't in it step back into the dark, so the ones that are lead. */
    fun awake(s: Int): Float = 1f - 0.5f * busy * ((age[s] - 3f) / 2f).coerceIn(0f, 1f) * (1f - up[s])

    /** How far the whole place jolts (dots down): the kicks, a little of the rest, more with DRIVE. */
    fun jolt(): Float {
        val k = swing(Pad.KICK, 9f, 0.07f) * 1.25f + swing(Pad.KICK2, 10f, 0.05f) * 0.7f + swing(Pad.SNARE, 13f, 0.04f) * 0.35f * drive
        return k * (0.45f + 0.75f * drive)
    }
}

/** 0…1, the same for the same [i] everywhere: where the crumbs, sparks and motes go. */
internal fun speck(i: Int): Float {
    var h = i * 374761393 + 668265263; h = (h xor (h ushr 13)) * 1274126177
    return ((h xor (h ushr 16)) and 0xFFFF) / 65536f
}

/**
 * Draws in a stage of 96 × 40 whatever the grid's real size, so a scene has one set of positions. Still things land on
 * whole dots (crisp); moving things are shared between neighbours (smooth). Holds the canvas for one frame only.
 */
internal class Pen(val cols: Int, val rows: Int) {
    private lateinit var out: SceneCanvas
    val sx = (cols - 1) / 95f
    val sy = (rows - 1) / 39f
    /** Round things keep round: one scale for both directions. */
    val sr = sqrt(sx * sy)
    val big = cols >= 64 && rows >= 30
    /** The jolt: everything moves by this (stage units). */
    var dx = 0f; var dy = 0f

    /** Everything drawn now is this bright (a part whose pad isn't in the pattern steps back). */
    var dim = 1f

    fun begin(canvas: SceneCanvas) { out = canvas; dx = 0f; dy = 0f; dim = 1f }
    private fun put(c: Int, r: Int, v: Float, slot: Int) = out.dot(c, r, v * dim, slot)
    private fun px(x: Float) = (x + dx) * sx
    private fun py(y: Float) = (y + dy) * sy
    private fun rd(v: Float) = floor(v + 0.5f).toInt()

    fun dot(x: Float, y: Float, v: Float, slot: Int) = put(rd(px(x)), rd(py(y)), v, slot)
    /** A moving point: at least two thirds bright wherever it is between the dots. */
    fun pt(x: Float, y: Float, v: Float, slot: Int) = soft(px(x), py(y), v, slot)
    private fun soft(x: Float, y: Float, v: Float, slot: Int) {
        val c = floor(x).toInt(); val r = floor(y).toInt(); val f = x - c; val g = y - r
        put(c, r, min(v, v * (1f - f) * (1f - g) * 1.7f), slot); put(c + 1, r, min(v, v * f * (1f - g) * 1.7f), slot)
        put(c, r + 1, min(v, v * (1f - f) * g * 1.7f), slot); put(c + 1, r + 1, min(v, v * f * g * 1.7f), slot)
    }
    fun h(x0: Float, x1: Float, y: Float, v: Float, slot: Int) {
        val r = rd(py(y)); for (c in rd(px(min(x0, x1)))..rd(px(max(x0, x1)))) put(c, r, v, slot)
    }
    fun v(x: Float, y0: Float, y1: Float, v: Float, slot: Int) {
        val c = rd(px(x)); for (r in rd(py(min(y0, y1)))..rd(py(max(y0, y1)))) put(c, r, v, slot)
    }
    /** A line that may be anywhere: smooth across its short direction. */
    fun line(x0: Float, y0: Float, x1: Float, y1: Float, v: Float, slot: Int) {
        val ax = px(x0); val ay = py(y0); val bx = px(x1); val by = py(y1)
        val w = abs(bx - ax); val h = abs(by - ay)
        val n = max(1, rd(max(w, h)))
        if (w >= h) for (i in 0..n) {
            val t = i.toFloat() / n; val y = ay + (by - ay) * t; val r = floor(y).toInt(); val g = y - r; val c = rd(ax + (bx - ax) * t)
            put(c, r, min(v, v * (1f - g) * 1.5f), slot); if (g > 0.05f) put(c, r + 1, min(v, v * g * 1.5f), slot)
        } else for (i in 0..n) {
            val t = i.toFloat() / n; val x = ax + (bx - ax) * t; val c = floor(x).toInt(); val f = x - c; val r = rd(ay + (by - ay) * t)
            put(c, r, min(v, v * (1f - f) * 1.5f), slot); if (f > 0.05f) put(c + 1, r, min(v, v * f * 1.5f), slot)
        }
    }
    fun box(x0: Float, y0: Float, x1: Float, y1: Float, v: Float, slot: Int) {
        h(x0, x1, y0, v, slot); h(x0, x1, y1, v, slot); v(x0, y0, y1, v, slot); v(x1, y0, y1, v, slot)
    }
    /** A solid block, smooth in y so it can fall. */
    fun block(x0: Float, y0: Float, x1: Float, y1: Float, v: Float, slot: Int) {
        val a = py(y0); val b = py(y1)
        for (r in floor(a).toInt()..floor(b).toInt() + 1) {
            val cover = min(1f, min(r + 0.5f - (a - 0.5f), b + 0.5f - (r - 0.5f)))
            if (cover > 0.08f) for (c in rd(px(x0))..rd(px(x1))) put(c, r, v * cover, slot)
        }
    }
    /** A solid ellipse with a soft edge. */
    fun oval(cx: Float, cy: Float, rx: Float, ry: Float, v: Float, slot: Int) {
        val x = px(cx); val y = py(cy); val a = max(0.55f, rx * sr); val b = max(0.55f, ry * sr)
        for (r in floor(y - b).toInt()..floor(y + b).toInt() + 1) for (c in floor(x - a).toInt()..floor(x + a).toInt() + 1) {
            val d = sqrt(((c - x) / a).let { it * it } + ((r - y) / b).let { it * it })
            val cover = (1f - d) * min(a, b) + 0.6f
            if (cover > 0.05f) put(c, r, v * min(1f, cover), slot)
        }
    }
    /** An arc of a circle ([a0]…[a1] in radians, 0 = right, clockwise). */
    fun arc(cx: Float, cy: Float, radius: Float, a0: Float, a1: Float, v: Float, slot: Int) {
        val x = px(cx); val y = py(cy); val r = radius * sr
        val n = max(3, (r * abs(a1 - a0) * 1.15f).toInt())
        for (i in 0..n) { val a = a0 + (a1 - a0) * i / n; soft(x + cos(a) * r, y + sin(a) * r, v, slot) }
    }
    fun ring(cx: Float, cy: Float, radius: Float, v: Float, slot: Int) = arc(cx, cy, radius, 0f, 6.2832f, v, slot)

    /** Bits thrown from a hit at (x, y), [age] seconds ago: [n] of them, out to [reach], between two angles, then gravity. */
    fun bits(x: Float, y: Float, age: Float, reach: Float, n: Int, a0: Float, a1: Float, life: Float, v: Float, slot: Int, salt: Int, fall: Float = 1f) {
        if (age >= life) return
        val q = age / life; val go = 1f - (1f - q) * (1f - q)
        for (i in 0 until n) {
            val a = a0 + (a1 - a0) * (i + 0.5f * speck(salt + i)) / max(1, n - 1); val d = reach * (0.55f + 0.45f * speck(salt * 7 + i)) * go
            pt(x + cos(a) * d, y + sin(a) * d + fall * reach * q * q, v * (1f - q), slot)
        }
    }
    /** Steam or smoke from (x, y): it starts [age] seconds ago, is let out for [open] seconds and climbs [rise]. */
    fun steam(x: Float, y: Float, age: Float, open: Float, rise: Float, v: Float, slot: Int, salt: Int) {
        val life = 0.35f + open * 0.8f
        if (age > open + life) return
        val n = if (big) 14 else 7
        for (i in 0 until n) {
            val t = age - open * i / n
            if (t < 0f || t > life) continue
            val q = t / life; val up = 1f - (1f - q) * (1f - q)
            pt(x + (speck(salt + i) - 0.5f) * (1f + 7f * q) + sin(q * 5f + i) * q * 1.3f, y - rise * up * (0.6f + 0.4f * speck(salt + 40 + i)), v * (1f - q), slot)
        }
    }
    /** DUST: motes adrift in the whole stage. */
    fun motes(dust: Float, time: Float, slot: Int, salt: Int) {
        val n = (dust * (if (big) 26 else 10)).toInt()
        for (i in 0 until n) {
            val x = (speck(salt + i) * 96f + time * (0.6f + speck(salt + i + 60) * 1.4f)) % 96f
            val y = (speck(salt + i + 120) * 36f + time * (0.25f + 0.5f * speck(salt + i + 180))) % 36f
            pt(x, y + sin(time * 0.5f + i), 0.17f + 0.2f * speck(i + 7) * dust, slot)
        }
    }
}
