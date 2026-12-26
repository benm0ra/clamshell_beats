// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import com.thorbox.app.input.navTarget
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.AppState
import com.thorbox.app.input.navClickable
import com.thorbox.app.ui.dots.Dot
import com.thorbox.app.ui.dots.DotKey
import com.thorbox.app.ui.dots.dotKeyFace
import com.thorbox.app.groove.Lane
import com.thorbox.app.groove.Scales
import com.thorbox.app.groove.Steps
import com.thorbox.model.PitchClass
import com.thorbox.model.ScaleMode
import kotlin.math.roundToInt
import androidx.compose.runtime.getValue

private val NOTE_NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

/**
 * STEPS: write patterns, in two zooms of the same thing.
 *
 *  ALL (StepsAll.kt): every track as a row. Press a row's name (or X) to go in, B (or ALL) to come out.
 *  One track, here, top to bottom:
 *  - which track, and what isn't about the pattern itself: ALL, the track, EDIT; the groove (GROOVE where it's narrow);
 *  - length and bars;
 *  - the pattern, the biggest thing on the screen: a pad track shows a row per sound (BeatGrid); a synth, or a
 *    sampler's KEYS, a piano roll. Beside it, tools for the selected row, or the key;
 *  - under it, lined up with its columns, VEL / PROB / GATE of the selected row; then the dice.
 *    EDIT takes the place of those two, so the pattern stays in view while you edit it.
 */
@Composable
fun SeqScreen(state: AppState) {
    val showAuto = remember { androidx.compose.runtime.mutableStateOf(false) }
    val showGroove = remember { androidx.compose.runtime.mutableStateOf(false) }
    val g = state.groove
    val all = g.stepsAll.value
    val slots = g.usedTracks()
    val at = (slots.indexOf(g.seqTrack.intValue).coerceAtLeast(0) + 0.5f) / slots.size.coerceAtLeast(1)
    fun select(t: Int) { if (t != g.seqTrack.intValue) state.selectTrackForSteps(t) }
    // measured over the whole screen, so opening EDIT (which takes its height from the pattern) doesn't change the answer
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        val short = LocalShortSplit.current || SplitFit.shortSteps(constraints.maxHeight / androidx.compose.ui.platform.LocalDensity.current.density)
        // going in, the track's row grows to fill the screen; coming out, it settles back among the others
        Column(Modifier.fillMaxSize().zoomSwitch(all, if (all) 1.8f else 0.3f, at).padding(horizontal = 6.dp, vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (all) StepsAll(state, onEdit = { select(it); g.stepsEdit.value = true }, onOpen = { select(it); g.stepsAll.value = false }, modifier = Modifier.weight(1f).fillMaxWidth())
            else StepsTrack(state, short, Modifier.weight(1f).fillMaxWidth(), onAuto = { showAuto.value = true }, onGroove = { showGroove.value = true })
            if (g.stepsEdit.value) PatternEditPanel(state, Modifier.fillMaxWidth())
        }
        if (showAuto.value) AutoSheet(state, onDone = { showAuto.value = false }, modifier = Modifier.padding(6.dp))
        if (showGroove.value) GrooveSheet(state, onAuto = { showGroove.value = false; showAuto.value = true }, onDone = { showGroove.value = false }, modifier = Modifier.align(Alignment.Center).padding(8.dp))
    }
}

