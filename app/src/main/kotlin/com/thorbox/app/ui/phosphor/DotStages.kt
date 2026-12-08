// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui.phosphor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.AppState
import com.thorbox.app.SynthTelemetry
import com.thorbox.model.DrumModel
import com.thorbox.model.LfoTarget
import com.thorbox.model.SynthCategory
import com.thorbox.model.SynthPatch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/*
 * The instrument stages, in dots: Biscuit on the synth page, Big Dawg on the drum page, the rat on the
 * DUCK page. They replace the NIGHT LINE '79 illustrations in every look (a black display window, like an
 * LCD on the device), and keep what those scenes showed: each one is driven by the real engine, so you
 * can read the sound by watching the character.
 *
 * A stage is a [DotField] of [STAGE_W] × [STAGE_H] dots, repainted every frame in the draw phase (no
 * recomposition), with phosphor decay, so motion leaves short trails. The characters' heads are the same
 * sprites as on the mixer strips (Characters.kt).
 */

const val STAGE_W = 64
const val STAGE_H = 40

// ------------------------------------------------------------------------------------------ primitives

fun DotField.px(x: Int, y: Int, v: Float, s: Int = 0) = lift(x, y, v, s)
fun DotField.hline(x0: Int, x1: Int, y: Int, v: Float, s: Int = 0) { for (x in minOf(x0, x1)..maxOf(x0, x1)) lift(x, y, v, s) }
fun DotField.vline(x: Int, y0: Int, y1: Int, v: Float, s: Int = 0) { for (y in minOf(y0, y1)..maxOf(y0, y1)) lift(x, y, v, s) }
fun DotField.box(x: Int, y: Int, w: Int, h: Int, v: Float, s: Int = 0, fill: Float = 0f) {
    if (fill > 0f) for (yy in y + 1 until y + h - 1) for (xx in x + 1 until x + w - 1) lift(xx, yy, fill, s)
    hline(x, x + w - 1, y, v, s); hline(x, x + w - 1, y + h - 1, v, s); vline(x, y, y + h - 1, v, s); vline(x + w - 1, y, y + h - 1, v, s)
}
fun DotField.line(x0: Int, y0: Int, x1: Int, y1: Int, v: Float, s: Int = 0) {
    var x = x0; var y = y0
    val dx = abs(x1 - x0); val dy = -abs(y1 - y0); val sx = if (x0 < x1) 1 else -1; val sy = if (y0 < y1) 1 else -1
    var err = dx + dy
    while (true) {
        lift(x, y, v, s)
        if (x == x1 && y == y1) break
        val e2 = 2 * err
        if (e2 >= dy) { err += dy; x += sx }
        if (e2 <= dx) { err += dx; y += sy }
    }
}
/** An ellipse outline (or filled at [fill]) centred on (cx, cy). */
fun DotField.oval(cx: Float, cy: Float, rx: Float, ry: Float, v: Float, s: Int = 0, fill: Float = 0f) {
    if (rx <= 0f || ry <= 0f) return
    for (y in floor(cy - ry).toInt()..(cy + ry).toInt() + 1) for (x in floor(cx - rx).toInt()..(cx + rx).toInt() + 1) {
        val d = ((x - cx) / rx).let { it * it } + ((y - cy) / ry).let { it * it }
        if (d <= 1f) {
            val edge = d > (1f - 1.9f / minOf(rx, ry)).coerceAtLeast(0f)
            if (edge) lift(x, y, v, s) else if (fill > 0f) lift(x, y, fill, s)
        }
    }
}
/** A mask ('#' full, '+' half, ':' faint) with its top-left at (x, y), scaled by [k]. */
fun DotField.stamp(mask: Array<String>, x: Int, y: Int, k: Float, s: Int = 0) {
    for (r in mask.indices) { val row = mask[r]; for (c in row.indices) { val v = Character.level(row[c]) * k; if (v > 0f) lift(x + c, y + r, v, if (row[c] == '$') 1 else s) } }
}
/**
 * A character's head: its sprite with the eyes shut while it [blink]s, or lit in colour slot [eyeSlot]
 * (1 accent: hyped; 2 record: straining) when that's ≥ 0.
 */
fun DotField.head(ch: Character, x: Int, y: Int, k: Float, blink: Boolean = false, eyeSlot: Int = -1) =
    sprite(ch.mask, ch.eyes, x, y, k, blink, eyeSlot)

