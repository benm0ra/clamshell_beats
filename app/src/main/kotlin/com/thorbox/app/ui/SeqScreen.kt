// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import com.thorbox.app.input.navTarget
import android.view.MotionEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.AppState
import com.thorbox.app.groove.Lane
import com.thorbox.app.groove.Scales
import com.thorbox.app.groove.Steps
import com.thorbox.model.PitchClass
import com.thorbox.model.ScaleMode
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.runtime.getValue

private val NOTE_NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

/**
 * SEQ view: transport + groove bar, track/lane/length/scale row, the step grid, and the generator strip.
 * Step grid gestures (no modes, no menus):
 *   tap = toggle the step · drag vertically = set the current lane's value · drag across = paint values
 */
/*
 * STEPS: one screen for writing patterns.
 *  - the track strip: a chip per track in its colour (tap one to edit it), and AUTO (automation);
 *  - length and groove: the bar navigator / pattern length, then CLK, SWING, its grid, QUANT and TAP (the top bar
 *    already has play, record and the tempo, so they aren't repeated here);
 *  - the pattern: a pad track (drums, sampler) shows the whole beat, one row per sound (BeatGrid); a synth shows
 *    its note grid;
 *  - beside it, the tools for the selected row (shift, EVEN, copy to every bar, clear) or, on a synth, the key;
 *  - under it, the lane strip: VEL / PROB / GATE of the selected row (or the synth's notes), step by step, lined
 *    up with the columns above;
 *  - the generator: dice, mutate, clear, density, chance.
 */
