// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import androidx.compose.ui.draw.drawBehind
import com.thorbox.app.ui.dots.dottedOutline
import com.thorbox.app.ui.phosphor.phosphorFader
import com.thorbox.app.ui.phosphor.phosphorPan


import com.thorbox.app.input.navAdjustable

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.text.drawText
import androidx.compose.ui.graphics.drawscope.withTransform
import com.thorbox.app.ui.dots.dotKeyFace
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.AppState
import com.thorbox.app.input.navClickable
import java.util.Locale
import kotlin.math.log10
import kotlin.math.sqrt
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/** Fader law: 0 dB sits at 75% travel; the bottom quarter is a gentle fade to −60 (off). */
fun dbToFader(db: Float): Float = if (db >= 0f) 0.75f + db / 6f * 0.25f else 0.75f * (1f - sqrt((-db / 60f).coerceIn(0f, 1f)))
fun faderToDb(n: Float): Float = if (n >= 0.75f) (n - 0.75f) / 0.25f * 6f else -60f * (1f - n / 0.75f).let { it * it }
private fun meterNorm(peak: Float): Float = if (peak <= 1e-4f) 0f else dbToFader((20f * log10(peak)).coerceIn(-60f, 6f))

/** Colour of each instrument kind, used on strips, chips and the add-track picker. */
/** A track's colour is its section's colour (sampler = SAMPLE, …), the same on the rail, the deck tabs and here. */
fun kindColor(k: com.thorbox.model.TrackKind) = k.section?.color ?: Tb.Dim

/**
 * MIXER. MASTER is always on the right.
 *
 *  Up to four tracks (with room): rich strips, each with everything about its track.
 *  More, or a narrow screen: the selected channel has a panel of its own across the top (its sound, EQ, level, pan,
 *  FX and duck), and the strips keep what you scan and grab: name, M, S, level, pan and the fader with its meters.
 *
 * Tap a strip to select it, its name to open the track. Swipe across the M or S keys to flip several. Drag a fader
 * anywhere along its height; double-tap it for 0 dB. Meters are post-fader peaks, drawn in the draw phase.
 */
@Composable
fun MixScreen(state: AppState) {
    val g = state.groove
    val chans = g.channels.value
    val tracks = state.tracks.value
    var adding by remember { androidx.compose.runtime.mutableStateOf(false) }
    var menuFor by remember { androidx.compose.runtime.mutableIntStateOf(-1) }
    var fxFor by remember { androidx.compose.runtime.mutableIntStateOf(-1) }
    var eqFor by state.mixEq
    val slots = remember(tracks) { tracks.indices.filter { tracks[it].kind != com.thorbox.model.TrackKind.EMPTY } }
    val selected = g.mixSelected.intValue
    if (selected != MASTER_STRIP && selected !in slots) androidx.compose.runtime.SideEffect { g.mixSelected.intValue = slots.firstOrNull() ?: MASTER_STRIP }
    val board = remember { PaintBoard() }
    fun add() {
        Info.show("ADD TRACK")
        if (com.thorbox.app.ui.phosphor.phosphorOn) state.instrumentPicker.intValue = -1 else adding = true
    }
    fun resampleMix() { state.exporter.resample.value = state.exporter.resample.value.copy(source = -1); state.exporter.showResample.value = true }
    fun setDb(i: Int, d: Float) { g.mixSelected.intValue = i; state.midi.learn.touched(com.thorbox.app.io.MidiLearn.volume(i)); g.setChannel(i) { it.copy(volumeDb = d) } }
    fun setPan(i: Int, p: Float) { g.mixSelected.intValue = i; state.midi.learn.touched(com.thorbox.app.io.MidiLearn.pan(i)); g.setChannel(i) { it.copy(pan = p) } }
    fun setMaster(d: Float) { g.mixSelected.intValue = MASTER_STRIP; state.midi.learn.touched(com.thorbox.app.io.MidiLearn.MASTER); g.setMaster(d) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
    val tight = maxWidth < 540.dp
    // (a phone's SPLIT is too short for the rich strips: their faders would be a finger's width of travel)
    val rich = !LocalShortSplit.current && slots.size <= 4 && (maxWidth - 12.dp) / (slots.size + 1) >= 100.dp
    Column(Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(if (rich) 6.dp else 10.dp)) {
    if (rich) Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (tight) 4.dp else 8.dp)) {
        if (!tight) SectionTag(state, Section.MIXER)
        FitLines(if (selected == MASTER_STRIP) "MASTER" else tracks[selected].name, Type.label.copy(color = Tb.Text), Modifier.weight(1f), align = androidx.compose.ui.text.style.TextAlign.Start)
        HwButton(if (selected == MASTER_STRIP) "BUS" else "CHANNEL", Modifier.fillMaxHeight(), fontSize = 12, hPad = 8.dp) {
            if (selected == MASTER_STRIP) state.showMaster.value = true else menuFor = selected
        }
        if (slots.size < tracks.size) HwButton(if (tight) "+" else "+ TRACK", Modifier.fillMaxHeight(), fontSize = 12, hPad = 8.dp, accent = Tb.Good) { add() }
        HwButton("RESAMPLE", Modifier.fillMaxHeight(), fontSize = 12, hPad = 8.dp, accent = Tb.Good) { resampleMix() }
        HwButton(if (tight) "MIDI" else "SAVE MIDI", Modifier.fillMaxHeight(), fontSize = 12, hPad = 8.dp, accent = Tb.Tempo) { state.exportMidi() }
    } else ChannelPanel(state, selected, free = slots.size < tracks.size, onAdd = { add() }, onEq = { eqFor = selected }, onMenu = { menuFor = selected }, onFx = { fxFor = selected },
        onResample = { resampleMix() }, onDb = { if (selected == MASTER_STRIP) setMaster(it) else setDb(selected, it) }, onPan = { setPan(selected, it) })
    Row(Modifier.weight(1f).fillMaxWidth().paintBoard(board, { gr, t -> trackKeyOn(state, gr, t) }, { gr, t, on -> g.mixSelected.intValue = t; setTrackKey(state, gr, t, on) }),
        horizontalArrangement = Arrangement.spacedBy(if (rich) 6.dp else 4.dp)) {
        for (i in slots) key(i) {
            val tr = tracks[i]
            val ch = chans[i]
            if (rich) Strip(
                state, name = tr.name, color = kindColor(tr.kind), selected = selected == i,
                db = ch.volumeDb, pan = ch.pan, meterIdx = i * 2, onDb = { setDb(i, it) }, onPan = { setPan(i, it) },
                modifier = Modifier.weight(1f).fillMaxHeight(), board = board,
                onName = { state.selectTrack(i) }, onMenu = { g.mixSelected.intValue = i; menuFor = i },
                pump = g.duck.value.let { d -> if (d.on && d.isTarget(i)) d.mix else 0f }, scIdx = i,
                eq = ch.eq, onEq = { g.mixSelected.intValue = i; eqFor = i },
                info = trackSummary(state, i), routing = trackRouting(state, i),
                character = if (com.thorbox.app.ui.phosphor.phosphorOn) {
                    { m -> com.thorbox.app.ui.scenes.TrackWindow(state, i, selected == i, m) {
                        g.mixSelected.intValue = i; state.instrumentPicker.intValue = i } }
                } else null,
            ) else SlimStrip(state, i, tr.name, kindColor(tr.kind), selected == i, ch.volumeDb, ch.pan, board, Modifier.weight(1f).fillMaxHeight(),
                onSelect = { g.mixSelected.intValue = i }, onOpen = { state.selectTrack(i) }, onMenu = { g.mixSelected.intValue = i; menuFor = i },
                onDb = { setDb(i, it) }, onPan = { setPan(i, it) })
        }
        if (rich) Strip(
            state, name = "MASTER", color = Tb.EncWhite, selected = selected == MASTER_STRIP,
            db = g.masterDb.floatValue, pan = null, meterIdx = 2 * com.thorbox.model.TRACK_COUNT, onDb = { setMaster(it) }, onPan = {},
            modifier = Modifier.weight(1f).fillMaxHeight(), board = null,
            onName = { g.mixSelected.intValue = MASTER_STRIP; state.showMaster.value = true },
            eq = g.masterBus.value.eq, onEq = { state.showMaster.value = true }, eqTag = "BUS",
            info = listOf(masterStages(state)) to emptyList<String>(),
            // the whole mix, live: loudness and peak (only this line redraws)
            infoLive = { MasterLive(state, Modifier.fillMaxWidth(), lines = 2) },
            character = if (com.thorbox.app.ui.phosphor.phosphorOn) {
                { m -> com.thorbox.app.ui.phosphor.CharacterWindow(state, -1, false, m) { state.showMaster.value = true } }
            } else null,
        ) else SlimStrip(state, MASTER_STRIP, "MASTER", Tb.EncWhite, selected == MASTER_STRIP, g.masterDb.floatValue, null, null,
            Modifier.padding(start = 6.dp).weight(1f).fillMaxHeight(), onSelect = { g.mixSelected.intValue = MASTER_STRIP },
            onOpen = { g.mixSelected.intValue = MASTER_STRIP; state.showMaster.value = true }, onMenu = { state.showMaster.value = true }, onDb = { setMaster(it) }, onPan = {})
    }
    }
    if (adding) AddTrackSheet(state, onDone = { adding = false }, modifier = Modifier.align(Alignment.Center).padding(16.dp))
    if (menuFor in slots) TrackMenu(state, menuFor, onDone = { menuFor = -1 }, onEq = { eqFor = menuFor; menuFor = -1 }, onFx = { fxFor = menuFor; menuFor = -1 },
        modifier = Modifier.align(Alignment.Center).padding(16.dp))
    if (fxFor in slots) TrackFxSheet(state, fxFor, onDone = { fxFor = -1 }, modifier = Modifier.align(Alignment.Center).padding(8.dp))
    // a removed track can't keep its EQ page open
    val eqShown = eqFor.takeIf { it in slots } ?: -1
    val picking = state.instrumentPicker.intValue
    if (picking != com.thorbox.app.PICKER_CLOSED) com.thorbox.app.ui.phosphor.InstrumentPicker(state, picking,
        onDone = { state.instrumentPicker.intValue = com.thorbox.app.PICKER_CLOSED }, modifier = Modifier.align(Alignment.Center).padding(8.dp))
    if (state.showMaster.value) MasterSheet(state, onDone = { state.showMaster.value = false }, modifier = Modifier.align(Alignment.Center).padding(8.dp))
    if (eqShown >= 0) EqSheet(state, eqShown, onTrack = { eqFor = it; g.mixSelected.intValue = it }, onDone = { eqFor = -1 },
        modifier = Modifier.align(Alignment.Center).padding(8.dp))
    }
}