/** [head] for any mask with its own [eyes] (the stage-sized characters). */
fun DotField.sprite(mask: Array<String>, eyes: Array<IntArray>, x: Int, y: Int, k: Float, blink: Boolean = false, eyeSlot: Int = -1) {
    val shut = if (blink) eyes.map { it[1] * 256 + it[0] }.toHashSet() else null
    for (r in mask.indices) { val row = mask[r]; for (c in row.indices) {
        if (shut != null && (r * 256 + c) in shut) continue
        val v = Character.level(row[c]) * k; if (v > 0f) lift(x + c, y + r, v, Character.slot(row[c]))
    } }
    if (blink) for (e in eyes) { lift(x + e[0] - 1, y + e[1], 0.5f * k); lift(x + e[0], y + e[1], 0.5f * k); lift(x + e[0] + 1, y + e[1], 0.5f * k) }
    else if (eyeSlot >= 0) for (e in eyes) lift(x + e[0], y + e[1], 1f, eyeSlot)
}

/** Put out every cell inside an ellipse: whatever is drawn next stands in front of what was there. */
fun DotField.hole(cx: Float, cy: Float, rx: Float, ry: Float) {
    for (y in floor(cy - ry).toInt()..(cy + ry).toInt() + 1) for (x in floor(cx - rx).toInt()..(cx + rx).toInt() + 1) {
        if (x < 0 || x >= cols || y < 0 || y >= rows) continue
        val d = ((x - cx) / rx).let { it * it } + ((y - cy) / ry).let { it * it }
        if (d <= 1f) target[y * cols + x] = 0f
    }
}
/** Every [period] seconds (offset by [phase]) a 130 ms blink. */
fun blinking(now: Float, period: Float, phase: Float) = ((now + phase) % period) < 0.13f

/** A cheap per-cell hash in 0..1 (stable sparkle positions). */
fun hash01(i: Int): Float { var h = i * 374761393 + 668265263; h = (h xor (h ushr 13)) * 1274126177; return ((h xor (h ushr 16)) and 0xFFFF) / 65535f }

/**
 * A stage window: black, rounded, the dot field centred at the largest pitch that fits. [paint] runs every
 * frame with the clock (seconds) and the frame step (seconds); it lifts the cells it wants lit.
 */
@Composable
fun DotStage(state: AppState, modifier: Modifier, tauMs: Float = 110f, caption: String = "", captionAlpha: Float = 0f,
             paint: DotField.(now: Float, dt: Float) -> Unit) {
    val field = remember { DotField(STAGE_W, STAGE_H, tauMs) }
    val paints = remember { DotPaints(0.8f) }          // bolder than the readouts: a stage is read at a glance
    val clock = remember { FloatArray(1) { -1f } }
    val tel = state.telemetry
    Box(modifier.background(Ph.Void, RoundedCornerShape(10.dp))) {
        Canvas(Modifier.fillMaxSize().padding(6.dp)) {
            tel.frame.longValue
            val now = tel.timeSec
            val dt = if (clock[0] < 0f) 0f else (now - clock[0]).coerceIn(0f, 0.1f); clock[0] = now
            field.clear()
            field.paint(now, dt)
            field.step(dt * 1000f)
            val pitch = min(size.width / STAGE_W, size.height / STAGE_H)
            // no ghost grid on a stage: at this density it buries the characters
            field.draw(this, Offset((size.width - STAGE_W * pitch) / 2f, (size.height - STAGE_H * pitch) / 2f), pitch, paints, ghost = false)
        }
        if (caption.isNotEmpty() && captionAlpha > 0.01f)
            Text(caption, style = TextStyle(color = Ph.TextMid, fontFamily = Ph.Mono, fontSize = 11.sp),
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp, start = 10.dp, end = 10.dp).alpha(captionAlpha))
    }
}

// ------------------------------------------------------------------------------------------ Biscuit

private val KITTEN = arrayOf("#...#", "#####", "#:#:#", ".###.")
private val NOTE = arrayOf(".##", ".#.", ".#.", "##.", "##.")
private val MOTH_UP = arrayOf("#.#", ".#.")
private val MOTH_DOWN = arrayOf("...", "###")

private class CatRig { var lastNote = -1; var hopAt = -10f; var kittens = 0f; var wasPlaying = false; var startAt = -10f
    val noteAt = FloatArray(5) { -10f }; val noteX = IntArray(5); var next = 0 }

private fun heldClass(tel: SynthTelemetry, pc: Int): Boolean { var n = pc; while (n < 128) { if (tel.isNoteOn(n)) return true; n += 12 }; return false }