@Composable
private fun StepsTrack(state: AppState, short: Boolean, modifier: Modifier, onAuto: () -> Unit, onGroove: () -> Unit) {
    val rowStart = remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val g = state.groove
    val groove = g.groove.value
    val track = g.seqTrack.intValue
    val kind = state.trackKind(track)
    val accent = kindColor(kind)
    val roll = g.rollOn(track)
    val clip = g.clips.value[track]
    val steps = Steps.count(clip.lengthTicks)
    // [short], a phone: the lane strip and the dice take turns under the pattern, so its rows and the keys beside it stay tall enough to hit
    val lanesOpen = remember { androidx.compose.runtime.mutableStateOf(false) }
    val labelW = 72.dp
    val railW = 96.dp
    // the window of eight rows always holds the selected pad
    val sel = if (!roll) g.selectedPad(track) else 0
    val r0 = if (roll) 0 else if (sel in rowStart.intValue until rowStart.intValue + BEAT_ROWS) beatRowStart(state, track, rowStart.intValue)
        else beatRowStart(state, track, sel / BEAT_ROWS * BEAT_ROWS)
    // a piano roll opens on the octaves its notes are in, not on an empty stretch of the keyboard
    androidx.compose.runtime.LaunchedEffect(track, roll) {
        if (roll) {
            val notes = g.clips.value[track].notes.filter { g.edits(track, it) }.map { it.note }
            val lo = g.synthBase() + 12 * g.gridOctave.intValue
            if (notes.isNotEmpty() && notes.none { it in lo..lo + 24 }) g.gridOctave.intValue = com.thorbox.app.groove.RollRows.bestOctave(g.synthBase(), notes)
        }
    }

    androidx.compose.foundation.layout.BoxWithConstraints(modifier) {
    val wide = maxWidth >= 600.dp
    val across = maxWidth
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        // ---- which track ----
        val used = g.usedTracks()
        val bar = LocalTrackBar.current                     // it picks the track: this row only names it
        val name = state.tracks.value[track].name
        val longName = used.maxOfOrNull { state.tracks.value[it].name.length } ?: 0
        val chips = (across - (if (wide) 420.dp else 196.dp)) / used.size.coerceAtLeast(1) >= 12.dp + 8.dp * longName
        Row(Modifier.fillMaxWidth().height(44.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (LocalWide.current) SectionTag(state, Section.STEPS, Modifier.padding(start = 4.dp))
            DotKey("ALL", Modifier.fillMaxHeight(), hPad = 8.dp, navLabel = "ALL TRACKS") { Info.show("ALL TRACKS"); g.stepsAll.value = true }
            if (bar) { if (wide) Spacer(Modifier.weight(1f)) else FitLines(name, Dot.name(Dot.White, 14.sp), Modifier.weight(1f)) }
            else if (chips) for (t in used)
                DotKey(state.tracks.value[t].name, Modifier.weight(1f).fillMaxHeight(), selected = t == track, size = 12.sp, hPad = 2.dp) { state.selectTrackForSteps(t) }
            else {
                // too many to name side by side: step through them, or ALL shows the lot
                fun go(d: Int) = state.selectTrackForSteps(used[Math.floorMod(used.indexOf(track) + d, used.size)])
                DotKey("<", Modifier.width(44.dp).fillMaxHeight(), hPad = 0.dp, navLabel = "PREVIOUS TRACK") { go(-1) }
                FitLines(name, Dot.name(Dot.White, 14.sp), Modifier.weight(1f), maxLines = 2)
                DotKey(">", Modifier.width(44.dp).fillMaxHeight(), hPad = 0.dp, navLabel = "NEXT TRACK") { go(1) }
            }
            if (short && !g.stepsEdit.value) DotKey(if (g.lane.value == Lane.NOTE) "VEL" else g.lane.value.name, Modifier.fillMaxHeight(), selected = lanesOpen.value, size = 12.sp, hPad = 6.dp, navLabel = "LANES") {
                Info.show("LANES"); lanesOpen.value = !lanesOpen.value
            }
            DotKey("EDIT", Modifier.fillMaxHeight(), selected = g.stepsEdit.value, hPad = 6.dp, navLabel = "EDIT PATTERN") { Info.show("EDIT PATTERN"); g.stepsEdit.value = !g.stepsEdit.value }
            if (wide) {
                DotKey("AUTO ${g.auto.lanes.value.size}", Modifier.fillMaxHeight(), selected = g.auto.lanes.value.isNotEmpty(), size = 12.sp, hPad = 6.dp, navLabel = "AUTO") { Info.show("AUTO"); onAuto() }
                DotKey("CLK", Modifier.fillMaxHeight(), selected = groove.metronome, size = 12.sp, hPad = 6.dp) { Info.show("CLK"); g.toggleMetronome() }
                DotKey("TAP", Modifier.fillMaxHeight(), size = 12.sp, hPad = 6.dp) { Info.show("TAP"); g.tapTempo(android.os.SystemClock.uptimeMillis()) }
            } else DotKey("GROOVE", Modifier.fillMaxHeight(), size = 12.sp, hPad = 6.dp, navLabel = "GROOVE AND CLICK") { onGroove() }
            if (wide && bar) GrooveKeys(state, Modifier.fillMaxHeight())
        }

        // ---- length and bars; a sampler's PADS / KEYS; with room, the groove ----
        Row(Modifier.fillMaxWidth().height(40.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (kind == com.thorbox.model.TrackKind.SAMPLER) DotKey(if (roll) "KEYS" else "PADS", Modifier.fillMaxHeight(), selected = roll, size = 12.sp, hPad = 6.dp, navLabel = "PADS / KEYS") {
                Info.show("PADS / KEYS"); g.samplerKeys.value = !g.samplerKeys.value
            }
            BarNav(state, track, if (roll) 16 else stepsPerPageFor(steps), Modifier.weight(1f).fillMaxHeight(), height = 40.dp)
            if (wide && !bar) GrooveKeys(state, Modifier.fillMaxHeight())
        }

        // ---- the pattern, and the tools for what's selected in it ----
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            if (roll) NoteGrid(state, Modifier.weight(1f).fillMaxHeight(), header = false, track = track)
            else BeatGrid(state, track, r0, labelW, Modifier.weight(1f).fillMaxHeight())
            // (while EDIT is open there, the row tools would be slivers, so they step aside until DONE)
            if (!short || !g.stepsEdit.value) Column(Modifier.width(railW).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (roll) KeyTools(state, track) else RowTools(state, track, sel, r0, steps) { rowStart.intValue = it }
            }
        }
        if (g.stepsEdit.value) return@Column

        // ---- the lane strip: the selected row's (or the piano roll's) values, step by step, under its columns ----
        if (!short || lanesOpen.value) Row(Modifier.fillMaxWidth().height(84.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Box(Modifier.width((if (roll) 34.dp else labelW) - 5.dp))
            StepGrid(state, track, accent, Modifier.weight(1f).fillMaxHeight(), perOverride = if (roll) 16 else null)
            // VEL · PROB over GATE: two rows of finger-sized keys (three stacked were 20 dp tall each)
            val lanes = Lane.entries.filter { it != Lane.NOTE }        // notes: the grid above
            Column(Modifier.width(railW).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (row in lanes.chunked(2)) Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (l in row) HwButton(l.name, Modifier.weight(1f).fillMaxHeight(), active = g.lane.value == l, accent = Ice.blue,
                        minHeight = 36.dp, minWidth = 0.dp, fontSize = 12, hPad = 2.dp) { g.lane.value = l }
                }
            }
        }

        if (short && lanesOpen.value) return@Column

        // ---- the dice ----
        val gp = g.gen.value
        // on a narrow top screen (phone SPLIT) the row scrolls sideways instead of cutting its last keys off
        Row(Modifier.fillMaxWidth().height(44.dp).then(if (wide) Modifier else Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState())),
            horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            EraseKey(state, Modifier.width(60.dp).fillMaxHeight())
            PatternDice(state, track, height = 44.dp, fontSize = 12)
            HwButton("MUTATE", Modifier.fillMaxHeight(), fontSize = 12, hPad = 8.dp) { g.mutate(track) }
            HwButton("CLEAR", Modifier.fillMaxHeight(), fontSize = 12, hPad = 8.dp) { g.clear(track) }
            DragValue("DENSITY", "${(gp.density * 100).roundToInt()}%", accent,
                (if (wide) Modifier.weight(1f) else Modifier.width(124.dp)).fillMaxHeight(), pxPerUnit = 300f,
                onDelta = { g.gen.value = g.gen.value.copy(density = (g.gen.value.density + it).coerceIn(0.05f, 1f)) }, compact = true)
            if (roll) {
                HwButton("${gp.rangeOctaves} OCT", Modifier.fillMaxHeight(), fontSize = 12, hPad = 8.dp) { g.gen.value = gp.copy(rangeOctaves = gp.rangeOctaves % 3 + 1) }
                HwButton("FIX SCALE", Modifier.fillMaxHeight(), fontSize = 12, hPad = 8.dp) { g.snapToScale(track) }
            }
            HwButton("CHANCE", Modifier.fillMaxHeight(), active = gp.probSpread, accent = Ice.green, fontSize = 12, hPad = 8.dp) { g.gen.value = gp.copy(probSpread = !gp.probSpread) }
        }
    }
    }
}

