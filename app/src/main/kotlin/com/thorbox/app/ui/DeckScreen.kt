// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import com.thorbox.app.ui.dots.deckHue
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.onSizeChanged
import com.thorbox.app.ui.dots.Dot
import com.thorbox.app.ui.dots.dottedOutline
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.AppState
import com.thorbox.model.Deck
import java.util.Locale
import androidx.compose.runtime.getValue
import com.thorbox.app.ui.dots.switchFade

/**
 * Bottom (3.92", near-square) Touch Deck for M1: deck tabs (only PADS is live), one giant pad,
 * and a pitch strip. In M2 the giant pad becomes the 4×4 grid in the same space.
 */
@Composable
fun DeckScreen(state: AppState) {
    if (state.stage.on.value) { com.thorbox.app.live.LiveDeck(state); return }
    val deck = state.deck.value
    // a phone's SPLIT gives the status line's height to the keys, unless the NAV cursor or a QUICK START hint needs it
    val statusLine = !LocalShortSplit.current || state.input.navMode.value || Coach.deck.value == deck
    AuroraBackground(state) {
    Box(Modifier.fillMaxSize()) {
    // The bottom strip (NAV_BAR tall) is always a status line now: the deck's track, what's selected and
    // the bar / beat. While the NAV cursor is on this screen its status draws over it, in the same place,
    // so the pads never move (it used to be an empty band kept free for the cursor).
    Column(Modifier.fillMaxSize().padding(start = 8.dp, top = 8.dp, end = 8.dp, bottom = if (statusLine) 0.dp else 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        com.thorbox.app.ui.dots.DeckTabsDots(state)
        androidx.compose.runtime.CompositionLocalProvider(com.thorbox.app.ui.dots.LocalHue provides state.deckHue(deck)) {
        // the deck fades in with the top screen (switchFade): one cut across both screens
        // A 16:9 deck panel (Retroid's Dual Screen Add-On, both screens wide): PADS and DRUMS keep the Thor's
        // proportions, centred, so the 4×4 stays near-square instead of 16 flat strips; KEYS, STEP and FX use the width.
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
        val squareDeck = deck == Deck.PADS || deck == Deck.DRUMS
        val cap = if (squareDeck && maxWidth > maxHeight * 1.35f) maxHeight * 1.35f else maxWidth
        Column(Modifier.align(Alignment.TopCenter).width(cap).fillMaxHeight().switchFade(deck, deck.ordinal, down = false), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        when (deck) {
            Deck.KEYS -> { KeysDeck(state, Modifier.weight(1f).fillMaxWidth()); if (!state.chords.layoutChords.value) RepeatStrip(state, Modifier.fillMaxWidth()) }
            Deck.DRUMS -> {
                DrumsDeck(state, Modifier.weight(1f).fillMaxWidth())
                // 16 LEVELS and REPEAT are for playing the pads; in STEP the grid is the selected drum's steps
                // in STEP, the bar pager: the pattern's length, and the bars past the first 16 steps
                // (16 LEVELS lives in the deck's EDIT window in PLAY mode)
                if (!state.drumStepMode.value) {
                    RepeatStrip(state, Modifier.fillMaxWidth(), dots = true)
                } else BarNav(state, state.drums.track, 16, Modifier.fillMaxWidth(), height = 44.dp, dots = com.thorbox.app.ui.dots.Hue.FIRE)
            }
            Deck.STEP -> StepDeck(state, Modifier.weight(1f).fillMaxWidth())
            Deck.FX -> FxDeck(state, Modifier.weight(1f).fillMaxWidth())
            else -> {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    PadsTalk(state)                    // the pads' names, under the canvas: it still gets every touch first
                    Pad16Deck(state, Modifier.fillMaxSize())
                    EmptyPadsHint(state, Modifier.align(Alignment.Center))      // no blank grid: the ways to a sample
                }
                PadActionsStrip(state, Modifier.fillMaxWidth()); RepeatStrip(state, Modifier.fillMaxWidth())
            }
        }
        }
        }
        }
        if (statusLine) DeckStatus(state, deck, Modifier.fillMaxWidth())
    }
    NavBadge(state, 1)
    }
    }
    // a QUICK START hint sits in the status line for a while (Coach), then the line goes back to normal
    val coached = Coach.deck.value
    androidx.compose.runtime.LaunchedEffect(coached, Coach.text.value) { if (coached != null) { kotlinx.coroutines.delay(Coach.MS); Coach.clear() } }
}

