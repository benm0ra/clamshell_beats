// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import com.thorbox.app.ui.dots.dottedOutline
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.background
import com.thorbox.app.input.navTarget
import com.thorbox.app.input.NavGrid
import android.view.MotionEvent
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.AppState
import com.thorbox.app.drums.DrumController
import com.thorbox.app.levels.LevelMode
import com.thorbox.app.ui.dots.Dot
import com.thorbox.app.ui.dots.DotKey
import com.thorbox.app.ui.dots.Hue
import com.thorbox.app.ui.dots.dotGridPath
import com.thorbox.model.DRUM_SLOTS
import kotlin.math.exp

/**
 * DRUMS, bottom screen (docs/DESIGN.md, layout B): one 4 × 4 grid with two jobs. In PLAY it is the 16
 * pads (pad 1 bottom-left, velocity from where you hit, multi-touch); in STEP it is steps 1–16 of the
 * selected drum, left to right and top to bottom, lit where there's a hit, with the playhead sweeping
 * across. Beside it: the selected drum, the SOUND / MIX / DUST pages and that page's four knobs.
 */
@Composable
fun DrumsDeck(state: AppState, modifier: Modifier = Modifier) {
    val dc = state.drums
    val stepMode = state.drumStepMode.value
    val sel = dc.selected.intValue
    val kit = dc.kit.value
    val edit = remember { androidx.compose.runtime.mutableStateOf(false) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            if (maxWidth >= 460.dp) Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // the Thor: the pads get the whole deck (fingers want big pads); the drum's sound lives one tap
                // away in the EDIT window, which opens over them
                Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DotKey("PLAY", selected = !stepMode, navLabel = "PADS") { state.setDrumStepMode(false) }
                    DotKey("STEP", selected = stepMode, navLabel = "STEPS") { state.setDrumStepMode(true) }
                    Box(Modifier.weight(1f))
                    val lm = state.levelMode.value
                    if (lm != com.thorbox.app.levels.LevelMode.OFF)
                        DotKey("16 · ${lm.label}", live = true, hue = com.thorbox.app.ui.dots.Hue.FIRE, size = 11.sp, hPad = 8.dp, navLabel = "16 LEVELS") { edit.value = true }
                    DotKey("EDIT ${kit.voices[sel].name.uppercase()}", selected = edit.value, size = 13.sp, hPad = 10.dp, navLabel = "EDIT DRUM") { edit.value = !edit.value }
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    DrumCells(state, stepMode, Modifier.fillMaxSize())
                    if (edit.value) DrumEditWindow(state, Modifier.fillMaxSize()) { edit.value = false }
                }
            } else Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // a narrow deck (single-screen layout): the grid gets the height; one key steps the page beside the knobs
                Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DotKey("PLAY", selected = !stepMode, navLabel = "PADS") { state.setDrumStepMode(false) }
                    DotKey("STEP", selected = stepMode, navLabel = "STEPS") { state.setDrumStepMode(true) }
                    Box(Modifier.weight(1f))
                    DotKey("<", navLabel = "PREVIOUS DRUM", hPad = 12.dp) { dc.selected.intValue = (sel + DRUM_SLOTS - 1) % DRUM_SLOTS }
                    Box(Modifier.widthIn(min = 92.dp), contentAlignment = Alignment.Center) {
                        Text(kit.voices[sel].name.uppercase(), style = Dot.name(size = 15.sp), maxLines = 1, softWrap = false)
                    }
                    DotKey(">", navLabel = "NEXT DRUM", hPad = 12.dp) { dc.selected.intValue = (sel + 1) % DRUM_SLOTS }
                }
                DrumCells(state, stepMode, Modifier.weight(1f).fillMaxWidth())
                Row(Modifier.fillMaxWidth().height(84.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    val page = dc.page.intValue
                    val names = listOf("SOUND", "MIX", "DUST")
                    DotKey(names[page], Modifier.width(76.dp), selected = true, hPad = 4.dp, navLabel = "KNOB PAGE") {
                        val n = (page + 1) % 3; dc.page.intValue = n; if (n == DrumController.PAGE_DUST) Info.show("DUST")
                    }
                    DrumKnobs(state, columns = 4, Modifier.weight(1f).fillMaxHeight())
                }
                if (!stepMode) LevelsStrip(state, drums = true, Modifier.fillMaxWidth(), dots = true)
            }
        }
    }
}

