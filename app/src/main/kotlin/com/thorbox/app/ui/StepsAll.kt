// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.AppState
import com.thorbox.app.groove.GrooveController
import com.thorbox.app.groove.PatternEdit
import com.thorbox.app.groove.RowView
import com.thorbox.app.groove.Steps
import com.thorbox.app.input.NavGrid
import com.thorbox.app.input.navAdjustable
import com.thorbox.app.input.navClickable
import com.thorbox.app.input.navTarget
import com.thorbox.app.io.Haptics
import com.thorbox.app.ui.dots.Dot
import com.thorbox.app.ui.dots.DotKey
import com.thorbox.app.ui.dots.Hue
import com.thorbox.app.ui.dots.dotKeyFace
import com.thorbox.app.ui.dots.dottedOutline
import com.thorbox.app.ui.dots.hueOf
import com.thorbox.app.ui.phosphor.Ph
import com.thorbox.app.ui.phosphor.meterUnit
import com.thorbox.model.Clip
import com.thorbox.model.NoteEvent
import com.thorbox.model.TrackKind
import kotlin.math.abs
import kotlin.math.roundToInt

/** Steps on one page of ALL: two bars where there's width for them and the pattern has them, else a bar. */
fun allPageSteps(longest: Int, wide: Boolean): Int = if (wide && longest in 17..32) 32 else 16

/** The tallest a row gets with few tracks, and the gap that separates the rows (they have no boxes). */
private val ROW_MAX = 88.dp
private val ROW_GAP = 4.dp

/**
 * STEPS → ALL: every track as a row, one pattern under the other, on one screen (eight at once). The selected row
 * is the only one with an outline and a white name; the others are just their name and their dots.
 *
 *   NAME · M · LENGTH │ its steps: drums and samplers as a stack of dots per step (how many hits, how hard; the
 *                     │ bottom dot is hot where the sound you're editing plays), synths as a small piano roll
 *
 * Tap a step to put a hit there or take it away, drag along a row to paint. Hold a row for EDIT (copy, clear,
 * double, move …). Tap a name to select the track, again to open it; swipe down the M keys to mute a few.
 * A track shorter than the page repeats, dimmer, after a dotted line at its end: tapping a repeat edits the step
 * it repeats. Each row has its own playhead, so tracks of different lengths are seen drifting apart.
 */