/**
 * The selected channel, across the top of a many-track mixer: who it is and what it plays, its EQ, then the values
 * you turn (LEVEL, PAN) and where it goes (FX, DUCK). On MASTER: the bus, the loudness and what's done to the whole mix.
 */
@Composable
private fun ChannelPanel(state: AppState, sel: Int, free: Boolean, onAdd: () -> Unit, onEq: () -> Unit, onMenu: () -> Unit, onFx: () -> Unit, onResample: () -> Unit,
                         onDb: (Float) -> Unit, onPan: (Float) -> Unit) {
    val g = state.groove
    val master = sel == MASTER_STRIP
    val tr = state.tracks.value.getOrNull(sel)
    if (!master && (tr == null || tr.kind == com.thorbox.model.TrackKind.EMPTY)) { Box(Modifier.fillMaxWidth().height(94.dp)); return }
    val ch = if (master) null else g.channels.value[sel]
    val db = if (master) g.masterDb.floatValue else ch!!.volumeDb
    val start = androidx.compose.ui.text.style.TextAlign.Start
    fun nudge(d: Float) = onDb(faderToDb((dbToFader(if (master) g.masterDb.floatValue else g.channels.value[sel].volumeDb) + d).coerceIn(0f, 1f)))
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Column(Modifier.weight(1f).navClickable(label = if (master) "OPEN MASTER" else "OPEN ${tr!!.name}") { Info.show("OPEN TRACK"); if (master) state.showMaster.value = true else state.selectTrack(sel) }
                .padding(start = 4.dp), verticalArrangement = Arrangement.Center) {
                FitLines(if (master) "MASTER" else tr!!.name, com.thorbox.app.ui.dots.Dot.name(size = 18.sp), Modifier.fillMaxWidth(), align = start)
                if (master) MasterLive(state, Modifier.fillMaxWidth(), lines = 1, align = start)
                else { val s = trackSummary(state, sel); FirstFit(s.second.map { s.first[0] + " · " + it } + s.first, com.thorbox.app.ui.dots.Dot.label(), Modifier.fillMaxWidth(), align = start) }
            }
            EqThumb(if (master) g.masterBus.value.eq else ch!!.eq, if (master) Tb.EncWhite else kindColor(tr!!.kind), if (master) "MASTER" else tr!!.name,
                Modifier.weight(0.7f).fillMaxHeight(), if (master) "BUS" else "EQ") { if (master) state.showMaster.value = true else onEq() }
            if (!master) HwButton("MORE", Modifier.fillMaxHeight(), fontSize = 12, hPad = 6.dp) { Info.show("TRACK MENU"); onMenu() }
            if (free) HwButton("+", Modifier.width(44.dp).fillMaxHeight(), fontSize = 14, hPad = 0.dp, accent = Tb.Good) { onAdd() }
        }
        Row(Modifier.fillMaxWidth().height(44.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val m = Modifier.weight(1f).fillMaxHeight()
            DragValue("LEVEL", dbLabel(db, 1), Tb.Key, m, pxPerUnit = 500f, onDelta = ::nudge, onReset = { onDb(0f) })
            if (master) {
                HwButton("RESAMPLE", m, fontSize = 12, hPad = 2.dp, accent = Tb.Good) { onResample() }
                HwButton("SAVE MIDI", m, fontSize = 12, hPad = 2.dp, accent = Tb.Tempo) { state.exportMidi() }
            } else {
                DragValue("PAN", panLabel(ch!!.pan), Tb.Key, m, pxPerUnit = 250f, onDelta = { onPan((g.channels.value[sel].pan + it).coerceIn(-1f, 1f)) }, onReset = { onPan(0f) })
                val fx = fxOn(state, sel)
                TwoLineKey("FX", if (fx.isEmpty()) listOf("NONE") else listOf(fx.joinToString(" "), "${fx.size} ON", "${fx.size}"), fx.isNotEmpty(), m) { Info.show("TRACK FX"); onFx() }
                val d = g.duck.value
                val isKey = d.source == sel
                TwoLineKey("DUCK", listOf(when { isKey -> "KEY"; d.isTarget(sel) -> "${(d.mix * 100).toInt()}%"; else -> "OFF" }), isKey || d.isTarget(sel), m) {
                    // no key picked yet, or this is the key: the DUCK page is where that's decided
                    if (isKey || d.source < 0) state.selectTop(com.thorbox.app.TopView.DUCK) else g.setDuck { it.withTarget(sel, !it.isTarget(sel)) }
                }
            }
        }
    }
}

