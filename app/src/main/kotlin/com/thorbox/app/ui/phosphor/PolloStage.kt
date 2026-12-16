// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui.phosphor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.thorbox.app.AppState
import com.thorbox.model.SynthPatch
import kotlin.math.abs
import kotlin.math.sin

private const val POLLO_W = 96
private const val POLLO_H = 60
private const val KY = 46                 // the top row of the keys
private const val KX0 = 8                 // the first key's column
private const val KEYS = 16               // white keys, five dots apart

// colour slots
private const val S_BODY = 0
private const val S_COMB = 1
private const val S_ORANGE = 2
private const val S_HACKLE = 3
private const val S_TAIL = 4
private const val S_KEYS = 5
private const val S_GLOW = 6

private val NOTE = arrayOf("..##.", "..#.#", "..#..", "###..", "##...")
private val ZBIG = arrayOf("#####", "...#.", "..#..", ".#...", "#####")
private val ZSMALL = arrayOf("####", "..#.", ".#..", "####")

private class PolloRig {
    var lastNote = -1
    var noteAt = -10f
    var key = -1
    var lastSound = 0f
    val notesAt = FloatArray(4) { -10f }      // floating notes: when each left his beak
    var nextNote = 0
}

/** Which white key (0..15) a MIDI note lands on: C3 is the first, wrapping every 16 white keys. */
private fun whiteKey(note: Int): Int {
    val pc = Math.floorMod(note, 12)
    val white = intArrayOf(0, 0, 1, 1, 2, 3, 3, 4, 4, 5, 5, 6)[pc]
    val octave = Math.floorDiv(note - 48, 12)
    return Math.floorMod(octave * 7 + white, KEYS)
}

/**
 * Pollo Asada, the FM synth's hero: a rooster on an electric piano, in dots. The synth drives him:
 *  - each new note: he pecks, the key under his beak lights orange and a note floats off;
 *  - TONE up while a sound plays (bright, bell-like FM): he crows, chest out, in a warm glow;
 *  - low, loud notes (FM bass): he hops off the keys, wing up, feathers flying;
 *  - quiet for 8 s and stopped: he tucks his head in and sleeps (Z z z); a note wakes him;
 *  - otherwise he stands and pecks at crumbs on the lid.
 * His poses are the approved canvas drawings, baked dot for dot (PolloPoses.kt).
 */