@Composable
fun StepsAll(state: AppState, onEdit: (Int) -> Unit, onOpen: (Int) -> Unit, modifier: Modifier = Modifier) {
    val g = state.groove
    val tracks = state.tracks.value
    val slots = remember(tracks) { tracks.indices.filter { tracks[it].kind != TrackKind.EMPTY } }
    if (slots.isEmpty()) return
    val clips = g.clips.value
    val sel = g.seqTrack.intValue
    val longest = slots.maxByOrNull { clips[it].lengthTicks } ?: return
    val longSteps = Steps.count(clips[longest].lengthTicks)
    val board = remember { PaintBoard() }
    fun select(t: Int) { if (t != g.seqTrack.intValue) state.selectTrackForSteps(t) }

    BoxWithConstraints(modifier) {
        val wide = maxWidth >= 600.dp
        val headW = if (wide) 236.dp else 168.dp
        val page = allPageSteps(longSteps, wide)
        val whole = g.stepsWhole.value && longSteps > page
        val per = if (whole) longSteps else page
        // the page follows the playhead: worked out per frame, but the rows only redraw when it turns
        val first = remember(longest, per, whole) { derivedStateOf { state.telemetry.frame.longValue; if (whole) 0 else g.pageStart(longest, per) } }

        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth().height(44.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (LocalWide.current) SectionTag(state, Section.STEPS, Modifier.padding(start = 4.dp))
                DotKey("ALL", Modifier.fillMaxHeight(), selected = true, hPad = 8.dp, navLabel = "OPEN ${tracks[sel].name}") { Info.show("ALL TRACKS"); onOpen(sel) }
                DotKey("EDIT", Modifier.fillMaxHeight(), selected = g.stepsEdit.value, hPad = 6.dp, navLabel = "EDIT PATTERN") {
                    Info.show("EDIT PATTERN"); if (g.stepsEdit.value) g.stepsEdit.value = false else onEdit(sel)
                }
                if (longSteps > page) DotKey("WHOLE", Modifier.fillMaxHeight(), selected = whole, hPad = 6.dp, navLabel = "WHOLE PATTERN") {
                    Info.show("WHOLE PATTERN"); g.stepsWhole.value = !g.stepsWhole.value
                }
                if (longSteps > page && !whole) BarNav(state, longest, page, Modifier.weight(1f).fillMaxHeight(), height = 44.dp, lengthControls = false)
                else Text(lengthLabel(longSteps), style = Dot.label(), maxLines = 1, softWrap = false, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                EraseKey(state, Modifier.width(60.dp).fillMaxHeight())
            }
            Box(Modifier.weight(1f).fillMaxWidth().paintBoard(board, { gr, t -> trackKeyOn(state, gr, t) }, { gr, t, on -> setTrackKey(state, gr, t, on) })) {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(ROW_GAP)) {
                    for (t in slots) {
                        val on = t == sel
                        Row(Modifier.weight(1f, fill = false).heightIn(max = ROW_MAX).fillMaxHeight().fillMaxWidth()
                            .drawBehind { if (on) { drawRoundRect(Ph.S2.copy(alpha = 0.7f), cornerRadius = CornerRadius(8.dp.toPx())); dottedOutline(Dot.White, 8.dp, dot = 1.5.dp) } }) {
                            Row(Modifier.width(headW).fillMaxHeight(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                TrackName(state, t, on, wide, Modifier.weight(1f).fillMaxHeight(), onHold = { onEdit(t) }) { if (t == g.seqTrack.intValue) onOpen(t) else select(t) }
                                PaintKey(board, PAINT_MUTE, t, "M", g.channels.value[t].mute, "MUTE ${tracks[t].name}", Modifier.width(40.dp).fillMaxHeight().padding(vertical = 3.dp)) {
                                    setTrackKey(state, PAINT_MUTE, t, !trackKeyOn(state, PAINT_MUTE, t))
                                }
                                LengthKey(state, t, Modifier.width(44.dp).fillMaxHeight()) { onEdit(t) }
                            }
                            StepRow(state, t, on, per, page, whole, first, longest, onEdit = { onEdit(t) }, Modifier.weight(1f).fillMaxHeight())
                        }
                    }
                }
                // NAV: A enters the rows, the D-pad walks tracks and steps (bars in WHOLE), A toggles, X opens the track.
                // Laid over the steps only to mark their area: it takes no touches.
                val unit = if (whole) 16 else 1
                val cols = (per + unit - 1) / unit
                val nav = NavGrid(cols, slots.size,
                    get = { slots.indexOf(g.seqTrack.intValue).coerceAtLeast(0) * cols + ((g.cursor.intValue - first.value) / unit).coerceIn(0, cols - 1) },
                    set = { c -> val t = slots[c / cols]; select(t); g.cursor.intValue = (first.value + c % cols * unit) % Steps.count(g.clips.value[t].lengthTicks) },
                    down = { c ->
                        val t = slots[c / cols]; val at = first.value + c % cols * unit
                        if (whole) { g.showPage(at / page, page); g.stepsWhole.value = false } else tapStep(state, t, at % Steps.count(g.clips.value[t].lengthTicks))
                    },
                    alt = { c -> onOpen(slots[c / cols]) },
                    describe = { c -> val at = first.value + c % cols * unit; tracks[slots[c / cols]].name + if (whole) " · bar ${at / 16 + 1}" else " · step ${at + 1}" },
                    verb = if (whole) "show bar" else "toggle", altVerb = "open track", tag = "stepsall",
                    says = { c ->
                        val t = slots[c / cols]; val at = first.value + c % cols * unit
                        if (whole) "${tracks[t].name}, bar ${at / 16 + 1}"
                        else (at % Steps.count(g.clips.value[t].lengthTicks)).let { s -> "${tracks[t].name}, step ${s + 1}, " + if (g.stepOn(t, s)) "on" else "off" }
                    })
                Box(Modifier.padding(start = headW).fillMaxWidth().heightIn(max = (ROW_MAX + ROW_GAP) * slots.size).fillMaxHeight().navTarget("ALL TRACKS", grid = nav, corner = 8f))
            }
        }
    }
}

