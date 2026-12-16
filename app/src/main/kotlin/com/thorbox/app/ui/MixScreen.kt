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
 * MIXER: all tracks or one bank at a time, with MASTER always visible. Tap a strip's name to open that
 * track in its editor; tap ⋯ for its menu (PUMP sidechain, remove). Drag a fader anywhere along
 * its height; double-tap it for 0 dB. Meters are post-fader peaks, drawn in the draw phase.
 */
@Composable
fun MixScreen(state: AppState) {
    val g = state.groove
    val chans = g.channels.value
    val tracks = state.tracks.value
    var adding by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    var menuFor by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(-1) }
    var eqFor by state.mixEq
    val slots = remember(tracks) { tracks.indices.filter { tracks[it].kind != com.thorbox.model.TrackKind.EMPTY } }
    val selected = g.mixSelected.intValue
    val selectedPos = slots.indexOf(selected)
    if (selected != MASTER_STRIP && selectedPos < 0) androidx.compose.runtime.SideEffect {
        g.mixSelected.intValue = slots.firstOrNull() ?: MASTER_STRIP
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
    val tight = maxWidth < 540.dp
    // Smaller screens show three tracks beside MASTER, leaving room for two 44 dp M/S keys.
    val bankSize = if (tight) 3 else 4
    var zoom by remember(slots, bankSize) { androidx.compose.runtime.mutableStateOf(false) }
    // Follow the selected track (including D-pad moves), retaining its bank while adjusting MASTER.
    var lastBank by remember(slots, bankSize) { androidx.compose.runtime.mutableIntStateOf(0) }
    val bank = if (selectedPos >= 0) selectedPos / bankSize else lastBank
    if (zoom && bank != lastBank) androidx.compose.runtime.SideEffect { lastBank = bank }
    val first = bank * bankSize
    val end = minOf(first + bankSize, slots.size)
    val visible = if (zoom) slots.subList(first, end) else slots
    val hiddenSolo = zoom && slots.any { it !in visible && chans[it].solo }
    Column(Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Row(Modifier.fillMaxWidth().height(48.dp).glass(state, 12.dp).padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (tight) 4.dp else 8.dp)) {
        if (!tight) SectionTag(state, Section.MIXER)
        if (slots.size > bankSize) {
            val page = if (zoom) "B${bank + 1}/${(slots.size + bankSize - 1) / bankSize}" else "ALL ${slots.size}"
            HwButton("$page ›", Modifier.fillMaxHeight(), active = zoom, hPad = 5.dp, fontSize = 12) {
                val next = if (zoom) end else 0
                zoom = next < slots.size
                if (zoom) {
                    lastBank = next / bankSize
                    g.mixSelected.intValue = slots[next]
                }
            }
        } else if (!tight) Text("${slots.size}/${tracks.size}", style = Type.label, maxLines = 1)
        // A visible menu for short strips where the name's long press is easy to miss.
        if (selectedPos >= 0 || selected == MASTER_STRIP) {
            val label = if (selected == MASTER_STRIP) "BUS" else if (tight) "T${selected + 1} ⋯" else "T${selected + 1} MENU"
            HwButton(label, Modifier.fillMaxHeight(), fontSize = 12, hPad = 5.dp) {
                if (selected == MASTER_STRIP) state.showMaster.value = true else menuFor = selected
            }
        }
        Text(when {
            hiddenSolo -> "SOLO"
            selectedPos >= 0 -> tracks[selected].name
            else -> ""
        }, color = if (hiddenSolo) Tb.Warn else Tb.Text, style = Type.label, maxLines = 1, softWrap = false,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (slots.size < tracks.size)
            HwButton(if (tight) "+" else "+ TRACK", Modifier.fillMaxHeight(), fontSize = 12, hPad = 5.dp, accent = Tb.Good) {
                Info.show("ADD TRACK")
                if (com.thorbox.app.ui.phosphor.phosphorOn) state.instrumentPicker.intValue = -1 else adding = true
            }
        HwButton("RESAMPLE", Modifier.fillMaxHeight(), fontSize = 12, hPad = 5.dp, accent = Tb.Good) {
            state.exporter.resample.value = state.exporter.resample.value.copy(source = -1); state.exporter.showResample.value = true
        }
        HwButton(if (tight) "MIDI" else "SAVE MIDI", Modifier.fillMaxHeight(), fontSize = 12, hPad = 5.dp, accent = Tb.Tempo) { state.exportMidi() }
    }
    Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (i in visible) key(i) {
            val tr = tracks[i]
            val ch = chans[i]
            Strip(
                state, name = tr.name, color = kindColor(tr.kind), selected = g.mixSelected.intValue == i,
                db = ch.volumeDb, pan = ch.pan, mute = ch.mute, solo = ch.solo, meterIdx = i * 2,
                onDb = { d -> g.mixSelected.intValue = i; state.midi.learn.touched(com.thorbox.app.io.MidiLearn.volume(i)); g.setChannel(i) { it.copy(volumeDb = d) } },
                onPan = { p -> g.mixSelected.intValue = i; state.midi.learn.touched(com.thorbox.app.io.MidiLearn.pan(i)); g.setChannel(i) { it.copy(pan = p) } },
                onMute = { g.mixSelected.intValue = i; g.setChannel(i) { it.copy(mute = !it.mute) } },
                onSolo = { g.mixSelected.intValue = i; g.setChannel(i) { it.copy(solo = !it.solo) } },
                modifier = Modifier.weight(1f).fillMaxHeight(),
                onName = { state.selectTrack(i) }, onMenu = { g.mixSelected.intValue = i; menuFor = i },
                pump = g.duck.value.let { d -> if (d.on && d.isTarget(i)) d.mix else 0f }, scIdx = i,
                eq = ch.eq, onEq = { g.mixSelected.intValue = i; eqFor = i },
                info = trackSummary(state, i), routing = trackRouting(state, i),
                character = if (com.thorbox.app.ui.phosphor.phosphorOn) {
                    { m -> com.thorbox.app.ui.phosphor.CharacterWindow(state, i, g.mixSelected.intValue == i, m) {
                        g.mixSelected.intValue = i; state.instrumentPicker.intValue = i } }
                } else null,
            )
        }
        Strip(
            state, name = "MASTER", color = Tb.EncWhite, selected = g.mixSelected.intValue == MASTER_STRIP,
            db = g.masterDb.floatValue, pan = null, mute = null, solo = null, meterIdx = 2 * com.thorbox.model.TRACK_COUNT,
            onDb = { d -> g.mixSelected.intValue = MASTER_STRIP; state.midi.learn.touched(com.thorbox.app.io.MidiLearn.MASTER); g.setMaster(d) }, onPan = {}, onMute = {}, onSolo = {},
            modifier = Modifier.weight(1f).fillMaxHeight(),
            onName = { g.mixSelected.intValue = MASTER_STRIP; state.showMaster.value = true },
            eq = g.masterBus.value.eq, onEq = { state.showMaster.value = true }, eqTag = "BUS",
            info = masterSummary(state),
            // the whole mix, live: loudness, peak and how hard the bus is working (only this line redraws)
            infoLive = {
                val line by androidx.compose.runtime.remember {
                    androidx.compose.runtime.derivedStateOf { state.telemetry.frame.longValue.let { masterLine(it) } }
                }
                Text(line, color = Tb.Text, fontFamily = Tb.Mono, fontSize = 10.sp, maxLines = 2, lineHeight = 12.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            },
            character = if (com.thorbox.app.ui.phosphor.phosphorOn) {
                { m -> com.thorbox.app.ui.phosphor.CharacterWindow(state, -1, false, m) { state.showMaster.value = true } }
            } else null,
        )
    }
    }
    if (adding) AddTrackSheet(state, onDone = { adding = false }, modifier = Modifier.align(Alignment.Center).padding(16.dp))
    if (menuFor >= 0) TrackMenu(state, menuFor, onDone = { menuFor = -1 }, onEq = { eqFor = menuFor; menuFor = -1 },
        modifier = Modifier.align(Alignment.Center).padding(16.dp))
    // a removed track can't keep its EQ page open
    val eqShown = eqFor.takeIf { it >= 0 && tracks.getOrNull(it)?.kind.let { k -> k != null && k != com.thorbox.model.TrackKind.EMPTY } } ?: -1
    val picking = state.instrumentPicker.intValue
    if (picking != com.thorbox.app.PICKER_CLOSED) com.thorbox.app.ui.phosphor.InstrumentPicker(state, picking,
        onDone = { state.instrumentPicker.intValue = com.thorbox.app.PICKER_CLOSED }, modifier = Modifier.align(Alignment.Center).padding(8.dp))
    if (state.showMaster.value) MasterSheet(state, onDone = { state.showMaster.value = false }, modifier = Modifier.align(Alignment.Center).padding(8.dp))
    if (eqShown >= 0) EqSheet(state, eqShown, onTrack = { eqFor = it; g.mixSelected.intValue = it }, onDone = { eqFor = -1 },
        modifier = Modifier.align(Alignment.Center).padding(8.dp))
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
fun TrackMenu(state: AppState, t: Int, onDone: () -> Unit, modifier: Modifier = Modifier, onEq: (() -> Unit)? = null) {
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
            Text("TRACK ${t + 1}", color = Tb.Muted, fontSize = 11.sp)
            Box(Modifier.weight(1f))
            if (onEq != null) HwButton("EQ", minHeight = 34.dp, fontSize = 12, accent = kindColor(tracks[t].kind)) { onEq() }
            if (com.thorbox.app.ui.phosphor.phosphorOn) HwButton("INSTRUMENT", minHeight = 34.dp, fontSize = 12, accent = kindColor(tracks[t].kind)) {
                state.instrumentPicker.intValue = t; onDone()
            }
            HwButton("OPEN", minHeight = 34.dp, fontSize = 12, accent = kindColor(tracks[t].kind), active = true) { state.selectTrack(t); onDone() }
            HwButton("✕", Modifier.width(44.dp), minHeight = 34.dp, fontSize = 14, onClick = onDone)
        }
        // DUCK (the sidechain page) decides what pumps: here, just whether this track is one of its targets
        val d = g.duck.value
        val isKey = d.source == t
        Text(when {
            isKey -> "DUCK: this track is the KEY (it makes the others dip)"
            d.source < 0 -> "DUCK: pick a KEY on the DUCK page (the kick, a track or the beat), then the tracks that dip"
            else -> "DUCK: dip this track whenever the key hits (kick → sample / bass sidechain)"
        }, color = Tb.Muted, fontSize = 11.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            HwButton(if (d.isTarget(t)) "DUCKED ✓" else "DUCK THIS TRACK", Modifier.weight(1f), minHeight = 40.dp, fontSize = 12,
                active = d.isTarget(t), enabled = !isKey, accent = Tb.Key) { g.setDuck { it.withTarget(t, !it.isTarget(t)) } }
            HwButton("OPEN DUCK PAGE", Modifier.weight(1f), minHeight = 40.dp, fontSize = 12, accent = Tb.Tempo, active = true) {
                state.selectTop(com.thorbox.app.TopView.DUCK); onDone()
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HwButton("RESAMPLE", minHeight = 40.dp, fontSize = 11, accent = Tb.Good) {
                state.exporter.resample.value = state.exporter.resample.value.copy(source = t); state.exporter.showResample.value = true; onDone()
            }
            HwButton("CLEAR PATTERN", minHeight = 40.dp, fontSize = 11) { g.clear(t) }
            Box(Modifier.weight(1f))
            HwButton(if (state.canRemoveTrack(t)) "REMOVE TRACK" else "LAST ${tracks[t].kind.label} · CAN'T REMOVE", minHeight = 40.dp, fontSize = 11,
                enabled = state.canRemoveTrack(t), accent = Tb.Warn, active = state.canRemoveTrack(t)) { state.removeTrack(t); onDone() }
        }
    }
}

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
    state: AppState, name: String, color: Color, selected: Boolean, db: Float, pan: Float?, mute: Boolean?, solo: Boolean?,
    meterIdx: Int, onDb: (Float) -> Unit, onPan: (Float) -> Unit, onMute: () -> Unit, onSolo: () -> Unit, modifier: Modifier,
    onName: (() -> Unit)? = null, onMenu: (() -> Unit)? = null, pump: Float = 0f, scIdx: Int = -1,
    eq: com.thorbox.app.groove.TrackEq? = null, onEq: (() -> Unit)? = null, eqTag: String = "EQ",
    character: (@Composable (Modifier) -> Unit)? = null,
    /** What's on the track: (instrument or sound, what its pattern holds). */
    info: Pair<String, String>? = null,
    /** Where it's routed, when it is: FX sent here, ducking, MIDI out. Null = nothing to say (takes no space). */
    routing: String? = null,
    /** Replaces [info]'s second line with something live (MASTER's loudness). */
    infoLive: (@Composable () -> Unit)? = null,
) {
    val g = state.groove
    val tel = state.telemetry
    val tm = androidx.compose.ui.text.rememberTextMeasurer(cacheSize = 32)
    val scaleStyle = androidx.compose.runtime.remember(Tb.palette) {
        androidx.compose.ui.text.TextStyle(color = Tb.Muted, fontSize = 8.sp, fontFamily = Tb.Mono, fontWeight = FontWeight.Bold)
    }
    val panStyle = androidx.compose.runtime.remember(Tb.palette) {
        androidx.compose.ui.text.TextStyle(color = Tb.Text, fontSize = 9.sp, fontFamily = Tb.Mono, fontWeight = FontWeight.Black)
    }
    // peak hold per side: level + when it was set (held 1.2 s, then falls); last clip time
    val hold = androidx.compose.runtime.remember { FloatArray(4) }        // [peakL, peakR, timeL, timeR]
    val clipAt = androidx.compose.runtime.remember { floatArrayOf(-10f) }
    // the latest values for gesture lambdas that outlive recomposition
    val dbNow = androidx.compose.runtime.rememberUpdatedState(db)
    val panNow = androidx.compose.runtime.rememberUpdatedState(pan ?: 0f)
    val faderPos = androidx.compose.runtime.remember { floatArrayOf(0f) }
    val setDb = androidx.compose.runtime.rememberUpdatedState(onDb)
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
            FitText(title, androidx.compose.ui.text.TextStyle(color = color, fontWeight = FontWeight.Black, fontSize = 12.sp, letterSpacing = if (narrow) 0.sp else 1.sp),
                modifier = Modifier.weight(1f, fill = false).then(if (onName != null) Modifier.navClickable(label = "OPEN $name",
                    onLongClick = if (narrow && onMenu != null) ({ Info.show("TRACK MENU"); onMenu() }) else null) { Info.show("OPEN TRACK"); onName() } else Modifier),
                minSize = 6f)
            if (onMenu != null && !narrow) Text(" ⋯", color = Tb.Muted, fontWeight = FontWeight.Black, fontSize = 14.sp,
                modifier = Modifier.navClickable(label = "$name MENU") { Info.show("TRACK MENU"); onMenu() })
        }

        // ---- the top block (who, what, routing, the duck's pull) has the same height on every strip, whatever
        // it holds, so the EQ, pan, level and fader rows line up across the mixer ----
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
            val wideTop = maxWidth >= 132.dp
            val gap = if (short) 3.dp else 6.dp
            val text = with(density) { ((if (short) 13f else 26f) + 12f).sp.toDp() } + 1.dp       // info: name (1–2 lines) + detail
            val who = if (wideTop) maxOf(52.dp, text) else (if (short) 30.dp else 44.dp) + 4.dp + text
            val blockH = who + gap + with(density) { 12.sp.toDp() } + gap + 4.dp                     // + routing (1 line) + the duck's pull
            Column(Modifier.fillMaxWidth().height(blockH), verticalArrangement = Arrangement.spacedBy(gap),
                horizontalAlignment = Alignment.CenterHorizontally) {
            // ---- who and what: the character (tap: the instrument picker) beside what's on the track.
            // Wide strips (few tracks) put them side by side; narrow ones (up to 8) stack them. ----
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
                val wide = maxWidth >= 132.dp
                val infoText: @Composable (Alignment.Horizontal, Modifier) -> Unit = { align, m ->
                    if (info != null) Column(m, horizontalAlignment = align, verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(info.first, color = Tb.Text, fontFamily = Tb.Mono, fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = if (short) 1 else 2,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, lineHeight = 13.sp,
                            textAlign = if (wide) androidx.compose.ui.text.style.TextAlign.Start else androidx.compose.ui.text.style.TextAlign.Center)
                        if (infoLive != null) infoLive()
                        else Text(info.second, color = Tb.Muted, fontFamily = Tb.Mono, fontSize = 10.sp, maxLines = 1, softWrap = false,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            textAlign = if (wide) androidx.compose.ui.text.style.TextAlign.Start else androidx.compose.ui.text.style.TextAlign.Center)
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
            if (routing != null) Text(routing, color = Tb.Key, fontFamily = Tb.Mono, fontWeight = FontWeight.Bold, fontSize = 10.sp,
                maxLines = 1, lineHeight = 12.sp, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.fillMaxWidth())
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
                    .navAdjustable("$name PAN", onReset = { onPan(0f) }) { d -> onPan((pan + d * 2f).coerceIn(-1f, 1f)) }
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
            Text(if (db <= -59.9f) (if (narrow) "−∞" else "−∞ dB") else String.format(Locale.US, if (narrow) "%+.1f" else "%+.1f dB", db), color = Tb.Text, fontFamily = Tb.Mono,
                fontSize = if (narrow) 11.sp else 13.sp, fontWeight = FontWeight.Black, maxLines = 1, softWrap = false)
            if (pan != null && !narrow) Text(panLabel(pan), color = Tb.Muted, fontFamily = Tb.Mono, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
        }

        // ---- fader + scale + LED meters ----
        val markRows = remember { FloatArray(SCALE_BY_PRIORITY.size) }
        Canvas(
            Modifier.weight(1f).fillMaxWidth().clipToBounds()                   // nothing drawn over the readout above
                .navAdjustable("$name VOLUME", onReset = { onDb(0f) }) { d -> onDb(faderToDb((dbToFader(db) + d).coerceIn(0f, 1f))) }
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragStart = { faderPos[0] = dbToFader(dbNow.value) },
                    ) { change, dy ->
                        change.consume()
                        val was = faderPos[0]
                        faderPos[0] = (faderPos[0] - dy / size.height).coerceIn(0f, 1f)
                        // passing 0 dB (75 % of the travel) clicks under the finger, so unity is easy to find
                        if ((was - 0.75f) * (faderPos[0] - 0.75f) <= 0f && was != faderPos[0]) com.thorbox.app.io.Haptics.detent()
                        setDb.value(faderToDb(faderPos[0]))
                    }
                }
                .pointerInput(meterIdx) {
                    detectTapGestures(onTap = { g.mixSelected.intValue = meterIdx / 2 }, onDoubleTap = { setDb.value(0f) })
                }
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

        if (mute != null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                HwButton(if (fullLabels) "MUTE" else "M", Modifier.weight(1f), active = mute == true, accent = Tb.Warn, hPad = 2.dp, minWidth = 20.dp, onClick = onMute)
                HwButton(if (fullLabels) "SOLO" else "S", Modifier.weight(1f), active = solo == true, accent = Tb.Key, hPad = 2.dp, minWidth = 20.dp, onClick = onSolo)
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

/** What's on track [t]: its sound (preset, kit or sample) and what its pattern holds. */
private fun trackSummary(state: AppState, t: Int): Pair<String, String> {
    val clip = state.groove.clips.value.getOrNull(t)
    val n = clip?.notes?.size ?: 0
    val bars = ((clip?.lengthTicks ?: 0) / (4 * com.thorbox.model.PPQN)).coerceAtLeast(1)
    return when (state.trackKind(t)) {
        com.thorbox.model.TrackKind.SYNTH -> {
            val p = state.synthPatchFor(t)
            (p.name.ifBlank { "INIT" }) to "${com.thorbox.app.synth.engineLabel(p)} · ${notes(n, "note")}${barsTag(bars)}"
        }
        com.thorbox.model.TrackKind.DRUMS -> state.drumsFor(t).kit.value.name.uppercase() to "${notes(n, "hit")}${barsTag(bars)}"
        com.thorbox.model.TrackKind.SAMPLER -> {
            val sm = state.samplerFor(t)
            (sm.info?.name?.uppercase() ?: "NO SAMPLE") to "${notes(n, "hit")} · ${sm.regions.value.size} CHOPS"
        }
        com.thorbox.model.TrackKind.EMPTY -> "" to ""
    }
}
/** The pattern's length, only when it's more than a bar (one bar is the usual case, not news). */
private fun barsTag(bars: Int) = if (bars > 1) " · $bars BARS" else ""
private fun notes(n: Int, word: String) = if (n == 0) "NO ${word.uppercase()}S" else "$n ${word.uppercase()}${if (n == 1) "" else "S"}"

/** Where track [t] is routed, when it is: punch-in FX sent only to it, the duck (keyed by it or pulling it down), MIDI out. */
private fun trackRouting(state: AppState, t: Int): String? {
    val g = state.groove
    val parts = ArrayList<String>(3)
    val fx = g.fxTarget.value.withIndex().filter { it.value == t }.mapNotNull { com.thorbox.app.groove.FX_INFO[it.index]?.name }
    if (fx.isNotEmpty()) parts += "FX " + fx.joinToString(" ")
    val d = g.duck.value
    if (d.on && d.source == t) parts += "DUCK KEY"
    if (d.on && d.isTarget(t)) parts += "DUCKED ${(d.mix * 100).toInt()}%"
    state.midi.trackCh.value.getOrNull(t)?.takeIf { it >= 0 }?.let { parts += "MIDI CH ${it + 1}" }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

/** The master strip's line: which bus stages are on. */
private fun masterSummary(state: AppState): Pair<String, String> {
    val m = state.groove.masterBus.value
    val on = listOfNotNull("EQ".takeIf { m.eq.on }, "GLUE".takeIf { m.glue.on }, "LIMIT".takeIf { m.limit.on })
    return (if (on.isEmpty()) "BUS OFF" else on.joinToString(" · ")) to ""
}

private val masterNums = FloatArray(8)
private var masterGlue = 0f
private var masterLimit = 0f
private var masterFrame = -1L
/** The header's live line: short-term loudness, true peak and the bus's gain reduction, read once per frame. */
private fun masterLine(frame: Long): String {
    if (frame != masterFrame) {
        masterFrame = frame
        com.thorbox.engine.NativeEngine.loudness(masterNums)
        val gr = FloatArray(2); MasterMeters.grInto(frame, gr)
        masterGlue = maxOf(gr[0], masterGlue * 0.9f); masterLimit = maxOf(gr[1], masterLimit * 0.9f)
    }
    val st = masterNums[1]
    val pk = maxOf(masterNums[3], masterNums[4])
    val lufs = if (st <= -70f) "— LUFS" else String.format(Locale.US, "%.1f LUFS", st)
    val peak = if (pk <= -70f) "PK —" else String.format(Locale.US, "PK %.1f", pk)
    val gr = maxOf(masterGlue, masterLimit)
    return "$lufs · $peak" + if (gr >= 0.1f) String.format(Locale.US, " · GR −%.1f", gr) else ""
}
