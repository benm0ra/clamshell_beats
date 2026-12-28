// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui.dots

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.ui.FitText
import com.thorbox.app.ui.LocalShortSplit
import com.thorbox.model.ScaleMode
import com.thorbox.app.AppState
import com.thorbox.app.TopView
import com.thorbox.app.input.navClickable
import com.thorbox.app.input.talkAsk
import com.thorbox.app.ui.Info
import com.thorbox.app.ui.levelWords
import com.thorbox.app.ui.positionWords
import com.thorbox.app.ui.phosphor.DotMeterH
import com.thorbox.app.ui.phosphor.DotText
import com.thorbox.app.ui.saveLight
import com.thorbox.model.Deck
import com.thorbox.model.TrackKind
import java.util.Locale
import kotlin.math.floor

/*
 * The shared controls, dotted out (DESIGN.md, "Shared controls"; locked on the PHOSPHOR 2 canvas):
 *  - the screen keys down the left of the top screen, grouped by job like a hardware panel;
 *  - the top bar, laid out like a DAW's control bar: tempo and key left, the transport centred,
 *    the meter, settings and help right;
 *  - the deck tabs along the top of the bottom screen, and the status line along its foot.
 * Each screen key and deck tab carries its instrument's identity dots, and lights in that colour
 * (live) while it sounds or red while it records. The transport lights white on every screen.
 */

/** An instrument's colour family. */
fun hueOf(kind: TrackKind?): Hue = when (kind) {
    TrackKind.DRUMS -> Hue.FIRE; TrackKind.SYNTH -> Hue.ICE; TrackKind.SAMPLER -> Hue.AURORA; else -> Hue.NEON
}

private fun AppState.kindOf(track: Int): TrackKind? = tracks.value.getOrNull(track)?.kind

/** A screen's colour: its instrument's; STEPS takes the track it's editing; SONG, MIXER, DUCK and VISUAL are neon. */
fun AppState.screenHue(v: TopView): Hue = when (v) {
    TopView.SAMPLER -> Hue.AURORA; TopView.SYNTH -> Hue.ICE; TopView.DRUM -> Hue.FIRE
    TopView.SEQ -> hueOf(kindOf(groove.seqTrack.intValue))
    else -> Hue.NEON
}

/** Is [track] sounding right now (its meter above about −34 dBFS)? Read in the draw phase. */
private fun AppState.sounding(track: Int): Boolean {
    val m = groove.meters
    return track >= 0 && 2 * track + 1 < m.size && maxOf(m[2 * track], m[2 * track + 1]) > 0.02f
}

/**
 * Three gradient dots that say which instrument something belongs to: dim at rest, full when it's the one
 * showing. The same mark on a screen key, its deck tab and the status line.
 */
@Composable
fun IdDots(hue: Hue, full: Boolean, modifier: Modifier = Modifier, dot: Dp = 4.dp) {
    Canvas(modifier.width(dot * 5).height(dot)) {
        val r = size.height / 2f
        for (i in 0 until 3) drawCircle(hue.at(0.05f + 0.4f * i).copy(alpha = if (full) 1f else 0.4f), r, Offset(r + i * size.height * 2f, r))
    }
}

/**
 * A dot key's face whose live / record state is worked out every frame, and redrawn only when it changes: for keys
 * that light while something sounds, without recomposing at the display rate. [liveColor] overrides the hue (the
 * transport is white).
 */
fun Modifier.liveKeyFace(state: AppState, selected: Boolean, hue: Hue, live: () -> Boolean = { false },
                         record: () -> Boolean = { false }, liveColor: Color? = null): Modifier = graphicsLayer { }.drawWithCache {
    val field = dotGridPath(size, 5.dp.toPx(), 1.dp.toPx(), 8.dp.toPx(), 4.dp.toPx())
    val lit = derivedStateOf { state.telemetry.frame.longValue; when { record() -> Dot.Record; live() -> liveColor ?: hue.live; else -> null } }
    onDrawBehind {
        val glow = lit.value
        drawRoundRect(Dot.Black, cornerRadius = CornerRadius(8.dp.toPx()))
        if (glow != null) {
            // softer than a pad's live field: the key's name has to stay readable over it
            drawRoundRect(glow.copy(alpha = 0.12f), cornerRadius = CornerRadius(8.dp.toPx()))
            drawPath(field, glow.copy(alpha = 0.32f))
            dottedOutline(glow, 8.dp)
        } else if (selected) {
            drawRoundRect(hue.live.copy(alpha = 0.14f), cornerRadius = CornerRadius(8.dp.toPx()))
            drawPath(field, hue.live.copy(alpha = 0.23f))
            dottedOutline(Dot.White, 8.dp)
        } else dottedOutline(Dot.Dim, 8.dp)
    }
}

