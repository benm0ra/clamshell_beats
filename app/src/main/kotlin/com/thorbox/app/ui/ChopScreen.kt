// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.AppState
import com.thorbox.app.input.navClickable
import com.thorbox.app.library.LibWidth
import com.thorbox.app.library.LibraryText
import com.thorbox.app.sampler.PadOps
import com.thorbox.app.ui.dots.Dot
import com.thorbox.app.ui.dots.DotGlyph
import com.thorbox.app.ui.dots.DotIconHoldKey
import com.thorbox.app.ui.dots.DotIconKey
import com.thorbox.app.ui.dots.DotKey
import com.thorbox.app.ui.dots.DotTabs
import com.thorbox.app.ui.dots.dotKeyFace
import java.util.Locale
import kotlin.math.roundToInt

/** SAMPLE scope: how it's cut, its pitch and time, and the pattern its chops play. */
enum class SampleTab(val label: String) { CHOP("CHOP"), PITCH("PITCH+TIME"), SEQ("SEQ") }
/** PAD scope: everything about the selected pad (what PAD EDIT held), in [AppState.padEditPage] order. */
enum class PadTab { TUNE, LOOP, SHAPE, FILTER, MUTE }

/** The SAMPLE scope's tab, and what its PITCH + TIME page has open. */
val sampleTab = mutableStateOf(SampleTab.CHOP)
internal val sampleChooser = mutableStateOf(Choosing.NOTHING)

/**
 * SAMPLE: the library beside the sampler. The waveform leads; over it two keys say what you're working on, the whole
 * SAMPLE or the PAD you last hit (and what's set on it); under it that scope's tabs, and the controls of the one showing.
 */
@Composable
fun ChopScreen(state: AppState) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val libW = if (maxWidth < 640.dp) 148.dp else 170.dp        // narrow screens: the waveform gets the room
        // The library's width (‹ ›, remembered): HIDDEN, a column, or OPEN for long names. Open on a wide screen it
        // takes a bit over half and the sample stays beside it; on a narrow one it covers the sample side.
        val libWidth by state.library.width.collectAsState()
        val openFull = maxWidth < 700.dp
        val openW = maxWidth * 0.55f
        val covered = libWidth == LibWidth.OPEN && openFull
        // a small phone's SPLIT: a column would leave the waveform no width, so the library is either away or over the sample
        val slimLibrary = LocalShortSplit.current && maxWidth < 400.dp
        val away = libWidth == LibWidth.HIDDEN || slimLibrary && libWidth == LibWidth.NORMAL
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val libMod = Modifier.fillMaxHeight().glass(state, 14.dp).clip(RoundedCornerShape(14.dp))
            if (away) LibEdgeKey("›", "SHOW LIBRARY", Modifier.width(44.dp).fillMaxHeight()) { state.library.setWidth(if (slimLibrary) LibWidth.OPEN else LibWidth.NORMAL) }
            else when (libWidth) {
                LibWidth.HIDDEN, LibWidth.NORMAL -> LibraryPanel(state, libMod.width(libW), open = false)
                LibWidth.OPEN -> LibraryPanel(state, if (covered) libMod.weight(1f) else libMod.width(openW), open = true)
            }
            if (!covered) BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                SamplerSide(state, maxWidth, maxHeight)
                // a load in progress: the loading card over the sample side (CANCEL is reachable by touch and NAV)
                state.loadJob.value?.let { LoadingCard(state, it, Modifier.align(Alignment.Center)) }
            }
        }
    }
}

