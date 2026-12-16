// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui.phosphor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.thorbox.app.AppState
import com.thorbox.model.SynthPatch
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.sin

private const val CAPY_W = 96
private const val CAPY_H = 60
private const val SCALE = 2               // his 20 × 16 sprite, each cell 2 × 2 dots
private const val CX0 = 30                // where he sits
private const val CY0 = 12
private const val KY = 46                 // the top row of the keys
private const val KX0 = 8
private const val KEYS = 16

// colour slots
private const val S_FUR = 0
private const val S_BERET = 1
private const val S_KEYS = 2
private const val S_LIT = 3
private const val S_WARM = 4

private val NOTE = arrayOf("..##.", "..#.#", "..#..", "###..", "##...")
private val ZBIG = arrayOf("#####", "...#.", "..#..", ".#...", "#####")
private val ZSMALL = arrayOf("####", "..#.", ".#..", "####")

private class CapyRig {
    var lastNote = -1
    var noteAt = -10f
    var key = -1
    var lastSound = 0f
    val notesAt = FloatArray(4) { -10f }
    var nextNote = 0
}

private fun whiteKey(note: Int): Int {
    val pc = Math.floorMod(note, 12)
    val white = intArrayOf(0, 0, 1, 1, 2, 3, 3, 4, 4, 5, 5, 6)[pc]
    return Math.floorMod(Math.floorDiv(note - 48, 12) * 7 + white, KEYS)
}

/**
 * Velvet Capy, the KEYS synth's hero: a capybara in a beret behind his keys, in dots. The synth drives him:
 *  - on the beat he leans into the swung off-beat and nods on 2 and 4 (stopped: he just breathes);
 *  - each new note lights its key and a note drifts off;
 *  - TONEWHEEL: nine drawbars stand on the lid, their heights the registration (TONE);
 *  - tremolo or the rotary (TREM) up while he plays: a speaker beside him pulses at the SPEED;
 *  - a hard-played, barky patch (BARK): sparks off the keys;
 *  - quiet for 8 s and stopped: eyes shut, Z z z.
 */