private fun waveAt(shape: Float, ph: Float): Float {
    val f = ph - floor(ph)
    val sine = sin(2f * PI.toFloat() * f)
    val tri = if (f < 0.25f) 4f * f else if (f < 0.75f) 2f - 4f * f else 4f * f - 4f
    val saw = 2f * f - 1f
    val sq = if (f < 0.5f) 1f else -1f
    return when {
        shape < 0.333f -> sine + (tri - sine) * (shape / 0.333f)
        shape < 0.666f -> tri + (saw - tri) * ((shape - 0.333f) / 0.333f)
        else -> saw + (sq - saw) * ((shape - 0.666f) / 0.334f)
    }
}

/**
 * Biscuit makes biscuits on what suits the sound family, and the patch plays out on her: her tail is the
 * oscillator's waveform, DETUNE is a ghost twin beside her, the room's lights are the live cutoff, RESO
 * lights her whiskers, the LFO is a moth (its rate the wing beat, its depth how far it roams), PITCH ENV
 * makes her hop, the octave lifts or sits her, an LFO on pitch bobs her head and on volume pulses her glow, DRIVE gives her a mohawk, NOISE crackles round her, every extra note held (poly) brings a
 * kitten, and little notes rise when she hears one. Her paws press in time while notes sound.
 */