/** A key with a label and what it's set to, the same shape as a [DragValue]. */
@Composable
private fun TwoLineKey(label: String, value: List<String>, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val D = com.thorbox.app.ui.dots.Dot
    Column(modifier.dotKeyFace(selected = on).navClickable(label = "$label ${value[0]}", onClick = onClick).padding(horizontal = 8.dp, vertical = 3.dp), verticalArrangement = Arrangement.Center) {
        val start = androidx.compose.ui.text.style.TextAlign.Start
        FitLines(label, D.label(), Modifier.fillMaxWidth(), align = start)
        FirstFit(value, D.name(if (on) D.White else D.Mid, 13.sp), Modifier.fillMaxWidth(), align = start)
    }
}

/**
 * One of many strips: name, M, S, level, pan, fader and meters, nothing else. No box: the gap between strips
 * separates them, and only the selected one has an outline. Under the name, three small dots say what else is on:
 * EQ, FX, DUCK, in the order the panel has them (the last one brightens as the duck pulls). On a very narrow strip
 * (eight on half a screen) the name runs up the side of the fader, so it's never cut.
 */
@Composable
private fun SlimStrip(state: AppState, i: Int, name: String, color: Color, selected: Boolean, db: Float, pan: Float?, board: PaintBoard?, modifier: Modifier,
                      onSelect: () -> Unit, onOpen: () -> Unit, onMenu: () -> Unit, onDb: (Float) -> Unit, onPan: (Float) -> Unit) {
    val g = state.groove
    val tel = state.telemetry
    val dots = remember { com.thorbox.app.ui.phosphor.StripDots() }
    dots.tint = color
    val D = com.thorbox.app.ui.dots.Dot
    val meterIdx = if (i == MASTER_STRIP) 2 * com.thorbox.model.TRACK_COUNT else 2 * i
    val quiet = i != MASTER_STRIP && !trackAudible(state, i)
    val ink = if (selected) D.White else if (quiet) D.Low else D.Mid
    val panNow = androidx.compose.runtime.rememberUpdatedState(pan ?: 0f)
    val setPan = androidx.compose.runtime.rememberUpdatedState(onPan)
    BoxWithConstraints(modifier.drawBehind { if (selected) dottedOutline(D.White, 10.dp) }) {
        val side = maxWidth < 64.dp
        val nameKey = Modifier.navClickable(label = "OPEN $name", onLongClick = { Info.show("TRACK MENU"); onMenu() }) { Info.show("OPEN TRACK"); onOpen() }
        Column(Modifier.fillMaxSize().padding(horizontal = if (side) 3.dp else 5.dp, vertical = 5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            // the track's colour, and what's on it
            Canvas(Modifier.fillMaxWidth().height(6.dp)) {
                tel.frame.longValue
                val r = 1.5.dp.toPx(); val y = size.height / 2f
                for (k in 0 until 3) drawCircle(color, r, Offset(r + k * 4 * r, y))
                if (i != MASTER_STRIP) {
                    val ch = g.channels.value[i]
                    val d = g.duck.value
                    val lit = floatArrayOf(if (ch.eq.on && ch.eq.shaped) 1f else 0f, if (g.fxTarget.value.any { it == i }) 1f else 0f,
                        if (d.on && d.source == i) 1f else if (d.on && d.isTarget(i)) 0.45f + 0.55f * (1f - g.scGain[i]).coerceIn(0f, 1f) else 0f)
                    for (k in 0 until 3) drawCircle(if (lit[k] > 0f) D.White.copy(alpha = lit[k]) else com.thorbox.app.ui.phosphor.Ph.Hairline, r * 1.2f, Offset(size.width - r * 1.2f - (2 - k) * 5 * r, y))
                }
            }
            if (!side) Box(Modifier.fillMaxWidth().height(32.dp).then(nameKey), contentAlignment = Alignment.CenterStart) {
                FitLines(name, D.label(ink).copy(letterSpacing = 0.sp, lineHeight = 15.sp), Modifier.fillMaxWidth(), maxLines = 2, align = androidx.compose.ui.text.style.TextAlign.Start)
            }
            if (board != null) {
                val keys: @Composable (Modifier) -> Unit = { m ->
                    PaintKey(board, PAINT_MUTE, i, "M", trackKeyOn(state, PAINT_MUTE, i), "MUTE $name", m) { onSelect(); setTrackKey(state, PAINT_MUTE, i, !trackKeyOn(state, PAINT_MUTE, i)) }
                    PaintKey(board, PAINT_SOLO, i, "S", trackKeyOn(state, PAINT_SOLO, i), "SOLO $name", m) { onSelect(); setTrackKey(state, PAINT_SOLO, i, !trackKeyOn(state, PAINT_SOLO, i)) }
                }
                if (side) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) { keys(Modifier.fillMaxWidth().height(30.dp)) }
                else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) { keys(Modifier.weight(1f).height(44.dp)) }
            } else Box(Modifier.height(if (side) 63.dp else 44.dp))
            FitText(dbLabel(db, if (side) 0 else 1), D.label(if (selected) D.White else D.Mid).copy(letterSpacing = 0.sp), Modifier.fillMaxWidth(), minSize = 12f)
            if (pan != null) Canvas(Modifier.fillMaxWidth().height(20.dp)
                .navAdjustable("$name PAN", onReset = { onPan(0f) }, state = panLabel(pan), at = (pan + 1f) / 2f) { d -> onPan((pan + d * 2f).coerceIn(-1f, 1f)) }
                .pointerInput(Unit) { detectHorizontalDragGestures { change, dx -> change.consume(); setPan.value((panNow.value + dx / size.width * 2f).coerceIn(-1f, 1f)) } }
                .pointerInput(Unit) { detectTapGestures(onDoubleTap = { setPan.value(0f) }) }) {
                // a line of dots, the middle marked, the bright one where it's panned
                val n = 9; val w = size.width / n; val r = minOf(1.6.dp.toPx(), w * 0.3f)
                val at = (n - 1) / 2f * (1f + pan)
                for (k in 0 until n) drawCircle(if (k == n / 2) D.Dim else com.thorbox.app.ui.phosphor.Ph.Hairline, r, Offset((k + 0.5f) * w, size.height / 2f))
                drawCircle(if (selected) color else D.White, r * 1.8f, Offset((at + 0.5f) * w, size.height / 2f))
            } else Box(Modifier.height(20.dp))
            Row(Modifier.weight(1f).fillMaxWidth()) {
                if (side) Box(Modifier.width(15.dp).fillMaxHeight().then(nameKey)) {
                    val tm = androidx.compose.ui.text.rememberTextMeasurer(cacheSize = 2)
                    val style = remember(ink) { D.label(ink).copy(letterSpacing = 0.sp) }
                    Canvas(Modifier.fillMaxSize()) {
                        val label = com.thorbox.app.groove.fitWords(name) { tm.measure(it, style).size.width <= size.height }
                        val t = tm.measure(label, style)
                        // bottom to top, like the writing on the side of a tape
                        withTransform({ translate((size.width - t.size.height) / 2f, size.height); rotate(-90f, Offset.Zero) }) { drawText(t) }
                    }
                }
                Canvas(Modifier.weight(1f).fillMaxHeight().clipToBounds().faderTouch(name, db, onSelect, onDb)) {
                    tel.frame.longValue
                    val pitch = minOf(6.dp.toPx(), size.width / com.thorbox.app.ui.phosphor.BODY_COLS)
                    val x0 = (size.width - pitch * com.thorbox.app.ui.phosphor.BODY_COLS) / 2f
                    val (p, top) = phosphorFader(dots, x0, dbToFader(db), g.meters[meterIdx], g.meters[meterIdx + 1], selected, tel.timeSec, ::meterNorm)
                    // 0 dB: a tick beside the travel
                    val rows = dots.body?.rows ?: return@Canvas
                    val y = top + ((rows - 1) * 0.25f + 0.5f) * p
                    if (x0 > 6.dp.toPx()) drawLine(D.Dim, Offset(x0 - 6.dp.toPx(), y), Offset(x0 - 2.dp.toPx(), y), 1.dp.toPx())
                }
            }
        }
    }
}

