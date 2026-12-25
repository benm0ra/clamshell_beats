// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.AppState
import com.thorbox.app.input.NavGrid
import com.thorbox.app.input.navClickable
import com.thorbox.app.input.navTarget
import com.thorbox.app.groove.Steps
import com.thorbox.model.TrackKind

/** How many pad rows STEPS shows at once (8 fit the Thor's top screen at a tappable size). */
const val BEAT_ROWS = 8

/** The pad rows a pad track has: a drum kit's voices, or the sampler's chops (16 pads either way at most). */
fun padRowCount(state: AppState, track: Int): Int = when (state.trackKind(track)) {
    TrackKind.DRUMS -> state.drumsFor(track).kit.value.voices.size.coerceIn(1, com.thorbox.model.DRUM_SLOTS)
    else -> 16
}

/** A pad row's name: the drum voice, or PAD n with its chop's length when there is one. */
fun padRowName(state: AppState, track: Int, pad: Int): String = when (state.trackKind(track)) {
    TrackKind.DRUMS -> state.drumsFor(track).kit.value.voices.getOrNull(pad)?.name ?: "PAD ${pad + 1}"
    else -> "PAD ${pad + 1}"
}

/** The first row of the window of [BEAT_ROWS] that holds the selected pad (paged by eight). */
fun beatRowStart(state: AppState, track: Int, rowStart: Int): Int {
    val n = padRowCount(state, track)
    return rowStart.coerceIn(0, maxOf(0, n - BEAT_ROWS))
}

/**
 * STEPS for a pad track (drums, sampler): the whole beat at once, one row per sound, a column per step,
 * like a TR. Tap a cell to place or remove a hit (drag along a row to paint), brightness is velocity, ghosted
 * cells are chance steps, a small white dot marks a hit with a ratchet, a condition or locks. Hold a hit for those. Tapping a row's name selects it (and plays it, on drums): the lane strip under the
 * grid and the row tools then work on it. The playhead column is outlined.
 */