private fun tapStep(state: AppState, t: Int, step: Int) {
    val g = state.groove
    g.newStroke()
    val on = !g.stepOn(t, step)
    g.paintStep(t, step, on)
    g.cursor.intValue = step
    if (on && !g.playing.value) g.visibleNotes(t).filter { Steps.stepOf(it, g.clips.value[t].lengthTicks) == step }.forEach { g.hear(t, it.note) }
    Haptics.step()
}

/** The row's name: tap selects, tap again opens, hold edits. With room, the sound a tapped step plays is under it. */
@Composable
private fun TrackName(state: AppState, t: Int, on: Boolean, wide: Boolean, modifier: Modifier, onHold: () -> Unit, onClick: () -> Unit) {
    val g = state.groove
    val tr = state.tracks.value[t]
    val hue = hueOf(tr.kind)
    val sub = if (wide && g.isPadTrack(t) && !g.rollOn(t)) padRowName(state, t, g.selectedPad(t)) else null
    Row(modifier.semantics { selected = on; contentDescription = "Track ${t + 1}, ${tr.name}" }
        .navClickable(label = "TRACK ${t + 1} ${tr.name}", onLongClick = onHold) { Info.show("ALL TRACKS"); onClick() }.padding(start = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        // the track's identity dots, filling with its level: which rows are sounding
        Canvas(Modifier.width(4.dp).height(20.dp)) {
            state.telemetry.frame.longValue
            val m = g.meters
            val level = meterUnit(maxOf(m[2 * t], m[2 * t + 1]))
            for (i in 0 until 3) drawCircle(hue.at(0.1f + 0.4f * i).copy(alpha = if (level * 3f > i + 0.2f) 1f else 0.45f), size.width / 2f,
                Offset(size.width / 2f, size.height - size.width / 2f - i * (size.height - size.width) / 2f))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            val long = tr.name.uppercase()
            FirstFit(listOf(long, com.thorbox.app.Flow.shortName(long, 8), com.thorbox.app.Flow.shortName(long, 6), com.thorbox.app.Flow.shortName(long, 4)),
                Dot.label(if (on) Dot.White else Dot.Mid).copy(letterSpacing = 0.5.sp, lineHeight = 14.sp), align = TextAlign.Start)
            if (sub != null) Text(sub, style = Dot.label(Dot.Low).copy(lineHeight = 14.sp), maxLines = 1, softWrap = false)
        }
    }
}

/** The row's length: drag sideways (or up) to make the pattern longer or shorter, tap for EDIT. */
@Composable
private fun LengthKey(state: AppState, t: Int, modifier: Modifier, onTap: () -> Unit) {
    val g = state.groove
    val steps = Steps.count(g.clips.value[t].lengthTicks)
    val base = remember { arrayOf(g.clips.value[t]) }
    val from = remember { arrayOf(Offset.Zero) }
    val lastNav = remember { longArrayOf(0L) }
    val notch = with(LocalDensity.current) { 24.dp.toPx() }
    fun now() = Steps.count(g.clips.value[t].lengthTicks)
    Box(modifier
        .semantics { contentDescription = "Length, ${lengthLabel(steps)}" }
        .navAdjustable("LENGTH ${state.tracks.value[t].name}") { d ->
            val at = android.os.SystemClock.uptimeMillis()
            if (d != 0f && at - lastNav[0] > 110L) {                    // one length per press; the stick steps at a steady pace
                lastNav[0] = at; g.newStroke()
                g.dragLength(t, g.clips.value[t], PatternEdit.nextLength(now(), if (d > 0f) 1 else -1, GrooveController.MAX_STEPS))
            }
        }
        .stepTouch(StepTouch(
            down = { p, _ -> Info.show("LENGTH"); base[0] = g.clips.value[t]; from[0] = p; g.newStroke() },
            move = { p, _ ->
                val k = (((p.x - from[0].x) - (p.y - from[0].y)) / notch).roundToInt()
                var n = Steps.count(base[0].lengthTicks)
                repeat(abs(k)) { n = PatternEdit.nextLength(n, if (k > 0) 1 else -1, GrooveController.MAX_STEPS) }
                if (n != now()) { g.dragLength(t, base[0], n); Haptics.detent() }
            },
            tap = { _, _ -> onTap() })),
        contentAlignment = Alignment.Center) {
        val bars = steps % 16 == 0
        Text(if (bars) "${steps / 16}\n${if (steps == 16) "BAR" else "BARS"}" else "$steps\n${if (steps == 1) "STEP" else "STEPS"}",
            style = Dot.label(Dot.Mid).copy(lineHeight = 14.sp, letterSpacing = 0.sp), textAlign = TextAlign.Center, maxLines = 2)
    }
}

/** One track's steps: what's written redraws on an edit or a new page, the playhead over it every frame. */
@Composable
private fun StepRow(state: AppState, t: Int, on: Boolean, per: Int, page: Int, whole: Boolean, first: State<Int>, longest: Int, onEdit: () -> Unit, modifier: Modifier) {
    val g = state.groove
    val clip = g.clips.value[t]
    val steps = Steps.count(clip.lengthTicks)
    val pitchedFrom = g.pitchedFrom(t)
    val pad = if (g.isPadTrack(t)) g.selectedPad(t) else -1
    val view = remember(clip, pitchedFrom, pad) { RowView.of(clip, pitchedFrom, pad) }
    val hue = hueOf(state.trackKind(t))
    val dim = if (trackAudible(state, t)) 1f else 0.35f
    val paint = remember { IntArray(3) }                    // the column it started on, the last one painted, on / off (-1: not painting yet)
    val name = state.tracks.value[t].name
    fun column(p: Offset, w: Int) = (p.x / w.coerceAtLeast(1) * per).toInt().coerceIn(0, per - 1)
    fun stepAt(col: Int) = (first.value + col) % steps
    Box(modifier.semantics { contentDescription = "$name steps, ${clip.notes.size} notes, ${lengthLabel(steps)}" }.stepTouch(StepTouch(
        down = { p, s ->
            if (t != g.seqTrack.intValue) state.selectTrackForSteps(t)
            g.newStroke(); paint[0] = column(p, s.width); paint[1] = paint[0]; paint[2] = -1
        },
        move = { p, s ->
            if (!whole) {
                val c = column(p, s.width)
                if (paint[2] < 0) { paint[2] = if (g.stepOn(t, stepAt(paint[0]))) 0 else 1; g.paintStep(t, stepAt(paint[0]), paint[2] == 1); Haptics.step() }
                if (c != paint[1]) {
                    for (k in minOf(c, paint[1])..maxOf(c, paint[1])) g.paintStep(t, stepAt(k), paint[2] == 1)
                    paint[1] = c; g.cursor.intValue = stepAt(c); Haptics.step()
                }
            }
        },
        hold = { _, _ -> Haptics.detent(); onEdit() },
        tap = { p, s ->
            val c = column(p, s.width)
            if (whole) { g.showPage(c / page, page); g.stepsWhole.value = false } else tapStep(state, t, stepAt(c))
        },
    ))) {
        Canvas(Modifier.fillMaxSize().graphicsLayer {}) { drawPattern(view, first.value, per, hue, dim) }
        Canvas(Modifier.fillMaxSize().graphicsLayer {}) {
            state.telemetry.frame.longValue
            val f = first.value
            val w = size.width / per
            val c = RowView.playColumn(f, per, steps, g.stepPosition(t), g.stepPosition(longest))
            if (c >= 0) {
                val x = c * w; val bw = maxOf(w, 2.dp.toPx())
                drawRoundRect(Dot.White.copy(alpha = 0.16f * (0.5f + dim / 2f)), Offset(x, 3.dp.toPx()), Size(bw, size.height - 6.dp.toPx()), CornerRadius(3.dp.toPx()))
                drawHot(view, (f + c) % steps, x + w / 2f, w, hue, dim)
            }
            val k = g.cursor.intValue - f
            if (on && !whole && k in 0 until per && k < steps - f) drawCircle(Dot.Mid, 2.5.dp.toPx(), Offset((k + 0.5f) * w, 7.dp.toPx()), style = Stroke(1.dp.toPx()))
        }
    }
}

/** How a row's height is shared: a roll on its own, hits on their own, or the roll over the hits (a sampler with both). */
private class RowSpace(scope: DrawScope, v: RowView, colW: Float) {
    val top = with(scope) { 6.dp.toPx() }
    val bottom = with(scope) { size.height - 5.dp.toPx() }
    private val h = bottom - top
    private val rollH = if (v.runs.isEmpty()) 0f else if (v.padHits) h * 0.6f else h
    private val hitsH = if (v.runs.isEmpty()) h else h * 0.4f
    val pitch = with(scope) { minOf(9.dp.toPx(), maxOf(colW * 0.8f, 3.dp.toPx()), hitsH / 3f) }
    val maxDots = (hitsH / pitch).toInt().coerceIn(1, 6)
    private val rollRows = with(scope) { (rollH / 5.dp.toPx()).toInt().coerceIn(3, 14) }
    val rollPitch = if (rollH > 0f) rollH / rollRows else 1f

    /** The middle of [note]'s row: the notes used spread over the height, or sit in the middle when they're close together. */
    fun y(v: RowView, note: Int): Float {
        val span = v.hi - v.lo
        val r = if (span >= rollRows - 1) (v.hi - note) * (rollRows - 1f) / span else (rollRows - 1 - span) / 2f + (v.hi - note)
        return top + (r + 0.5f) * rollPitch
    }
}

private fun DrawScope.drawPattern(v: RowView, first: Int, per: Int, hue: Hue, dim: Float) {
    val w = size.width / per
    if (w <= 0f) return
    var bin = 1
    while (w * bin < 3.5.dp.toPx()) bin *= 2           // WHOLE on a long pattern: several steps to a dot
    val cw = w * bin
    val sp = RowSpace(this, v, cw)
    val r = minOf(cw, sp.pitch) * 0.38f
    val hits = v.padHits || v.runs.isEmpty()
    // bar lines (every fourth on a long pattern), and where this track's pattern ends
    val barEvery = if (16 * w >= 12.dp.toPx()) 16 else 64
    if (per > 16) for (s in (first / barEvery + 1) * barEvery until first + per step barEvery)
        drawLine(Ph.Hairline, Offset((s - first) * w, sp.top), Offset((s - first) * w, sp.bottom), 1.dp.toPx())
    if (v.steps > first && v.steps < first + per) {
        val x = (v.steps - first) * w
        var y = sp.top
        while (y < sp.bottom) { drawCircle(Dot.Mid, 1.dp.toPx(), Offset(x, y)); y += 4.dp.toPx() }
    }
    val y0 = if (hits) sp.bottom - sp.pitch / 2f else (sp.top + sp.bottom) / 2f
    var k = 0
    while (k < per) {
        val s = first + k
        val a = dim * if (s >= v.steps) 0.35f else 1f                // past its end the track repeats, dimmer
        val x = (k + bin / 2f) * w
        var n = 0; var vel = 0f; var mine = false
        if (hits) for (j in 0 until minOf(bin, v.steps)) { val i = (s + j) % v.steps; n = maxOf(n, v.hits[i]); vel = maxOf(vel, v.vel[i]); mine = mine || v.sel[i] }
        if (n == 0) drawCircle((if (s % 4 == 0) Dot.Dim else Ph.Hairline).copy(alpha = a), r * if (hits) 0.5f else 0.35f, Offset(x, y0))
        for (i in 0 until minOf(n, sp.maxDots))
            drawCircle((if (i == 0 && mine) hue.at(1f) else hue.at(0.12f + 0.55f * vel)).copy(alpha = a), r * (0.7f + 0.3f * vel), Offset(x, y0 - i * sp.pitch))
        k += bin
    }
    // the piano roll, once per repeat on the page
    val rr = minOf(cw * 0.42f, sp.rollPitch * 0.45f)
    if (v.runs.isNotEmpty()) for (rep in first / v.steps..(first + per - 1) / v.steps) {
        val a = dim * if (rep > 0) 0.35f else 1f
        for (n in v.runs) {
            val head = rep * v.steps + n.from
            val y = sp.y(v, n.note)
            var s = maxOf(first, head)
            while (s <= minOf(first + per - 1, rep * v.steps + n.to)) {
                val at = Offset(((s - first) / bin + 0.5f) * cw, y)
                if (s == head) drawCircle(hue.at(0.4f + 0.6f * n.vel).copy(alpha = a), rr, at)
                else drawCircle(hue.at(0.25f + 0.3f * n.vel).copy(alpha = a * 0.7f), rr * 0.75f, at)
                s += bin
            }
        }
    }
}

/** What's under the playhead burns hot. */
private fun DrawScope.drawHot(v: RowView, step: Int, x: Float, w: Float, hue: Hue, dim: Float) {
    val sp = RowSpace(this, v, w)
    val hot = hue.at(1f).copy(alpha = dim)
    val r = maxOf(minOf(w, sp.pitch) * 0.45f, 1.5.dp.toPx())
    for (i in 0 until minOf(v.hits[step], sp.maxDots)) drawCircle(hot, r, Offset(x, sp.bottom - sp.pitch / 2f - i * sp.pitch))
    for (q in v.runs) if (step in q.from..q.to) drawCircle(hot, r, Offset(x, sp.y(v, q.note)))
}

// ------------------------------------------------------------------------------------------------- EDIT

/** The pages of EDIT: one kind of edit at a time, so the keys that act are the only outlined ones. */
private val EDIT_PAGES = listOf("BAR", "PATTERN", "MOVE", "PITCH", "TIMING")

/** Three finger-high rows. */
val EDIT_PANEL_H = 140.dp

/**
 * EDIT: whole-pattern edits, under the pattern so you see (and hear) each one land. Pick what (BAR, PATTERN, MOVE,
 * PITCH, TIMING), press a key, and it applies to the scope along the bottom: the selected sound, the track, or
 * every track. Each press is one undo step. A copied bar or pattern pastes on any track of the same sort and in
 * any of the 16 patterns.
 */
@Composable
fun PatternEditPanel(state: AppState, modifier: Modifier = Modifier) {
    val g = state.groove
    val track = g.seqTrack.intValue
    val tr = state.tracks.value[track]
    val pads = g.isPadTrack(track) && !g.rollOn(track)
    val scope = remember { mutableIntStateOf(1) }                    // 0 the selected sound, 1 the track, 2 every track
    val sc = if (scope.intValue == 0 && !pads) 1 else scope.intValue
    val targets = if (sc == 2) g.usedTracks() else listOf(track)
    val clip = g.clips.value[track]
    val copy = g.patternCopy.value
    val sound = if (pads) padRowName(state, track, g.selectedPad(track)) else ""
    val what = when (sc) { 0 -> sound; 1 -> tr.name; else -> "ALL TRACKS" }
    val whole = if (sc == 2) "ALL TRACKS" else tr.name             // copying takes whole tracks
    fun bar() = g.pageStart(track, 16) / 16
    val barNow = remember(track, clip.lengthTicks) { derivedStateOf { state.telemetry.frame.longValue; g.pageStart(track, 16) / 16 + 1 } }
    fun mine(t: Int): (NoteEvent) -> Boolean = if (sc == 0) { e -> e.note == g.selectedPad(t) } else { _ -> true }
    fun edit(title: String, body: String, f: (Int, Clip) -> Clip) {
        if (g.editTracks(targets, f)) Info.toast(title, "$what: $body") else Info.toast(title, "$what: nothing to change")
    }
    fun paste() { if (!g.pasteCopy(targets, bar())) Info.toast("PASTE", "Nothing changed. Pads paste onto pads, notes onto notes") }
    fun pitch(by: Int) = edit("PITCH", (if (abs(by) == 12) "an octave " else "one note ") + if (by > 0) "up" else "down") { t, c ->
        val from = g.pitchedFrom(t)
        if (from > 127) c else PatternEdit.transpose(c, by, if (state.keyLock.value) g.key() else null, from..127) { it.note >= from }
    }
    Column(modifier.height(EDIT_PANEL_H), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            EDIT_PAGES.forEachIndexed { i, p ->
                Choice(if (i == 0) "BAR ${barNow.value}" else p, g.stepsEditPage.intValue == i, Modifier.weight(1f)) { Info.show(if (i == 1) "EDIT WHOLE" else "EDIT $p"); g.stepsEditPage.intValue = i }
            }
            DotKey("DONE", Modifier.width(56.dp).fillMaxHeight(), size = 12.sp, hPad = 2.dp, navLabel = "CLOSE EDIT") { g.stepsEdit.value = false }
        }
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            @Composable fun K(label: String, enabled: Boolean = true, onClick: () -> Unit) =
                DotKey(label, Modifier.weight(1f).fillMaxHeight(), enabled = enabled, size = 13.sp, hPad = 2.dp, navLabel = "$label $what") { onClick() }
            when (g.stepsEditPage.intValue) {
                0 -> {
                    K("COPY") { g.copyBars(if (sc == 2) targets else listOf(track), bar(), whole); Info.toast("COPIED", "Bar ${bar() + 1} of $whole. Go to another bar, track or pattern and PASTE") }
                    K("PASTE", enabled = copy?.barOnly == true) { paste() }
                    K("FILL ALL") { val b = bar(); edit("FILL ALL", "bar ${b + 1} copied to every bar") { t, c -> toEveryBar(c, b, mine(t)) } }
                    K("CLEAR") { val b = bar(); edit("CLEAR", "bar ${b + 1} emptied") { t, c -> val m = mine(t); c.copy(notes = c.notes.filterNot { m(it) && PatternEdit.barOf(it, c.lengthTicks) == b }) } }
                }
                1 -> {
                    K("COPY") { g.copyPatterns(if (sc == 2) targets else listOf(track), whole); Info.toast("COPIED", "$whole, the whole pattern. Go to another track or pattern and PASTE") }
                    K("PASTE", enabled = copy?.barOnly == false) { paste() }
                    K("DOUBLE", enabled = sc != 0) { edit("DOUBLE", "twice as long, played twice") { _, c -> PatternEdit.double(c, GrooveController.MAX_STEPS) } }
                    K("CLEAR") { edit("CLEAR", "pattern emptied") { t, c -> c.copy(notes = c.notes.filterNot(mine(t))) } }
                }
                2 -> {
                    for ((label, d) in listOf("< BEAT" to -4, "< STEP" to -1, "STEP >" to 1, "BEAT >" to 4))
                        K(label) { edit("MOVE", "a ${if (abs(d) == 4) "beat" else "step"} ${if (d > 0) "later" else "earlier"}") { t, c -> PatternEdit.shift(c, d, mine(t)) } }
                }
                3 -> {
                    val can = sc != 0 && targets.any { t -> g.clips.value[t].notes.any { it.note >= g.pitchedFrom(t) } }
                    for ((label, d) in listOf("< OCT" to -12, "< NOTE" to -1, "NOTE >" to 1, "OCT >" to 12)) K(label, enabled = can) { pitch(d) }
                }
                else -> {
                    K("QUANTISE") { edit("QUANTISE", "on the grid") { t, c -> PatternEdit.quantize(c, g.groove.value.quantizeGrid, 1f, mine(t)) } }
                    K("HALF WAY") { edit("QUANTISE", "half way to the grid") { t, c -> PatternEdit.quantize(c, g.groove.value.quantizeGrid, 0.5f, mine(t)) } }
                    K("HUMANISE") { edit("HUMANISE", "looser timing and velocity") { t, c -> PatternEdit.humanize(c, 0.6f, kotlin.random.Random(System.nanoTime()), mine(t)) } }
                }
            }
        }
        Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("ON", style = Dot.label(Dot.Low), maxLines = 1, modifier = Modifier.padding(horizontal = 6.dp))
            if (pads) Choice(sound, sc == 0, Modifier.weight(1f)) { scope.intValue = 0 }
            Choice(tr.name, sc == 1, Modifier.weight(1f)) { scope.intValue = 1 }
            Choice("ALL TRACKS", sc == 2, Modifier.weight(1f)) { scope.intValue = 2 }
        }
    }
}

/** One of a few words to pick from: no outline until it's the one picked, so it never competes with the keys that act. */
@Composable
private fun Choice(label: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.fillMaxHeight().then(if (on) Modifier.dotKeyFace(selected = true) else Modifier).semantics { selected = on }.navClickable(label = label, onClick = onClick),
        contentAlignment = Alignment.Center) {
        FitText(label, Dot.label(if (on) Dot.White else Dot.Mid).copy(letterSpacing = 0.sp), minSize = 12f)
    }
}

/** Bar [bar]'s notes of [which] over every other bar of [c]. */
private fun toEveryBar(c: Clip, bar: Int, which: (NoteEvent) -> Boolean): Clip {
    val mine = c.copy(notes = c.notes.filter(which))
    val src = PatternEdit.copyBar(mine, bar)
    var out = mine
    for (b in 0 until PatternEdit.bars(c)) if (b != bar) out = PatternEdit.pasteBar(out, b, src)
    return c.copy(notes = (c.notes.filterNot(which) + out.notes).sortedBy { it.tick })
}