private class ScreenKeyDef(val view: TopView, val label: String, val glyph: DotGlyph)

private val GROUPS = listOf(
    listOf(ScreenKeyDef(TopView.SAMPLER, "SAMPLE", DotGlyph.SAMPLE), ScreenKeyDef(TopView.SYNTH, "SYNTH", DotGlyph.SYNTH), ScreenKeyDef(TopView.DRUM, "DRUMS", DotGlyph.DRUMS)),
    listOf(ScreenKeyDef(TopView.SEQ, "STEPS", DotGlyph.STEPS), ScreenKeyDef(TopView.SONG, "SONG", DotGlyph.SONG)),
    listOf(ScreenKeyDef(TopView.MIX, "MIXER", DotGlyph.MIXER), ScreenKeyDef(TopView.DUCK, "DUCK", DotGlyph.DUCK)),
    listOf(ScreenKeyDef(TopView.VIZ, "VISUAL", DotGlyph.VISUAL)),
)

/**
 * The screen keys: eight dot keys down the left of the top screen, in four groups by job (make sounds,
 * arrange them, mix them, watch them), each its icon over its name over its identity dots.
 */
@Composable
fun ScreenKeys(state: AppState, modifier: Modifier = Modifier) {
    val view = state.topView.value
    BoxWithConstraints(modifier) {
        val short = maxHeight < 446.dp
        val tight = maxHeight < 394.dp
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(if (tight) 1.dp else 4.dp)) {
            GROUPS.forEachIndexed { gi, group ->
                if (gi > 0 && !tight) Spacer(Modifier.height(if (short) 1.dp else 6.dp))
                for (k in group) {
                    val on = view == k.view
                    val hue = state.screenHue(k.view)
                    val track = when (k.view) {
                        TopView.SAMPLER -> state.samplerTrack.intValue; TopView.SYNTH -> state.synthTrack.intValue
                        TopView.DRUM -> state.drumTrack.intValue; else -> -1
                    }
                    Box(
                        Modifier.weight(1f).heightIn(min = 44.dp).fillMaxWidth()
                            .liveKeyFace(state, on, hue, live = { !on && track >= 0 && state.sounding(track) },
                                record = { (k.view == TopView.SAMPLER && state.mic.recording.value) ||
                                    (k.view == TopView.SONG && state.live.jam.value) })
                            // SONG's other face is LIVE: hold it from any screen, or press it again when it's showing
                            .navClickable(label = k.label, selected = on, longLabel = "Open LIVE".takeIf { k.view == TopView.SONG }, onLongClick = if (k.view == TopView.SONG) ({ state.stage.enter() }) else null) {
                                Info.show(k.label)
                                // pressed again on SAMPLE / SYNTH / DRUMS with two or more such tracks: the next one
                                val kind = viewKind(k.view)
                                if (k.view == TopView.VIZ && view == TopView.VIZ) state.exitViz()
                                // STEPS pressed again: between every track and the one you're editing
                                else if (k.view == TopView.SEQ && view == TopView.SEQ) state.groove.stepsAll.value = !state.groove.stepsAll.value
                                else if (k.view == TopView.SONG && view == TopView.SONG) state.stage.enter()
                                else if (!(on && kind != null && state.nextTrackOf(kind))) state.selectTop(k.view)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(if (short) 1.dp else 3.dp)) {
                            if (!tight) DotIcon(k.glyph, if (on) hue.at(0.8f) else Dot.Mid, Modifier.size(if (short) 15.dp else 20.dp))
                            val taking = k.view == TopView.SONG && state.live.jam.value
                            val label = if (!taking) k.label else com.thorbox.app.clock(state.live.seconds.intValue.toDouble())
                            FitText(label, Dot.label(if (on || taking) Dot.White else Dot.Mid), Modifier.padding(horizontal = 3.dp), minSize = 10f)
                            TrackLights(state, viewKind(k.view), hue, on)
                        }
                    }
                }
            }
        }
    }
}

