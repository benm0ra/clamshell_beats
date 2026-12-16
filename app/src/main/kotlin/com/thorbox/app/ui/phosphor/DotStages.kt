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
 * The instrument stages, in dots: Cool Cat on the synth page, Big Dawg on the drum page, the rat on the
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
/** Rooftops at the edges of the 96 × 60 stages. Window lights follow the instrument. */
internal fun DotField.rooftops(slot: Int, level: Float) {
    val glow = 0.18f + level.coerceIn(0f, 1f) * 0.27f
    fun block(x: Int, roof: Int, width: Int) {
        hline(x, x + width, roof, 0.27f, slot)
        vline(x, roof, 44, 0.14f, slot)
        vline(x + width, roof, 44, 0.14f, slot)
        for (r in roof + 3..43 step 3) for (c in x + 2 until x + width step 3) {
            if ((r * 7 + c * 11) % 13 < 6) px(c, r, glow, slot)
        }
    }
    block(0, 21, 11)
    block(12, 29, 9)
    block(76, 25, 7)
    block(84, 17, 11)
    // Water tank and a TV aerial.
    line(1, 12, 5, 10, 0.32f, slot)
    line(5, 10, 9, 12, 0.32f, slot)
    box(2, 13, 7, 5, 0.27f, slot)
    vline(3, 18, 20, 0.27f, slot)
    vline(7, 18, 20, 0.27f, slot)
    vline(89, 7, 16, 0.23f, slot)
    hline(86, 92, 9, 0.23f, slot)
    hline(87, 91, 11, 0.23f, slot)
    px(89, 6, glow, slot)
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
    for (r in mask.indices) { val row = mask[r]; for (c in row.indices) {
        if (blink && eyes.any { it[0] == c && it[1] == r }) continue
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
             cols: Int = STAGE_W, rows: Int = STAGE_H, ratio: Float = 0.8f, setup: (DotField) -> Unit = {},
             paint: DotField.(now: Float, dt: Float) -> Unit) {
    val field = remember(cols, rows) { DotField(cols, rows, tauMs).also(setup) }
    val paints = remember(ratio) { DotPaints(ratio) }  // bolder than the readouts: a stage is read at a glance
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
            val pitch = min(size.width / cols, size.height / rows)
            // no ghost grid on a stage: at this density it buries the characters
            field.draw(this, Offset((size.width - cols * pitch) / 2f, (size.height - rows * pitch) / 2f), pitch, paints, ghost = false)
        }
        if (caption.isNotEmpty() && captionAlpha > 0.01f)
            Text(caption, style = TextStyle(color = Ph.TextMid, fontFamily = Ph.Mono, fontSize = 11.sp),
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp, start = 10.dp, end = 10.dp).alpha(captionAlpha))
    }
}

// ------------------------------------------------------------------------------------------ Cool Cat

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

// The rain's glyphs: 3 × 5 dot characters (digits and a few letters), one row per string.
private val GLYPHS = arrayOf(
    "111101101101111", "010110010010111", "111001111100111", "111001011001111", "101101111001001", "111100111001111",
    "110101110101110", "011100100100011", "101101010101101", "111010010010010", "100100100100111", "101111101101101",
    "111101111100100", "010101111101101", "110101101101110", "111100110100111")

/** Cool Cat's frame: rain heads, note flashes, her pose (springs), and the silhouette mask, reused every frame. */
private class CatRig(val cols: Int, val rows: Int) {
    val head = FloatArray(cols / 4 + 1) { hash01(it + 40) * rows * 1.4f }
    val flashAt = FloatArray(cols / 4 + 1) { -10f }
    val mask = BooleanArray(cols * rows)
    var lastNote = -1; var noteAt = -10f; var hopAt = -10f; var swatAt = -10f; var lastSound = 0f
    var lie = 0f; var tailPh = 0f; var wasPlaying = false
}

private const val CAT_W = 140
private const val CAT_H = 50