/** SWING, its grid and QUANT. */
@Composable
private fun androidx.compose.foundation.layout.RowScope.GrooveKeys(state: AppState, modifier: Modifier) {
    val g = state.groove
    val groove = g.groove.value
    DragValue("SWING", "${(groove.swing * 100).roundToInt()}%", Tb.Key, modifier.width(116.dp), pxPerUnit = 900f, compact = true,
        onDelta = { g.setSwing(g.groove.value.swing + it) }, onReset = { g.setSwing(0.5f) })
    HwButton(if (groove.swing16) "1/16" else "1/8", modifier.width(52.dp), minHeight = 36.dp, fontSize = 12, hPad = 4.dp) { g.toggleSwingGrid() }
    DragValue("QUANT", "${(groove.quantize * 100).roundToInt()}%", Ice.green, modifier.width(124.dp), pxPerUnit = 300f, compact = true,
        onDelta = { g.setQuantize(g.groove.value.quantize + it) }, onReset = { g.setQuantize(1f) })
}

/** GROOVE, where there's no room for it on the screen: swing and quantize, then the click, tap tempo and automation. */
@Composable
private fun GrooveSheet(state: AppState, onAuto: () -> Unit, onDone: () -> Unit, modifier: Modifier) {
    val g = state.groove
    Column(modifier.sheet(onClose = onDone).fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("GROOVE", style = Type.title, modifier = Modifier.weight(1f))
            DotKey("DONE", Modifier.fillMaxHeight(), size = 12.sp, navLabel = "CLOSE GROOVE", onClick = onDone)
        }
        Row(Modifier.fillMaxWidth().height(44.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) { GrooveKeys(state, Modifier.fillMaxHeight()) }
        Row(Modifier.fillMaxWidth().height(44.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DotKey("CLICK", Modifier.weight(1f).fillMaxHeight(), selected = g.groove.value.metronome, size = 12.sp, hPad = 4.dp) { g.toggleMetronome() }
            DotKey("TAP TEMPO", Modifier.weight(1f).fillMaxHeight(), size = 12.sp, hPad = 4.dp) { g.tapTempo(android.os.SystemClock.uptimeMillis()) }
            DotKey("AUTOMATION ${g.auto.lanes.value.size}", Modifier.weight(1.4f).fillMaxHeight(), selected = g.auto.lanes.value.isNotEmpty(), size = 12.sp, hPad = 4.dp) { onAuto() }
        }
    }
}

/**
 * Tools for the selected row of a pad track: its name, slide it a step earlier / later, EVEN (spread n hits evenly
 * over each bar), clear it, and page the rows by eight. (Copying and the rest are in EDIT, on this sound too.)
 */
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.RowTools(state: AppState, track: Int, sel: Int, r0: Int, steps: Int, page: (Int) -> Unit) {
    val g = state.groove
    val hits = g.rowHitsInBar(track, sel)
    @Composable fun Pair2(a: @Composable (Modifier) -> Unit, b: @Composable (Modifier) -> Unit) =
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(3.dp)) { a(Modifier.weight(1f).fillMaxHeight()); b(Modifier.weight(1f).fillMaxHeight()) }
    FitLines("${padRowName(state, track, sel)} · EVEN\u00A0$hits", Dot.label(Dot.White).copy(letterSpacing = 0.sp, lineHeight = 14.sp), Modifier.fillMaxWidth(), maxLines = 2, align = androidx.compose.ui.text.style.TextAlign.Start)
    Pair2({ DotSmall("-", "FEWER HITS", it, hits > 0) { g.rowEven(track, sel, hits - 1) } }, { DotSmall("+", "MORE HITS", it, hits < minOf(16, steps)) { g.rowEven(track, sel, hits + 1) } })
    Pair2({ DotSmall("<", "ROW EARLIER", it) { g.rowShift(track, sel, -1) } }, { DotSmall(">", "ROW LATER", it) { g.rowShift(track, sel, 1) } })
    DotSmall("CLR ROW", "CLEAR ROW", Modifier.fillMaxWidth().weight(1f), hits > 0) { g.rowClear(track, sel) }
    val n = padRowCount(state, track)
    if (n > BEAT_ROWS) {
        // page the rows by eight, selecting the page's first row so the tools follow
        fun go(start: Int) {
            val s = start.coerceIn(0, n - BEAT_ROWS); page(s)
            when (state.trackKind(track)) {
                com.thorbox.model.TrackKind.DRUMS -> state.drumsFor(track).selected.intValue = s
                else -> state.samplerFor(track).selected.intValue = s
            }
        }
        DotSmall("${r0 + 1}-${r0 + BEAT_ROWS}", "OTHER SOUNDS", Modifier.fillMaxWidth().weight(1f)) { go(if (r0 + BEAT_ROWS < n) r0 + BEAT_ROWS else 0) }
    }
}

