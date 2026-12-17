// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import com.thorbox.app.ui.dots.screenHue
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import com.thorbox.app.ui.dots.switchFade
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.AppState
import com.thorbox.app.input.navClickable
import com.thorbox.app.LoadedSample
import com.thorbox.app.TopView
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import java.util.Locale
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember

/** The whole top screen: a slim mode rail plus the contextual view. */
@Composable
fun TopScreen(state: AppState) {
    val view = state.topView.value
    AuroraBackground(state, Modifier) {
    // NAV on: the bottom NAV_BAR is kept free for the status line, so it never covers a control
    val navOn = state.input.navMode.value
    Row(Modifier.fillMaxSize().padding(start = 6.dp, top = 6.dp, end = 6.dp, bottom = if (navOn) 6.dp + NAV_BAR else 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        // The screen keys (DESIGN.md, "Shared controls"): eight dot keys in four groups. The transport,
        // settings, help and the meter live in the top bar now, so every key clears 44 dp on the Thor.
        com.thorbox.app.ui.dots.ScreenKeys(state, Modifier.width(72.dp).fillMaxHeight())
        androidx.compose.foundation.layout.Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // the top bar: tempo and key, the transport, the meter, settings and help
        com.thorbox.app.ui.dots.TopBar(state, Modifier.fillMaxWidth())
        if (state.miniMeters.value) MiniMeters(state, Modifier.fillMaxWidth())       // SETTINGS → LOOK → METERS
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))) {
          androidx.compose.runtime.CompositionLocalProvider(LocalWide provides (maxWidth >= WIDE),
              com.thorbox.app.ui.dots.LocalHue provides state.screenHue(view)) {
            val scratching = state.groove.scratchMode.value && state.groove.scratchOnTop.value
            androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().switchFade(if (scratching) "SCRATCH" else view)) {
            // SCRATCH takes the top screen while it's open on the FX deck: the record's waveform and the needle
            if (scratching) ScratchTop(state) else
            when (view) {
                TopView.SAMPLER -> ChopScreen(state)
                TopView.SYNTH -> SynthScreen(state)
                TopView.DRUM -> DrumScreen(state)
                TopView.SEQ -> SeqScreen(state)
                TopView.SONG -> SongScreen(state)
                TopView.MIX -> MixScreen(state)
                TopView.DUCK -> DuckScreen(state)
                TopView.VIZ -> VizScreen(state)
            }
            }
            // Holding a step on the STEP deck opens its components here, over any view.
            if (state.groove.heldStep.intValue >= 0)
                StepDetail(state, Modifier.align(androidx.compose.ui.Alignment.Center).fillMaxWidth(0.96f))
          }
        }
        }
    }
    InfoLine()   // plain-words explanation of whatever you just touched
    NavBadge(state, 0)
    if (state.showWelcome.value) Welcome(state, Modifier.align(androidx.compose.ui.Alignment.Center))
    if (state.showMic.value) MicSheet(state, Modifier.align(androidx.compose.ui.Alignment.Center))
    CountInBadge(state, Modifier.align(androidx.compose.ui.Alignment.Center))
    if (state.showKeySheet.value) KeySheet(state, Modifier.align(androidx.compose.ui.Alignment.Center))
    if (state.exporter.showSheet.value && !state.exporter.active.value) ExportSheet(state, Modifier.align(androidx.compose.ui.Alignment.Center))
    if (state.exporter.showResample.value && !state.exporter.active.value) ResampleSheet(state, Modifier.align(androidx.compose.ui.Alignment.Center))
    if (state.stems.sheet.intValue >= 0) StemsSheet(state, Modifier.align(androidx.compose.ui.Alignment.Center))
    if (state.showDiagnostics.value) DiagnosticsPanel(state, Modifier.align(androidx.compose.ui.Alignment.TopEnd).padding(10.dp))
    if (state.showSettings.value) SettingsSheet(state, Modifier.padding(10.dp))
    ControllerHud(state)   // hold SELECT: map of the physical controls
    }
}

/** Vertical output meter, drawn in the draw phase so 120 Hz updates never recompose. */
@Composable
fun LevelMeter(level: androidx.compose.runtime.FloatState, modifier: Modifier) {
    androidx.compose.foundation.Canvas(modifier) {
        val l = level.floatValue.coerceIn(0f, 1f)
        val w = size.width * 0.35f
        val x = (size.width - w) / 2f
        drawRoundRect(Tb.Raised, androidx.compose.ui.geometry.Offset(x, 0f), androidx.compose.ui.geometry.Size(w, size.height),
            androidx.compose.ui.geometry.CornerRadius(w / 2))
        val h = size.height * l
        drawRoundRect(if (l > 0.98f) Tb.Warn else Tb.Good, androidx.compose.ui.geometry.Offset(x, size.height - h),
            androidx.compose.ui.geometry.Size(w, h), androidx.compose.ui.geometry.CornerRadius(w / 2))
    }
}