@Composable
fun SeqScreen(state: AppState) {
    val showAuto = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val rowStart = androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val g = state.groove
    val groove = g.groove.value
    val track = g.seqTrack.intValue
    val kind = state.trackKind(track)
    val accent = kindColor(kind)
    val pad = g.isPadTrack(track)
    val clip = g.clips.value[track]
    val steps = Steps.count(clip.lengthTicks)
    val labelW = 64.dp
    val railW = 96.dp
    // the window of eight rows always holds the selected pad
    val sel = if (pad) g.selectedPad(track) else 0
    val r0 = if (!pad) 0 else if (sel in rowStart.intValue until rowStart.intValue + BEAT_ROWS) beatRowStart(state, track, rowStart.intValue)
        else beatRowStart(state, track, sel / BEAT_ROWS * BEAT_ROWS)

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        // ---- the track strip ----
        Row(Modifier.fillMaxWidth().height(40.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (LocalWide.current) SectionTag(state, Section.STEPS, Modifier.padding(start = 4.dp))
            state.tracks.value.forEachIndexed { t, tr ->
                if (tr.kind == com.thorbox.model.TrackKind.EMPTY) return@forEachIndexed
                HwButton(tr.name.take(9), Modifier.weight(1f).fillMaxHeight(), active = t == track, accent = kindColor(tr.kind),
                    minHeight = 36.dp, fontSize = 11, hPad = 4.dp) { state.selectTrackForSteps(t) }
            }
            HwButton("AUTO ${g.auto.lanes.value.size}", Modifier.fillMaxHeight(), minHeight = 36.dp, fontSize = 11, hPad = 6.dp,
                active = g.auto.lanes.value.isNotEmpty(), accent = Tb.Key) { showAuto.value = true }
            HwButton("CLK", Modifier.fillMaxHeight(), active = groove.metronome, accent = Ice.white, minHeight = 36.dp, fontSize = 11, hPad = 6.dp) { g.toggleMetronome() }
            HwButton("TAP", Modifier.fillMaxHeight(), minHeight = 36.dp, fontSize = 11, hPad = 6.dp) { g.tapTempo(android.os.SystemClock.uptimeMillis()) }
        }

        // ---- length (pad tracks: the synth's grid has its own) and groove ----
        Row(Modifier.fillMaxWidth().height(36.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (pad) BarNav(state, track, stepsPerPageFor(steps), Modifier.weight(1f).fillMaxHeight(), height = 34.dp)
            else {
                // the synth's note grid: its octave and its bars (the grid's own header is off here)
                HwButton("OCT−", Modifier.fillMaxHeight(), minHeight = 34.dp, fontSize = 11, hPad = 6.dp) { g.gridOctave.intValue = (g.gridOctave.intValue - 1).coerceIn(-3, 3) }
                HwButton("OCT+", Modifier.fillMaxHeight(), minHeight = 34.dp, fontSize = 11, hPad = 6.dp) { g.gridOctave.intValue = (g.gridOctave.intValue + 1).coerceIn(-3, 3) }
                BarNav(state, g.synthT, 16, Modifier.weight(1f).fillMaxHeight(), height = 34.dp)
            }
            DragValue("SWING", "${(groove.swing * 100).roundToInt()}%", Tb.Key, Modifier.width(84.dp).fillMaxHeight(), pxPerUnit = 900f,
                onDelta = { g.setSwing(g.groove.value.swing + it) }, onReset = { g.setSwing(0.5f) })
            HwButton(if (groove.swing16) "1/16" else "1/8", Modifier.fillMaxHeight(), minHeight = 34.dp, fontSize = 11, hPad = 6.dp) { g.toggleSwingGrid() }
            DragValue("QUANT", "${(groove.quantize * 100).roundToInt()}%", Ice.green, Modifier.width(84.dp).fillMaxHeight(), pxPerUnit = 300f,
                onDelta = { g.setQuantize(g.groove.value.quantize + it) }, onReset = { g.setQuantize(1f) })
        }

        // ---- the pattern, and the tools for what's selected in it ----
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            if (pad) BeatGrid(state, track, r0, labelW, Modifier.weight(1f).fillMaxHeight())
            else NoteGrid(state, Modifier.weight(1f).fillMaxHeight(), header = false)
            Column(Modifier.width(railW).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (pad) RowTools(state, track, sel, r0, steps) { rowStart.intValue = it } else KeyTools(state)
            }
        }

        // ---- the lane strip: the selected row's (or the synth's) values, step by step, under the columns ----
        Row(Modifier.fillMaxWidth().height(84.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Box(Modifier.width(if (pad) labelW else 34.dp))
            StepGrid(state, track, accent, Modifier.weight(1f).fillMaxHeight(), perOverride = if (pad) null else 16)
            // VEL · PROB over GATE: two rows of finger-sized keys (three stacked were 20 dp tall each)
            val lanes = Lane.entries.filter { it != Lane.NOTE }        // notes: the grid above
            Column(Modifier.width(railW).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (row in lanes.chunked(2)) Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (l in row) HwButton(l.name, Modifier.weight(1f).fillMaxHeight(), active = g.lane.value == l, accent = Ice.blue,
                        minHeight = 36.dp, minWidth = 0.dp, fontSize = 11, hPad = 2.dp) { g.lane.value = l }
                }
            }
        }

        // ---- generator ----
        val gp = g.gen.value
        // on a narrow top screen (phone SPLIT) the row scrolls sideways instead of cutting its last keys off
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().height(44.dp)) {
        val narrow = maxWidth < 600.dp
        Row(Modifier.fillMaxSize().glass(state, 12.dp).padding(3.dp)
            .then(if (narrow) Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()) else Modifier),
            horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            PatternDice(state, track, height = 38.dp, fontSize = 12)
            HwButton("MUTATE", Modifier.fillMaxHeight(), fontSize = 11) { g.mutate(track) }
            HwButton("CLEAR", Modifier.fillMaxHeight(), fontSize = 11) { g.clear(track) }
            DragValue("DENSITY", "${(gp.density * 100).roundToInt()}%", accent,
                (if (narrow) Modifier.width(110.dp) else Modifier.weight(1f)).fillMaxHeight(), pxPerUnit = 300f,
                onDelta = { g.gen.value = g.gen.value.copy(density = (g.gen.value.density + it).coerceIn(0.05f, 1f)) })
            if (!pad) {
                HwButton("${gp.rangeOctaves} OCT", Modifier.fillMaxHeight(), fontSize = 11) { g.gen.value = gp.copy(rangeOctaves = gp.rangeOctaves % 3 + 1) }
                HwButton("FIX SCALE", Modifier.fillMaxHeight(), fontSize = 11) { g.snapToScale() }
            }
            HwButton("CHANCE", Modifier.fillMaxHeight(), active = gp.probSpread, accent = Ice.green, fontSize = 11) { g.gen.value = gp.copy(probSpread = !gp.probSpread) }
            // the dice's seed: a hint at 12 sp, not a 10 % grey smudge
            Text("SEED ${g.seed.intValue % 10000}", color = Tb.Muted, fontFamily = Tb.Mono, fontSize = 12.sp, maxLines = 1, softWrap = false,
                modifier = Modifier.align(Alignment.CenterVertically).padding(end = 4.dp))
        }
        }
    }
    if (showAuto.value) AutoSheet(state, onDone = { showAuto.value = false }, modifier = Modifier.padding(6.dp))
    }
}