/** A fader's touch: it moves by how far you drag (never jumps to the finger), clicks past 0 dB, double-tap = 0 dB, tap selects. */
@Composable
private fun Modifier.faderTouch(name: String, db: Float, onSelect: () -> Unit, onDb: (Float) -> Unit): Modifier {
    val dbNow = androidx.compose.runtime.rememberUpdatedState(db)
    val setDb = androidx.compose.runtime.rememberUpdatedState(onDb)
    val pick = androidx.compose.runtime.rememberUpdatedState(onSelect)
    val pos = remember { floatArrayOf(0f) }
    return this.navAdjustable("$name VOLUME", onReset = { onDb(0f) }, state = if (db <= -59.9f) "silent" else dbLabel(db, 1) + " dB", at = dbToFader(db)) { d -> onDb(faderToDb((dbToFader(db) + d).coerceIn(0f, 1f))) }
        .pointerInput(Unit) {
            detectVerticalDragGestures(onDragStart = { pos[0] = dbToFader(dbNow.value) }) { change, dy ->
                change.consume()
                val was = pos[0]
                pos[0] = (pos[0] - dy / size.height).coerceIn(0f, 1f)
                // passing 0 dB (75 % of the travel) clicks under the finger, so unity is easy to find
                if ((was - 0.75f) * (pos[0] - 0.75f) <= 0f && was != pos[0]) com.thorbox.app.io.Haptics.detent()
                setDb.value(faderToDb(pos[0]))
            }
        }
        .pointerInput(Unit) { detectTapGestures(onTap = { pick.value() }, onDoubleTap = { setDb.value(0f) }) }
}

private fun dbLabel(db: Float, decimals: Int) = if (db <= -59.9f) "−∞" else String.format(Locale.US, if (decimals == 0) "%+.0f" else "%+.1f", db)

/** The effects sent to track [t] alone. */
private fun fxOn(state: AppState, t: Int): List<String> =
    state.groove.fxTarget.value.withIndex().filter { it.value == t }.mapNotNull { com.thorbox.app.groove.FX_INFO[it.index]?.name }

/** Which punch-in effects play on this track alone: tap one to send it here, again to give it back to the whole mix. */
@Composable
private fun TrackFxSheet(state: AppState, t: Int, onDone: () -> Unit, modifier: Modifier) {
    val g = state.groove
    Column(modifier.sheet(onClose = onDone).fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("FX ON ${state.tracks.value[t].name}", style = Type.title, maxLines = 1)
                Text("Lit effects play on this track only. Play them on the FX deck.", style = Type.body, maxLines = 2)
            }
            HwButton("DONE", Modifier.fillMaxHeight(), fontSize = 12, hPad = 8.dp, onClick = onDone)
        }
        for (row in com.thorbox.app.groove.FX_INFO.entries.toList().chunked(4)) Row(Modifier.fillMaxWidth().height(44.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((id, fx) in row) {
                val here = g.fxTarget.value[id] == t
                HwButton(fx.name, Modifier.weight(1f).fillMaxHeight(), active = here, fontSize = 12, hPad = 2.dp) { g.setFxTarget(id, if (here) -1 else t) }
            }
        }
    }
}

/** "+": pick what the new track plays. Big, picture-first cards. */
@Composable
fun AddTrackSheet(state: AppState, onDone: () -> Unit, modifier: Modifier = Modifier) {
    val kinds = listOf(
        Triple(com.thorbox.model.TrackKind.SAMPLER, "SAMPLER", "Chop a sample onto 16 pads"),
        Triple(com.thorbox.model.TrackKind.SYNTH, "SYNTH", "Basslines, 808s, leads, keys"),
        Triple(com.thorbox.model.TrackKind.DRUMS, "DRUMS", "A drum machine with its own kit"),
    )
    Column(modifier.sheet(onClose = onDone).fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("ADD A TRACK", color = Tb.Text, fontWeight = FontWeight.Black, fontSize = 15.sp, letterSpacing = 2.sp)
            Box(Modifier.weight(1f))
            Text("${state.tracks.value.count { it.kind == com.thorbox.model.TrackKind.EMPTY }} of 8 free", color = Tb.Muted, fontSize = 11.sp,
                modifier = Modifier.padding(end = 10.dp))
            HwButton("✕", Modifier.width(44.dp), minHeight = 34.dp, fontSize = 14, onClick = onDone)
        }
        Row(Modifier.fillMaxWidth().height(150.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            kinds.forEach { (k, title, sub) ->
                val c = kindColor(k)
                Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(14.dp)).background(c)
                    .navClickable(label = "ADD $title") { state.addTrack(k); onDone() }.padding(12.dp), verticalArrangement = Arrangement.SpaceBetween) {
                    KindIcon(k, Modifier.size(44.dp))
                    Column {
                        Text(title, color = Tb.Black, fontWeight = FontWeight.Black, fontSize = 18.sp, letterSpacing = 1.sp)
                        Text(sub, color = Tb.Black.copy(alpha = 0.7f), fontSize = 11.sp)
                    }
                }
            }
            // FM KEYS: a synth track in FM mode (electric pianos, bells, FM basses), with Pollo Asada on its page
            Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(14.dp)).background(Tb.Pads[5])
                .navClickable(label = "ADD FM KEYS") { state.addFmTrack(); onDone() }.padding(12.dp), verticalArrangement = Arrangement.SpaceBetween) {
                KindIcon(com.thorbox.model.TrackKind.SYNTH, Modifier.size(44.dp))
                Column {
                    Text("FM KEYS", color = Tb.Black, fontWeight = FontWeight.Black, fontSize = 18.sp, letterSpacing = 1.sp)
                    Text("Electric pianos, bells, FM bass", color = Tb.Black.copy(alpha = 0.7f), fontSize = 11.sp)
                }
            }
        }
    }
}

/** Tiny pictograms: 4×4 pads, a keyboard, a drum. Drawn, so every theme recolours them. */
@Composable
fun KindIcon(k: com.thorbox.model.TrackKind, modifier: Modifier) {
    Canvas(modifier) {
        val ink = Tb.Black
        val w = size.width; val h = size.height
        when (k) {
            com.thorbox.model.TrackKind.SAMPLER -> for (r in 0 until 4) for (c in 0 until 4)
                drawRoundRect(ink, Offset(c * w / 4 + 1.5f, r * h / 4 + 1.5f), Size(w / 4 - 3f, h / 4 - 3f), CornerRadius(3f))
            com.thorbox.model.TrackKind.SYNTH -> {
                drawRoundRect(ink, Offset(0f, h * 0.25f), Size(w, h * 0.6f), CornerRadius(4f), style = androidx.compose.ui.graphics.drawscope.Stroke(3f))
                for (i in 1 until 6) drawLine(ink, Offset(w * i / 6, h * 0.25f), Offset(w * i / 6, h * 0.85f), 2.5f)
                for (i in listOf(1, 2, 4, 5)) drawRect(ink, Offset(w * i / 6 - w * 0.05f, h * 0.25f), Size(w * 0.1f, h * 0.33f))
            }
            com.thorbox.model.TrackKind.DRUMS -> {
                drawOval(ink, Offset(w * 0.1f, h * 0.2f), Size(w * 0.8f, h * 0.3f))
                drawRect(ink, Offset(w * 0.1f, h * 0.35f), Size(w * 0.8f, h * 0.35f))
                drawLine(ink, Offset(w * 0.2f, h * 0.05f), Offset(w * 0.55f, h * 0.3f), 4f)
                drawLine(ink, Offset(w * 0.85f, h * 0.0f), Offset(w * 0.5f, h * 0.3f), 4f)
            }
            else -> Unit
        }
    }
}

