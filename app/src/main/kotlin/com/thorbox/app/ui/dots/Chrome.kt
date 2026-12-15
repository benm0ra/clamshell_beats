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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.thorbox.app.AppState
import com.thorbox.app.TopView
import com.thorbox.app.input.navClickable
import com.thorbox.app.ui.Info
import com.thorbox.app.ui.phosphor.DotMeterH
import com.thorbox.app.ui.phosphor.DotText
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
 * A dot key's face whose live / record state is read every frame (draw phase only): for keys that light
 * while something sounds, without recomposing at the display rate. [liveColor] overrides the hue (the
 * transport is white).
 */
fun Modifier.liveKeyFace(state: AppState, selected: Boolean, hue: Hue, live: () -> Boolean = { false },
                         record: () -> Boolean = { false }, liveColor: Color? = null): Modifier = drawWithCache {
    val field = dotGridPath(size, 5.dp.toPx(), 1.dp.toPx(), 8.dp.toPx(), 4.dp.toPx())
    onDrawBehind {
        state.telemetry.frame.longValue
        drawRoundRect(Dot.Black, cornerRadius = CornerRadius(8.dp.toPx()))
        val glow = when { record() -> Dot.Record; live() -> liveColor ?: hue.live; else -> null }
        if (glow != null) {
            // softer than a pad's live field: the key's name has to stay readable over it
            drawRoundRect(glow.copy(alpha = 0.12f), cornerRadius = CornerRadius(8.dp.toPx()))
            drawPath(field, glow.copy(alpha = 0.32f))
            dottedOutline(glow, 8.dp)
        } else if (selected) {
            drawPath(field, Dot.White.copy(alpha = 0.22f))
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
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        GROUPS.forEachIndexed { gi, group ->
            if (gi > 0) Spacer(Modifier.height(6.dp))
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
                            record = { k.view == TopView.SAMPLER && state.mic.recording.value })
                        .navClickable(label = k.label) {
                            Info.show(k.label)
                            // pressed again on SAMPLE / SYNTH / DRUMS with two or more such tracks: the next one
                            val kind = viewKind(k.view)
                            if (k.view == TopView.VIZ && view == TopView.VIZ) state.exitViz()
                            else if (!(on && kind != null && state.nextTrackOf(kind))) state.selectTop(k.view)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        DotIcon(k.glyph, if (on) Dot.White else Dot.Mid, Modifier.size(20.dp))
                        Text(k.label, style = Dot.label(if (on) Dot.White else Dot.Mid), maxLines = 1, softWrap = false)
                        IdDots(hue, on)
                    }
                }
            }
        }
    }
}

/** A dot key with a label and a value in two tones ("KEY  C MINOR"). */
@Composable
private fun PairKey(label: String, value: String, modifier: Modifier = Modifier, navLabel: String = label, onClick: () -> Unit) {
    Row(modifier.heightIn(min = 44.dp).dotKeyFace().navClickable(label = navLabel, onClick = onClick).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (label.isNotEmpty()) Text(label, style = Dot.label(), maxLines = 1, softWrap = false)
        Text(value, style = Dot.name(), maxLines = 1, softWrap = false)
    }
}

/** An icon-only dot key, 44 × 44. */
@Composable
private fun IconKey(glyph: DotGlyph, navLabel: String, selected: Boolean, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).dotKeyFace(selected = selected).navClickable(label = navLabel, onLongClick = onLongClick, onClick = onClick),
        contentAlignment = Alignment.Center) {
        DotIcon(glyph, if (selected) Dot.White else Dot.Mid, Modifier.size(22.dp))
    }
}