/**
 * The drum's sound, over the pads: which drum (‹ ›), SOUND / MIX / DUST, the page's four knobs in a row, and
 * 16 LEVELS (spread the drum across the pads by velocity, tune, decay or tone). DONE (or EDIT again) closes it.
 */
@Composable
private fun DrumEditWindow(state: AppState, modifier: Modifier, onClose: () -> Unit) {
    val dc = state.drums
    val sel = dc.selected.intValue
    val kit = dc.kit.value
    Column(modifier.background(Color.Black).drawBehind { dottedOutline(Dot.Low, 10.dp) }.padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DotKey("<", navLabel = "PREVIOUS DRUM", hPad = 12.dp) { dc.selected.intValue = (sel + DRUM_SLOTS - 1) % DRUM_SLOTS }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Text(kit.voices[sel].name.uppercase(), style = Dot.name(size = 18.sp), maxLines = 1, softWrap = false)
            }
            DotKey(">", navLabel = "NEXT DRUM", hPad = 12.dp) { dc.selected.intValue = (sel + 1) % DRUM_SLOTS }
            DotKey("DONE", selected = true, hPad = 12.dp, navLabel = "CLOSE EDIT") { onClose() }
        }
        DrumPages(state, Modifier.fillMaxWidth())
        DrumKnobs(state, columns = 4, Modifier.weight(1f).fillMaxWidth())
        if (!state.drumStepMode.value) LevelsStrip(state, drums = true, Modifier.fillMaxWidth(), dots = true)
    }
}

/** SOUND / MIX (the selected drum) and DUST (the whole kit; a dot while any of it is on). */
@Composable
private fun DrumPages(state: AppState, modifier: Modifier) {
    val dc = state.drums
    val page = dc.page.intValue
    val bus = dc.kit.value.bus
    val dusty = bus.crunch + bus.muffle + bus.tape + bus.dust > 0.01f
    Row(modifier.height(44.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("SOUND", "MIX", "DUST").forEachIndexed { i, l ->
            DotKey(if (i == DrumController.PAGE_DUST && dusty) "$l." else l, Modifier.weight(1f), selected = page == i, hPad = 4.dp, navLabel = l) {
                dc.page.intValue = i; if (i == DrumController.PAGE_DUST) Info.show("DUST")
            }
        }
    }
}

/** The page's four knobs, in the drums' fire. */
@Composable
private fun DrumKnobs(state: AppState, columns: Int, modifier: Modifier) {
    val dc = state.drums
    val kit = dc.kit.value
    val sel = dc.selected.intValue
    val voice = kit.voices[sel]
    val page = dc.page.intValue
    val dragging = remember { mutableIntStateOf(-1) }
    @Composable fun knob(i: Int, m: Modifier) {
        if (page == DrumController.PAGE_DUST) {
            val k = DrumController.busKnobs[i]
            Encoder(label = k.label, display = DrumController.busFormat(k.get(kit.bus)), value = k.get(kit.bus), color = Tb.enc(k.color),
                active = dragging.intValue == i, onDragStart = { dragging.intValue = i }, onDelta = { d -> dc.nudgeKnob(i, d) },
                onDragEnd = { if (dragging.intValue == i) dragging.intValue = -1 }, onReset = { dc.setKnob(i, 0f) }, modifier = m, dots = Hue.FIRE)
        } else {
            val k = DrumController.knobs(page)[i]
            Encoder(label = k.label, display = k.format(voice), value = k.get(voice), color = Tb.enc(k.color), active = dragging.intValue == i,
                onDragStart = { dragging.intValue = i }, onDelta = { d -> dc.nudgeKnob(i, d) },
                onDragEnd = { if (dragging.intValue == i) dragging.intValue = -1 },
                onReset = { com.thorbox.model.DefaultKit.voices.getOrNull(sel)?.let { def -> dc.setKnob(i, k.get(def.copy(model = voice.model))) } },
                modifier = m, dots = Hue.FIRE)
        }
    }
    if (columns >= 4) Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) { for (i in 0 until 4) knob(i, Modifier.weight(1f).fillMaxHeight()) }
    else Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (r in 0 until 2) Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (c in 0 until 2) knob(r * 2 + c, Modifier.weight(1f).fillMaxHeight())
        }
    }
}

