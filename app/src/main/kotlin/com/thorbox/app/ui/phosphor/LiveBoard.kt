// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui.phosphor

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.AppState
import com.thorbox.app.groove.STEP_TICKS
import com.thorbox.app.input.talkAsk
import com.thorbox.app.ui.dots.Hue
import com.thorbox.app.viz.VizData
import com.thorbox.model.PPQN
import com.thorbox.model.TRACK_COUNT
import com.thorbox.model.TrackKind
import java.util.Locale
import kotlin.math.floor
import kotlin.math.log10

/**
 * VISUAL → LIVE: the song at a glance, in dots. One dot field over the whole screen, so everything fades
 * like phosphor:
 *  - the header: where you are (bar.beat), the tempo and the mix's short-term loudness in the big dot
 *    digits, and the bar's 16 steps with the playing one lit;
 *  - TRACKS: every track's level, left and right, in its instrument's colour (caution yellow from −6 dBFS,
 *    record red from −1), with a peak-hold dot; muted tracks stay dark;
 *  - SPECTRUM: the mix's spectrum as dot bars in VISUAL's neon, with falling peak caps;
 *  - the scope: the waveform drawn across the bottom, leaving trails.
 * It replaced PLASMA, which was pretty but said nothing and wasn't in the dot look.
 */
