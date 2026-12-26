// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import com.thorbox.app.input.navTarget
import com.thorbox.app.input.NavGrid
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.AppState
import com.thorbox.app.input.navClickable
import com.thorbox.app.ui.dots.Dot
import com.thorbox.app.ui.dots.DotKey
import com.thorbox.app.ui.dots.Hue
import com.thorbox.app.ui.dots.Landscape
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue

/**
 * DRUMS, top screen (docs/DESIGN.md, layout B): the beat is the hero. The kit row, then the selected drum
 * with the pattern and groove controls beside Big Dawg, then every lane × 16 steps full width, then the
 * automation lanes. While the beat plays, the fire landscape rises behind it all. The knobs live on the
 * bottom screen with the pads / steps.
 */
@Composable
fun DrumScreen(state: AppState) {
    val dc = state.drums
    val kit = dc.kit.value
    val sel = dc.selected.intValue
    val voice = kit.voices[sel]
    var browsing by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val userKits by state.presets.userKits.collectAsState()
    val all = remember(userKits) { state.presets.allKits() }
    val hue = Hue.FIRE

    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        // the Thor's top screen is ~770 dp wide here; a single-screen layout gives DRUMS ~520 dp, so the title
        // drops, Big Dawg's window narrows and the bar strip keeps only its pager
        val wide = maxWidth >= 700.dp
        // a phone with the deck beside it: the pattern gets the height. The drum's name is lit in the grid (and on the deck), UNDO is
        // in the top bar, and the kit's machine stays on the wider layouts
        val split = LocalShortSplit.current
        val stageW = if (wide) 240.dp else maxWidth * 0.18f
        // the landscape lives on the floor, below the pattern (the pattern's own empty steps breathe above it)
        var rootTop by remember { mutableStateOf(0f) }
        var gridBottom by remember { mutableStateOf(-1f) }
        val floorH = with(androidx.compose.ui.platform.LocalDensity.current) {
            if (gridBottom < 0f) 0.dp else (maxHeight - (gridBottom - rootTop).toDp()).coerceAtLeast(0.dp)
        }
        Box(Modifier.fillMaxSize().onGloballyPositioned { rootTop = it.boundsInRoot().top }) {
            if (floorH > 8.dp) Landscape(state, hue, Modifier.fillMaxWidth().height(floorH).align(Alignment.BottomCenter))
        }
        Column(Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            // ---- the kit ----
            Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (wide) Text("DRUMS", style = Dot.name(size = 22.sp), maxLines = 1, softWrap = false, modifier = Modifier.padding(end = 4.dp))
                TrackCycle(state, Section.DRUMS)
                DotKey("<", navLabel = "PREVIOUS KIT", hPad = 12.dp) { dc.stepKit(-1) }
                DotKey(kit.name.uppercase(), Modifier.weight(1f), selected = true, navLabel = "KITS",
                    size = if (kit.name.length > 12) 12.sp else 14.sp, hPad = 6.dp) { saving = false; browsing = true }
                DotKey(">", navLabel = "NEXT KIT", hPad = 12.dp) { dc.stepKit(+1) }
                DotKey("DICE", navLabel = "DICE KIT", onClick = dc::diceKit)
                if (!split) DotKey("UNDO", enabled = dc.canUndo.value, onClick = dc::undoKit)
                DotKey("SAVE") { saving = true; browsing = true }
            }

            // ---- the selected drum, the pattern and groove | Big Dawg ----
            Row(Modifier.fillMaxWidth().height(if (split) 94.dp else 150.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (!split) Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(voice.name.uppercase(), style = Dot.value(), maxLines = 1, softWrap = false, modifier = Modifier.onBlack())
                        // the engine model, unless the name already says it
                        if (wide && !voice.name.uppercase().contains(voice.model.label.uppercase()))
                            Text(voice.model.label.uppercase(), style = Dot.label(Dot.Mid), maxLines = 1, softWrap = false, modifier = Modifier.onBlack())
                        Text("PAD ${sel + 1}", style = Dot.label(Dot.Low), maxLines = 1, softWrap = false, modifier = Modifier.onBlack())
                        Box(Modifier.weight(1f))
                        DotKey("DICE SOUND", navLabel = "DICE SOUND", onClick = dc::diceVoice)
                    }
                    Box(Modifier.fillMaxWidth().height(44.dp)) {
                        Row(if (split) Modifier.fillMaxSize().horizontalScroll(rememberScrollState()) else Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (wide) 6.dp else 4.dp)) {
                            PatternDice(state, dc.track, height = 44.dp, fontSize = 11, dots = true)
                            DotKey("CLEAR", hPad = 8.dp) { state.groove.clear(dc.track) }
                            // pad banks: A = 1–8, B = 9–16; a dot means the other bank has hits in it
                            val bank = sel / 8
                            val notes = state.groove.clips.value[dc.track].notes
                            for (b in 0..1) {
                                val has = notes.any { it.note / 8 == b }
                                DotKey((if (b == 0) "A" else "B") + if (has && b != bank) "." else "", selected = bank == b, hPad = 12.dp,
                                    navLabel = if (b == 0) "BANK A" else "BANK B") { dc.selected.intValue = b * 8 + sel % 8 }
                            }
                            if (split) DotKey("DICE SOUND", Modifier.padding(start = 6.dp), hPad = 6.dp, onClick = dc::diceVoice)
                        }
                    }
                    GrooveStrip(state, dc.track, height = 44.dp, showLabel = false, dots = true)
                }
                // the kit's machine, or Big Dawg: a black field the landscape never crosses
                if (!split) com.thorbox.app.ui.scenes.DrumScene(state, Modifier.width(stageW).fillMaxHeight()
                    .background(Dot.Black, androidx.compose.foundation.shape.RoundedCornerShape(14.dp))) { com.thorbox.app.ui.phosphor.DrumStage(state, it) }
            }

            // ---- every lane × 16 steps ----
            DrumGrid(state, Modifier.weight(1f).fillMaxWidth().onGloballyPositioned { gridBottom = it.boundsInRoot().bottom })
            // (a small phone's SPLIT: the pattern takes this row too; REC is in the top bar, the bars are on the deck's STEP)
            if (!split || this@BoxWithConstraints.maxHeight >= 310.dp) Row(Modifier.fillMaxWidth().height(44.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TrackLanes(state, dc.track, Modifier.weight(1f), height = 44.dp, dots = hue)
                // the bar strip sits under the grid (44 dp dot keys don't fit beside the pattern controls);
                // a narrow screen keeps just the pager, the bottom screen's STEP strip has the length too
                if (wide) BarNav(state, dc.track, 16, Modifier.width(340.dp), height = 44.dp, dots = hue)
                else if (com.thorbox.app.groove.Steps.count(state.groove.clips.value[dc.track].lengthTicks) > 16)
                    BarNav(state, dc.track, 16, Modifier.width(230.dp), height = 44.dp, lengthControls = false, dots = hue)
            }
        }
        if (browsing) {
            PresetBrowser(
                title = "KITS", groups = listOf(PresetGroup("FACTORY", Tb.Pads[1]), PresetGroup("YOURS", Tb.Good)),
                entries = all.map { PresetItem(it.name, if (it.user) 1 else 0, it.user) }, current = kit.name,
                filter = null, onFilter = {},
                onPick = { item -> all.firstOrNull { it.name == item.name }?.let(dc::loadKit) },
                onDelete = { state.presets.deleteKit(it.name) }, onClose = { browsing = false; saving = false },
                saving = saving, saveName = kit.name, saveGroup = 1, showGroupsInSave = false,
                onSave = { name, _ -> dc.saveKit(name); saving = false }, onCancelSave = { saving = false; browsing = false },
                modifier = Modifier.padding(4.dp),
            )
        }
    }
}