/** Multiple tracks of this kind? Light their actual positions so a second press has visible feedback. */
@Composable
private fun TrackLights(state: AppState, kind: TrackKind?, hue: Hue, selected: Boolean) {
    val tracks = if (kind == null) emptyList() else state.tracksOf(kind)
    if (kind == null || tracks.size < 2) {
        IdDots(hue, selected, dot = 3.dp)
        return
    }
    val index = tracks.indexOf(state.currentTrackOf(kind))
    Canvas(Modifier.width(6.dp * tracks.size).height(4.dp)) {
        for (i in tracks.indices) {
            val active = i == index
            drawCircle(if (active) hue.at(0.78f) else Dot.Mid, if (active) 2.dp.toPx() else 1.dp.toPx(),
                Offset((i + 0.5f) * size.width / tracks.size, size.height / 2))
        }
    }
}

/** Short names keep the two pentatonic scales distinct even in a single-screen split. */
private fun shortKey(mode: ScaleMode) = when (mode) {
    ScaleMode.MAJOR -> "MAJ"
    ScaleMode.MINOR -> "MIN"
    ScaleMode.DORIAN -> "DOR"
    ScaleMode.MIXOLYDIAN -> "MIX"
    ScaleMode.PENTATONIC_MAJOR -> "P MAJ"
    ScaleMode.PENTATONIC_MINOR -> "P MIN"
    ScaleMode.CHROMATIC -> "CHR"
}

@Composable
private fun KeyReadout(state: AppState, modifier: Modifier) {
    val key = state.groove.key()
    val root = key.root.name.replace('s', '#')
    BoxWithConstraints(modifier.dotKeyFace(selected = state.lockAll.value).navClickable(label = "KEY", state = key.label() + if (state.lockAll.value) ", locked" else "") {
        state.showKeySheet.value = true
    }, contentAlignment = Alignment.Center) {
        val text = if (maxWidth >= 138.dp && key.label().length <= 10) "KEY " + key.label().uppercase()
            else "$root ${shortKey(key.mode)}"
        FitText(text, Dot.name(size = 14.sp), Modifier.padding(horizontal = 4.dp), minSize = 10f)
    }
}

/** An icon-only dot key, 44 × 44. */
@Composable
private fun IconKey(glyph: DotGlyph, navLabel: String, selected: Boolean, onLongClick: (() -> Unit)? = null,
                    saveLight: (() -> com.thorbox.app.project.ProjectManager.Save)? = null, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).dotKeyFace(selected = selected).then(if (saveLight != null) Modifier.saveLight(saveLight) else Modifier).navClickable(label = navLabel, selected = selected.takeIf { glyph != DotGlyph.UNDO }, onLongClick = onLongClick, onClick = onClick),
        contentAlignment = Alignment.Center) {
        DotIcon(glyph, if (selected) Dot.White else Dot.Mid, Modifier.size(22.dp))
    }
}

/** The bar's 16 steps as dots: the playing one white, the beats brighter. */
@Composable
private fun StepDotsWhite(state: AppState, modifier: Modifier) {
    val g = state.groove
    val now by remember(state) { derivedStateOf { state.telemetry.frame.longValue; if (g.playing.value) floor(g.loopTick / com.thorbox.app.groove.STEP_TICKS).toInt() % 16 else -1 } }
    Canvas(modifier.graphicsLayer { }) {
        val pitch = size.width / 16f
        for (c in 0 until 16) {
            val ctr = Offset((c + 0.5f) * pitch, size.height / 2f)
            when {
                c == now -> { drawCircle(Dot.White.copy(alpha = 0.3f), pitch * 0.6f, ctr); drawCircle(Dot.White, pitch * 0.34f, ctr) }
                c % 4 == 0 -> drawCircle(Dot.Mid, pitch * 0.26f, ctr)
                else -> drawCircle(Dot.Dim, pitch * 0.22f, ctr)
            }
        }
    }
}

/** A full touch target for diagnostics even when the meter itself is only two dots tall. */
@Composable
private fun MasterMeter(state: AppState, cols: Int) {
    val meters = state.groove.meters
    Box(Modifier.height(44.dp).talkAsk("Master level") { levelWords(state) }.pointerInput(state) {
        detectTapGestures(onLongPress = { state.showDiagnostics.value = !state.showDiagnostics.value })
    }, contentAlignment = Alignment.Center) {
        DotMeterH(state, { meters[2 * com.thorbox.model.TRACK_COUNT] },
            { meters[2 * com.thorbox.model.TRACK_COUNT + 1] }, cols, Modifier.height(10.dp))
    }
}