/** Strip menu: DUCK target on/off (and a way to the DUCK page), open in editor, remove. */
@Composable
fun TrackMenu(state: AppState, t: Int, onDone: () -> Unit, modifier: Modifier = Modifier, onEq: (() -> Unit)? = null, onFx: (() -> Unit)? = null) {
    val g = state.groove
    val ch = g.channels.value[t]
    val tracks = state.tracks.value
    Column(modifier.sheet(onClose = onDone).fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(12.dp).clip(androidx.compose.foundation.shape.CircleShape).background(kindColor(tracks[t].kind)))
            // the name: tap and type to rename (12 characters); blank goes back to the instrument's name
            var nameText by androidx.compose.runtime.remember(t) { androidx.compose.runtime.mutableStateOf(tracks[t].name) }
            androidx.compose.foundation.text.BasicTextField(nameText, { nameText = state.cleanTrackName(it); state.renameTrack(t, nameText) },
                singleLine = true,
                textStyle = androidx.compose.ui.text.TextStyle(color = Tb.Text, fontWeight = FontWeight.Black, fontSize = 15.sp, letterSpacing = 1.sp),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(Tb.Key),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Characters,
                    imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { if (nameText.isBlank()) nameText = state.tracks.value[t].name }),
                modifier = Modifier.width(150.dp).navTextField("RENAME (A: keyboard)").border(1.dp, Tb.Line, RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 4.dp))
            Box(Modifier.weight(1f))
            HwButton("OPEN", fontSize = 12, active = true) { state.selectTrack(t); onDone() }
            HwButton("DONE", fontSize = 12, onClick = onDone)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (onEq != null) HwButton("EQ", Modifier.weight(1f), fontSize = 12, hPad = 4.dp) { onEq() }
            if (onFx != null) HwButton("FX", Modifier.weight(1f), fontSize = 12, hPad = 4.dp) { onFx() }
            if (com.thorbox.app.ui.phosphor.phosphorOn) HwButton("INSTRUMENT", Modifier.weight(1.6f), fontSize = 12, hPad = 4.dp) { state.instrumentPicker.intValue = t; onDone() }
        }
        // DUCK (the sidechain page) decides what pumps: here, just whether this track is one of its targets
        val d = g.duck.value
        val isKey = d.source == t
        Text(when {
            isKey -> "DUCK: this track is the KEY (it makes the others dip)"
            d.source < 0 -> "DUCK: pick a KEY on the DUCK page (the kick, a track or the beat), then the tracks that dip"
            else -> "DUCK: dip this track whenever the key hits (kick → sample / bass sidechain)"
        }, color = Tb.Muted, fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            HwButton(if (d.isTarget(t)) "DUCKED ✓" else "DUCK THIS TRACK", Modifier.weight(1f), minHeight = 44.dp, fontSize = 12,
                active = d.isTarget(t), enabled = !isKey, accent = Tb.Key) { g.setDuck { it.withTarget(t, !it.isTarget(t)) } }
            HwButton("OPEN DUCK PAGE", Modifier.weight(1f), minHeight = 44.dp, fontSize = 12, accent = Tb.Tempo, active = true) {
                state.selectTop(com.thorbox.app.TopView.DUCK); onDone()
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HwButton("RESAMPLE", minHeight = 44.dp, fontSize = 12, accent = Tb.Good) {
                state.exporter.resample.value = state.exporter.resample.value.copy(source = t); state.exporter.showResample.value = true; onDone()
            }
            HwButton("CLEAR PATTERN", minHeight = 44.dp, fontSize = 12) { g.clear(t) }
            Box(Modifier.weight(1f))
            // asked once, by touch or with A: its sound and its notes in all 16 patterns go, and there's no UNDO for that
            var sure by androidx.compose.runtime.remember(t) { androidx.compose.runtime.mutableStateOf(false) }
            val can = state.canRemoveTrack(t)
            HwButton(if (!can) "ONLY ${tracks[t].kind.label}" else if (sure) "SURE?" else "REMOVE TRACK", minHeight = 44.dp, fontSize = 12,
                enabled = can, accent = Tb.Warn, active = sure) {
                if (sure) { state.removeTrack(t); onDone() }
                else { sure = true; Info.toast("REMOVE ${tracks[t].name}", "Its sound and its notes in every pattern go, and UNDO can't bring them back. Press again to do it.") }
            }
        }
    }
}

/** From this width a rich strip puts its character and its words side by side; under it, one over the other. */
private val WIDE_STRIP = 176.dp

/**
 * One channel strip, laid out like a console: name, PAN (above the fader, as on a desk), PUMP, the
 * level readout, then the fader beside its dB scale and LED meters, and MUTE / SOLO at the bottom.
 *
 * Touch rules (the old strip jumped controls to wherever a finger landed, so pulling a fader up from
 * −∞ started on the pan slider underneath and threw the pan):
 *  - the fader moves by how far you drag (relative), never jumps; double-tap = 0 dB
 *  - pan only moves on a sideways drag (a vertical swipe across it does nothing); double-tap = centre
 */