/**
 * Tools for the selected row of a pad track: its name, shift it a step earlier / later, EVEN (spread n hits
 * evenly over each bar), copy the bar on screen to every bar, clear the row, and page the rows by eight.
 */
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.RowTools(state: AppState, track: Int, sel: Int, r0: Int, steps: Int, page: (Int) -> Unit) {
    val g = state.groove
    val bars = (steps + 15) / 16
    val hits = g.rowHitsInBar(track, sel)
    Text(padRowName(state, track, sel).take(9), color = Tb.Text, fontFamily = Tb.Mono, fontWeight = FontWeight.Black, fontSize = 11.sp,
        maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 2.dp, top = 2.dp))
    Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        HwButton("◀", Modifier.weight(1f).fillMaxHeight(), minHeight = 24.dp, fontSize = 12, hPad = 2.dp) { g.rowShift(track, sel, -1) }
        HwButton("▶", Modifier.weight(1f).fillMaxHeight(), minHeight = 24.dp, fontSize = 12, hPad = 2.dp) { g.rowShift(track, sel, 1) }
    }
    Text("EVEN $hits", color = Tb.Muted, fontFamily = Tb.Mono, fontWeight = FontWeight.Bold, fontSize = 10.sp, modifier = Modifier.padding(start = 2.dp))
    Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        HwButton("−", Modifier.weight(1f).fillMaxHeight(), enabled = hits > 0, minHeight = 24.dp, fontSize = 13, hPad = 2.dp) { g.rowEven(track, sel, hits - 1) }
        HwButton("+", Modifier.weight(1f).fillMaxHeight(), enabled = hits < minOf(16, steps), minHeight = 24.dp, fontSize = 13, hPad = 2.dp) { g.rowEven(track, sel, hits + 1) }
    }
    HwButton("COPY ALL", Modifier.fillMaxWidth().weight(1f), enabled = bars > 1, minHeight = 24.dp, fontSize = 10, hPad = 2.dp) {
        g.rowCopyBar(track, sel, g.pageStart(track, stepsPerPageFor(steps)) / 16)
    }
    HwButton("CLR ROW", Modifier.fillMaxWidth().weight(1f), minHeight = 24.dp, fontSize = 10, hPad = 2.dp) { g.rowClear(track, sel) }
    val n = padRowCount(state, track)
    if (n > BEAT_ROWS) Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        // ▲▼ page the rows by eight, selecting the page's first row so the tools follow
        fun go(start: Int) {
            val s = start.coerceIn(0, n - BEAT_ROWS); page(s)
            when (state.trackKind(track)) {
                com.thorbox.model.TrackKind.DRUMS -> state.drumsFor(track).selected.intValue = s
                else -> state.samplerFor(track).selected.intValue = s
            }
        }
        HwButton("▲", Modifier.weight(1f).fillMaxHeight(), enabled = r0 > 0, minHeight = 24.dp, fontSize = 11, hPad = 2.dp) { go(r0 - BEAT_ROWS) }
        HwButton("▼", Modifier.weight(1f).fillMaxHeight(), enabled = r0 + BEAT_ROWS < n, minHeight = 24.dp, fontSize = 11, hPad = 2.dp) { go(r0 + BEAT_ROWS) }
    }
}