@Composable
private fun Position(state: AppState) {
    val g = state.groove
    DotText(state, "64.4", Modifier.height(16.dp).talkAsk("Position") { positionWords(state) }) {
        val beat = if (g.playing.value) floor(g.loopTick / com.thorbox.model.PPQN).toInt() else 0
        "${beat / 4 + 1}.${beat % 4 + 1}"
    }
}

/** Reserve all six action keys before sizing the readouts. On very small panes give the readouts their own row. */
@Composable
fun TopBar(state: AppState, modifier: Modifier = Modifier) {
    val g = state.groove
    val px = with(LocalDensity.current) { 60.dp.toPx() }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        // a phone's SPLIT can't spare a second row: the six keys, tempo and key share one down to where the key still reads
        val shortSplit = LocalShortSplit.current
        val stacked = maxWidth < if (shortSplit) 432.dp else 450.dp
        val labels = maxWidth >= 580.dp
        val position = maxWidth >= if (shortSplit) 476.dp else 505.dp
        val meter = maxWidth >= 645.dp
        val steps = maxWidth >= 765.dp
        val wide = maxWidth >= 830.dp
        val gap = if (wide) 7.dp else 4.dp
        val extraSpace = ((maxWidth - 850.dp) / 2f).coerceAtLeast(0.dp)
        val tempo = String.format(Locale.US, "%.1f", g.groove.value.bpm)
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (stacked) Arrangement.SpaceBetween else Arrangement.spacedBy(gap)) {
                if (!stacked) {
                    DotValue(if (labels) "BPM" else "", tempo, Modifier.fillMaxHeight().width(if (labels) 118.dp else 80.dp),
                        pxPerUnit = px, navStep = 0.2f, onReset = { g.nudgeBpm(Math.round(g.groove.value.bpm) - g.groove.value.bpm) }, navLabel = "BPM") { g.nudgeBpm(it) }
                    KeyReadout(state, Modifier.weight(1f).fillMaxHeight())
                }
                if (extraSpace > 0.dp) Spacer(Modifier.width(extraSpace))
                TransportKey(state, DotGlyph.PLAY, "PLAY", live = { g.playing.value }) { g.playFromTop() }
                TransportKey(state, DotGlyph.STOP, "STOP") { g.stopButton() }
                TransportKey(state, DotGlyph.REC, "REC", record = { g.recording.value }) { g.toggleRecord() }
                if (position) Position(state)
                if (steps) StepDotsWhite(state, Modifier.width(76.dp).height(10.dp))
                if (extraSpace > 0.dp) Spacer(Modifier.width(extraSpace))
                if (meter) MasterMeter(state, if (wide) 24 else 16)
                IconKey(DotGlyph.UNDO, "UNDO", false) { state.undoLast() }
                IconKey(DotGlyph.SET, "SETTINGS", state.showSettings.value, saveLight = { state.projects.saveState.value },
                    onLongClick = { state.projects.keepVersion() }) { Info.show("SETTINGS"); state.showSettings.value = !state.showSettings.value }
                IconKey(DotGlyph.HELP, "HELP", Info.enabled.value, onLongClick = { state.openWelcome() }) {
                    Info.enabled.value = !Info.enabled.value; if (!Info.enabled.value) Info.body.value = null
                }
            }
            if (stacked) Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                DotValue("", tempo, Modifier.fillMaxHeight().width(80.dp), pxPerUnit = px, navStep = 0.2f,
                    onReset = { g.nudgeBpm(Math.round(g.groove.value.bpm) - g.groove.value.bpm) }, navLabel = "BPM") { g.nudgeBpm(it) }
                KeyReadout(state, Modifier.weight(1f).fillMaxHeight())
                Position(state)
                MasterMeter(state, 12)
            }
        }
    }
}

/** A transport key: a 44 dp dot key with an icon; [live] lights it white, [record] red. */
@Composable
private fun TransportKey(state: AppState, glyph: DotGlyph, navLabel: String, live: () -> Boolean = { false }, record: () -> Boolean = { false },
                         onClick: () -> Unit) {
    val on = live() || record()
    Box(Modifier.size(44.dp).liveKeyFace(state, false, Hue.FIRE, live = live, record = record, liveColor = Dot.White)
        .navClickable(label = navLabel, state = when {
            record() -> "recording"; live() -> "playing"; glyph == DotGlyph.PLAY -> "stopped"; glyph == DotGlyph.REC -> "off"; else -> null
        }, onClick = onClick), contentAlignment = Alignment.Center) {
        DotIcon(glyph, if (on) Dot.White else if (glyph == DotGlyph.REC) Dot.Record else Dot.Mid, Modifier.size(20.dp))
    }
}