@Composable
private fun Strip(
    state: AppState, name: String, color: Color, selected: Boolean, db: Float, pan: Float?,
    meterIdx: Int, onDb: (Float) -> Unit, onPan: (Float) -> Unit, modifier: Modifier, board: PaintBoard?,
    onName: (() -> Unit)? = null, onMenu: (() -> Unit)? = null, pump: Float = 0f, scIdx: Int = -1,
    eq: com.thorbox.app.groove.TrackEq? = null, onEq: (() -> Unit)? = null, eqTag: String = "EQ",
    character: (@Composable (Modifier) -> Unit)? = null,
    /** What's on the track: its sound, and what its pattern holds, each from the fullest wording to the shortest. */
    info: Pair<List<String>, List<String>>? = null,
    /** Where it's routed, when it is: FX sent here, ducking, MIDI out. Null = nothing to say (takes no space). */
    routing: List<String>? = null,
    /** Replaces [info]'s second line with something live (MASTER's loudness). */
    infoLive: (@Composable () -> Unit)? = null,
) {
    val g = state.groove
    val tel = state.telemetry
    val tm = androidx.compose.ui.text.rememberTextMeasurer(cacheSize = 32)
    val scaleStyle = androidx.compose.runtime.remember(Tb.palette) {
        androidx.compose.ui.text.TextStyle(color = Tb.Muted, fontSize = 12.sp, fontFamily = Tb.Mono, fontWeight = FontWeight.Bold)
    }
    val panStyle = androidx.compose.runtime.remember(Tb.palette) {
        androidx.compose.ui.text.TextStyle(color = Tb.Text, fontSize = 12.sp, fontFamily = Tb.Mono, fontWeight = FontWeight.Black)
    }
    // peak hold per side: level + when it was set (held 1.2 s, then falls); last clip time
    val hold = androidx.compose.runtime.remember { FloatArray(4) }        // [peakL, peakR, timeL, timeR]
    val clipAt = androidx.compose.runtime.remember { floatArrayOf(-10f) }
    // the latest values for gesture lambdas that outlive recomposition
    val panNow = androidx.compose.runtime.rememberUpdatedState(pan ?: 0f)
    val setPan = androidx.compose.runtime.rememberUpdatedState(onPan)
    // PHOSPHOR: fader, meters and pan drawn as dots (same gestures)
    val ph = com.thorbox.app.ui.phosphor.phosphorOn
    val dots = androidx.compose.runtime.remember { com.thorbox.app.ui.phosphor.StripDots() }
    dots.tint = if (ph) color else null      // one look: the selected strip lights in its instrument's colour
    Column(
        modifier.glass(state, 14.dp).then(if (selected) {
            // one look: the selected strip has a white dotted outline, like any selected thing
            if (ph) Modifier.drawBehind { dottedOutline(com.thorbox.app.ui.dots.Dot.White, 14.dp) }
            else Modifier.border(2.dp, color.copy(alpha = 0.85f), RoundedCornerShape(14.dp))
        } else Modifier)
            .clip(RoundedCornerShape(14.dp)),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // the track's colour band (one look: a row of its identity colour's dots)
        if (ph) Canvas(Modifier.fillMaxWidth().height(6.dp)) {
            val p = 6.dp.toPx(); var x = p / 2f
            while (x < size.width) { drawCircle(color, 1.5.dp.toPx(), Offset(x, size.height / 2f)); x += p }
        } else Box(Modifier.fillMaxWidth().height(4.dp).background(color))
        // narrow strips (8 tracks on a smaller panel): no ⋯ (long-press the name for the menu), the fader
        // readout without "dB" and the pan, tighter edges, so the name and the value aren't cut to a letter
        val density = androidx.compose.ui.platform.LocalDensity.current
        // short strips (a phone's mixer page, ~290 dp; the Thor's are ~350): a smaller character, EQ and pan, one line of routing and tighter
        // gaps, so the fader keeps a usable height even on a strip that says DUCKED or DUCK KEY.
        // Both read from the strip's own size while laying out (not set a frame later from a size callback,
        // which could leave 8 strips drawn as wide ones: names cut to two letters behind a ⋯)
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        val narrow = maxWidth < 100.dp
        val fullLabels = maxWidth >= 144.dp
        val short = maxHeight < 320.dp
        Column(Modifier.fillMaxSize()
            .padding(horizontal = if (narrow) 3.dp else 6.dp, vertical = if (short) 4.dp else 6.dp),
            verticalArrangement = Arrangement.spacedBy(if (short) 3.dp else 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        // fixed-height header so MASTER (no ⋯) lines up with the track strips; long names shrink
        // to fit rather than turning into "SAMPL…"
        Row(Modifier.height(20.dp), verticalAlignment = Alignment.CenterVertically) {
            val title = if (fullLabels && scIdx >= 0) "${scIdx + 1}  $name" else name
            FitLines(title, com.thorbox.app.ui.dots.Dot.label(color).copy(letterSpacing = if (narrow) 0.sp else 1.sp),
                modifier = Modifier.weight(1f).then(if (onName != null) Modifier.navClickable(label = "OPEN $name",
                    onLongClick = if (narrow && onMenu != null) ({ Info.show("TRACK MENU"); onMenu() }) else null) { Info.show("OPEN TRACK"); onName() } else Modifier))
            if (onMenu != null && !narrow) Text(" ⋯", color = Tb.Muted, fontWeight = FontWeight.Black, fontSize = 14.sp,
                modifier = Modifier.navClickable(label = "$name MENU") { Info.show("TRACK MENU"); onMenu() })
        }

        // ---- the top block (who, what, routing, the duck's pull) has the same height on every strip, whatever
        // it holds, so the EQ, pan, level and fader rows line up across the mixer ----
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
            val wideTop = maxWidth >= WIDE_STRIP
            val gap = if (short) 3.dp else 6.dp
            val text = with(density) { ((if (short) 14f else 28f) + (if (infoLive != null) 28f else 14f)).sp.toDp() } + 1.dp       // info: name (1–2 lines) + detail
            val who = if (wideTop) maxOf(52.dp, text) else (if (short) 30.dp else 44.dp) + 4.dp + text
            val blockH = who + gap + with(density) { 15.sp.toDp() } + gap + 4.dp                     // + routing (1 line) + the duck's pull
            Column(Modifier.fillMaxWidth().height(blockH), verticalArrangement = Arrangement.spacedBy(gap),
                horizontalAlignment = Alignment.CenterHorizontally) {
            // ---- who and what: the character (tap: the instrument picker) beside what's on the track.
            // Wide strips (few tracks) put them side by side; narrow ones (up to 8) stack them. ----
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
                val wide = maxWidth >= WIDE_STRIP
                val infoText: @Composable (Alignment.Horizontal, Modifier) -> Unit = { align, m ->
                    if (info != null) Column(m, horizontalAlignment = align, verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        val al = if (wide) androidx.compose.ui.text.style.TextAlign.Start else androidx.compose.ui.text.style.TextAlign.Center
                        FitLines(info.first[0], com.thorbox.app.ui.dots.Dot.label(Tb.Text).copy(letterSpacing = 0.sp, lineHeight = 14.sp), Modifier.fillMaxWidth(), maxLines = if (short) 1 else 2, align = al)
                        if (infoLive != null) infoLive()
                        else FirstFit(info.second, com.thorbox.app.ui.dots.Dot.label().copy(letterSpacing = 0.sp, lineHeight = 14.sp), Modifier.fillMaxWidth(), align = al)
                    }
                }
                if (wide) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    character?.invoke(Modifier.width(72.dp).height(52.dp))
                    infoText(Alignment.Start, Modifier.weight(1f))
                } else Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    character?.invoke(Modifier.fillMaxWidth().height(if (short) 30.dp else 44.dp))
                    infoText(Alignment.CenterHorizontally, Modifier.fillMaxWidth())
                }
            }
            // ---- routing, only when there's some: FX sent here, the duck, MIDI out ----
            if (routing != null) FirstFit(routing, com.thorbox.app.ui.dots.Dot.label(Tb.Key).copy(letterSpacing = 0.sp, lineHeight = 15.sp), Modifier.fillMaxWidth())
            if (pump > 0f && scIdx >= 0) {
                // PUMP: how far the duck is pulling this track down right now, under the DUCKED line it belongs to
                Canvas(Modifier.fillMaxWidth().height(4.dp)) {
                    tel.frame.longValue
                    val duck = (1f - g.scGain[scIdx]).coerceIn(0f, 1f)
                    // a dark groove (in the dot look Raised is light, which read as a full white bar), filled while it pulls
                    drawRoundRect(if (ph) com.thorbox.app.ui.phosphor.Ph.Void else Tb.Raised, Offset.Zero, size, CornerRadius(3f))
                    if (duck > 0.01f) drawRoundRect(color.copy(alpha = 0.85f), Offset.Zero, Size(size.width * duck, size.height), CornerRadius(3f))
                }
            }
            }
        }
        // ---- EQ: its curve in miniature; tap for the EQ page ----
        val eqH = if (short) 22.dp else 30.dp
        if (eq != null && onEq != null) EqThumb(eq, color, name, Modifier.fillMaxWidth().height(eqH), eqTag, onEq)
        else Box(Modifier.height(eqH))
        // ---- PAN: above the fader, sideways drags only ----
        if (pan != null) {
            Canvas(
                Modifier.fillMaxWidth().height(if (short) 20.dp else 26.dp).clip(RoundedCornerShape(13.dp)).background(if (ph) com.thorbox.app.ui.phosphor.Ph.Void else Tb.Raised)
                    .navAdjustable("$name PAN", onReset = { onPan(0f) }, state = panLabel(pan), at = (pan + 1f) / 2f) { d -> onPan((pan + d * 2f).coerceIn(-1f, 1f)) }
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures { change, dx ->
                            change.consume()
                            setPan.value((panNow.value + dx / size.width * 2f).coerceIn(-1f, 1f))
                        }
                    }
                    .pointerInput(Unit) { detectTapGestures(onDoubleTap = { setPan.value(0f) }) }
            ) {
                if (ph) {
                    tel.frame.longValue
                    phosphorPan(dots, pan, selected, tel.timeSec)
                    return@Canvas
                }
                val w = size.width; val h = size.height; val mid = w / 2f
                val x = mid + pan * (w / 2f - h / 2f)
                // fill from the centre to the knob, in the track's colour
                drawRect(color.copy(alpha = 0.35f), Offset(minOf(mid, x), 0f), Size(kotlin.math.abs(x - mid), h))
                drawLine(Tb.Dim, Offset(mid, 4f), Offset(mid, h - 4f), 1.dp.toPx())
                drawCircle(color, h / 2f - 3.dp.toPx(), Offset(x, h / 2f))
                val t = tm.measure(panLabel(pan), panStyle)
                val tx = if (pan <= 0f) w - t.size.width - 6.dp.toPx() else 6.dp.toPx()        // on the side away from the knob
                drawText(t, topLeft = Offset(tx, (h - t.size.height) / 2f))
            }
        } else Box(Modifier.height(if (short) 20.dp else 26.dp))
        // the fader's value, and the pan's beside it (the dot pan has no numbers of its own)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(dbLabel(db, 1) + if (narrow) "" else " dB", color = Tb.Text, fontFamily = Tb.Mono,
                fontSize = if (narrow) 12.sp else 13.sp, fontWeight = FontWeight.Black, maxLines = 1, softWrap = false)
            if (pan != null && !narrow) Text(panLabel(pan), color = Tb.Muted, fontFamily = Tb.Mono, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
        }

        // ---- fader + scale + LED meters ----
        val markRows = remember { FloatArray(SCALE_BY_PRIORITY.size) }
        Canvas(
            Modifier.weight(1f).fillMaxWidth().clipToBounds()                   // nothing drawn over the readout above
                .faderTouch(name, db, onSelect = { state.pickStrip(meterIdx / 2) }, onDb = onDb)
        ) {
            tel.frame.longValue
            val w = size.width; val h = size.height
            val now = tel.timeSec
            var placed = 0
            if (ph) {
                val scaleW = w * 0.26f
                val (pitch, top) = phosphorFader(dots, scaleW + 4.dp.toPx(), dbToFader(db), g.meters[meterIdx], g.meters[meterIdx + 1], selected, now, ::meterNorm)
                val rows = dots.body?.rows ?: return@Canvas
                for (j in SCALE_BY_PRIORITY.indices) {
                    val mark = SCALE_BY_PRIORITY[j]
                    val y = top + ((rows - 1) * (1f - dbToFader(mark)) + 0.5f) * pitch
                    val t = tm.measure(SCALE_LABELS[j], scaleStyle)
                    if ((0 until placed).any { kotlin.math.abs(markRows[it] - y) < t.size.height }) continue          // a short strip: skip what would overlap
                    markRows[placed++] = y
                    drawText(t, topLeft = Offset(scaleW - t.size.width, y - t.size.height / 2f))
                }
                return@Canvas
            }
            val pad = 9.dp.toPx()                               // the cap's half-height: the scale runs inside it
            val top = pad; val bot = h - pad; val span = bot - top
            fun yOf(n: Float) = bot - n * span
            // dB scale on the left
            val scaleW = w * 0.26f
            for (j in SCALE_BY_PRIORITY.indices) {
                val mark = SCALE_BY_PRIORITY[j]
                val y = yOf(dbToFader(mark))
                val t = tm.measure(SCALE_LABELS[j], scaleStyle)
                val fits = (0 until placed).none { kotlin.math.abs(markRows[it] - y) < t.size.height }
                if (fits) { markRows[placed++] = y; drawText(t, topLeft = Offset(scaleW - t.size.width - 3.dp.toPx(), y - t.size.height / 2f)) }
                drawLine(if (mark == 0f) Tb.Muted else Tb.Line, Offset(scaleW, y), Offset(scaleW + 5.dp.toPx(), y), 1.dp.toPx())
            }
            // fader track + cap
            val cx = scaleW + (w * 0.62f - scaleW) / 2f + 3.dp.toPx()
            val trackW = 6.dp.toPx()
            drawRoundRect(Tb.Void, Offset(cx - trackW / 2, top), Size(trackW, span), CornerRadius(trackW / 2))
            val fy = yOf(dbToFader(db))
            drawRoundRect(color.copy(alpha = 0.5f), Offset(cx - trackW / 2, fy), Size(trackW, bot - fy), CornerRadius(trackW / 2))   // level fill
            val capW = minOf(38.dp.toPx(), (w * 0.62f - scaleW) - 2.dp.toPx()); val capH = 2 * pad
            drawRoundRect(Tb.Black.copy(alpha = 0.35f), Offset(cx - capW / 2 + 1.5f, fy - pad + 2f), Size(capW, capH), CornerRadius(4.dp.toPx()))   // shadow
            drawRoundRect(color, Offset(cx - capW / 2, fy - pad), Size(capW, capH), CornerRadius(4.dp.toPx()))
            for (k in -1..1) drawLine(Tb.Black.copy(alpha = if (k == 0) 0.85f else 0.35f), Offset(cx - capW * 0.32f, fy + k * 4.dp.toPx()),
                Offset(cx + capW * 0.32f, fy + k * 4.dp.toPx()), if (k == 0) 2.dp.toPx() else 1.dp.toPx())   // grip lines, centre = the value
            // LED meters, L and R, with peak hold and a clip light on top
            val mw = minOf(7.dp.toPx(), w * 0.12f); val mx0 = w * 0.68f; val gapM = 3.dp.toPx()
            val segs = 28; val segH = span / segs
            for (c in 0..1) {
                val p = g.meters[meterIdx + c]
                val n = meterNorm(p)
                if (p >= 0.99f) clipAt[0] = now
                if (n >= hold[c] || now - hold[2 + c] > 1.2f) {
                    if (n >= hold[c]) { hold[c] = n; hold[2 + c] = now } else hold[c] = maxOf(n, hold[c] - 0.012f)
                }
                val x = mx0 + c * (mw + gapM)
                for (sIdx in 0 until segs) {
                    val sn = (sIdx + 0.5f) / segs
                    val y = bot - (sIdx + 1) * segH
                    val lit = sn <= n
                    val sdb = faderToDb(sn)
                    val col = if (sdb > -3f) Tb.Warn else if (sdb > -12f) Tb.Key else Tb.Good
                    drawRect(if (lit) col else col.copy(alpha = 0.10f), Offset(x, y + 0.75f), Size(mw, segH - 1.5f))
                }
                if (hold[c] > 0.02f) drawRect(Tb.Text, Offset(x, yOf(hold[c]) - 1f), Size(mw, 2f))
            }
            val clip = now - clipAt[0] < 2f
            drawRoundRect(if (clip) Tb.Warn else Tb.Warn.copy(alpha = 0.15f), Offset(mx0, 0f), Size(2 * mw + gapM, 5.dp.toPx()), CornerRadius(2.dp.toPx()))
        }

        if (board != null && scIdx >= 0) {
            Row(Modifier.fillMaxWidth().height(44.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                PaintKey(board, PAINT_MUTE, scIdx, if (fullLabels) "MUTE" else "M", trackKeyOn(state, PAINT_MUTE, scIdx), "MUTE $name", Modifier.weight(1f).fillMaxHeight()) { setTrackKey(state, PAINT_MUTE, scIdx, !trackKeyOn(state, PAINT_MUTE, scIdx)) }
                PaintKey(board, PAINT_SOLO, scIdx, if (fullLabels) "SOLO" else "S", trackKeyOn(state, PAINT_SOLO, scIdx), "SOLO $name", Modifier.weight(1f).fillMaxHeight()) { setTrackKey(state, PAINT_SOLO, scIdx, !trackKeyOn(state, PAINT_SOLO, scIdx)) }
            }
        } else {
            Box(Modifier.height(44.dp))   // keep faders aligned with the track strips
        }
        }
        }
    }
}