/**
 * The breathing grid's levels: the visualizer's bands folded into the pattern's 16 columns (lows left),
 * quick to rise and slow to fall, with a slow swell so a quiet passage still breathes. Fades in when
 * the transport starts and settles out over about a second when it stops, like the landscape.
 */
private class Breath {
    val level = FloatArray(16)
    var energy = 0f
    private var last = -1f
    fun update(state: AppState, now: Float) {
        val dt = if (last < 0f) 0f else (now - last).coerceIn(0f, 0.1f); last = now
        val playing = state.groove.playing.value
        energy += ((if (playing) 1f else 0f) - energy) * kotlin.math.min(1f, dt * (if (playing) 2.5f else 1.2f))
        val bands = state.viz.bands
        val per = (bands.size / 16).coerceAtLeast(1)
        for (c in 0 until 16) {
            var v = 0f
            for (k in 0 until per) v = kotlin.math.max(v, bands.getOrElse(c * per + k) { 0f })
            val swell = 0.05f * (kotlin.math.sin(now * 0.9f + c * 0.4f) + 1f)
            val target = (v + swell).coerceIn(0f, 1f)
            val rate = if (target > level[c]) 18f else 3f
            level[c] += (target - level[c]) * kotlin.math.min(1f, dt * rate)
        }
    }
}