private class DeckDef(val deck: Deck, val glyph: DotGlyph)
private val DECKS = listOf(DeckDef(Deck.PADS, DotGlyph.SAMPLE), DeckDef(Deck.KEYS, DotGlyph.SYNTH), DeckDef(Deck.DRUMS, DotGlyph.DRUMS),
    DeckDef(Deck.STEP, DotGlyph.STEPS), DeckDef(Deck.FX, DotGlyph.FX))

/** The kind of track a screen key / a deck shows (null: not an instrument's). */
fun viewKind(v: TopView): com.thorbox.model.TrackKind? = when (v) {
    TopView.SAMPLER -> com.thorbox.model.TrackKind.SAMPLER; TopView.SYNTH -> com.thorbox.model.TrackKind.SYNTH
    TopView.DRUM -> com.thorbox.model.TrackKind.DRUMS; else -> null
}
fun deckKind(d: Deck): com.thorbox.model.TrackKind? = when (d) {
    Deck.PADS -> com.thorbox.model.TrackKind.SAMPLER; Deck.KEYS -> com.thorbox.model.TrackKind.SYNTH
    Deck.DRUMS -> com.thorbox.model.TrackKind.DRUMS; else -> null
}

/** The track a deck plays (−1: FX, which plays none). */
fun AppState.deckTrack(d: Deck): Int = when (d) {
    Deck.KEYS -> if (sampleKeys.on) sampleKeys.track.intValue else synthTrack.intValue; Deck.DRUMS -> drumTrack.intValue; Deck.STEP -> groove.seqTrack.intValue
    Deck.FX -> -1; else -> samplerTrack.intValue
}
fun AppState.deckHue(d: Deck): Hue = if (d == Deck.FX) Hue.NEON else hueOf(kindOf(deckTrack(d)))

/** The deck tabs: a dot key each, with its instrument's icon, its name and its identity dots. */
@Composable
fun DeckTabsDots(state: AppState, modifier: Modifier = Modifier) {
    val current = state.deck.value
    val currentTrack = state.deckTrack(current)
    BoxWithConstraints(modifier.fillMaxWidth().height(48.dp)) {
    val icons = maxWidth >= 460.dp
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (d in DECKS) {
            val on = d.deck == current
            val hue = state.deckHue(d.deck)
            val track = state.deckTrack(d.deck)
            Box(Modifier.weight(1f).fillMaxHeight()
                .liveKeyFace(state, on, hue, live = { !on && track >= 0 && track != currentTrack && state.sounding(track) })
                // hold FX from any deck for LIVE, the same as holding SONG up top
                .navClickable(label = d.deck.name, selected = on, longLabel = "Open LIVE".takeIf { d.deck == Deck.FX }, onLongClick = if (d.deck == Deck.FX) ({ state.stage.enter() }) else null) {
                    // pressed again with two or more tracks of its kind: the next one
                    val kind = deckKind(d.deck)
                    if (!(on && kind != null && state.nextTrackOf(kind))) state.selectDeck(d.deck)
                },
                contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (icons) DotIcon(d.glyph, if (on) Dot.White else Dot.Mid, Modifier.size(16.dp))
                        Text(d.deck.name, style = Dot.label(if (on) Dot.White else Dot.Mid), maxLines = 1, softWrap = false)
                    }
                    TrackLights(state, deckKind(d.deck), hue, on)
                }
            }
        }
    }
    }
}

/**
 * The bottom screen's status line: the deck's identity dots and track name, what's selected on it, then
 * bar.beat and four beat lights (the playing beat white, the downbeat bigger; dim while stopped).
 */