@Composable
private fun SamplerSide(state: AppState, width: Dp, height: Dp) {
    val pad = state.showPadEdit.value
    val tab = PadTab.entries[state.padEditPage.intValue.coerceIn(0, PadTab.entries.size - 1)]
    val s by state.sample.collectAsState()
    val loaded = s != null
    val roomy = width >= 440.dp
    // the stick's pitch flick moves what's on screen: every pad on SAMPLE → PITCH + TIME, else the selected one
    val all = !pad && sampleTab.value == SampleTab.PITCH
    LaunchedEffect(all, state.samplerTrack.intValue) { state.sampler.pitchAll.value = all }
    // a chooser (the method, FIT) opens in the controls' own place, and closes when you go elsewhere
    LaunchedEffect(pad, sampleTab.value, state.samplerTrack.intValue) { sampleChooser.value = Choosing.NOTHING }
    // too short for the controls and a waveform worth having (big text on a small screen): the side scrolls instead of losing it
    // the page for key and tempo has a row it can't always show: the tabs get a key for it
    val tight = remember { mutableStateOf(false) }
    val short = height < 296.dp * androidx.compose.ui.platform.LocalDensity.current.fontScale
    Column(Modifier.fillMaxSize().then(if (short) Modifier.verticalScroll(rememberScrollState()) else Modifier)) {
        Scopes(state, pad, roomy)
        Spacer(Modifier.height(8.dp))
        // the key and the tempo get the waveform's place, and the page has all its controls on it
        val pitchTime = all && loaded
        if (pitchTime) {
            if (short) PitchTimePage(state, sampleChooser.value, { sampleChooser.value = it }, Modifier.fillMaxWidth(), room = null)
            else BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val less = maxHeight < PITCH_TIME_ALL
                androidx.compose.runtime.SideEffect { tight.value = less }
                PitchTimePage(state, sampleChooser.value, { sampleChooser.value = it }, Modifier.fillMaxSize(), room = maxHeight)
            }
        } else SampleWave(state, pad, tab = if (pad) tab else null, if (short) Modifier.fillMaxWidth().height(132.dp) else Modifier.weight(1f).fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (pad) DotTabs(PadTab.entries.map { it.name }, tab.ordinal, Modifier.weight(1f), enabled = loaded, infos = PadTab.entries.map { "PAD'S ${it.name}" }) { state.padEditPage.intValue = it }
            else {
                DotTabs(SampleTab.entries.map { it.label }, sampleTab.value.ordinal, Modifier.weight(1f), enabled = loaded, infos = SampleTab.entries.map { "SAMPLE'S ${it.name}" }) { sampleTab.value = SampleTab.entries[it] }
                // (no model in this build: only a track that was split before has the key, for the stems it already has)
                if (state.stems.canSplit || state.stems.sets[state.samplerTrack.intValue] != null) StemsKey(state, loaded)
            }
            if (pitchTime && !short && tight.value && sampleChooser.value == Choosing.NOTHING)
                DotKey("MORE", selected = pitchTimeMore.value, size = 12.sp, hPad = 6.dp) { Info.show("MORE PITCH + TIME"); pitchTimeMore.value = !pitchTimeMore.value }
            // (narrow: tap the waveform to hear a slice, press the SAMPLE key again for all of it)
            if (roomy) { Spacer(Modifier.width(8.dp)); HearKeys(state, pad, loaded) }
        }
        Spacer(Modifier.height(4.dp))
        if (pad) when (tab) {
            PadTab.TUNE -> TunePanel(state)
            PadTab.LOOP -> LoopPanel(state)
            PadTab.SHAPE -> ShapePanel(state)
            PadTab.FILTER -> FilterPanel(state)
            PadTab.MUTE -> MutePanel(state)
        } else when (sampleTab.value) {
            SampleTab.CHOP -> ChopPanel(state)
            SampleTab.PITCH -> Unit
            SampleTab.SEQ -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                BarNav(state, state.samplerTrack.intValue, CHOP_PAGE, Modifier.fillMaxWidth(), height = 44.dp)
                ChopPattern(state, Modifier.fillMaxWidth().height(44.dp), compact = !roomy)
            }
        }
    }
}

/**
 * The two scopes, as two keys: the whole SAMPLE by its name (with its key, tempo and length), and the PAD by its number
 * in its slice's colour (with what's set on it). The lit one is what the waveform and the tabs are about.
 */