@Composable
fun PolloStage(state: AppState, patch: SynthPatch, hint: String, hintAlpha: Float, modifier: Modifier) {
    val rig = remember { PolloRig() }
    val tel = state.telemetry
    val g = state.groove
    DotStage(state, modifier, tauMs = 140f, caption = hint, captionAlpha = hintAlpha, cols = POLLO_W, rows = POLLO_H, ratio = 0.74f, setup = { f ->
        f.colors[S_BODY] = Color(0xFFECE8DE)
        f.colors[S_COMB] = Color(0xFFFF5047)
        f.colors[S_ORANGE] = Color(0xFFFF8A1E)
        f.colors[S_HACKLE] = Color(0xFFFFDE8C)
        f.colors[S_TAIL] = Color(0xFF5AC8B2)
        f.colors[S_KEYS] = Color(0xFFE8ECF1)
        f.colors[S_GLOW] = Color(0xFFC89A3A)
        f.bloom[S_BODY] = false; f.bloom[S_COMB] = true; f.bloom[S_ORANGE] = true; f.bloom[S_HACKLE] = false
        f.bloom[S_TAIL] = false; f.bloom[S_KEYS] = false; f.bloom[S_GLOW] = false
    }) { now, _ ->
        val playing = g.transport[1] != 0.0
        val amp = tel.ampLevel.coerceIn(0f, 1f)
        rooftops(S_GLOW, amp)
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
        // ---- his pose ----
        val sleeping = !playing && !sounding && now - rig.lastSound > 8f
        val bass = sounding && voices > 0 && note < 48 && amp > 0.35f
        val bright = sounding && patch.fm.tone >= 0.55f && amp > 0.25f
        val pecking = now - rig.noteAt < 0.16f
        val pose = when {
            sleeping -> PolloPoses.SLEEPY
            bass -> PolloPoses.BASS
            pecking -> PolloPoses.PECK
            bright -> PolloPoses.BELL
            else -> PolloPoses.IDLE
        }
        val hop = if (bass) -(abs(sin(now * 7f)) * 2.5f).toInt() else 0
        val breathe = if (sleeping) (if (sin(now * 1.6f) > 0.4f) 1 else 0) else 0

        // the warm glow behind a bright crow
        if (bright && !pecking && !bass) {
            for (y in 0 until KY) for (x in 14 until 86) {
                val dx = (x - 50) / 34f; val dy = (y - 24) / 26f
                val d = dx * dx + dy * dy
                if (d < 1f && hash01(y * 131 + x + ((now * 6).toInt() * 7919)) < (1f - d) * 0.5f) lift(x, y, 0.35f + 0.4f * (1f - d), S_GLOW)
            }
        }
        // him
        for (r in pose.indices) {
            val row = pose[r]
            for (c in row.indices) {
                val ch = row[c]
                if (ch == '.') continue
                val (slot, v) = when (ch) {
                    'B' -> S_BODY to 1f; 's' -> S_BODY to 0.62f; 'w' -> S_BODY to 0.8f; 'f' -> S_BODY to 0.85f; 'i' -> S_BODY to 1f
                    'h' -> S_HACKLE to 1f; 't' -> S_TAIL to 0.7f; 'T' -> S_TAIL to 1f
                    'C' -> S_COMB to 1f; 'c' -> S_COMB to 0.55f; 'k' -> S_ORANGE to 0.9f; 'l' -> S_ORANGE to 0.8f
                    else -> S_BODY to 0.5f
                }
                lift(c, r + hop + breathe, v, slot)
            }
        }
        // ---- the electric piano ----
        val litKey = if (voices > 0 || now - rig.noteAt < 0.25f) rig.key else -1
        for (x in KX0 until KX0 + KEYS * 5) {
            lift(x, KY - 1, 0.45f, S_KEYS)                                    // the lid
            val k = (x - KX0) / 5
            if ((x - KX0) % 5 == 4) continue
            for (y in KY until KY + 9) {
                if (k == litKey) lift(x, y, 1f, S_ORANGE) else lift(x, y, if (y > KY + 1) 1f else 0.5f, S_KEYS)
            }
        }
        for (k in 0 until KEYS - 1) if (k % 7 in intArrayOf(0, 1, 3, 4, 5)) {     // black keys: dark gaps
            val b0 = KX0 + k * 5 + 3
            for (x in b0..b0 + 2) for (y in KY until KY + 5) {
                val i = y * cols + x
                if (x in 0 until cols) target[i] = if (x == b0 + 1) 0.18f else 0f
            }
        }
        for (x in KX0 - 2 until KX0 + KEYS * 5 + 2) { lift(x, KY + 9, 0.22f, S_KEYS); lift(x, KY + 10, 0.22f, S_KEYS) }
        // ---- around him ----
        fun glyph(m: Array<String>, x0: Int, y0: Int, v: Float, slot: Int) {
            for (j in m.indices) for (i in m[j].indices) if (m[j][i] == '#') lift(x0 + i, y0 + j, v, slot)
        }
        // floating notes: up and away from his beak over 1.2 s
        for (t0 in rig.notesAt) {
            val u = (now - t0) / 1.2f
            if (u !in 0f..1f) continue
            val bx = if (pose === PolloPoses.PECK) 76 else 70
            val by = if (pose === PolloPoses.PECK) 30 else 6
            glyph(NOTE, bx + (u * 10f).toInt(), by - (u * 14f).toInt(), (1f - u) * 0.95f, S_KEYS)
        }
        if (sleeping) {
            val u = (now * 0.5f) % 1f
            glyph(ZBIG, 66, 9 - (u * 3).toInt(), 0.9f * (1f - u * 0.5f), S_KEYS)
            glyph(ZSMALL, 74, 4 - (u * 2).toInt(), 0.55f, S_KEYS)
        } else if (!sounding) {
            for (x in intArrayOf(66, 71, 75)) lift(x, KY - 2, 0.45f, S_KEYS)    // crumbs
        }
        if (bass) for (i in 0 until 8) {                                         // feathers drifting down
            val fx = 14 + (hash01(i * 97) * 66).toInt()
            val fy = ((hash01(i * 31) * 30 + now * 9f) % 34f).toInt()
            lift(fx, fy, 0.7f, S_BODY)
        }
    }
}