@Composable
fun BeatGrid(state: AppState, track: Int, rowStart: Int, labelWidth: Dp, modifier: Modifier) {
    val g = state.groove
    val clip = g.clips.value[track]
    val steps = Steps.count(clip.lengthTicks)
    val per = stepsPerPageFor(steps)
    val rows = minOf(BEAT_ROWS, padRowCount(state, track))
    val r0 = beatRowStart(state, track, rowStart)
    val sel = g.selectedPad(track)
    val tel = state.telemetry
    val hue = com.thorbox.app.ui.dots.hueOf(state.trackKind(track))
    // hits by (pad, step): rebuilt once per edit, not per frame
    val cells = remember(clip) {
        val a = HashMap<Int, com.thorbox.model.NoteEvent>()
        for (e in clip.notes) a[e.note * 4096 + Steps.stepOf(e, clip.lengthTicks)] = e
        a
    }
    fun selectRow(pad: Int) {
        when (state.trackKind(track)) {
            TrackKind.DRUMS -> { state.drumsFor(track).selected.intValue = pad; com.thorbox.engine.NativeEngine.drumTrigger(track, pad, 0.85f) }
            else -> state.samplerFor(track).selected.intValue = pad
        }
    }
    androidx.compose.foundation.layout.Row(modifier) {
        // the row names: tap to select (and hear it on drums)
        Column(Modifier.width(labelWidth).fillMaxHeight().padding(vertical = 2.dp)) {
            for (i in 0 until rows) {
                val pad = r0 + i
                val on = pad == sel
                Box(Modifier.weight(1f).fillMaxWidth().padding(end = 4.dp)
                    .navClickable(label = padRowName(state, track, pad)) { selectRow(pad) },
                    contentAlignment = Alignment.CenterStart) {
                    FitLines(padRowName(state, track, pad), com.thorbox.app.ui.dots.Dot.label(if (on) com.thorbox.app.ui.dots.Dot.White else com.thorbox.app.ui.dots.Dot.Mid).copy(letterSpacing = 0.sp),
                        align = androidx.compose.ui.text.style.TextAlign.Start)
                }
            }
        }
        val paint = remember { IntArray(3) }                       // painting: pad, state (1 on / 0 off), last step
        val nav = NavGrid(per, rows,
            get = { (sel - r0).coerceIn(0, rows - 1) * per + (g.cursor.intValue - g.pageStart(track, per)).coerceIn(0, per - 1) },
            set = { c -> selectRow(r0 + c / per); g.cursor.intValue = g.pageStart(track, per) + c % per },
            down = { c -> val s = g.pageStart(track, per) + c % per; if (s < steps) { g.newStroke(); g.cellToggle(track, r0 + c / per, s) } },
            alt = { c -> val s = g.pageStart(track, per) + c % per; if (s < steps && g.cellOn(track, r0 + c / per, s)) g.pinStep(s) }, altVerb = "step details",
            describe = { c -> "${padRowName(state, track, r0 + c / per)} · step ${g.pageStart(track, per) + c % per + 1}" },
            verb = "toggle", tag = "beatgrid",
            says = { c -> val s = g.pageStart(track, per) + c % per; padRowName(state, track, r0 + c / per) + ", " + stepWords(s, hitOn(g, track, r0 + c / per, s)) })
        fun cell(o: Offset, z: androidx.compose.ui.unit.IntSize): Pair<Int, Int> =
            r0 + (o.y / z.height.coerceAtLeast(1) * rows).toInt().coerceIn(0, rows - 1) to
                g.pageStart(track, per) + (o.x / z.width.coerceAtLeast(1) * per).toInt().coerceIn(0, per - 1)
        Canvas(
            Modifier.weight(1f).fillMaxHeight().bezel()
                .navTarget("STEPS", grid = nav, corner = 14f)
                .stepTouch(StepTouch(
                    down = { p, z ->
                        val (pad, st) = cell(p, z)
                        paint[2] = -1
                        if (st < steps) {
                            g.newStroke(); selectRow(pad)
                            val lit = g.cellOn(track, pad, st)
                            // an empty cell fills at once; a lit one waits to see if this is a tap (off), a drag (paint off) or a hold
                            if (!lit) g.cellToggle(track, pad, st, true)
                            paint[0] = pad; paint[1] = if (lit) 0 else 1; paint[2] = st
                            com.thorbox.app.io.Haptics.step(); g.cursor.intValue = st
                        }
                    },
                    move = { p, z ->
                        val s2 = cell(p, z).second                             // painting stays on the row it started on
                        if (paint[2] >= 0 && s2 < steps) {
                            if (paint[1] == 0) g.cellToggle(track, paint[0], paint[2], false)
                            if (s2 != paint[2]) {
                                for (k in minOf(s2, paint[2])..maxOf(s2, paint[2])) g.cellToggle(track, paint[0], k, paint[1] == 1)
                                paint[2] = s2; com.thorbox.app.io.Haptics.step()
                            }
                        }
                    },
                    hold = { _, _ -> if (paint[2] >= 0) { com.thorbox.app.io.Haptics.detent(); g.pinStep(paint[2]) } },
                    tap = { _, _ -> if (paint[2] >= 0 && paint[1] == 0) g.cellToggle(track, paint[0], paint[2], false) }))
        ) {
            tel.frame.longValue                                           // the playhead redraws each frame (draw only)
            val first = g.pageStart(track, per)
            val w = size.width / per
            val h = size.height / rows
            val play = g.stepPosition(track)
            val ph = com.thorbox.app.ui.phosphor.phosphorOn
            val gap = minOf(3.dp.toPx(), w * 0.12f, h * 0.12f)
            for (i in 0 until rows) {
                val pad = r0 + i
                val y = i * h
                if (pad == sel) drawRect(Tb.Raised.copy(alpha = if (ph) 0.35f else 0.6f), Offset(0f, y), Size(size.width, h))
                for (k in 0 until minOf(per, steps - first)) {
                    val s = first + k
                    val x = k * w
                    val e = cells[pad * 4096 + s]
                    val beat = s % 4 == 0
                    if (ph) {
                        // one look: a dot per cell; a hit is a bright dot in the track's colour, sized by velocity
                        val c = Offset(x + w / 2, y + h / 2)
                        val r = minOf(w, h) * 0.36f
                        if (e != null) {
                            val a = 0.35f + 0.65f * e.probability
                            drawCircle(if (s == play) hue.at(1f) else hue.at(0.35f + 0.6f * e.velocity).copy(alpha = a), r * (0.65f + 0.35f * e.velocity), c)
                            if (e.ratchet > 1 || e.condEvery > 1 || e.locks.isNotEmpty()) drawCircle(Tb.Text, maxOf(r * 0.25f, 1.dp.toPx()), Offset(x + w * 0.86f, y + h * 0.16f))
                        } else drawCircle(if (beat) com.thorbox.app.ui.phosphor.Ph.Hairline else com.thorbox.app.ui.phosphor.Ph.DotOff, r * 0.35f, c)
                    } else {
                        val cell = Size(w - gap * 2, h - gap * 2)
                        drawRoundRect(if (beat) Tb.Raised else Tb.Panel, Offset(x + gap, y + gap), cell, CornerRadius(4.dp.toPx()))
                        if (e != null) drawRoundRect(hue.at(0.4f + 0.55f * e.velocity).copy(alpha = 0.35f + 0.65f * e.probability),
                            Offset(x + gap, y + gap), cell, CornerRadius(4.dp.toPx()))
                    }
                }
            }
            if (play in first until first + per) {
                val x = (play - first) * w
                drawRoundRect(Tb.Text.copy(alpha = 0.7f), Offset(x + 1f, 1f), Size(w - 2f, size.height - 2f), CornerRadius(5.dp.toPx()), style = Stroke(1.5f.dp.toPx()))
            }
            // bar.beat numbers along the top edge of each beat
            for (k in 0 until minOf(per, steps - first)) {
                val s = first + k
                if (s % 4 == 0 && w * 4 > 28.dp.toPx()) drawRect(Tb.Muted.copy(alpha = 0.5f), Offset(k * w + w * 0.2f, 0f), Size(w * 0.6f, 2.dp.toPx()))
            }
        }
    }
}

/** Steps on screen: all of a pattern up to 2 bars, else one bar at a time (the same for the grid and the lane under it). */
fun stepsPerPageFor(steps: Int) = if (steps <= 32) steps else 16