@Composable
fun SynthStage(state: AppState, family: SynthCategory, patch: SynthPatch, hint: String, hintAlpha: Float, modifier: Modifier) {
    val rig = remember { CatRig() }
    val tel = state.telemetry
    val g = state.groove
    DotStage(state, modifier, caption = hint, captionAlpha = hintAlpha) { now, dt ->
        val playing = g.transport[1] != 0.0
        if (playing && !rig.wasPlaying) rig.startAt = now        // the transport starts: she perks up
        rig.wasPlaying = playing
        val beat = if (playing) ((g.transport[0] / com.thorbox.model.PPQN) % 1.0).toFloat() else (now * 0.6f) % 1f
        val amp = tel.ampLevel.coerceIn(0f, 1f)
        val voices = tel.activeVoices
        val lfo = tel.lfoValue
        val v = patch.voice
        if (tel.newestNote != rig.lastNote) {
            if (voices > 0) {
                rig.hopAt = now
                rig.noteAt[rig.next] = now; rig.noteX[rig.next] = 20 + ((tel.newestNote * 7) % 24)
                rig.next = (rig.next + 1) % rig.noteAt.size
            }
            rig.lastNote = tel.newestNote
        }
        // the room's light: the live cutoff
        val hz = if (voices > 0 && tel.cutoffHz > 1f) tel.cutoffHz else patch.cutoffHz
        var bright = (ln(hz / 60f) / ln(14000f / 60f)).coerceIn(0f, 1f)
        if (patch.lfo.target == LfoTarget.CUTOFF) bright = (bright + lfo * patch.lfo.depth * 0.15f).coerceIn(0f, 1f)
        val room = 0.45f + 0.55f * bright
        // window with the city: how many lights are on = how open the filter is
        box(2, 2, 12, 9, 0.3f * room)
        for (i in 0 until 30) { val x = 3 + i % 10; val y = 3 + i / 10 * 2 + (i % 3) / 2; if (hash01(i) < bright) px(x, y, 0.25f + 0.5f * hash01(i + 99) * room) }
        hline(0, STAGE_W - 1, 38, 0.18f)

        // paws press while notes sound (attack / release set how sharply), idle kneading otherwise
        val sounding = voices > 0 || amp > 0.02f
        val ph = if (sounding) beat else (now * 0.35f) % 1f
        val pressL = if (ph < 0.5f) sin(ph * 2f * PI.toFloat()).coerceAtLeast(0f) else 0f
        val pressR = if (ph >= 0.5f) sin((ph - 0.5f) * 2f * PI.toFloat()).coerceAtLeast(0f) else 0f
        val pl = (pressL * (if (sounding) 2.4f else 1.2f)).roundToInt(); val pr = (pressR * (if (sounding) 2.4f else 1.2f)).roundToInt()

        // the hop on a pitch drop
        val hopH = (abs(v.pitchEnvSemis) * 0.12f).coerceAtMost(3f)
        val hopT = (v.pitchEnvDecayMs / 1000f * 3f).coerceIn(0.15f, 0.6f)
        val hu = (now - rig.hopAt) / hopT
        val hop = if (hopH >= 1f && hu in 0f..1f) (hopH * 4f * hu * (1f - hu)).roundToInt() else 0
        val oct = (patch.osc1.octave + (patch.osc2.octave - patch.osc1.octave) * patch.oscMix).roundToInt().coerceIn(-2, 2)
        val bob = if (patch.lfo.target == LfoTarget.PITCH) (lfo * patch.lfo.depth * 2.5f).roundToInt() else 0
        val glow = if (patch.lfo.target == LfoTarget.AMP) 0.65f + 0.35f * (0.5f + 0.5f * lfo * patch.lfo.depth) else 1f
        val perk = if (now - rig.startAt in 0f..0.25f) 1 else 0
        val hx = 22; val hy = 7 - hop - oct + bob - perk

        // what she kneads
        val ox = 32f; val oy = 33f
        when (family) {
            SynthCategory.PAD -> oval(ox, oy, 15f, 3.2f - 0.6f * maxOf(pressL, pressR), 0.75f * room, fill = 0.12f)
            SynthCategory.SUB808 -> {
                box(16, 31, 32, 6, 0.7f * room)
                for (x in 17..46) { val w = sin((x - now * 18f) / 2.5f) * (0.6f + amp * 1.4f); px(x, (33.5f + w).roundToInt(), 0.45f + 0.4f * amp) }
            }
            SynthCategory.BASS -> { box(22, 29, 20, 9, 0.7f * room); oval(ox, oy, 2.5f + amp * 2f, 2.5f + amp * 2f, 0.9f) ; px(32, 33, 1f) }
            SynthCategory.LEAD -> {
                box(17, 31, 30, 7, 0.6f * room); oval(30f, 34f, 9f, 2f, 0.7f)
                val a = now * (if (sounding) 5f else 1.5f) - (pressL + pressR) * 2f
                px((30f + 8f * kotlin.math.cos(a)).roundToInt(), (34f + 1.6f * sin(a)).roundToInt(), 1f)
                line(45, 31, 39, 34, 0.55f)
            }
            SynthCategory.PLUCK -> {
                oval(25f, 34f, 7f, 3.6f, 0.75f * room); oval(25f, 34f, 1.5f, 1.2f, 0.6f)
                for (k in 0..1) for (x in 30..48) { val on = sounding && ((x + (now * 30f).toInt() + k) % 3 == 0); px(x, 33 + k, if (on) 0.9f else 0.4f) }
            }
            SynthCategory.WEIRD -> {
                val wob = lfo * patch.lfo.depth * 2.5f
                oval(ox + wob, oy + 0.5f, 13f + wob, 3.8f - 0.8f * maxOf(pressL, pressR), 0.8f, fill = 0.22f + 0.3f * amp)
                for (b in 0 until 3) { val t = (now * 0.7f + b / 3f) % 1f; px((22 + b * 9 + sin(now + b) * 2).roundToInt(), (35 - t * 4).roundToInt(), 0.5f * (1f - t)) }
            }
            else -> {   // KEYS: a little keyboard, the notes you hold light up
                box(16, 31, 32, 7, 0.65f * room)
                for (k in 0 until 15) { val x = 17 + k * 2; vline(x + 1, 32, 36, 0.2f) }
                val white = intArrayOf(0, 2, 4, 5, 7, 9, 11)
                for (k in 0 until 15) { val pc = white[k % 7]; if (heldClass(tel, pc)) { vline(17 + k * 2, 33, 36, 1f, 1) } }
            }
        }

        // her ghost twin: the second oscillator's detune, as solid as the osc mix
        val det = abs(patch.osc2.detuneCents)
        if (det > 1.5f) { val off = (det / 10f).coerceIn(1f, 3f).roundToInt() * (if (patch.osc2.detuneCents < 0) -1 else 1); stamp(Character.CAT.mask, hx + off, hy, 0.18f + 0.3f * patch.oscMix) }
        // Biscuit: head (her shades glint across the bar), arms down to the paws
        head(Character.CAT, hx, hy, room.coerceAtLeast(0.75f) * glow, blink = !playing && blinking(now, 4.3f, 0f))
        val glint = if (playing) ((((g.transport[0] / com.thorbox.model.PPQN) % 4.0) / 4.0) * 10).toInt() else -1
        if (glint in 0..9) { val gx = hx + 4 + glint + (if (glint >= 4) 4 else 0); px(gx, hy + 7, 1f, 1) }
        val pawY = 26
        vline(hx + 5, hy + 15, pawY + pl, 0.7f); vline(hx + 14, hy + 15, pawY + pr, 0.7f)
        hline(hx + 4, hx + 6, pawY + pl, 1f); hline(hx + 13, hx + 15, pawY + pr, 1f)
        // whiskers: RESO
        val wv = 0.25f + 0.75f * patch.resonance; val ws = if (patch.resonance > 0.75f) 1 else 0
        hline(hx - 4, hx - 1, hy + 11, wv, ws); hline(hx - 3, hx - 1, hy + 12, wv * 0.8f, ws)
        hline(hx + 20, hx + 23, hy + 11, wv, ws); hline(hx + 20, hx + 22, hy + 12, wv * 0.8f, ws)
        // mohawk: DRIVE
        val mh = (v.drive * 3.2f).roundToInt()
        if (mh > 0) for (x in hx + 7..hx + 12) vline(x, hy + 3 - mh - (x % 2), hy + 3, 0.85f)
        // tail: the waveform, OSC SHAPE 1 → 2 by MIX (the SHAPE LFO wiggles it)
        val shape = patch.osc1.shape + (patch.osc2.shape - patch.osc1.shape) * patch.oscMix
        val tailAmp = 3f * (if (patch.lfo.target == LfoTarget.SHAPE) 1f + lfo * patch.lfo.depth else 1f)
        val tph = now * (0.5f + 1.2f * amp)
        var lastY = Int.MIN_VALUE
        for (x in 0 until 20) {
            val y = (hy + 16 - tailAmp * waveAt(shape, x / 10f + tph)).roundToInt()
            if (lastY != Int.MIN_VALUE) vline(hx + 21 + x, lastY, y, 0.8f) else px(hx + 21 + x, y, 0.8f)
            lastY = y
        }
        // NOISE: static round her
        val nz = (v.noise * 16).toInt()
        val seed = (now * 20).toInt()
        for (i in 0 until nz) px(hx - 2 + (hash01(seed * 31 + i) * 24).toInt(), hy + (hash01(seed * 17 + i * 3) * 20).toInt(), 0.6f)
        // the moth: the LFO
        if (patch.lfo.depth > 0.02f) {
            val mx = (52f + sin(tel.lfoPhase * 2f * PI.toFloat()) * (2f + patch.lfo.depth * 9f)).roundToInt()
            val my = (5f - lfo * (1f + patch.lfo.depth * 3f)).roundToInt()
            val up = ((now * patch.lfo.rateHz * 2f) % 1f) < 0.5f
            stamp(if (up) MOTH_UP else MOTH_DOWN, mx, my, 0.9f)
        }
        // kittens: one per extra note held (poly)
        val want = if (v.mono) 0f else (voices - 1).coerceIn(0, 3).toFloat()
        rig.kittens += (want - rig.kittens) * min(1f, dt * (if (want > rig.kittens) 10f else 2.5f))
        val spots = intArrayOf(4, 54, 10)
        for (k in 0 until 3) { val a = (rig.kittens - k).coerceIn(0f, 1f); if (a > 0.05f) stamp(KITTEN, spots[k], 33 - (if (sounding && ((beat * 2 + k) % 1f) < 0.3f) 1 else 0), a) }
        // notes rise when she hears one
        for (i in rig.noteAt.indices) { val t = (now - rig.noteAt[i]) / 1.4f; if (t in 0f..1f) stamp(NOTE, rig.noteX[i], (26 - t * 22).roundToInt(), 1f - t) }
    }
}