@Composable
fun DeckStatusDots(state: AppState, name: String, detail: String, hue: Hue, modifier: Modifier = Modifier, height: Dp = 30.dp) {
    val g = state.groove
    Row(modifier.height(height).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        IdDots(hue, true)
        Text(name.uppercase(), style = Dot.label(Dot.White), modifier = Modifier.widthIn(max = 130.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        // what's selected: as many whole parts as fit
        com.thorbox.app.ui.FitParts(detail.uppercase(), Dot.label(), Modifier.weight(1f))
        DotText(state, "64.4", Modifier.height(14.dp).talkAsk("Position") { positionWords(state) }) {
            val beat = if (g.playing.value) floor(g.loopTick / com.thorbox.model.PPQN).toInt() else 0   // the engine's clock runs while stopped
            "${beat / 4 + 1}.${beat % 4 + 1}"
        }
        // the beat that's playing (−1: stopped)
        val now by remember(state) { derivedStateOf { state.telemetry.frame.longValue; if (g.playing.value) floor(g.loopTick / com.thorbox.model.PPQN).toInt() % 4 else -1 } }
        Canvas(Modifier.width(64.dp).height(14.dp).graphicsLayer { }) {
            val pitch = size.width / 4f
            for (b in 0 until 4) {
                val ctr = Offset((b + 0.5f) * pitch, size.height / 2f)
                val r = if (b == 0) size.height * 0.36f else size.height * 0.26f
                if (b == now) { drawCircle(Dot.White.copy(alpha = 0.3f), r * 1.8f, ctr); drawCircle(Dot.White, r, ctr) }
                else drawCircle(if (b == 0) Dot.Mid else Dot.Dim, r, ctr)
            }
        }
    }
}

/**
 * Changing screen or deck: the new one opens through a screen of dots, from the side you're heading to (further down the
 * rail: from below; a tab to the right: from the right), with the screen's own colour on the edge ([DotSweep]). Both screens
 * change on the same frame, so a screen key reads as one move across the clamshell. How far it has got comes from the clock
 * (time since the change), not from a stored value, so it always ends fully visible whatever order the composition and
 * the effect run in; the effect only asks for redraws until it's over.
 */
@Composable
fun Modifier.switchFade(key: Any, order: Int, down: Boolean): Modifier {
    val hue = LocalHue.current
    val sweep = remember { SweepState(key, order) }
    val tick = remember { mutableIntStateOf(0) }
    // the system's "Remove animations" setting cuts straight to the new screen
    if (sweep.key != key) sweep.change(key, order, android.animation.ValueAnimator.areAnimatorsEnabled())
    androidx.compose.runtime.LaunchedEffect(key) {
        while (sweep.running) androidx.compose.runtime.withFrameNanos { tick.intValue++ }
        tick.intValue++
    }
    return this.then(Modifier.graphicsLayer {
        tick.intValue
        // its own layer only while it opens: the dots are holes in the new screen, so what's behind it shows through
        compositingStrategy = if (sweep.running) androidx.compose.ui.graphics.CompositingStrategy.Offscreen else androidx.compose.ui.graphics.CompositingStrategy.Auto
    }.drawWithContent {
        drawContent()
        tick.intValue
        if (sweep.running) sweep.draw(this, hue, down)
    })
}

private class SweepState(var key: Any, private var order: Int) {
    private var start = 0L                                       // when the key last changed (0: never)
    private var forward = true
    private var line = FloatArray(0)
    private val hole = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = android.graphics.Paint.Cap.ROUND; blendMode = android.graphics.BlendMode.CLEAR
    }
    private val spark = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { strokeCap = android.graphics.Paint.Cap.ROUND }
    private val at get() = (System.nanoTime() - start) / 1e9f
    val running get() = start != 0L && at < DotSweep.SEC

    fun change(to: Any, place: Int, animate: Boolean) {
        forward = place >= order; key = to; order = place
        start = if (animate) System.nanoTime() else 0L
    }

    fun draw(d: DrawScope, hue: Hue, down: Boolean) = with(d) {
        val pitch = 10.dp.toPx(); val t = at
        val along = if (down) size.height else size.width; val across = if (down) size.width else size.height
        val n = DotSweep.lines(across, pitch); val lines = DotSweep.lines(along, pitch)
        if (line.size != 2 * n) line = FloatArray(2 * n)
        spark.color = hue.live.toArgb()
        drawIntoCanvas { cv ->
            for (j in 0 until lines) {
                val p = j * pitch
                val u = (p / along).coerceIn(0f, 1f); val way = if (forward) 1f - u else u
                val cover = DotSweep.cover(way, t)
                if (cover <= 0f) continue
                for (i in 0 until n) { line[2 * i] = if (down) i * pitch else p; line[2 * i + 1] = if (down) p else i * pitch }
                hole.strokeWidth = pitch * 1.5f * cover              // at 1 neighbours overlap: nothing shows
                cv.nativeCanvas.drawPoints(line, hole)
                val edge = DotSweep.edge(way, t)
                if (edge > 0.02f) { spark.strokeWidth = pitch * 0.3f; spark.alpha = (edge * 200f).toInt(); cv.nativeCanvas.drawPoints(line, spark) }
            }
        }
    }
}