/** A dot key that may be squeezed under 44 dp (the rail beside the pattern on a short screen). */
@Composable
private fun DotSmall(label: String, nav: String, modifier: Modifier, enabled: Boolean = true, selected: Boolean = false, onClick: () -> Unit) {
    Box(modifier.dotKeyFace(selected = selected, enabled = enabled).navClickable(enabled = enabled, label = nav, onClick = onClick), contentAlignment = Alignment.Center) {
        FitText(label, Dot.name(com.thorbox.app.ui.dots.keyInk(selected, false, false, enabled), 13.sp), minSize = 12f)
    }
}

/** Beside a piano roll: its octave (lit when notes are hidden that way), then the key: AUTO (follow the sample), root and mode, LOCK / FREE. */
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.KeyTools(state: AppState, track: Int) {
    val g = state.groove
    val s = g.scale.value
    val sample by state.sample.collectAsState()          // subscribe, so the chips update when a new sample loads
    val k = state.lockKey()
    val follow = s.followSample && sample?.key != null
    val locked = state.lockAll.value
    val rows = g.gridRows()
    val notes = g.visibleNotes(track)
    val m = Modifier.fillMaxWidth().weight(1f)
    val half = Arrangement.spacedBy(3.dp)
    Row(m, horizontalArrangement = half) {
        DotSmall("OCT-", "OCTAVE DOWN", Modifier.weight(1f).fillMaxHeight(), selected = notes.any { it.note < rows.last() }) { g.gridOctave.intValue = (g.gridOctave.intValue - 1).coerceIn(-3, 3) }
        DotSmall("OCT+", "OCTAVE UP", Modifier.weight(1f).fillMaxHeight(), selected = notes.any { it.note > rows[0] }) { g.gridOctave.intValue = (g.gridOctave.intValue + 1).coerceIn(-3, 3) }
    }
    Row(m, horizontalArrangement = half) {
        DotSmall(NOTE_NAMES[k.root.ordinal], "KEY ROOT", Modifier.weight(1f).fillMaxHeight(), enabled = !follow) {
            g.setScale(s.copy(root = PitchClass.entries[(s.root.ordinal + 1) % 12], followSample = false))
        }
        DotSmall(Scales.label(k.mode), "KEY MODE", Modifier.weight(1f).fillMaxHeight(), enabled = !follow) {
            g.setScale(s.copy(mode = ScaleMode.entries[(s.mode.ordinal + 1) % ScaleMode.entries.size], followSample = false))
        }
    }
    DotSmall("AUTO KEY", "KEY FROM SAMPLE", m, enabled = !locked, selected = s.followSample) {
        g.setScale(s.copy(followSample = !s.followSample, root = k.root, mode = k.mode))
    }
    DotSmall(if (locked) "KEY LOCK" else if (state.keyLock.value) "IN KEY" else "FREE", "SCALE LOCK", m, selected = locked || state.keyLock.value) {
        if (locked) state.setLockAll(false) else { state.releaseAllKeys(); state.keyLock.value = !state.keyLock.value }
    }
}