/**
 * Cool Cat, in the code rain: a dark, side-on silhouette sitting in columns of falling dot characters that
 * break into specks round her feet; only her shades are lit. The synth drives both:
 *  - the rain: loudness sets how fast it falls, the filter cutoff how bright, each new note flashes a column
 *    (higher notes further right), an LFO ripples it;
 *  - her ears: RESO pricks them up (none: flat back);
 *  - a pounce: a pitch drop on the envelope makes her hop;
 *  - a swat: a short, plucky attack swats a paw at the rain on each note;
 *  - her fur: DRIVE raises spikes along her back;
 *  - her tail: the oscillator shape is its wave, the LFO rate how fast it swishes;
 *  - her head: the octave lifts it or tips it down;
 *  - NOISE: more specks round her feet;
 *  - quiet for 8 s and stopped: she lies down; a note or PLAY sits her back up.
 */
@Composable
fun SynthStage(state: AppState, family: SynthCategory, patch: SynthPatch, hint: String, hintAlpha: Float, modifier: Modifier) {
    val rig = remember { CatRig(CAT_W, CAT_H) }
    val tel = state.telemetry
    val g = state.groove
    DotStage(state, modifier, tauMs = 150f, caption = hint, captionAlpha = hintAlpha, cols = CAT_W, rows = CAT_H, ratio = 0.72f, setup = { f ->
        f.colors[0] = androidx.compose.ui.graphics.Color(0xFFE8ECF1)                 // stream heads, glints
        f.colors[1] = com.thorbox.app.ui.dots.Hue.ICE.at(0.55f)                       // the rain
        f.colors[2] = com.thorbox.app.ui.dots.Hue.ICE.at(0.92f)                       // her shades, a note's flash
        f.colors[3] = com.thorbox.app.ui.dots.Hue.ICE.at(0.18f)                       // the field, the specks
        f.bloom[0] = true; f.bloom[1] = false; f.bloom[2] = true; f.bloom[3] = false
    }) { now, dt ->
        val playing = g.transport[1] != 0.0
        val amp = tel.ampLevel.coerceIn(0f, 1f)
        val voices = tel.activeVoices
        val lfo = tel.lfoValue
        val v = patch.voice
        val sounding = voices > 0 || amp > 0.02f
        if (sounding) rig.lastSound = now
        val note = tel.newestNote
        if (note != rig.lastNote) {
            if (voices > 0) {
                rig.noteAt = now; rig.hopAt = now
                if (patch.ampEnv.attackMs < 40f) rig.swatAt = now
                val c = (((note - 36) / 60f).coerceIn(0f, 1f) * (rig.head.size - 1)).roundToInt()
                rig.flashAt[c] = now; rig.head[c] = 0f
            }
            rig.lastNote = note
        }
        // ---- her pose ----
        val wantLie = if (!playing && !sounding && now - rig.lastSound > 8f) 1f else 0f
        rig.lie += (wantLie - rig.lie) * min(1f, dt * (if (wantLie > rig.lie) 0.8f else 6f))
        val L = rig.lie
        val hopH = (abs(v.pitchEnvSemis) * 0.35f).coerceAtMost(7f)
        val hopT = (v.pitchEnvDecayMs / 1000f * 3f).coerceIn(0.18f, 0.6f)
        val hu = (now - rig.hopAt) / hopT
        val hop = if (hopH >= 1f && hu in 0f..1f) hopH * 4f * hu * (1f - hu) * (1f - L) else 0f
        val oct = (patch.osc1.octave + (patch.osc2.octave - patch.osc1.octave) * patch.oscMix).coerceIn(-2f, 2f)
        val bob = if (patch.lfo.target == LfoTarget.PITCH) lfo * patch.lfo.depth * 2f else 0f
        // the cat is drawn in her own 128 × 80 frame, scaled onto the stage left of centre
        val S = CAT_H / 80f; val ox = 30f; val oy = -hop * S
        val m = rig.mask; java.util.Arrays.fill(m, false)
        fun cell(x: Float, y: Float) = Pair(ox + (x - 40f) * S, oy + y * S)
        fun ell(cx: Float, cy: Float, rx: Float, ry: Float) {
            val (sx, sy) = cell(cx, cy); val srx = rx * S; val sry = ry * S
            for (yy in (sy - sry - 1).toInt()..(sy + sry + 1).toInt()) {
                if (yy !in 0 until CAT_H) continue
                for (xx in (sx - srx - 1).toInt()..(sx + srx + 1).toInt()) {
                    if (xx !in 0 until CAT_W) continue
                    val dx = (xx + 0.5f - sx) / srx; val dy = (yy + 0.5f - sy) / sry
                    if (dx * dx + dy * dy <= 1f) m[yy * CAT_W + xx] = true
                }
            }
        }
        fun tri(ax: Float, ay: Float, bx: Float, by: Float, cx: Float, cy: Float) {
            val (a1, a2) = cell(ax, ay); val (b1, b2) = cell(bx, by); val (c1, c2) = cell(cx, cy)
            for (yy in minOf(a2, b2, c2).toInt()..maxOf(a2, b2, c2).toInt() + 1) {
                if (yy !in 0 until CAT_H) continue
                for (xx in minOf(a1, b1, c1).toInt()..maxOf(a1, b1, c1).toInt() + 1) {
                    if (xx !in 0 until CAT_W) continue
                    val px = xx + 0.5f; val py = yy + 0.5f
                    val d1 = (px - b1) * (a2 - b2) - (a1 - b1) * (py - b2)
                    val d2 = (px - c1) * (b2 - c2) - (b1 - c1) * (py - c2)
                    val d3 = (px - a1) * (c2 - a2) - (c1 - a1) * (py - a2)
                    if (!((d1 < 0 || d2 < 0 || d3 < 0) && (d1 > 0 || d2 > 0 || d3 > 0))) m[yy * CAT_W + xx] = true
                }
            }
        }
        // body: sitting (L = 0) to lying along the floor (L = 1)
        ell(60f + 4f * L, 52f + 14f * L, 15f + 9f * L, 19f - 9f * L)
        ell(52f, 64f + 6f * L, 14f + 2f * L, 11f - 4f * L)
        val hx = 70f + 10f * L; val hy = 25f + 30f * L - oct * 2.5f + bob
        ell(hx, hy, 10f, 9f); ell(hx + 7f, hy + 3f, 5f, 4f)
        ell(hx - 3f, hy + 10f - 4f * L, 7f, 8f - 3f * L)
        // ears: RESO stands them up; none lays them back
        val reso = patch.resonance.coerceIn(0f, 1f)
        val earH = 6f + 13f * reso; val back = (1f - reso) * 4f
        tri(hx - 8f, hy - 3f, hx - 5f - back, hy - earH, hx + 1f, hy - 7f)
        tri(hx + 1f, hy - 7f, hx + 6f - back, hy - earH + 1f, hx + 9f, hy - 2f)
        // front leg, or a swat at the rain (a plucky attack), paws
        val st = (now - rig.swatAt) / 0.28f
        if (st in 0f..1f && L < 0.5f) {
            val k = 4f * st * (1f - st)
            for (i in 0..12) { val t = i / 12f; ell(70f + (84f - 70f) * k * t + 2f * t, 50f - (50f - 30f) * k * t + 22f * t * (1f - k), 3.2f, 3.2f) }
            ell(70f, 74f, 4f, 2f)
        } else {
            val legTop = 48f + 20f * L
            for (yy in 0..8) ell(69f + 6f * L, legTop + (74f - legTop) * yy / 8f, 3.4f, 2.2f)
            ell(71f + 8f * L, 74f, 4f, 2f)
        }
        ell(50f, 74f, 9f, 2.5f)
        // fur: DRIVE raises spikes along her back
        val spikes = (v.drive * 8f).roundToInt()
        for (i in 0 until spikes) {
            val t = (i + 0.5f) / 8f
            val bx = 47f + 16f * t; val by = 37f + 14f * L + 10f * (t - 0.5f) * (t - 0.5f) * 4f - 3f
            tri(bx - 2f, by + 2f, bx, by - 3f - 2f * v.drive, bx + 2f, by + 2f)
        }
        // tail: the oscillator's wave, swishing at the LFO rate (louder: wider)
        val shape = patch.osc1.shape + (patch.osc2.shape - patch.osc1.shape) * patch.oscMix
        rig.tailPh += dt * (0.3f + patch.lfo.rateHz.coerceIn(0.05f, 8f) * 0.5f)
        val tailAmp = 2f + 4f * amp
        for (k in 0 until 46) {
            val t = k / 46f
            val w = tailAmp * waveAt(shape, rig.tailPh + t * 1.5f) * t
            val sitX = 40f - k * 0.55f + w; val sitY = 72f - k * 1.05f
            val lieX = 40f - k * 0.9f; val lieY = 74f - 2f * t + w * 0.5f
            ell(sitX + (lieX - sitX) * L, sitY + (lieY - sitY) * L, 2.2f, 2.2f)
        }

        // ---- the rain ----
        val hz = if (voices > 0 && tel.cutoffHz > 1f) tel.cutoffHz else patch.cutoffHz
        var bright = (ln(hz / 60f) / ln(14000f / 60f)).coerceIn(0f, 1f)
        if (patch.lfo.target == LfoTarget.CUTOFF) bright = (bright + lfo * patch.lfo.depth * 0.15f).coerceIn(0f, 1f)
        val room = 0.55f + 0.45f * bright
        val speed = 3f + 26f * amp + (if (playing) 4f else 0f)                       // rows a second
        val ripple = if (patch.lfo.depth > 0.02f) patch.lfo.depth else 0f
        val floor0 = CAT_H * 0.72f
        val epoch = (now * 3f).toInt()
        for (col in rig.head.indices) {
            val x0 = col * 4
            rig.head[col] += dt * speed * (0.6f + hash01(col) * 0.9f)
            if (rig.head[col] > CAT_H + 40f) rig.head[col] = -hash01(col + epoch) * 20f
            val flash = (now - rig.flashAt[col]).let { if (it in 0f..0.6f) 1f - it / 0.6f else 0f }
            val rip = 1f + 0.35f * ripple * sin(col / 3f + tel.lfoPhase * 2f * PI.toFloat())
            for (row in -1 until CAT_H / 6 + 1) {
                val y0 = row * 6
                val dist = rig.head[col] - y0
                val lv = (if (dist < 0f) 0.3f + 0.1f * hash01(col * 13 + row) else maxOf(0.32f, 1f - dist / 40f)) * room * rip
                val isHead = dist in 0f..6f
                val gl = GLYPHS[(hash01(col * 31 + row * 7 + (if (isHead) epoch else 0)) * GLYPHS.size).toInt().coerceAtMost(GLYPHS.size - 1)]
                for (j in 0 until 5) for (i in 0 until 3) {
                    if (gl[j * 3 + i] != '1') continue
                    val x = x0 + i; val y = y0 + j
                    if (x !in 0 until CAT_W || y !in 0 until CAT_H || m[y * CAT_W + x]) continue
                    if (y > floor0 && hash01(x * 97 + y * 13) < (y - floor0) / (CAT_H - floor0) * 0.7f) continue
                    when {
                        flash > 0f && isHead -> lift(x, y, 0.6f + 0.4f * flash, 2)
                        isHead -> lift(x, y, (0.85f * room).coerceAtMost(1f), 0)
                        else -> lift(x, y, lv.coerceIn(0.05f, 1f), 1)
                    }
                }
            }
        }
        // the field between the glyphs glows faintly, so the only true dark is her
        for (y in 0 until CAT_H) for (x in 0 until CAT_W) {
            val i = y * CAT_W + x
            if (m[i]) continue
            if (y > floor0 && hash01(x * 53 + y * 7) < (y - floor0) / (CAT_H - floor0) * 0.8f) continue
            lift(x, y, 0.07f, 3)
        }
        // specks round her feet (NOISE adds more)
        val specks = 90 + (v.noise * 260).toInt()
        val (fx, fy) = cell(56f, 76f)
        for (i in 0 until specks) {
            val a = hash01(i) * 2f * PI.toFloat(); val r = (6f + Math.pow(hash01(i + 300).toDouble(), 0.6).toFloat() * 22f)
            val x = (fx + kotlin.math.cos(a) * r * 1.6f).roundToInt(); val y = (fy + sin(a) * r * 0.4f).roundToInt()
            if (x in 0 until CAT_W && y in 0 until CAT_H && !m[y * CAT_W + x]) lift(x, y, 0.25f + 0.6f * hash01(i + 9), if (i % 3 == 0) 1 else 3)
        }
        // her shades: with a glint across the bar
        val (sx, sy) = cell(hx + 2f, hy - 1f)
        val sw = (9f * S).roundToInt().coerceAtLeast(3)
        for (i in 0 until sw) { lift(sx.roundToInt() + i, sy.roundToInt(), 1f, 2) }
        lift(sx.roundToInt() - 1, sy.roundToInt(), 0.6f, 2)
        val x = sx.roundToInt()
        val y = sy.roundToInt()
        // Side profile. The rim, whiskers and collar stay attached through octave shifts and hops.
        hline(x, x + sw - 2, y + 1, 0.7f, 2)
        line(x + sw - 2, y + 3, x + sw + 4, y + 2, 0.8f, 0)
        line(x + sw - 2, y + 4, x + sw + 3, y + 5, 0.8f, 0)
        if (L < 0.5f) {
            line(x - 6, y + 5, x - 1, y + 7, 0.8f, 2)
            line(x - 1, y + 7, x + 1, y + 6, 0.8f, 2)
            px(x - 1, y + 8, 1f, 0)
        }
        val glint = if (playing) ((((g.transport[0] / com.thorbox.model.PPQN) % 4.0) / 4.0) * sw).toInt() else if (L < 0.5f && !blinking(now, 4.3f, 0f)) 1 else -1
        if (glint in 0 until sw) lift(sx.roundToInt() + glint, sy.roundToInt(), 1f, 0)
    }
}