/** A black field behind a line of text, so the landscape never runs under it. */
private fun Modifier.onBlack() = background(Dot.Black, androidx.compose.foundation.shape.RoundedCornerShape(4.dp)).padding(horizontal = 4.dp, vertical = 1.dp)

fun drumColor(slot: Int) = Tb.Pads[slot % Tb.Pads.size]

/**
 * The pattern, in dots: rows are the drums of the bank (tap a name to pick it and hear it), columns are
 * 16 steps (tap to toggle). A hit is lit in fire by its velocity (deep when soft, hot when hard); the
 * playing step's column glows and its hits burn. Step numbers run under it. The gamepad cursor is a ring.
 */
@Composable
fun DrumGrid(state: AppState, modifier: Modifier = Modifier) {
    val g = state.groove
    val dc = state.drums
    val tel = state.telemetry
    val track = dc.track
    val clip = g.clips.value[track]
    val steps = com.thorbox.app.groove.Steps.count(clip.lengthTicks)
    val hue = Hue.FIRE
    val tm = rememberTextMeasurer(cacheSize = 32)
    val numStyle = remember { Dot.label(Dot.Low) }
    val nowStyle = remember { Dot.label(hue.live) }
    // 16 pads, 8 rows at a time: bank A = pads 1–8, B = 9–16 (follows the selected pad)
    val bankStart = (dc.selected.intValue / 8) * 8
    val breath = remember { Breath() }
    // the pattern sits on black; its empty steps breathe with the music (the landscape is on the floor below)
    Row(modifier.padding(start = 8.dp)) {
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.width(84.dp).fillMaxHeight()) {
        // the names fit their rows: when the grid is short (NAV's status line, a small window) they shrink a
        // little (12 sp down to 10); shorter still, only the selected drum keeps its name (the others become a
        // dot each) rather than eight unreadable 8 sp names piled on each other
        val rowH = (maxHeight - 18.dp) / 8
        val tight = rowH < 13.dp
        val fs = (rowH.value * 0.72f).coerceIn(10f, 12f).sp
        Column(Modifier.fillMaxSize().padding(bottom = 18.dp)) {
            for (s in bankStart until bankStart + 8) {
                val on = dc.selected.intValue == s
                Box(Modifier.weight(1f).fillMaxWidth()
                    .navClickable(label = dc.kit.value.voices[s].name) { dc.selected.intValue = s; dc.hit(s, 0.85f); dc.release(s) },
                    contentAlignment = Alignment.CenterStart) {
                    if (!tight || on)
                        Text(dc.kit.value.voices[s].name.uppercase(), style = Dot.label(if (on) Dot.White else Dot.Mid).copy(fontSize = if (tight) 12.sp else fs, lineHeight = if (tight) 12.sp else fs),
                            maxLines = 1, softWrap = false, modifier = Modifier.wrapContentHeight(unbounded = true).onBlack())
                    else Box(Modifier.padding(start = 2.dp).size(3.dp).background(Dot.Dim, androidx.compose.foundation.shape.CircleShape))
                }
            }
        }
        }
        // NAV: A enters the grid (16 steps × all 16 sounds; the bank follows the row), A toggles a step.
        val navGrid = NavGrid(16, com.thorbox.model.DRUM_SLOTS,
            get = { dc.selected.intValue * 16 + g.cursor.intValue % 16 },
            set = { c -> dc.selected.intValue = c / 16; g.cursor.intValue = g.pageStart(track, 16) + c % 16 },
            down = { c -> val step = g.pageStart(track, 16) + c % 16; if (step < steps) g.drumToggle(step, c / 16) },
            describe = { c -> "${dc.kit.value.voices.getOrNull(c / 16)?.name ?: ""} · step ${g.pageStart(track, 16) + c % 16 + 1}" },
            verb = "toggle", tag = "drumgrid",
            says = { c -> val s = g.pageStart(track, 16) + c % 16; dc.kit.value.voices.getOrNull(c / 16)?.name.orEmpty() + ", " + stepWords(s, hitOn(g, track, c / 16, s)) })
        Canvas(Modifier.weight(1f).fillMaxHeight()
            .navTarget("STEPS", grid = navGrid, corner = 4f)
            .pointerInput(clip.lengthTicks, bankStart) {
                detectTapGestures { p ->
                    val gridH = size.height - 18.dp.toPx()
                    if (p.y > gridH) return@detectTapGestures
                    val cw = size.width / 16f; val rh = gridH / 8f
                    val col = (p.x / cw).toInt().coerceIn(0, 15); val row = bankStart + (p.y / rh).toInt().coerceIn(0, 7)
                    val step = g.pageStart(track, 16) + col
                    if (step < steps) { g.drumToggle(step, row); dc.selected.intValue = row; g.cursor.intValue = step; com.thorbox.app.io.Haptics.step() }
                }
            }) {
            tel.frame.longValue
            val notes = g.clips.value[track].notes
            val len = g.clips.value[track].lengthTicks
            val pageStart = g.pageStart(track, 16)
            val gridH = size.height - 18.dp.toPx()
            val cw = size.width / 16f; val rh = gridH / 8f
            val rad = minOf(cw, rh) * 0.27f
            val playStep = g.stepPosition(track)
            val selRow = dc.selected.intValue - bankStart
            breath.update(state, tel.timeSec)
            // the selected drum's row: a faint white band, so you can see whose steps the bottom screen edits
            drawRoundRect(Dot.White.copy(alpha = 0.07f), Offset(0f, selRow * rh), Size(size.width, rh), CornerRadius(rh / 2f))
            for (c in 0 until 16) {
                val step = pageStart + c
                if (step >= steps) break
                val cx = c * cw + cw / 2
                if (step == playStep) drawRoundRect(hue.at(0.1f).copy(alpha = 0.16f), Offset(c * cw + cw * 0.12f, 0f), Size(cw * 0.76f, gridH), CornerRadius(cw * 0.3f))
                val beat = c % 4 == 0
                // breathing: each column's empty steps warm from the bottom up with its band's level (lows left)
                val lvl = breath.level[c] * 7f
                for (row in 0 until 8) {
                    val up = 7 - row
                    val a = (lvl - up).coerceIn(0f, 1f) * breath.energy
                    val ctr = Offset(cx, row * rh + rh / 2)
                    // always smaller, deeper and dimmer than a hit (a hit is a full-size dot, deep orange or hotter),
                    // so a loud bar can never be read as notes
                    if (a > 0.02f) drawCircle(hue.at(0.02f + 0.22f * up / 7f).copy(alpha = 0.22f + 0.33f * a), rad * (0.45f + 0.12f * a), ctr)
                    else drawCircle(if (beat) Dot.Dim else Dot.Off, rad * 0.55f, ctr)
                }
                // step numbers: the quarter notes, and the playing step in fire
                // (a quarter number right beside the playing one steps aside, so "12 13" never collide)
                if (step == playStep || beat && kotlin.math.abs(step - playStep) != 1) {
                    val label = "${step + 1}"
                    val lay = tm.measure(label, if (step == playStep) nowStyle else numStyle)
                    val tl = Offset(cx - lay.size.width / 2f, gridH + 2.dp.toPx())
                    drawRoundRect(Dot.Black, tl - Offset(3.dp.toPx(), 0f), Size(lay.size.width + 6.dp.toPx(), lay.size.height.toFloat()), CornerRadius(3.dp.toPx()))
                    drawText(lay, topLeft = tl)
                }
            }
            for (e in notes) {
                if (e.note !in bankStart until bankStart + 8) continue
                val step = com.thorbox.app.groove.Steps.stepOf(e, len)
                val c = step - pageStart
                if (c !in 0 until 16) continue
                val ctr = Offset(c * cw + cw / 2, (e.note - bankStart) * rh + rh / 2)
                if (step == playStep) {
                    drawCircle(hue.live.copy(alpha = 0.3f), rad * 2f, ctr)
                    drawCircle(hue.at(0.95f), rad, ctr)
                } else drawCircle(hue.at(0.15f + 0.6f * e.velocity), rad, ctr)    // lit by velocity: deep fire (soft) → hot (hard)
                if (e.ratchet > 1) for (k in 0 until e.ratchet.coerceAtMost(4))
                    drawCircle(hue.at(0.85f), rad * 0.22f, Offset(ctr.x - rad + k * rad * 2f / 3f, ctr.y + rad * 1.45f))
            }
            val cc = g.cursor.intValue - pageStart
            com.thorbox.app.input.Nav.entered.intValue
            if (cc in 0 until 16 && (state.topView.value == com.thorbox.app.TopView.DRUM || com.thorbox.app.input.Nav.enteredTag() == "drumgrid"))
                drawCircle(Dot.White, rad * 1.6f, Offset(cc * cw + cw / 2, selRow * rh + rh / 2), style = Stroke(1.5f.dp.toPx()))
        }
    }
}