/** The bar's 16 steps as dots: the playing one white, the beats brighter. */
@Composable
private fun StepDotsWhite(state: AppState, modifier: Modifier) {
    val g = state.groove
    Canvas(modifier) {
        state.telemetry.frame.longValue
        val pitch = size.width / 16f
        val now = if (g.playing.value) floor(g.loopTick / com.thorbox.app.groove.STEP_TICKS).toInt() % 16 else -1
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

/**
 * The top bar (44 dp), laid out like a DAW's control bar: BPM (drag sideways, double-tap to round) and the
 * key on the left; PLAY / STOP, bar.beat and the step dots in the centre; the master meter (long-press:
 * diagnostics), settings and help (long-press: the tour) on the right.
 */
@Composable
fun TopBar(state: AppState, modifier: Modifier = Modifier) {
    val g = state.groove
    val px = with(LocalDensity.current) { 60.dp.toPx() }
    BoxWithConstraints(modifier.fillMaxWidth().height(44.dp)) {
        val roomy = maxWidth >= 640.dp
        val narrow = maxWidth < 560.dp       // a single-screen layout: values without their labels, the transport as an icon
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DotValue(if (narrow) "" else "BPM", String.format(Locale.US, "%.1f", g.groove.value.bpm), Modifier.fillMaxHeight(), pxPerUnit = px, navStep = 0.2f,
                onReset = { g.nudgeBpm(Math.round(g.groove.value.bpm) - g.groove.value.bpm) }) { g.nudgeBpm(it) }
            PairKey(if (narrow) "" else "KEY", g.key().label().uppercase(), Modifier.fillMaxHeight(), navLabel = "KEY") { state.showKeySheet.value = true }
            Spacer(Modifier.weight(1f))
            // the transport, MPC-style: ▶ starts from bar 1 (white while running; again while playing jumps back to
            // bar 1), ■ stops (again: ALL SOUND OFF), ● arms
            // recording (red; it starts the transport too). White on every screen; ● is the one red thing.
            TransportKey(state, DotGlyph.PLAY, "PLAY", live = { g.playing.value }) { g.playFromTop() }      // playing: back to bar 1
            TransportKey(state, DotGlyph.STOP, "STOP") { g.stopButton() }                                  // twice: all sound off
            TransportKey(state, DotGlyph.REC, "REC", record = { g.recording.value }) { g.toggleRecord() }
            DotText(state, "64.4", Modifier.height(18.dp)) {
                val beat = if (g.playing.value) floor(g.loopTick / com.thorbox.model.PPQN).toInt() else 0   // the engine's clock runs while stopped
                "${beat / 4 + 1}.${beat % 4 + 1}"
            }
            if (roomy) StepDotsWhite(state, Modifier.width(84.dp).height(10.dp))
            Spacer(Modifier.weight(1f))
            if (roomy) DotMeterH(state, { g.meters[2 * com.thorbox.model.TRACK_COUNT] }, { g.meters[2 * com.thorbox.model.TRACK_COUNT + 1] }, 24,
                Modifier.height(10.dp).pointerInput(Unit) { detectTapGestures(onLongPress = { state.showDiagnostics.value = !state.showDiagnostics.value }) })
            // UNDO: the last change on any track (pattern, recorded notes, patch, kit, EQ); B on the controller does the same
            IconKey(DotGlyph.UNDO, "UNDO", false) { state.undoLast() }
            IconKey(DotGlyph.SET, "SETTINGS", state.showSettings.value) { Info.show("SETTINGS"); state.showSettings.value = !state.showSettings.value }
            IconKey(DotGlyph.HELP, "?", Info.enabled.value, onLongClick = { state.showWelcome.value = true }) {
                Info.enabled.value = !Info.enabled.value; if (!Info.enabled.value) Info.body.value = null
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
        .navClickable(label = navLabel, onClick = onClick), contentAlignment = Alignment.Center) {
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
    Deck.KEYS -> synthTrack.intValue; Deck.DRUMS -> drumTrack.intValue; Deck.STEP -> groove.seqTrack.intValue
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
                .navClickable(label = d.deck.name) {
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
                    IdDots(hue, on, dot = 3.dp)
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
        Text(name.uppercase(), style = Dot.label(Dot.White), maxLines = 1, softWrap = false)
        // what's selected can be a sample's file name: the one place a long name may be cut short
        Text(detail.uppercase(), style = Dot.label(), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        DotText(state, "64.4", Modifier.height(14.dp)) {
            val beat = if (g.playing.value) floor(g.loopTick / com.thorbox.model.PPQN).toInt() else 0   // the engine's clock runs while stopped
            "${beat / 4 + 1}.${beat % 4 + 1}"
        }
        Canvas(Modifier.width(64.dp).height(14.dp)) {
            state.telemetry.frame.longValue
            val playing = g.playing.value
            val beat = floor(g.loopTick / com.thorbox.model.PPQN).toInt() % 4
            val pitch = size.width / 4f
            for (b in 0 until 4) {
                val ctr = Offset((b + 0.5f) * pitch, size.height / 2f)
                val r = if (b == 0) size.height * 0.36f else size.height * 0.26f
                if (playing && b == beat) { drawCircle(Dot.White.copy(alpha = 0.3f), r * 1.8f, ctr); drawCircle(Dot.White, r, ctr) }
                else drawCircle(if (b == 0) Dot.Mid else Dot.Dim, r, ctr)
            }
        }
    }
}

/**
 * Changing screen or deck: the new content fades up from black in 140 ms. Both screens use it and change
 * on the same frame, so a screen key reads as one cut across the clamshell. The alpha comes from the clock
 * (time since the change), not from a stored value, so it always ends fully visible whatever order the
 * composition and the effect run in; the effect only asks for redraws until the fade is over.
 */
@Composable
fun Modifier.switchFade(key: Any): Modifier {
    val start = androidx.compose.runtime.remember { longArrayOf(0L) }          // when the key last changed (0: never)
    val prev = androidx.compose.runtime.remember { arrayOf<Any?>(key) }
    val tick = androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(0) }
    if (prev[0] != key) { prev[0] = key; start[0] = System.nanoTime() }
    androidx.compose.runtime.LaunchedEffect(key) {
        while (start[0] != 0L && System.nanoTime() - start[0] < 200_000_000L) androidx.compose.runtime.withFrameNanos { tick.intValue++ }
        tick.intValue++
    }
    return this.then(androidx.compose.ui.Modifier.graphicsLayer {
        tick.intValue
        val s0 = start[0]
        val f = if (s0 == 0L) 1f else ((System.nanoTime() - s0) / 140e6f).coerceIn(0f, 1f)
        this.alpha = 1f - (1f - f) * (1f - f)
    })
}