// ------------------------------------------------------------------------------------------ Big Dawg

/** The kit pieces a drum voice maps to (Big Dawg himself and the kit are drawn in BigDawg.kt). */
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
    val light = remember { KitLight(BooleanArray(Piece.entries.size), FloatArray(Piece.entries.size), FloatArray(Piece.entries.size)) }
    // direction C (BigDawg.kt): a finer stage, him in white, the chain and paw in gold, the kit as embers that flash fire
    DotStage(state, modifier, cols = DAWG_W, rows = DAWG_H, ratio = 0.7f, setup = { f ->
        f.colors[GOLD] = androidx.compose.ui.graphics.Color(0xFFFFC814)
        f.colors[EMBER] = androidx.compose.ui.graphics.Color(0xFFFF2800)
        f.colors[FIRE] = androidx.compose.ui.graphics.Color(0xFFFF9A12)
        f.bloom[GOLD] = false; f.bloom[EMBER] = false; f.bloom[FIRE] = true
    }) { now, _ ->
        val voices = drums.kit.value.voices
        val n = minOf(voices.size, com.thorbox.model.DRUM_SLOTS, rig.seen.size)
        java.util.Arrays.fill(light.present, false)
        for (s in 0 until n) {
            val k = kitOf(voices[s].model, voices[s].name, voices[s].tune).ordinal
            if (!light.present[k]) light.grow[k] = (-voices[s].tune / 12f).coerceIn(-1f, 1.5f)
            light.present[k] = true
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
        for (k in Kit.entries) light.lit[k.ordinal] = lit(k)
        val kick = lit(Kit.KICK)
        val playing = state.groove.transport[1] != 0.0
        if (playing && !rig.wasPlaying) rig.startAt = now
        rig.wasPlaying = playing
        // his head drops on the kick (and bobs up when the transport starts)
        val dy = (if (kick > 0.45f) 1f else 0f) - (if (now - rig.startAt in 0f..0.25f) 1f else 0f)
        // a hard kick (velocity ≥ 0.9) hypes him: eyes flare fire, jaw drops; idle, he blinks
        val hype = kick > 0.6f && rig.vel[Kit.KICK.ordinal] >= 0.9f
        rooftops(FIRE, kick)
        dawgBody(dy)
        dawgKit(light, hatOpen = lit(Kit.HAT) > 0.4f)
        dawgHead(dy, eyes = if (hype) FIRE else WHITE, blink = !hype && blinking(now, 5.1f, 1.7f), mouth = hype)
        // paws: each to the piece it last played, back to rest after
        fun paw(left: Boolean, at: Float, kit: Kit) {
            val restX = if (left) 27f else 69f; val restY = 45f + dy
            val (tx, ty) = pieceAt(Piece.entries[kit.ordinal], restX, restY)
            val t = now - at
            val k = if (t in 0f..0.35f) 1f - t / 0.35f else 0f
            dawgArm(left, dy, restX + (tx - restX) * k, restY + (ty - restY) * k)
        }
        paw(true, rig.lAt, rig.lKit)
        paw(false, rig.rAt, rig.rKit)
    }
}