@Composable
internal fun LibraryPanel(state: AppState, modifier: Modifier, expandWave: () -> Unit) {
    val root by state.library.root.collectAsState()
    val files by state.library.items.collectAsState()
    val scanning by state.library.scanning.collectAsState()
    val current by state.sample.collectAsState()
    val loading by state.loadingName.collectAsState()

    Column(modifier) {
        val tools = remember { androidx.compose.runtime.mutableStateOf(false) }
        val held = remember(state.samplerTrack.intValue, current, state.groove.patternIdx.intValue, tools.value) { androidx.compose.runtime.mutableIntStateOf(-1) }
        val live = state.live
        val bars = remember { androidx.compose.runtime.mutableIntStateOf(4) }
        val key = Modifier.fillMaxWidth().padding(horizontal = 5.dp).height(44.dp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            HwButton(if (tools.value) "BACK" else "TOOLS", Modifier.weight(1f).height(44.dp), active = tools.value,
                minHeight = 44.dp, fontSize = 11, hPad = 2.dp, accent = Tb.Good) { tools.value = !tools.value }
            HwButton("‹", Modifier.width(44.dp).height(44.dp), hPad = 2.dp, fontSize = 22, onClick = expandWave)
        }
        if (tools.value) {
            LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                item {
                    Text("LAST BARS", style = Tb.Label, modifier = Modifier.padding(6.dp))
                    for (pair in listOf(listOf(1, 2), listOf(4, 8))) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 5.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            for (n in pair) HwButton("$n", Modifier.weight(1f).height(44.dp), active = bars.intValue == n,
                                minHeight = 44.dp, fontSize = 12, hPad = 2.dp) { bars.intValue = n }
                        }
                    }
                }
                item {
                    HwButton(when {
                        live.saving.value -> "SAVING…"
                        live.jam.value -> "JAM ${live.secondsLeft.intValue}s"
                        else -> "CATCH ${bars.intValue}"
                    },
                        key, enabled = !live.jam.value && !live.saving.value, accent = Tb.Good, minHeight = 44.dp, fontSize = 11, hPad = 2.dp) {
                        live.catchBars(bars.intValue)
                    }
                }
                if (live.last.value != null) item {
                    HwButton("+ CHOP LAST", key, minHeight = 44.dp, fontSize = 11, hPad = 2.dp,
                        enabled = !live.saving.value && loading == null) { live.chopLast() }
                }
                item {
                    val t = state.samplerTrack.intValue
                    val selected = state.sampler.selected.intValue
                    val lock = held.intValue
                    HwButton(if (lock < 0) "LOCK PAD ${selected + 1}" else "UNLOCK ${lock + 1}", key,
                        active = lock >= 0, minHeight = 44.dp, fontSize = 11, hPad = 3.dp) {
                        held.intValue = if (lock < 0) selected else -1
                    }
                    HwButton("FLIP CHOPS", key, enabled = loading == null && state.sampler.regions.value.size >= 2, minHeight = 44.dp, fontSize = 11, hPad = 3.dp, accent = Tb.Tempo) {
                        if (state.trackKind(t) != com.thorbox.model.TrackKind.SAMPLER) return@HwButton
                        val count = state.sampler.regions.value.size.coerceAtMost(16)
                        val clip = state.groove.clips.value[t]
                        val flipped = flipChops(clip, count, lock)
                        if (flipped == clip) Info.toast("FLIP", "Sequence chops first and leave two pads unlocked.")
                        else {
                            state.groove.replaceClip(t, flipped, saveUndo = true)
                            Info.toast("FLIP", "Same rhythm, new chops. Undo with SELECT + B.")
                        }
                    }
                }
            }
            return@Column
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            HwButton("MIC", Modifier.weight(1f), minHeight = 44.dp, fontSize = 12, hPad = 1.dp, accent = Tb.Warn) { state.openMic() }
            HwButton("FOLDER", Modifier.weight(1.4f), minHeight = 44.dp, fontSize = 12, hPad = 1.dp) { state.requestFolder() }
        }
        HwButton("RESAMPLE", Modifier.fillMaxWidth().padding(horizontal = 8.dp), minHeight = 34.dp, fontSize = 12, accent = Tb.Good) {
            state.exporter.showResample.value = true
        }
        // BUILT-IN: the VOX kits (vocal lines, already chopped onto the pads)
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("VOX", style = Tb.Label)
            for (kit in com.thorbox.app.sampler.VoxKits.all) {
                val on = current?.name == kit.title || loading == kit.title
                HwButton(kit.title.removePrefix("VOX "), Modifier.weight(1f), active = on, minHeight = 34.dp, fontSize = 10, hPad = 0.dp, minWidth = 36.dp,
                    accent = Tb.Tempo) { state.loadVox(kit) }
            }
        }
        val stars by state.library.stars.collectAsState()
        val pinnedOnly = remember(root) { androidx.compose.runtime.mutableStateOf(false) }
        val grouped = remember(stars, files) { files.partition { it.uri.toString() in stars } }
        val pins = grouped.first
        val filtered = pinnedOnly.value && pins.isNotEmpty()
        val sorted = remember(grouped, filtered) { if (filtered) pins else pins + grouped.second }
        if (pins.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                HwButton("ALL", Modifier.weight(1f).height(44.dp), active = !filtered, hPad = 1.dp, fontSize = 12) {
                    pinnedOnly.value = false
                }
                HwButton("★ ${pins.size}", Modifier.weight(1.2f).height(44.dp), active = filtered, hPad = 1.dp, fontSize = 12) {
                    pinnedOnly.value = true
                }
            }
        }
        when {
            // The big CHOOSE FOLDER / RECORD lives in the empty sample area; here, just say what will appear.
            root == null -> Text("Pick a folder to browse. Star a sound to pin it.", color = Tb.Muted, fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
            scanning && files.isEmpty() -> Text("Scanning…", color = Tb.Muted, modifier = Modifier.padding(12.dp))
            files.isEmpty() -> Text("No audio files in that folder (WAV, AIFF, MP3, FLAC, OGG, M4A)", color = Tb.Muted, modifier = Modifier.padding(12.dp))
            else -> LazyColumn(Modifier.fillMaxSize(), state = androidx.compose.runtime.key(root, filtered) {
                androidx.compose.foundation.lazy.rememberLazyListState()
            }) {
                items(sorted, key = { it.uri.toString() }) { item ->
                    val isCurrent = current?.name == item.name || loading == item.name
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(
                            Modifier.weight(1f).height(52.dp)
                                .background(if (isCurrent) Tb.Raised.copy(alpha = 0.85f) else Color.Transparent)
                                .navClickable(label = item.name) { state.load(item) }       // one tap: load + analyse onto the pad
                                .padding(start = 6.dp),
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(item.name, color = if (isCurrent) Tb.Pads[1] else Tb.Text, fontSize = 14.sp,
                                fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (item.folder.isNotEmpty())
                                Text(item.folder, color = Tb.Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            // this row is loading: a thin progress line under it
                            state.loadJob.value?.takeIf { it.name == item.name }?.let { LoadLine(state, it, Modifier.fillMaxWidth().padding(top = 3.dp).height(3.dp)) }
                        }
                        val star = item.uri.toString() in stars
                        HwButton(if (star) "★" else "☆", Modifier.width(44.dp).height(44.dp), hPad = 1.dp,
                            active = star, fontSize = 14, accent = Tb.Tempo) {
                            if (star && pins.size == 1) pinnedOnly.value = false
                            state.library.star(item.uri)
                        }
                    }
                }
            }
        }
    }
}