/** The key column beside a synth's note grid: AUTO (follow the sample), root and mode side by side, LOCK / FREE. */
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.KeyTools(state: AppState) {
    Text("KEY", color = Tb.Muted, fontFamily = Tb.Mono, fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.padding(start = 2.dp, top = 2.dp))
    // three rows, not four: the keys stay finger-sized even when the meters strip takes its share of the screen
    val g = state.groove
    val s = g.scale.value
    val sample by state.sample.collectAsState()          // subscribe, so the chips update when a new sample loads
    val k = state.lockKey()
    val follow = s.followSample && sample?.key != null
    val locked = state.lockAll.value
    val m = Modifier.fillMaxWidth().weight(1f)
    HwButton("AUTO", m, active = s.followSample, enabled = !locked, accent = Tb.Key, minHeight = 24.dp, fontSize = 11, hPad = 4.dp) {
        g.setScale(s.copy(followSample = !s.followSample, root = k.root, mode = k.mode))
    }
    Row(m, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        HwButton(NOTE_NAMES[k.root.ordinal], Modifier.weight(1f).fillMaxHeight(), enabled = !follow, minHeight = 24.dp, minWidth = 0.dp, fontSize = 13, hPad = 2.dp) {
            g.setScale(s.copy(root = PitchClass.entries[(s.root.ordinal + 1) % 12], followSample = false))
        }
        HwButton(Scales.label(k.mode), Modifier.weight(1f).fillMaxHeight(), enabled = !follow, minHeight = 24.dp, minWidth = 0.dp, fontSize = 12, hPad = 2.dp) {
            g.setScale(s.copy(mode = ScaleMode.entries[(s.mode.ordinal + 1) % ScaleMode.entries.size], followSample = false))
        }
    }
    HwButton(if (locked) "KEY LOCK" else if (state.keyLock.value) "LOCK" else "FREE", m, active = locked || state.keyLock.value,
        accent = if (locked) Tb.Warn else Tb.Key, minHeight = 24.dp, fontSize = 11, hPad = 4.dp) {
        if (locked) state.setLockAll(false) else { state.releaseAllKeys(); state.keyLock.value = !state.keyLock.value }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun StepGrid(state: AppState, track: Int, accent: androidx.compose.ui.graphics.Color, modifier: Modifier, perOverride: Int? = null) {
    val g = state.groove
    val clip = g.clips.value[track]
    val steps = Steps.count(clip.lengthTicks)
    val per = perOverride ?: stepsPerPageFor(steps)    // steps on screen: all of a short pattern, a bar of a long one (16 under a synth's grid)
    val byStep = Steps.byStep(g.visibleNotes(track), clip.lengthTicks)
    val lane = g.lane.value
    val laneVals = remember(clip, lane, state.sampler.selected.intValue, state.lockKey(), state.keyLock.value) {
        FloatArray(byStep.size) { i -> byStep[i]?.let { g.laneValue(track, it, lane) } ?: 0f }
    }
    val dims = remember { IntArray(2) }
    val slop = LocalViewConfiguration.current.touchSlop
    val gesture = remember { FloatArray(3) }          // downX, downY, dragging(0/1)
    val tm = rememberTextMeasurer(cacheSize = 64)
    val noteStyle = remember(Tb.palette) { TextStyle(color = Tb.Black, fontSize = 10.sp, fontWeight = FontWeight.Black) }
    val numStyle = remember(Tb.palette) { TextStyle(color = Tb.Dim, fontSize = 9.sp, fontWeight = FontWeight.Bold) }
    val tel = state.telemetry

    fun stepAt(x: Float): Int {
        val first = g.pageStart(track, per); val n = minOf(per, steps - first)
        return first + (x / dims[0].coerceAtLeast(1) * per).toInt().coerceIn(0, n - 1)
    }
    fun valueAt(y: Float) = (1f - y / dims[1].coerceAtLeast(1)).coerceIn(0f, 1f)
    // NAV: A enters the steps, ◀▶ walk them, A toggles, ▲▼ edit the lane (same steps as the play-mode D-pad)
    val laneGrid = com.thorbox.app.input.NavGrid(steps, 1,
        get = { g.cursor.intValue.coerceIn(0, steps - 1) },
        set = { g.cursor.intValue = it; val f = g.pageStart(track, per); if (it !in f until f + per) g.showPage(it / per, per) },
        down = { s -> g.stepTap(track, s) },
        vertical = { s, d ->
            val c = g.clips.value[track]
            val ev = Steps.byStep(c.notes, c.lengthTicks).getOrNull(s)
            if (ev != null) {
                val stepSize = if (lane == Lane.NOTE) 1f / 14f else 1f / 16f
                g.stepEdit(track, s, lane, (g.laneValue(track, ev, lane) + d * stepSize).coerceIn(0f, 1f))
            }
        },
        describe = { s -> "step ${s + 1} · ${lane.name}" }, verb = "toggle")

    Canvas(
        modifier.bezel()
            .onSizeChanged { dims[0] = it.width; dims[1] = it.height }
            .navTarget("STEPS", grid = laneGrid, corner = 14f)
            .pointerInteropFilter { ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { gesture[0] = ev.x; gesture[1] = ev.y; gesture[2] = 0f }
                    MotionEvent.ACTION_MOVE -> {
                        if (gesture[2] == 0f && abs(ev.y - gesture[1]) > slop) gesture[2] = 1f
                        if (gesture[2] == 1f) {
                            val s = stepAt(ev.x)
                            if (byStepHas(state, track, s)) g.stepEdit(track, s, lane, valueAt(ev.y))
                        }
                    }
                    MotionEvent.ACTION_UP -> if (gesture[2] == 0f) { val s = stepAt(ev.x); g.stepTap(track, s); g.cursor.intValue = s; com.thorbox.app.io.Haptics.step() }
                }
                true
            }
    ) {
        tel.frame.longValue                       // playhead redraws each frame (draw-only)
        if (size.width < per || size.height < 1f) return@Canvas      // squeezed to nothing: a dot pitch of 0 would mean endless rows
        val first = g.pageStart(track, per)
        val w = size.width / per
        val pad = minOf(4.dp.toPx(), w * 0.12f)
        val play = g.stepPosition(track)
        if (com.thorbox.app.ui.phosphor.phosphorOn) {
            // PHOSPHOR: each step a column of dots, lit from the bottom to the lane's value; the playhead glows
            val P = com.thorbox.app.ui.phosphor.Ph
            // one look: the track's instrument colour, deep at the bottom of a column to hot at its top
            val hue = com.thorbox.app.ui.dots.hueOf(state.trackKind(track))
            val pitch = minOf(w * 0.5f, 7.dp.toPx())
            val rows = ((size.height - pad * 2) / pitch).toInt().coerceAtLeast(4)
            val rad = pitch * 0.3f
            for (s in first until minOf(steps, first + per)) {
                val cx = (s - first) * w + w / 2
                val beat = s % 4 == 0
                val e = byStep[s]
                val lit = if (e == null) 0 else (rows * (if (lane == Lane.NOTE) 0.15f + 0.85f * laneVals[s].coerceIn(0.04f, 1f) else laneVals[s].coerceIn(0.04f, 1f))).toInt().coerceAtLeast(1)
                val alpha = if (e == null) 0f else if (lane == Lane.PROB) 1f else 0.35f + 0.65f * e.probability
                for (k in 0 until rows) {
                    val ctr = Offset(cx, size.height - pad - (k + 0.5f) * pitch)
                    if (k < lit) drawCircle(if (s == play) hue.at(1f) else hue.at(0.15f + 0.75f * k / rows).copy(alpha = alpha), rad, ctr)
                    else drawCircle(if (beat) P.Hairline else P.DotOff, rad * 0.8f, ctr)
                }
                if (s == g.cursor.intValue) drawCircle(P.TextMid, rad * 1.6f, Offset(cx, pad + pitch * 0.5f), style = Stroke(1.5f.dp.toPx()))
                if (e != null && !g.isPadTrack(track) && w > 18.dp.toPx())
                    drawTextSafe(tm, "${NOTE_NAMES[e.note % 12]}${e.note / 12 - 1}", Offset(cx - w / 2 + pad + 3.dp.toPx(), pad + 2.dp.toPx()), noteStyle)
                else if (beat && w > 14.dp.toPx()) drawTextSafe(tm, if (s % 16 == 0 && steps > 16) "${s / 16 + 1}.1" else "${s % 16 / 4 + 1}", Offset(cx - w / 2 + pad + 3.dp.toPx(), pad + 2.dp.toPx()), numStyle)
            }
            return@Canvas
        }
        for (s in first until minOf(steps, first + per)) {
            val x = (s - first) * w
            val beat = s % 4 == 0
            val e = byStep[s]
            val cell = Size(w - pad * 2, size.height - pad * 2)
            drawRoundRect(if (beat) Tb.Raised else Tb.Panel, Offset(x + pad, pad), cell, CornerRadius(6.dp.toPx()))
            if (e != null) {
                val v = laneVals[s].coerceIn(0.04f, 1f)
                val h = (size.height - pad * 2) * (if (lane == Lane.NOTE) 0.15f + 0.85f * v else v)
                val alpha = if (lane == Lane.PROB) 1f else 0.35f + 0.65f * e.probability   // uncertain steps look ghosted
                drawRoundRect(accent.copy(alpha = alpha), Offset(x + pad, size.height - pad - h), Size(cell.width, h), CornerRadius(6.dp.toPx()))
                if (!g.isPadTrack(track) && w > 18.dp.toPx())
                    drawTextSafe(tm, "${NOTE_NAMES[e.note % 12]}${e.note / 12 - 1}", Offset(x + pad + 3.dp.toPx(), size.height - pad - 16.dp.toPx()), noteStyle)
            }
            if (s == play) drawRoundRect(Tb.Text, Offset(x + pad, pad), cell, CornerRadius(6.dp.toPx()), style = Stroke(3.dp.toPx()))
            if (s == g.cursor.intValue) drawRect(Ice.blue, Offset(x + pad, pad), Size(cell.width, 3.dp.toPx()))
            if (beat && w > 14.dp.toPx()) drawTextSafe(tm, if (s % 16 == 0 && steps > 16) "${s / 16 + 1}.1" else "${s % 16 / 4 + 1}", Offset(x + pad + 3.dp.toPx(), pad + 2.dp.toPx()), numStyle)
        }
    }
}


private fun byStepHas(state: AppState, track: Int, step: Int): Boolean {
    val c = state.groove.clips.value[track]
    return state.groove.visibleNotes(track).any { Steps.stepOf(it, c.lengthTicks) == step }
}