/** A dotted rounded outline round [o] / [sz] (a cell's own outline; [dottedOutline] covers a whole canvas). */
private fun DrawScope.cellOutline(color: Color, o: Offset, sz: Size, corner: Float, w: Float, pitch: Float) =
    drawRoundRect(color, o + Offset(w / 2, w / 2), Size(sz.width - w, sz.height - w), CornerRadius(corner),
        style = Stroke(w, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(0f, pitch), 0f)))

/** A black field behind a pad's or step's label, so its type never sits on the lit dots (DESIGN.md: readable over any field). */
private fun DrawScope.nameField(sz: androidx.compose.ui.unit.IntSize, at: Offset) {
    val m = 3.dp.toPx()
    drawRoundRect(Dot.Black, at - Offset(m, m * 0.5f), Size(sz.width + 2 * m, sz.height + m), CornerRadius(3.dp.toPx()))
}

/** Each cell's dot field, rebuilt only when the cell size changes. */
private class CellFields { var w = -1f; var h = -1f; var path = Path()
    fun get(w: Float, h: Float, pitch: Float, r: Float, corner: Float): Path {
        if (w != this.w || h != this.h) { this.w = w; this.h = h; path = dotGridPath(Size(w, h), pitch, r, corner, r + pitch * 0.3f) }
        return path
    }
}