@Composable
private fun Scopes(state: AppState, pad: Boolean, roomy: Boolean) {
    val s by state.sample.collectAsState()
    val loading by state.loadingName.collectAsState()
    val error by state.error.collectAsState()
    val sm = state.sampler
    val sel = sm.selected.intValue
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        // two or more sampler tracks: which one this is; press for the next
        val tracks = state.tracksOf(com.thorbox.model.TrackKind.SAMPLER)
        if (tracks.size >= 2) DotKey("${tracks.indexOf(state.samplerTrack.intValue) + 1}/${tracks.size}", Modifier.width(44.dp).height(52.dp), size = 14.sp, hPad = 0.dp,
            navLabel = "NEXT SAMPLE TRACK") { state.nextTrackOf(com.thorbox.model.TrackKind.SAMPLER) }
        val name = (loading ?: s?.name)?.let(LibraryText::displayName) ?: "Pick a sample"
        ScopeKey(!pad, "SAMPLE", Modifier.weight(if (roomy) 1.7f else 1.35f), {
            // pressed again: hear the whole sample; and once more, stop
            if (!pad && s != null) { if (state.playhead.floatValue >= 0f) sm.stopAll() else sm.togglePreview(true) }
            state.showPadEdit.value = false
        }) {
            Column(Modifier.fillMaxWidth()) {
                NameText(name, Dot.name(size = if (roomy) 17.sp else 13.sp), maxLines = if (roomy) 1 else 2)
                val src = s
                val line = error ?: when {
                    loading != null -> "Loading…"
                    src == null -> "FOLDER, MIC or DEMO"
                    else -> listOfNotNull(src.key?.label()?.uppercase(), src.bpm?.let { "${tempo(it)} BPM" }, if (roomy) String.format(Locale.US, "%.1f s", src.seconds) else null)
                        .joinToString(" · ").ifEmpty { String.format(Locale.US, "%.1f s", src.seconds) }
                }
                Text(line, style = Dot.label(if (error != null) Tb.Warn else Dot.Mid), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        // pressed again it goes to the next pad, for when the pads themselves aren't on screen
        ScopeKey(pad, "PAD ${sel + 1}", Modifier.weight(1f), {
            if (pad) (1..15).map { (sel + it) % 16 }.firstOrNull { sm.regionOf(it) != null }?.let { sm.selected.intValue = it }
            state.showPadEdit.value = true
        }) {
            val words by remember(sm) { derivedStateOf {
                val p = sm.selected.intValue; val r = sm.regionOf(p)
                if (r == null) listOf("EMPTY") else PadOps.summary(sm.pads.value[p], sm.secondsOf(p))
            } }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${sel + 1}", style = Dot.headline(sampleTint(sm.sliceOf(sel))).copy(fontSize = if (roomy) 30.sp else 24.sp), maxLines = 1, softWrap = false)
                BoxWithConstraints(Modifier.weight(1f)) {
                    val chars = (maxWidth.value / (CHAR * androidx.compose.ui.platform.LocalDensity.current.fontScale)).toInt()
                    if (chars >= 4) Column {
                        Text("PAD", style = Dot.label(), maxLines = 1)
                        Text(PadOps.fit(words, chars), style = Dot.label(Dot.White), maxLines = 2)
                    }
                }
            }
        }
    }
}

/** One of the two scope keys: 52 dp tall, lit when it's the one you're in. */
@Composable
private fun ScopeKey(on: Boolean, name: String, modifier: Modifier, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(modifier.heightIn(min = 52.dp).dotKeyFace(selected = on, soft = true)
        .semantics { role = Role.Tab; selected = on; contentDescription = name }
        .navClickable(label = name) { Info.show(if (name == "SAMPLE") "WHOLE SAMPLE" else "PAD SETTINGS"); onClick() }
        .padding(horizontal = 9.dp, vertical = 5.dp), contentAlignment = Alignment.CenterStart) { content() }
}

/** STEMS: split this sample into drums / bass / other / vocals (shows progress while it runs). */
@Composable
private fun StemsKey(state: AppState, enabled: Boolean) {
    val sj = state.stems.job.value
    val track = state.samplerTrack.intValue
    val running = sj != null && sj.track == track
    DotKey(if (running) "STEMS ${((sj?.progress?.floatValue ?: 0f) * 100).toInt()}%" else "STEMS", selected = state.stems.sets[track] != null, live = running,
        hue = com.thorbox.app.ui.dots.Hue.AURORA, enabled = enabled, size = 12.sp, hPad = 8.dp, navLabel = "STEMS") { Info.show("STEMS"); state.stems.open(track) }
}

/** Hear it from up here: hold PLAY for the whole sample (or the pad), STOP cuts everything the sampler is playing. */
@Composable
internal fun HearKeys(state: AppState, pad: Boolean, enabled: Boolean) {
    val sm = state.sampler
    val held = remember { mutableStateOf(false) }
    val playing = remember { intArrayOf(0) }                               // the pad that went down is the one that comes up
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        DotIconHoldKey(DotGlyph.PLAY, if (pad) "HEAR PAD" else "HEAR SAMPLE", held.value, enabled = enabled) { down ->
            held.value = down
            if (pad) { if (down) { playing[0] = sm.selected.intValue; state.padDown(playing[0], 0.85f) } else state.padUp(playing[0]) } else sm.togglePreview(down)
        }
        val sounding by remember { derivedStateOf { state.playhead.floatValue >= 0f } }
        DotIconKey(DotGlyph.STOP, "STOP PADS", live = sounding) { sm.stopAll() }
    }
}

internal fun tempo(b: Float) = if (b % 1f == 0f) "${b.roundToInt()}" else String.format(Locale.US, "%.1f", b)

/** How wide a character of 12 sp Doto is, in dp at font scale 1 (measured on the emulator's screenshots). */
internal const val CHAR = 8f