@Composable
fun CapyStage(state: AppState, patch: SynthPatch, hint: String, hintAlpha: Float, modifier: Modifier) {
    val rig = remember { CapyRig() }
    val tel = state.telemetry
    val g = state.groove
    DotStage(state, modifier, tauMs = 140f, caption = hint, captionAlpha = hintAlpha, cols = CAPY_W, rows = CAPY_H, ratio = 0.74f, setup = { f ->
        f.colors[S_FUR] = Color(0xFFD9A46A)
        f.colors[S_BERET] = Color(0xFFFFCB43)
        f.colors[S_KEYS] = Color(0xFFE8ECF1)
        f.colors[S_LIT] = Color(0xFFFFB347)
        f.colors[S_WARM] = Color(0xFF7FD6C2)
        f.bloom[S_FUR] = false; f.bloom[S_BERET] = true; f.bloom[S_KEYS] = false; f.bloom[S_LIT] = true; f.bloom[S_WARM] = true
    }) { now, _ ->
        val playing = g.transport[1] != 0.0
        val amp = tel.ampLevel.coerceIn(0f, 1f)
        rooftops(S_WARM, amp)
        val voices = tel.activeVoices
        val sounding = voices > 0 || amp > 0.02f
        if (sounding) rig.lastSound = now
        val note = tel.newestNote
        if (note != rig.lastNote) {
            if (voices > 0) {
                rig.noteAt = now; rig.key = whiteKey(note)
                rig.notesAt[rig.nextNote] = now; rig.nextNote = (rig.nextNote + 1) % rig.notesAt.size
            }
            rig.lastNote = note
        }
        val sleeping = !playing && !sounding && now - rig.lastSound > 8f
        // ---- his move, the small character's (Moves.pose) at twice the size ----
        val beats = g.transport[0] / com.thorbox.model.PPQN
        val n = floor(beats).toInt(); val b = (beats - n).toFloat(); val bar = Math.floorMod(n, 4)
        val dx = if (playing && b >= 0.66f && b < 0.92f) SCALE else 0
        val dy = if (playing && bar % 2 == 1) (if (Moves.step(Moves.nod(b)) > 0f) SCALE else 0)
            else if (sleeping && sin(now * 1.6f) > 0.4f) 1 else 0
        val blink = !sleeping && ((now + 0.7f) % 5.3f) < 0.13f
        val mask = Character.CAPYBARA.mask
        val eyes = Character.CAPYBARA.eyes
        for (y in 0 until Character.H) for (x in 0 until Character.W) {
            val c = mask[y][x]
            val v = Character.level(c); if (v == 0f) continue
            val eye = eyes.any { it[0] == x && it[1] == y }
            if (eye && (sleeping || blink) && y == eyes[0][1]) continue      // shut: only the lower lid stays
            val slot = if (y <= 2) S_BERET else S_FUR
            for (j in 0 until SCALE) for (i in 0 until SCALE)
                lift(CX0 + x * SCALE + i + dx, CY0 + y * SCALE + j + dy, if (slot == S_BERET && c == '+') 0.9f else v, slot)
        }
        // ---- the keys ----
        val litKey = if (voices > 0 || now - rig.noteAt < 0.25f) rig.key else -1
        for (x in KX0 until KX0 + KEYS * 5) {
            lift(x, KY - 1, 0.45f, S_KEYS)
            val k = (x - KX0) / 5
            if ((x - KX0) % 5 == 4) continue
            for (y in KY until KY + 9) {
                if (k == litKey) lift(x, y, 1f, S_LIT) else lift(x, y, if (y > KY + 1) 1f else 0.5f, S_KEYS)
            }
        }
        for (k in 0 until KEYS - 1) if (k % 7 in intArrayOf(0, 1, 3, 4, 5)) {
            val b0 = KX0 + k * 5 + 3
            for (x in b0..b0 + 2) for (y in KY until KY + 5) {
                if (x in 0 until cols) target[y * cols + x] = if (x == b0 + 1) 0.18f else 0f
            }
        }
        for (x in KX0 - 2 until KX0 + KEYS * 5 + 2) { lift(x, KY + 9, 0.22f, S_KEYS); lift(x, KY + 10, 0.22f, S_KEYS) }
        // ---- the organ's drawbars (TONEWHEEL): nine bars on the lid's left, taller with more TONE on the upper ones ----
        if (patch.keys.model == 2) for (d in 0 until 9) {
            val reg = patch.keys.tone.coerceIn(0f, 1f)
            val h = (3 + 7 * when { d < 3 -> 1f - 0.4f * reg; d < 5 -> 0.6f + 0.2f * reg; else -> reg * (1f - (d - 5) * 0.12f) }).toInt()
            val x = 10 + d * 2
            for (y in KY - 2 - h until KY - 2) lift(x, y, if (d < 2) 0.6f else 0.85f, if (d % 3 == 2) S_LIT else S_KEYS)
        }
        // ---- the speaker: tremolo / rotary pulsing at its speed ----
        if (patch.keys.trem > 0.02f) {
            val on = sounding || playing
            val phase = 0.5f + 0.5f * sin(now * 2f * PI.toFloat() * patch.keys.tremHz.coerceIn(0.2f, 12f))
            val v = if (on) (0.25f + 0.75f * phase * patch.keys.trem.coerceIn(0f, 1f)) else 0.18f
            for (y in 22 until 42) for (x in 80 until 90) {
                val ex = (x - 84.5f) / 5f; val ey = (y - 31.5f) / 9.5f
                val d = ex * ex + ey * ey
                if (d <= 1f && (d > 0.62f || (d < 0.18f))) lift(x, y, v, S_WARM)
            }
        }
        // ---- around him ----
        fun glyph(m: Array<String>, x0: Int, y0: Int, v: Float, slot: Int) {
            for (j in m.indices) for (i in m[j].indices) if (m[j][i] == '#') lift(x0 + i, y0 + j, v, slot)
        }
        for (t0 in rig.notesAt) {
            val u = (now - t0) / 1.2f
            if (u !in 0f..1f) continue
            glyph(NOTE, 70 + (u * 8f).toInt(), 16 - (u * 14f).toInt(), (1f - u) * 0.95f, S_KEYS)
        }
        if (sleeping) {
            val u = (now * 0.5f) % 1f
            glyph(ZBIG, 66, 9 - (u * 3).toInt(), 0.9f * (1f - u * 0.5f), S_KEYS)
            glyph(ZSMALL, 74, 4 - (u * 2).toInt(), 0.55f, S_KEYS)
        }
        if (sounding && patch.keys.bark > 0.55f && amp > 0.4f) for (i in 0 until 6) {     // bark: sparks off the keys
            val fx = KX0 + (hash01(i * 97 + (now * 9).toInt()) * KEYS * 5).toInt()
            val fy = KY - 3 - (hash01(i * 31 + (now * 9).toInt()) * 6).toInt()
            lift(fx, fy, 0.8f, S_LIT)
        }
    }
}