/** Scale marks, most useful first: on a short strip the later ones are dropped where they'd overlap. */
private val SCALE_BY_PRIORITY = floatArrayOf(0f, -60f, -12f, 6f, -24f, -6f, -48f)
private val SCALE_LABELS = SCALE_BY_PRIORITY.map { if (it <= -60f) "−∞" else if (it > 0f) "+${it.toInt()}" else it.toInt().toString() }

/** mixSelected index of the master strip (after the three track strips). */
const val MASTER_STRIP = com.thorbox.model.TRACK_COUNT

private fun panLabel(pan: Float) = if (kotlin.math.abs(pan) < 0.005f) "C" else if (pan < 0) "L${(-pan * 100).toInt()}" else "R${(pan * 100).toInt()}"

/** What's on track [t]: its sound (preset, kit or sample), and what its pattern holds, from the fullest wording to the shortest. */
private fun trackSummary(state: AppState, t: Int): Pair<List<String>, List<String>> {
    val clip = state.groove.clips.value.getOrNull(t)
    val n = clip?.notes?.size ?: 0
    val bars = ((clip?.lengthTicks ?: 0) / (4 * com.thorbox.model.PPQN)).coerceAtLeast(1)
    fun counts(word: String, vararg before: String): List<String> {
        val c = notes(n, word); val long = if (bars > 1) " · $bars BARS" else ""       // one bar is the usual case, not news
        return (before.map { "$it · $c$long" } + "$c$long" + c + "$n").distinct()
    }
    return when (state.trackKind(t)) {
        com.thorbox.model.TrackKind.SYNTH -> { val p = state.synthPatchFor(t); listOf(p.name.ifBlank { "INIT" }) to counts("note", com.thorbox.app.synth.engineLabel(p)) }
        com.thorbox.model.TrackKind.DRUMS -> listOf(state.drumsFor(t).kit.value.name.uppercase()) to counts("hit")
        com.thorbox.model.TrackKind.SAMPLER -> { val sm = state.samplerFor(t); listOf(sm.info?.name?.uppercase() ?: "NO SAMPLE") to counts("hit", "${sm.regions.value.size} CHOPS") }
        com.thorbox.model.TrackKind.EMPTY -> listOf("") to listOf("")
    }
}
private fun notes(n: Int, word: String) = if (n == 0) "NO ${word.uppercase()}S" else "$n ${word.uppercase()}${if (n == 1) "" else "S"}"