/** PADS with nothing loaded: a small card over the empty grid with the three quickest ways to a sound. */
@Composable
private fun EmptyPadsHint(state: AppState, modifier: Modifier) {
    val loaded by state.sample.collectAsState()
    val loading by state.loadingName.collectAsState()
    if (loaded != null || loading != null) return
    Column(modifier.padding(12.dp).clip(RoundedCornerShape(12.dp)).background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.92f))
        .drawBehind { dottedOutline(Dot.Dim, 12.dp) }.padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("NO SAMPLE ON THESE PADS", style = Dot.label(Dot.White), maxLines = 1)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            HwButton("DEMO", minHeight = 44.dp, fontSize = 13, hPad = 8.dp) { state.loadDemo() }
            HwButton("VOX", minHeight = 44.dp, fontSize = 13, hPad = 8.dp) { state.loadVox(com.thorbox.app.sampler.VoxKits.all.first()) }
            HwButton("MIC", minHeight = 44.dp, fontSize = 13, hPad = 8.dp) { state.openMic() }
        }
    }
}

/**
 * The deck's status line (bottom strip): the track this deck plays with its identity dots, what's
 * selected on it, and the bar · beat with four beat lights. Same geometry as the NAV status, which covers it while
 * the cursor is on this screen.
 */
@Composable
private fun DeckStatus(state: AppState, deck: Deck, modifier: Modifier = Modifier) {
    val t = when (deck) {
        Deck.KEYS -> if (state.sampleKeys.on) state.sampleKeys.track.intValue else state.synthTrack.intValue
        Deck.DRUMS -> state.drumTrack.intValue
        Deck.STEP -> state.groove.seqTrack.intValue
        Deck.FX -> -1
        else -> state.samplerTrack.intValue
    }
    val tr = state.tracks.value.getOrNull(t)
    val loaded by state.sample.collectAsState()                     // the sampler track's sample (state, so this updates)
    val detail = when (deck) {
        Deck.PADS -> {
            val sm = state.sampler
            val sel = sm.selected.intValue
            val pad = sm.pads.value[sel]
            val name = loaded?.name
            if (name == null) "no sample yet · DEMO, VOX or MIC"
            else buildString {
                append(name); append(" · PAD ").append(sel + 1).append(' ')
                append(when (pad.mode) { com.thorbox.model.PlayMode.ONE_SHOT -> "ONE SHOT"; com.thorbox.model.PlayMode.GATE -> "NOTE ON"; com.thorbox.model.PlayMode.LOOP -> "LOOP" })
                append(if (sm.chokeAll.value) " · 1 AT A TIME" else " · LAYERED")
                if (sm.transpose.intValue != 0) append(String.format(Locale.US, " · ALL %+d st", sm.transpose.intValue))
            }
        }
        Deck.KEYS -> (if (state.sampleKeys.on) "PAD ${state.sampler.keysPad.intValue + 1} · " else "") + "${state.lockKey().label()} · OCT ${String.format(Locale.US, "%+d", state.keyOctave.intValue)}${if (state.chordMode.value) " · CHORDS" else ""}"
        Deck.DRUMS -> state.drums.kit.value.name
        Deck.STEP -> "step editor"
        Deck.FX -> {
            // live: worked out every frame, but only redrawn when the words change
            val line by remember { androidx.compose.runtime.derivedStateOf { state.telemetry.frame.longValue.let { fxStatusLine(state) } } }
            line
        }
        else -> ""
    }
    // QUICK START's TRY keys leave a "do this" here for a few seconds (Coach)
    val coached = Coach.deck.value == deck
    val line = if (coached) Coach.text.value else detail
    // what a key just did, or does, shows here for a moment instead of over the screen's controls (Info)
    val me = remember { Any() }
    androidx.compose.runtime.DisposableEffect(me) { onDispose { Info.deckGone(me) } }
    val density = androidx.compose.ui.platform.LocalDensity.current
    Box(modifier.height(NAV_BAR).onSizeChanged { size ->
        with(density) {
            val across = ((size.width - 12.dp.toPx()) / 7.2f.sp.toPx()).toInt().coerceAtLeast(0)           // 12 sp Doto: every letter is 7.2 wide
            // two lines, less what a word moved whole to the second leaves empty; with big text only one fits the strip
            Info.deckShows(me, if (28.sp.toPx() <= NAV_BAR.toPx()) (2 * across - 12).coerceAtLeast(across) else across)
        }
    }) {
        if (Info.onDeck) NoticeLine(Modifier.fillMaxWidth())
        // (a hint takes the name's room too: on half a screen the two don't fit side by side)
        else com.thorbox.app.ui.dots.DeckStatusDots(state, if (coached) "" else tr?.name ?: "FX", line, state.deckHue(deck), Modifier.fillMaxWidth().height(NAV_BAR))
    }
}