internal fun metaLine(s: LoadedSample) = String.format(
    Locale.US, "%.2f s · %.1f kHz · %s", s.seconds, s.sampleRate / 1000f, if (s.channels == 2) "stereo" else "mono")



/** During a count-in: the beats left, big, so you know when bar 1 lands. */
@Composable
private fun CountInBadge(state: AppState, modifier: Modifier) {
    val beats by remember(state) { androidx.compose.runtime.derivedStateOf {
        state.telemetry.frame.longValue
        val pre = state.groove.transport[20]
        if (pre > 0.0) kotlin.math.ceil(pre / com.thorbox.model.PPQN).toInt() else 0
    } }
    if (beats <= 0) return
    androidx.compose.foundation.layout.Column(modifier.background(Tb.Void.copy(alpha = 0.7f), androidx.compose.foundation.shape.RoundedCornerShape(20.dp))
        .padding(horizontal = 36.dp, vertical = 14.dp), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
        Text("COUNT-IN", color = Tb.Warn, fontWeight = androidx.compose.ui.text.font.FontWeight.Black, fontSize = 14.sp, letterSpacing = 2.sp)
        Text("$beats", color = Tb.Text, fontFamily = Tb.Mono, fontWeight = androidx.compose.ui.text.font.FontWeight.Black, fontSize = 72.sp)
    }
}