/** Where track [t] is routed, when it is: punch-in FX sent only to it, the duck (keyed by it or pulling it down), MIDI out. Fullest wording first. */
private fun trackRouting(state: AppState, t: Int): List<String>? {
    val full = ArrayList<String>(3); val brief = ArrayList<String>(3)
    val fx = fxOn(state, t)
    if (fx.isNotEmpty()) { full += "FX " + fx.joinToString(" "); brief += "FX" }
    val d = state.groove.duck.value
    if (d.on && d.source == t) { full += "DUCK KEY"; brief += "KEY" }
    if (d.on && d.isTarget(t)) { full += "DUCKED ${(d.mix * 100).toInt()}%"; brief += "DUCKED" }
    state.midi.trackCh.value.getOrNull(t)?.takeIf { it >= 0 }?.let { full += "MIDI CH ${it + 1}"; brief += "MIDI" }
    if (full.isEmpty()) return null
    return listOf(full.joinToString(" · "), brief.joinToString(" · "), brief.joinToString(" "), brief[0]).distinct()
}

/** Which bus stages are on. */
private fun masterStages(state: AppState): String {
    val m = state.groove.masterBus.value
    val on = listOfNotNull("EQ".takeIf { m.eq.on }, "GLUE".takeIf { m.glue.on }, "LIMIT".takeIf { m.limit.on })
    return if (on.isEmpty()) "BUS OFF" else on.joinToString(" · ")
}

/** A number shown to one decimal: formatted again only when what's shown would change. */
private class Tenths(private val format: String) {
    private var shown = Int.MIN_VALUE; private var text = ""
    fun of(v: Float): String {
        val size = (kotlin.math.abs(v.toDouble()) * 10.0 + 0.5).toInt()
        val key = if (v < 0f) -1 - size else size                       // −0.0 and 0.0 read differently
        if (key != shown) { shown = key; text = String.format(Locale.US, format, v) }
        return text
    }
}
private val lufsText = Tenths("%.1f LUFS")
private val peakText = Tenths("PK %.1f")
private val grText = Tenths("GR -%.1f")
private val masterNums = FloatArray(8)
private var masterGlue = 0f
private var masterLimit = 0f
private var masterFrame = -1L
/** The whole mix, live: short-term loudness, true peak and, when the bus is working, its gain reduction (read once per frame). */
private fun masterReadout(frame: Long): Triple<String, String, String?> {
    if (frame != masterFrame) {
        masterFrame = frame
        com.thorbox.engine.NativeEngine.loudness(masterNums)
        val gr = FloatArray(2); MasterMeters.grInto(frame, gr)
        masterGlue = maxOf(gr[0], masterGlue * 0.9f); masterLimit = maxOf(gr[1], masterLimit * 0.9f)
    }
    val st = masterNums[1]
    val pk = maxOf(masterNums[3], masterNums[4])
    val gr = maxOf(masterGlue, masterLimit)
    return Triple(if (st <= -70f) "- LUFS" else lufsText.of(st), if (pk <= -70f) "PK -" else peakText.of(pk),
        if (gr >= 0.1f) grText.of(gr) else null)
}

/** [masterReadout] as text, in one line or two; only this redraws when the numbers move. */
@Composable
private fun MasterLive(state: AppState, modifier: Modifier, lines: Int, align: androidx.compose.ui.text.style.TextAlign = androidx.compose.ui.text.style.TextAlign.Center) {
    val r by remember { androidx.compose.runtime.derivedStateOf { state.telemetry.frame.longValue.let { masterReadout(it) } } }
    val style = com.thorbox.app.ui.dots.Dot.label().copy(letterSpacing = 0.sp, lineHeight = 14.sp)
    val (lufs, pk, gr) = r
    Column(modifier) {
        if (lines == 1) FirstFit(listOfNotNull(gr?.let { "$lufs · $pk · $it" }, "$lufs · $pk", lufs), style, Modifier.fillMaxWidth(), align)
        else {
            FirstFit(listOf(lufs), style, Modifier.fillMaxWidth(), align)
            FirstFit(listOfNotNull(gr?.let { "$pk $it" }, pk), style, Modifier.fillMaxWidth(), align)
        }
    }
}