// ------------------------------------------------------------------------------------------ Big Dawg

/**
 * Big Dawg at stage size (28 × 24): flat-brim cap, brows down over heavy lids, the wide nose, jowls, an
 * underbite with one gold fang, the gold chain ('$' lights in the accent colour), shoulders.
 */
private val BIG_DAWG = arrayOf(
    "........############........", "......##++++++++++++##......",
    ".....#++++++++++++++++#.....", "....#++++++:####:++++++#....",
    "....#++++++:#++#:++++++#....", ".##########################.",
    "..#++++++++++++++++++++++#..", "..##::::::::::::::::::::##..",
    ".##::##:::::+::+:::::##::##.", "#+#::::####::++::####::::#+#",
    ".##:::.##.#::::::#.##.:::##.", "..#::::::::::::::::::::::#..",
    "..#::::::.########.::::::#..", "..#:::::.##########.:::::#..",
    "..#::::.+.########.+.::::#..", "..#:::.++++..##..++++.:::#..",
    "..#::.++++++....++++++.::#..", "..#::.++#++++++++++$++.::#..",
    "...#::.#+++......+++$.::#...", "....##.......##.......##....",
    "......#######::#######......", "....$:$:$:$:$::$:$:$:$:$....",
    "..#::::::::::$$::::::::::#..", ".#::::::::::::::::::::::::#.",
)
private val BIG_DAWG_EYES = arrayOf(intArrayOf(7, 10), intArrayOf(8, 10), intArrayOf(19, 10), intArrayOf(20, 10))