/** The 4 × 4 grid: pads in PLAY, the selected drum's steps in STEP. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun DrumCells(state: AppState, stepMode: Boolean, modifier: Modifier) {
    val dc = state.drums
    val g = state.groove
    val tel = state.telemetry
    val track = dc.track
    val hue = Hue.FIRE
    val dims = remember { IntArray(2) }
    val fingers = remember { HashMap<Int, Int>() }
    val fields = remember { CellFields() }
    val tm = rememberTextMeasurer(cacheSize = 64)
    val nameOn = remember { Dot.name(Dot.White, 12.sp) }
    val nameOff = remember { Dot.name(Dot.Mid, 12.sp) }
    val numStyle = remember { Dot.label(Dot.Low) }
    val stepOn = remember { Dot.name(Dot.White, 18.sp) }
    val stepOff = remember { Dot.name(Dot.Low, 18.sp) }
    val stepNow = remember { Dot.name(hue.at(0.8f), 18.sp) }

    fun steps() = com.thorbox.app.groove.Steps.count(g.clips.value[track].lengthTicks)
    fun cell(x: Float, y: Float): Triple<Int, Int, Float> {
        val cw = dims[0].coerceAtLeast(1) / 4f; val ch = dims[1].coerceAtLeast(1) / 4f
        val col = (x / cw).toInt().coerceIn(0, 3); val row = (y / ch).toInt().coerceIn(0, 3)
        return Triple(col, row, ((y % ch) / ch).coerceIn(0f, 1f))
    }
    fun padDown(slot: Int, vel: Float, pointer: Int) {
        val lm = state.levelMode.value
        if (lm != LevelMode.OFF) dc.hitLevel(state.levelSrc.intValue, slot, lm, vel) else { fingers[pointer] = slot; dc.hit(slot, vel) }
    }
    fun toggleStep(k: Int) {
        val step = g.pageStart(track, 16) + k
        if (step < steps()) { g.drumToggle(step, dc.selected.intValue); g.cursor.intValue = step }
    }

    // NAV: A enters the grid, the D-pad picks a cell; A plays the pad (PLAY) or toggles the step (STEP)
    fun slotOf(c: Int) = (3 - c / 4) * 4 + c % 4
    val navGrid = if (stepMode) NavGrid(4, 4,
        get = { (g.cursor.intValue - g.pageStart(track, 16)).coerceIn(0, 15) },
        set = { c -> g.cursor.intValue = g.pageStart(track, 16) + c },
        down = { c -> toggleStep(c) },
        describe = { c -> "${dc.kit.value.voices[dc.selected.intValue].name} · step ${g.pageStart(track, 16) + c + 1}" },
        verb = "toggle", tag = "drumsteps")
    else NavGrid(4, 4,
        get = { val p = dc.selected.intValue; (3 - p / 4) * 4 + p % 4 },
        set = { c -> dc.selected.intValue = slotOf(c) },
        down = { c ->
            val lm = state.levelMode.value
            if (lm != LevelMode.OFF) dc.hitLevel(state.levelSrc.intValue, slotOf(c), lm, 0.85f) else dc.hit(slotOf(c), 0.85f)
        },
        up = { c -> if (state.levelMode.value == LevelMode.OFF) dc.release(slotOf(c)) },
        describe = { c -> dc.kit.value.voices.getOrNull(slotOf(c))?.name ?: "PAD ${slotOf(c) + 1}" })

    Canvas(
        modifier.onSizeChanged { dims[0] = it.width; dims[1] = it.height }
            .navTarget(if (stepMode) "DRUM STEPS" else "DRUM PADS", grid = navGrid, corner = 10f)
            .pointerInteropFilter { ev ->
                val i = ev.actionIndex
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                        val (col, row, inCell) = cell(ev.getX(i), ev.getY(i))
                        if (stepMode) { toggleStep(row * 4 + col); com.thorbox.app.io.Haptics.step() }
                        else { padDown((3 - row) * 4 + col, 0.4f + 0.6f * (1f - inCell), ev.getPointerId(i)); com.thorbox.app.io.Haptics.pad() }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> fingers.remove(ev.getPointerId(i))?.let(dc::release)
                    MotionEvent.ACTION_CANCEL -> { fingers.values.forEach(dc::release); fingers.clear() }
                }
                true
            }
    ) {
        tel.frame.longValue
        val now = tel.timeSec
        val voices = dc.kit.value.voices
        val cw = size.width / 4f; val ch = size.height / 4f
        val gap = 4.dp.toPx(); val corner = 10.dp.toPx()
        val w = cw - 2 * gap; val h = ch - 2 * gap
        val field = fields.get(w, h, 7.dp.toPx(), 1.3.dp.toPx(), corner)
        val line = 2.dp.toPx(); val pitch = 5.dp.toPx()
        val pad = 9.dp.toPx()

        if (stepMode) {
            val sel = dc.selected.intValue
            val clip = g.clips.value[track]
            val total = com.thorbox.app.groove.Steps.count(clip.lengthTicks)
            val pageStart = g.pageStart(track, 16)
            val play = g.stepPosition(track)
            val vel = FloatArray(16) { -1f }
            for (e in clip.notes) if (e.note == sel) {
                val k = com.thorbox.app.groove.Steps.stepOf(e, clip.lengthTicks) - pageStart
                if (k in 0 until 16) vel[k] = maxOf(vel[k], e.velocity)
            }
            val cursor = g.cursor.intValue - pageStart
            for (k in 0 until 16) {
                val o = Offset((k % 4) * cw + gap, (k / 4) * ch + gap)
                val step = pageStart + k
                if (step >= total) { cellOutline(Dot.Off, o, Size(w, h), corner, line, pitch); continue }
                val now16 = step == play
                val on = vel[k] >= 0f
                translate(o.x, o.y) {
                    drawPath(field, Dot.Off)
                    if (on) drawPath(field, (if (now16) hue.at(0.6f) else Dot.White).copy(alpha = if (now16) 0.95f else 0.3f + 0.45f * vel[k]))
                    if (now16) drawRoundRect(hue.live.copy(alpha = if (on) 0.3f else 0.12f), Offset.Zero, Size(w, h), CornerRadius(corner))
                }
                // the quarter notes are outlined a little brighter, so the bar reads in fours
                cellOutline(when { now16 -> hue.live; k % 4 == 0 -> Dot.Dim; else -> Dot.Off }, o, Size(w, h), corner, line, pitch)
                if (k == cursor && com.thorbox.app.input.Nav.enteredTag() == "drumsteps") cellOutline(Dot.White, o, Size(w, h), corner, line, pitch)
                val st = when { now16 -> stepNow; on -> stepOn; else -> stepOff }
                nameField(tm.measure("${step + 1}", st).size, o + Offset(pad, pad * 0.6f))
                drawTextSafe(tm, "${step + 1}", o + Offset(pad, pad * 0.6f), st)
            }
            return@Canvas
        }

        val lm = state.levelMode.value
        val tall = h >= 58.dp.toPx()
        var fitSize = 12.sp
        if (!tall) {
            var widest = 1
            for (v in voices.take(DRUM_SLOTS)) widest = maxOf(widest, tm.measure(v.name.uppercase(), nameOn).size.width)
            val room = w - 1.4f * pad
            if (widest > room) fitSize = (12f * room / widest).coerceAtLeast(8f).sp
        }
        for (s in 0 until DRUM_SLOTS) {
            val col = s % 4; val row = 3 - s / 4
            val dt = now - dc.hitTime[s]
            val pop = if (dt in 0f..1f) exp(-dt * 16f) else 0f
            val o = Offset(col * cw + gap, row * ch + gap)
            if (lm != LevelMode.OFF) {
                // 16 LEVELS: every pad is the source sound, its field brighter low → high, labelled with its level
                val src = state.levelSrc.intValue
                val lit = maxOf(pop, if (now - dc.hitTime[src] < 0.15f) 0.3f else 0f)
                translate(o.x, o.y) {
                    drawPath(field, Dot.Off)
                    drawPath(field, Dot.White.copy(alpha = 0.08f + 0.4f * s / 15f))
                    if (lit > 0.05f) { drawPath(field, hue.live.copy(alpha = lit)); drawRoundRect(hue.live.copy(alpha = 0.2f * lit), Offset.Zero, Size(w, h), CornerRadius(corner)) }
                }
                val asIs = s == 8 && lm == LevelMode.TUNE || s == 11 && lm == LevelMode.DECAY
                cellOutline(if (asIs) Dot.White else Dot.Dim, o, Size(w, h), corner, line, pitch)
                drawTextSafe(tm, com.thorbox.app.levels.Levels.label(lm, s), o + Offset(pad, pad * 0.6f), nameOn)
                val n = "L${s + 1}"
                drawTextSafe(tm, n, Offset(o.x + w - pad - tm.measure(n, numStyle).size.width, o.y + h - pad - 12.sp.toPx()), numStyle)
                continue
            }
            val energy = maxOf(pop, dc.levels[s].coerceIn(0f, 1f))
            translate(o.x, o.y) {
                drawPath(field, Dot.Off)
                if (energy > 0.02f) {
                    drawRoundRect(hue.live.copy(alpha = 0.22f * energy), Offset.Zero, Size(w, h), CornerRadius(corner))
                    drawPath(field, hue.at(0.3f + 0.5f * energy).copy(alpha = energy))
                }
            }
            val selected = s == dc.selected.intValue
            cellOutline(when { selected -> Dot.White; energy > 0.3f -> hue.live; else -> Dot.Dim }, o, Size(w, h), corner, line, pitch)
            val v = voices.getOrNull(s) ?: continue
            val base = if (selected || energy > 0.3f) nameOn else nameOff
            if (tall) {
                // the name wraps onto a second line rather than ever running off the pad (PEDAL / HAT)
                val nameLay = tm.measure(v.name.uppercase(), base, maxLines = 2,
                    constraints = androidx.compose.ui.unit.Constraints(maxWidth = (w - 2 * pad).toInt().coerceAtLeast(1)))
                nameField(nameLay.size, o + Offset(pad, pad * 0.6f))
                drawText(nameLay, topLeft = o + Offset(pad, pad * 0.6f))
                val num = "${s + 1}"
                val numLay = tm.measure(num, numStyle)
                val numAt = Offset(o.x + w - pad - numLay.size.width, o.y + h - pad - 12.sp.toPx())
                nameField(numLay.size, numAt)
                drawText(numLay, topLeft = numAt)
            } else {
                // short pads: one line, every name at the one size the longest fits at, no number
                val at = o + Offset(pad * 0.7f, (h - fitSize.toPx() * 1.3f) / 2f)
                nameField(tm.measure(v.name.uppercase(), base.copy(fontSize = fitSize)).size, at)
                drawTextSafe(tm, v.name.uppercase(), at, base.copy(fontSize = fitSize))
            }
        }
    }
}