// ------------------------------------------------------------------------------------------ the rat

private class RatRig { var lastTrig = -1; var hitAt = -10f; var y = 0f; var vy = 0f; var lastGr = 0f; var calmSince = 0f }

/** The rat lying flat, side-on, nose left ('#' outline, ':' body, 'p' pink: nose, ear, tail; 'o' his eye). */
private val RAT_FLAT = arrayOf(
    "......##................", "....#####.....######....", "...#:::::#####::::::##..", ".p#:o:::::::::::::::::#.",
    "p#::::::::::::::::::::#.", ".##:::::::::::::::::::#p", "...##::#########::::##.p", ".....##.........###...pp",
    "....................ppp.")

/**
 * The rat and the trap. Every duck is a snap: the bar slams down as far as the mix ducks (the engine's real
 * gain reduction) and pins him flat, X-eyed under a deep one (18 dB and more). As the mix recovers he shoves
 * the bar back up and crawls out; free, he stands beside the trap with the cheese he stole. The sign shows
 * the dB he's ducking.
 */
@Composable
fun DuckStage(state: AppState, modifier: Modifier) {
    val rig = remember { RatRig() }
    val g = state.groove
    DotStage(state, modifier, tauMs = 70f, setup = { f ->
        f.crewPalette(Character.RAT)
        f.colors[1] = androidx.compose.ui.graphics.Color(0xFFFFA032)       // the board
        f.colors[2] = androidx.compose.ui.graphics.Color(0xFFFF2D3A)       // the logo, X eyes, a deep duck
        f.colors[3] = androidx.compose.ui.graphics.Color(0xFFFFC828)       // the cheese
        f.bloom[1] = false; f.bloom[2] = true; f.bloom[3] = false
    }) { now, dt ->
        val d = g.duck.value
        val gr = if (d.on) g.duckGrDb else 0f
        if (g.duckTriggers != rig.lastTrig) { if (d.on && g.duckTriggers > rig.lastTrig && rig.lastTrig >= 0) rig.hitAt = now; rig.lastTrig = g.duckTriggers }
        // the bar is a spring chasing the duck: it snaps down fast, and he pushes it back up as the mix recovers
        val target = (gr / 18f).coerceIn(0f, 1f)
        val k = if (target > rig.y) 900f else 120f; val damp = if (target > rig.y) 40f else 12f
        rig.vy += ((target - rig.y) * k - rig.vy * damp) * dt
        rig.y = (rig.y + rig.vy * dt).coerceIn(0f, 1.05f)
        val p = rig.y
        val steel = 0
        for (x in 0 until STAGE_W step 2) px(x, 39, 0.12f)                                 // the floor
        // the board, its grain, the red V
        box(4, 32, 40, 5, 0.6f, 1, fill = 0.2f)
        for (x in 7..41 step 4) px(x, 34, 0.35f, 1)
        px(8, 33, 0.95f, 2); px(9, 34, 0.95f, 2); px(10, 35, 0.95f, 2); px(11, 34, 0.95f, 2); px(12, 33, 0.95f, 2)
        // the bait plate and cheese (gone when he's free: he's holding it)
        val caught = p > 0.45f
        hline(20, 26, 31, 0.5f, steel)
        if (caught) { hline(21, 24, 30, 0.9f, 3); hline(21, 23, 29, 0.9f, 3); px(21, 28, 0.9f, 3) }
        // the spring at the hinge, the bar swinging from set (flat back) to shut (across his neck)
        val hx = 12f; val hy = 30f
        oval(hx, hy, 2.2f, 2.2f, 0.9f, steel); px(hx.toInt(), hy.toInt(), 0.6f, steel)
        val ang = (178f - 168f * p) * PI.toFloat() / 180f
        val len = 30f
        val ex = hx + len * kotlin.math.cos(ang); val ey = hy - len * sin(ang)
        for (i in 0..60) { val t = i / 60f; splat(hx + (ex - hx) * t, hy + (ey - hy) * t, 0.95f, steel); splat(hx + (ex - hx) * t, hy + (ey - hy) * t - 1f, 0.45f, steel) }
        if (caught) {
            // pinned flat under the bar, nose at the bait; as it lifts he slides back out
            val out = ((1f - p) / 0.55f).coerceIn(0f, 1f)
            val rx = 25 + (out * 12f).roundToInt()
            for ((j, row) in RAT_FLAT.withIndex()) for ((i, ch) in row.withIndex()) when (ch) {
                '#' -> px(rx + i, 22 + j, 0.95f); ':' -> px(rx + i, 22 + j, 0.3f)
                'p' -> px(rx + i, 22 + j, 0.9f, 5)
                'o' -> if (gr >= 18f) { px(rx + i - 1, 22 + j - 1, 1f, 2); px(rx + i + 1, 22 + j - 1, 1f, 2); px(rx + i, 22 + j, 1f, 2); px(rx + i - 1, 22 + j + 1, 1f, 2); px(rx + i + 1, 22 + j + 1, 1f, 2) }
                       else px(rx + i, 22 + j, 1f)
            }
            // the snap: impact marks over the bar
            val t = now - rig.hitAt
            if (t in 0f..0.3f && gr >= 6f) { val a = 1f - t / 0.3f; for (s in intArrayOf(-1, 1)) { px((ex + s * 3).roundToInt(), (ey - 4).roundToInt(), a); px((ex + s * 5).roundToInt(), (ey - 5).roundToInt(), a) } }
        } else {
            // free: standing beside the trap with the cheese he took, blinking; now and then a bite
            if (gr > 1f) rig.calmSince = now
            val nibble = now - rig.calmSince > 2f && ((now - rig.calmSince) % 3f) < 0.45f
            val blink = blinking(now, 3.7f, 0.9f)
            val ry = 15 + (p * 8f).roundToInt()
            head(Character.RAT, 43, ry, 0.95f, blink)
            val cy = ry + 11 - (if (nibble) 3 else 0)
            hline(40, 42, cy, 0.9f, 3); hline(40, 41, cy - 1, 0.9f, 3); px(40, cy - 2, 0.9f, 3)
        }
        // the sign: how many dB he's ducking
        box(44, 2, 18, 10, 0.35f)
        val txt = if (d.on) (gr.roundToInt().coerceIn(0, 99)).toString() else "--"
        DotFont.write(this, txt, 53 - DotFont.width(txt) / 2, 3, 0.95f, if (gr > 12f) 2 else 0)
        rig.lastGr = gr
    }
}