private enum class Kit { KICK, SNARE, HAT, RACK, FLOOR, CRASH, RIDE, BELL, CLAP, ZAP, SHAKE }
private fun kitOf(m: DrumModel, name: String, tune: Float) = when (m) {
    DrumModel.KICK -> Kit.KICK; DrumModel.SNARE, DrumModel.RIM -> Kit.SNARE; DrumModel.CLAP -> Kit.CLAP; DrumModel.HAT -> Kit.HAT
    DrumModel.TOM -> if (tune < -3f) Kit.FLOOR else Kit.RACK
    DrumModel.CYMBAL -> if (name.contains("RIDE", ignoreCase = true)) Kit.RIDE else Kit.CRASH
    DrumModel.COWBELL -> Kit.BELL; DrumModel.ZAP -> Kit.ZAP; DrumModel.SHAKER -> Kit.SHAKE
}
private class DawgRig { val seen = FloatArray(32) { -10f }; val at = FloatArray(Kit.entries.size) { -10f }; val vel = FloatArray(Kit.entries.size); var wasPlaying = false; var startAt = -10f
    val decay = FloatArray(Kit.entries.size) { 0.3f }; var lAt = -10f; var rAt = -10f; var lKit = Kit.HAT; var rKit = Kit.SNARE }

/**
 * Big Dawg behind the kit the drum synth has loaded: only the pieces its voices map to are on stage, each
 * flashes when its voice hits (as bright as the hit, glowing as long as the voice's decay), toms and the
 * kick grow when tuned down, and his paws go to the piece they play (open-handed: hats, crash and clap on
 * one side, snare, toms, ride and bell on the other). His head drops on the kick.
 */