@Composable
fun LiveBoard(state: AppState, modifier: Modifier) {
    val v = state.viz
    val tel = state.telemetry
    val g = state.groove
    val paints = remember { DotPaints(0.62f) }
    val holder = remember { arrayOfNulls<DotField>(1) }
    val hold = remember { FloatArray(2 * TRACK_COUNT) }          // peak-hold level per channel side, and when it was set
    val holdAt = remember { FloatArray(2 * TRACK_COUNT) }
    val clock = remember { FloatArray(1) }
    val loud = remember { FloatArray(8) }
    val tm = rememberTextMeasurer(cacheSize = 48)
    val label = remember { TextStyle(color = Ph.TextMid, fontSize = 10.sp, fontFamily = Ph.Mono, fontWeight = FontWeight.Black, letterSpacing = 0.5.sp) }
    val words = remember { ArrayList<BoardWord>() }                       // this frame's labels: drawn last, each on its own black
    Canvas(modifier.talkAsk("The song at a glance") { com.thorbox.app.ui.boardWords(state) }) {
        tel.frame.longValue                                                    // redraw every frame
        val now = tel.timeSec
        val dt = ((now - clock[0]) * 1000f).coerceIn(0f, 100f); clock[0] = now
        // at least ~96 dots across, so the readouts fit a narrow screen too (smaller dots there)
        val pitch = minOf(7.dp.toPx(), size.width / 96f)
        val cols = (size.width / pitch).toInt().coerceAtLeast(40)
        val rows = (size.height / pitch).toInt().coerceAtLeast(30)
        val f = holder[0]?.takeIf { it.cols == cols && it.rows == rows } ?: DotField(cols, rows, tauMs = 170f).also {
            it.colors[S_SAMPLER] = Hue.AURORA.at(0.72f); it.colors[S_SYNTH] = Hue.ICE.at(0.72f)
            it.colors[S_DRUMS] = Hue.FIRE.at(0.62f); it.colors[S_NEON] = Hue.NEON.at(0.7f)
            holder[0] = it
        }
        f.clear(); words.clear()
        val ox = (size.width - cols * pitch) / 2f; val oy = (size.height - rows * pitch) / 2f
        fun cellX(c: Int) = ox + c * pitch
        fun cellY(r: Int) = oy + r * pitch
        val playing = g.playing.value

        // ---- header: position · tempo · loudness, then the bar's steps ----
        val beats = if (playing) floor(g.loopTick / PPQN).toInt() else 0
        val pos = "${beats / 4 + 1}.${beats % 4 + 1}"
        val bpm = String.format(Locale.US, "%.1f", g.groove.value.bpm)
        com.thorbox.engine.NativeEngine.loudness(loud)
        val lufs = if (loud[1] <= -70f) "--" else String.format(Locale.US, "%.1f", loud[1])
        var c = 1
        val top = 2
        val fields = arrayOf(pos to "BAR.BEAT", bpm to "BPM", lufs to "LUFS")
        for ((text, name) in fields) {
            DotFont.write(f, text, c, top, 1f)
            words += BoardWord(tm.measure(name, label), cellX(c), cellY(top + DotFont.H + 1))
            c += maxOf(DotFont.width(text), 10) + 4
        }
        // the 16 steps: 2-dot blocks, a gap between beats; the playing step white, steps already played dim
        val step = if (playing) floor(g.loopTick / STEP_TICKS).toInt() % 16 else -1
        val stepsW = 16 * 3 + 3
        val s0 = cols - stepsW - 1
        if (s0 > c) {
            for (i in 0 until 16) {
                val x = s0 + i * 3 + i / 4
                val vv = when { i == step -> 1f; step >= 0 && i < step -> 0.32f; i % 4 == 0 -> 0.2f; else -> 0.1f }
                val slot = if (i == step) S_WHITE else 0
                for (dx in 0..1) for (dy in 0..1) f.lift(x + dx, top + 2 + dy, vv, slot)
            }
            words += BoardWord(tm.measure("STEPS", label), cellX(s0), cellY(top + DotFont.H + 1))
        }

        // ---- body: TRACKS (left) and SPECTRUM (right) ----
        val bodyTop = top + DotFont.H + 7                                     // room for the header's labels above the body's
        val scopeH = (rows * 0.2f).toInt().coerceIn(6, 14)
        val bodyBot = rows - scopeH - 4                                       // exclusive
        val bodyH = bodyBot - bodyTop
        val tracks = (0 until TRACK_COUNT).filter { state.trackKind(it) != TrackKind.EMPTY }
        // each track's column is as wide as its name needs (L L R R meter, then room for the label), as long as
        // the spectrum keeps at least half the board; past that the names shorten to fit the meters
        val names = tracks.map { (state.tracks.value.getOrNull(it)?.name ?: "T${it + 1}").uppercase() }
        fun cellsFor(n: String) = kotlin.math.ceil(tm.measure(n, label).size.width / pitch).toInt() + 1
        val budget = (cols / 2 - 2).coerceAtLeast(6 * tracks.size)
        var nameLen = 7
        while (nameLen > 3 && tracks.isNotEmpty() && names.sumOf { maxOf(6, cellsFor(it.take(nameLen))) } > budget) nameLen--
        var x = 1
        if (bodyH >= 6) {
            for (t in tracks) {
                val kind = state.trackKind(t)
                val slot = when (kind) { TrackKind.SAMPLER -> S_SAMPLER; TrackKind.SYNTH -> S_SYNTH; TrackKind.DRUMS -> S_DRUMS; else -> S_NEON }
                val muted = g.channels.value.getOrNull(t)?.mute == true
                for (side in 0..1) {
                    val i = 2 * t + side
                    val u = levelUnit(g.meters.getOrElse(i) { 0f })
                    if (u >= hold[i] || now - holdAt[i] > 1.2f) {
                        if (u >= hold[i]) { hold[i] = u; holdAt[i] = now } else hold[i] = maxOf(u, hold[i] - 0.015f)
                    }
                    val lit = (u * bodyH).toInt()
                    for (k in 0 until lit) {
                        val r = bodyBot - 1 - k
                        val at = (k + 0.5f) / bodyH
                        val sl = when { at >= UNIT_M1 -> S_RED; at >= UNIT_M6 -> S_CAUTION; else -> slot }
                        val vv = if (muted) 0.18f else 0.55f + 0.45f * at
                        for (dx in 0..1) f.lift(x + side * 2 + dx, r, vv, sl)
                    }
                    if (hold[i] > 0.02f && !muted) {
                        val r = bodyBot - 1 - (hold[i] * bodyH).toInt().coerceIn(0, bodyH - 1)
                        for (dx in 0..1) f.lift(x + side * 2 + dx, r, 1f, S_WHITE)
                    }
                }
                val name = names[tracks.indexOf(t)].take(nameLen)
                words += BoardWord(tm.measure(name, label), cellX(x), cellY(bodyBot + 1), dim = muted)
                x += maxOf(6, cellsFor(name))
            }
            words += BoardWord(tm.measure("TRACKS", label), cellX(1), cellY(bodyTop - 2))
        }
        // spectrum: the rest of the width, VizData.BANDS bands
        val specX0 = x + 2
        val specW = cols - 1 - specX0
        if (bodyH >= 6 && specW >= VizData.BANDS / 2) {
            // the bands share the whole width (a band's columns can differ by one), so nothing is left blank on the right
            val drawn = minOf(VizData.BANDS, specW)
            for (b in 0 until drawn) {
                val band = b * VizData.BANDS / drawn
                val bx0 = specX0 + b * specW / drawn
                val bw = specX0 + (b + 1) * specW / drawn - bx0
                val lit = (v.bands[band].coerceIn(0f, 1f) * bodyH).toInt()
                val colsOf = if (bw >= 3) bw - 1 else bw
                for (k in 0 until lit) {
                    val at = (k + 0.5f) / bodyH
                    for (dx in 0 until colsOf) f.lift(bx0 + dx, bodyBot - 1 - k, 0.45f + 0.55f * at, S_NEON)
                }
                val pr = bodyBot - 1 - (v.peaks[band].coerceIn(0f, 1f) * bodyH).toInt().coerceIn(0, bodyH - 1)
                if (v.peaks[band] > 0.02f) for (dx in 0 until colsOf) f.lift(bx0 + dx, pr, 1f, S_WHITE)
            }
            words += BoardWord(tm.measure("SPECTRUM", label), cellX(specX0), cellY(bodyTop - 2))
            words += BoardWord(tm.measure("LOW", label), cellX(specX0), cellY(bodyBot + 1))
            val hi = tm.measure("HIGH", label)
            words += BoardWord(hi, cellX(specX0 + specW) - hi.size.width, cellY(bodyBot + 1))
        }

        // ---- the scope: the waveform across the bottom ----
        val midR = rows - 2 - scopeH / 2
        // the scope scales to what's playing (a quiet mix still draws a wave), up to 8× and never past the strip
        var wpk = 0f; for (x in v.wave) { val a = kotlin.math.abs(x); if (a > wpk) wpk = a }
        val amp = scopeH / 2f / wpk.coerceIn(0.125f, 1f)
        for (col in 1 until cols - 1) {
            val s = v.wave[(col - 1) * VizData.WAVE / (cols - 2)].coerceIn(-1f, 1f)
            f.splat(col.toFloat(), midR - s * amp, if (playing) 0.9f else 0.35f, S_NEON)
        }
        // a beat flash along the scope's baseline
        if (playing && v.beat > 0.1f) for (col in 1 until cols - 1 step 2) f.lift(col, rows - 1, 0.5f * v.beat, S_NEON)

        f.step(dt)
        f.draw(this, Offset(ox, oy), pitch, paints)
        for (w in words) {
            drawRect(Color.Black, Offset(w.x - 2.dp.toPx(), w.y), androidx.compose.ui.geometry.Size(w.text.size.width + 4.dp.toPx(), w.text.size.height.toFloat()))
            drawText(w.text, topLeft = Offset(w.x, w.y), alpha = if (w.dim) 0.6f else 1f)
        }
    }
}

/** A label waiting to be drawn over the field ([dim]: a muted track's). */
private class BoardWord(val text: androidx.compose.ui.text.TextLayoutResult, val x: Float, val y: Float, val dim: Boolean = false)

/** A meter's peak (linear) on the board's scale: −48 dBFS at the bottom, +3 at the top, even in dB. */
internal fun levelUnit(peak: Float): Float {
    if (peak <= 1e-5f) return 0f
    val db = 20f * log10(peak)
    return ((db + 48f) / 51f).coerceIn(0f, 1f)
}
private val UNIT_M6 = levelUnit(0.5012f)        // −6 dBFS
private val UNIT_M1 = levelUnit(0.8913f)        // −1 dBFS

// colour slots in the board's field: 0 the phosphor white, 1 accent (white, glows), 2 record red, 3 caution,
// then each instrument's hue and VISUAL's neon
private const val S_WHITE = 1
private const val S_RED = 2
private const val S_CAUTION = 3
private const val S_SAMPLER = 4
private const val S_SYNTH = 5
private const val S_DRUMS = 6
private const val S_NEON = 7