@Composable
private fun StepGrid(state: AppState, track: Int, accent: androidx.compose.ui.graphics.Color, modifier: Modifier, perOverride: Int? = null) {
    val g = state.groove
    val clip = g.clips.value[track]
    val steps = Steps.count(clip.lengthTicks)
    val per = perOverride ?: stepsPerPageFor(steps)    // steps on screen: all of a short pattern, a bar of a long one (16 under a synth's grid)
    val byStep = Steps.byStep(g.visibleNotes(track), clip.lengthTicks)
    val lane = g.lane.value
    val laneVals = remember(clip, track, lane, if (g.isPadTrack(track)) g.selectedPad(track) else -1, g.rollOn(track), state.lockKey(), state.keyLock.value) {
        FloatArray(byStep.size) { i -> byStep[i]?.let { g.laneValue(track, it, lane) } ?: 0f }
    }
    val dims = remember { IntArray(2) }
    val tm = rememberTextMeasurer(cacheSize = 64)
    val noteStyle = remember(Tb.palette) { Dot.label(Dot.White).copy(letterSpacing = 0.sp) }
    val numStyle = remember(Tb.palette) { Dot.label(Dot.Low).copy(letterSpacing = 0.sp) }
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
        alt = { s -> if (g.stepOn(track, s)) g.pinStep(s) }, altVerb = "step details",
        vertical = { s, d ->
            val c = g.clips.value[track]
            val ev = Steps.byStep(g.visibleNotes(track), c.lengthTicks).getOrNull(s)
            if (ev != null) {
                val stepSize = if (lane == Lane.NOTE) 1f / 14f else 1f / 16f
                g.newStroke(); g.stepEdit(track, s, lane, (g.laneValue(track, ev, lane) + d * stepSize).coerceIn(0f, 1f))
            }
        },
        describe = { s -> "step ${s + 1} · ${lane.name}" }, verb = "toggle",
        says = { s ->
            val e = byStep.getOrNull(s)
            "step ${s + 1}, " + when {
                e == null -> "off"
                lane == Lane.NOTE -> "on, " + if (g.isPadTrack(track)) padRowName(state, track, e.note) else com.thorbox.app.groove.noteName(e.note)
                else -> "on, ${when (lane) { Lane.VEL -> "velocity"; Lane.PROB -> "chance"; else -> "length" }} ${Math.round(g.laneValue(track, e, lane) * 100)}%"
            }
        })

    Canvas(
        modifier.bezel()
            .onSizeChanged { dims[0] = it.width; dims[1] = it.height }
            .navTarget("STEPS", grid = laneGrid, corner = 14f)
            .stepTouch(StepTouch(
                down = { _, _ -> g.newStroke() },
                move = { p, _ -> val s = stepAt(p.x); if (g.stepOn(track, s)) g.stepEdit(track, s, lane, valueAt(p.y)) },
                hold = { p, _ -> val s = stepAt(p.x); if (g.stepOn(track, s)) { com.thorbox.app.io.Haptics.detent(); g.pinStep(s) } },
                tap = { p, _ -> val s = stepAt(p.x); g.stepTap(track, s); g.cursor.intValue = s; com.thorbox.app.io.Haptics.step() }))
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
                if (e != null && g.rollOn(track) && w > 26.dp.toPx())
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
                if (g.rollOn(track) && w > 26.dp.toPx())
                    drawTextSafe(tm, "${NOTE_NAMES[e.note % 12]}${e.note / 12 - 1}", Offset(x + pad + 3.dp.toPx(), size.height - pad - 16.dp.toPx()), noteStyle)
            }
            if (s == play) drawRoundRect(Tb.Text, Offset(x + pad, pad), cell, CornerRadius(6.dp.toPx()), style = Stroke(3.dp.toPx()))
            if (s == g.cursor.intValue) drawRect(Ice.blue, Offset(x + pad, pad), Size(cell.width, 3.dp.toPx()))
            if (beat && w > 14.dp.toPx()) drawTextSafe(tm, if (s % 16 == 0 && steps > 16) "${s / 16 + 1}.1" else "${s % 16 / 4 + 1}", Offset(x + pad + 3.dp.toPx(), pad + 2.dp.toPx()), numStyle)
        }
    }
}