@Composable
fun DrumStage(state: AppState, modifier: Modifier) {
    val rig = remember { DawgRig() }
    val drums = state.drums
    DotStage(state, modifier) { now, _ ->
        val voices = drums.kit.value.voices
        val n = minOf(voices.size, com.thorbox.model.DRUM_SLOTS, rig.seen.size)
        val present = BooleanArray(Kit.entries.size)
        val tune = FloatArray(Kit.entries.size)
        for (s in 0 until n) {
            val k = kitOf(voices[s].model, voices[s].name, voices[s].tune).ordinal
            if (!present[k]) tune[k] = voices[s].tune
            present[k] = true
            val t = drums.hitTime[s]
            if (t != rig.seen[s]) {
                rig.seen[s] = t
                if (now - t in 0f..0.25f) {
                    rig.at[k] = t; rig.vel[k] = drums.hitVel[s].coerceIn(0.3f, 1f)
                    rig.decay[k] = (voices[s].decayMs / 1000f).coerceIn(0.08f, 1.5f)
                    val kit = Kit.entries[k]
                    if (kit == Kit.HAT || kit == Kit.CRASH || kit == Kit.CLAP || kit == Kit.SHAKE || kit == Kit.ZAP) { rig.rAt = t; rig.rKit = kit }
                    else if (kit != Kit.KICK) { rig.lAt = t; rig.lKit = kit }
                }
            }
        }
        fun lit(k: Kit): Float { val t = now - rig.at[k.ordinal]; return if (t in 0f..3f) rig.vel[k.ordinal] * exp(-t / rig.decay[k.ordinal]) else 0f }
        fun level(k: Kit) = (0.32f + 0.68f * lit(k)).coerceAtMost(1f)
        fun grow(k: Kit) = (-tune[k.ordinal] / 12f).coerceIn(-1f, 1.5f)
        hline(0, STAGE_W - 1, 39, 0.15f)
        // head, dropping on the kick
        val kick = lit(Kit.KICK)
        val playing = state.groove.transport[1] != 0.0
        if (playing && !rig.wasPlaying) rig.startAt = now
        rig.wasPlaying = playing
        val hx = 18; val hy = 1 + (if (kick > 0.45f) 1 else 0) - (if (now - rig.startAt in 0f..0.25f) 1 else 0)
        // a hard kick (velocity ≥ 0.9) hypes him: eyes flash orange; idle, he blinks
        val hype = kick > 0.6f && rig.vel[Kit.KICK.ordinal] >= 0.9f
        sprite(BIG_DAWG, BIG_DAWG_EYES, hx, hy, 0.95f, blink = !hype && blinking(now, 5.1f, 1.7f), eyeSlot = if (hype) 1 else -1)
        // the kit
        if (present[Kit.KICK.ordinal]) { val r = 6f + grow(Kit.KICK); hole(32f, 32f, r + 0.6f, r * 0.9f + 0.6f); oval(32f, 32f, r, r * 0.9f, level(Kit.KICK), fill = 0.1f + 0.3f * kick); hline(27, 37, 32, 0.25f + 0.4f * kick) }
        if (present[Kit.SNARE.ordinal]) { box(41, 26, 9, 3, level(Kit.SNARE), fill = 0.2f * lit(Kit.SNARE)); vline(45, 29, 37, 0.3f) }
        if (present[Kit.RACK.ordinal]) { val r = 3.2f + grow(Kit.RACK) * 0.6f; hole(25f, 24f, r + 0.6f, r * 0.7f + 0.6f); oval(25f, 24f, r, r * 0.7f, level(Kit.RACK)) }
        if (present[Kit.FLOOR.ordinal]) { box(11, 27, 8, 6, level(Kit.FLOOR)); vline(12, 33, 38, 0.3f); vline(17, 33, 38, 0.3f) }
        if (present[Kit.HAT.ordinal]) {
            val open = (lit(Kit.HAT) * 2.5f).roundToInt().coerceAtMost(1)
            hline(51, 58, 21, level(Kit.HAT)); hline(51, 58, 22 + open, level(Kit.HAT)); vline(54, 23 + open, 38, 0.3f)
        }
        if (present[Kit.CRASH.ordinal]) { val v = level(Kit.CRASH); val wob = if (lit(Kit.CRASH) > 0.3f) 1 else 0; line(50, 12 - wob, 61, 10 + wob, v); vline(56, 12, 20, 0.25f) }
        if (present[Kit.RIDE.ordinal]) { val v = level(Kit.RIDE); line(2, 13, 13, 15, v); vline(8, 15, 26, 0.25f) }
        if (present[Kit.BELL.ordinal]) box(37, 26, 3, 3, level(Kit.BELL))
        if (present[Kit.ZAP.ordinal]) box(58, 13, 4, 3, level(Kit.ZAP), fill = 0.5f * lit(Kit.ZAP))
        if (present[Kit.CLAP.ordinal]) { val v = lit(Kit.CLAP); if (v > 0.05f) { for (i in 0 until 6) { val a = i * PI.toFloat() / 3f; px((48 + 4 * kotlin.math.cos(a)).roundToInt(), (16 + 3 * sin(a)).roundToInt(), v) } } }
        // paws: each to the piece it last played, back to rest after
        fun paw(at: Float, kit: Kit, restX: Int, restY: Int) {
            val t = now - at
            val (tx, ty) = when (kit) {
                Kit.SNARE -> 45 to 25; Kit.HAT -> 54 to 20; Kit.RACK -> 25 to 22; Kit.FLOOR -> 15 to 26; Kit.CRASH -> 56 to 11
                Kit.RIDE -> 8 to 13; Kit.BELL -> 38 to 25; Kit.CLAP -> 48 to 16; Kit.ZAP -> 59 to 12; Kit.SHAKE -> 52 to 15; Kit.KICK -> restX to restY
            }
            val k = if (t in 0f..0.35f) 1f - t / 0.35f else 0f
            val x = (restX + (tx - restX) * k).roundToInt(); val y = (restY + (ty - restY) * k).roundToInt()
            line(if (restX < 32) hx + 4 else hx + 23, hy + 22, x, y, 0.55f)
            box(x - 1, y - 1, 3, 2, 1f)
        }
        paw(rig.lAt, rig.lKit, 19, 27)
        paw(rig.rAt, rig.rKit, 45, 27)
        if (present[Kit.SHAKE.ordinal]) { val v = lit(Kit.SHAKE); box(51 + (if (v > 0.3f) 1 else 0), 14, 3, 2, 0.4f + 0.6f * v) }
    }
}

// ------------------------------------------------------------------------------------------ the rat

private class RatRig { var lastTrig = -1; var hitAt = -10f; var y = 0f; var vy = 0f; var lastGr = 0f; var calmSince = 0f }

/**
 * The rat on the platform, holding his slice: he sinks as far as the mix ducks (the engine's real gain
 * reduction), squashing as he goes, and springs back with the release, overshooting into a stretch. Each
 * key hit kicks dust from his feet; the sign above him shows the dB he's ducking.
 */
@Composable
fun DuckStage(state: AppState, modifier: Modifier) {
    val rig = remember { RatRig() }
    val g = state.groove
    DotStage(state, modifier, tauMs = 90f) { now, dt ->
        val d = g.duck.value
        val gr = if (d.on) g.duckGrDb else 0f
        if (g.duckTriggers != rig.lastTrig) { if (d.on && g.duckTriggers > rig.lastTrig && rig.lastTrig >= 0) rig.hitAt = now; rig.lastTrig = g.duckTriggers }
        // a spring chasing the gain reduction: the recovery overshoots, that's the bounce
        val target = (gr / 24f).coerceIn(0f, 1.1f)
        val k = 140f; val damp = 11f
        rig.vy += ((target - rig.y) * k - rig.vy * damp) * dt
        rig.y += rig.vy * dt
        val sink = (rig.y * 8f).roundToInt().coerceIn(-2, 9)
        // platform, tiles, the yellow edge
        hline(0, STAGE_W - 1, 33, 0.7f); for (x in 0 until STAGE_W step 2) px(x, 34, 0.6f, 3)
        for (x in 0 until STAGE_W step 6) vline(x, 35, 39, 0.15f)
        // the sign: how many dB he's ducking
        box(38, 2, 24, 11, 0.35f)
        val txt = if (d.on) (gr.roundToInt().coerceIn(0, 99)).toString() else "--"
        DotFont.write(this, txt, 50 - DotFont.width(txt) / 2, 4, 0.9f, if (gr > 12f) 2 else 0)
        // the rat: squashed rows drop out as he sinks (top rows first, so his feet stay on the floor)
        // eyes: shut for a blink, red when he's straining under a deep duck (18 dB and more)
        val blink = gr < 6f && blinking(now, 3.7f, 0.9f)
        val mask = if (blink) Array(Character.RAT.mask.size) { r ->
            val row = Character.RAT.mask[r]
            if (Character.RAT.eyes.none { it[1] == r }) row else String(CharArray(row.length) { c -> if (Character.RAT.eyes.any { it[0] == c && it[1] == r }) '.' else row[c] })
        } else Character.RAT.mask
        val keep = (mask.size - sink.coerceAtLeast(0) / 3).coerceIn(13, mask.size)
        val rows = Array(keep) { i -> mask[(i * mask.size / keep).coerceAtMost(mask.size - 1)] }
        val top = 33 - keep - 1 + (sink.coerceAtLeast(0) * 2 / 3) + (if (sink < 0) sink else 0)
        stamp(rows, 10, top, 0.95f)
        if (gr >= 18f) for (e in Character.RAT.eyes) {
            val i = (0 until keep).firstOrNull { (it * mask.size / keep).coerceAtMost(mask.size - 1) == e[1] } ?: continue
            px(10 + e[0], top + i, 1f, 2)
        }
        // the slice he's holding; left alone a while, he takes a bite now and then
        if (gr > 1f || now - rig.hitAt < 1f) rig.calmSince = now
        val nibble = now - rig.calmSince > 2f && ((now - rig.calmSince) % 3f) < 0.45f
        val sy = top + keep - 5 - (if (nibble) 3 else 0)
        line(30, sy, 35, sy - 3, 0.9f, 3); line(30, sy, 35, sy + 1, 0.9f, 3); vline(35, sy - 3, sy + 1, 0.9f, 3); px(32, sy - 1, 0.9f, 2)
        // the hit: dust from his feet, a burst over the slice
        val t = now - rig.hitAt
        if (t in 0f..0.45f) {
            val a = 1f - t / 0.45f
            for (i in 0 until 6) { val dx = (2 + t * 26f * (0.6f + hash01(i) * 0.6f)).roundToInt(); px(10 - dx + 4, 32 - (i % 3), a); px(29 + dx, 32 - (i % 3), a) }
            for (i in 0 until 8) { val ang = i * PI.toFloat() / 4f; val r = 3 + t * 10f; px((33 + r * kotlin.math.cos(ang)).roundToInt(), (sy - 2 + r * 0.6f * sin(ang)).roundToInt(), a, 1) }
        }
        rig.lastGr = gr
    }
}
