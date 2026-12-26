// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.AppState
import com.thorbox.app.FirstRun
import com.thorbox.app.TopView
import com.thorbox.app.input.Nav
import com.thorbox.app.ui.dots.Dot
import com.thorbox.engine.NativeEngine
import com.thorbox.model.Deck
import com.thorbox.model.ProjectTemplates

/**
 * QUICK START: the first launch's card over the demo song (FirstRun has the words and the rules).
 * Page 0 plays the song, starts a beat of your own (MAKE A BEAT) and offers four one-tap ways to the fun parts; pages 1..3 are a short tour.
 * SKIP, B, MAKE A BEAT or any TRY key closes it for good; hold ? or SET → CONTROLS → QUICK START to see it again.
 * Every key is a HwButton, so the NAV cursor (the D-pad) reaches all of it.
 */
@Composable
fun Welcome(state: AppState, modifier: Modifier = Modifier) {
    val page = state.welcomePage.intValue.coerceIn(0, FirstRun.LAST)
    val phone = androidx.compose.ui.platform.LocalConfiguration.current.smallestScreenWidthDp < 600
    val setup = FirstRun.setup(state.twoScreens.value, state.singleLayout.value, phone)
    val swapped = state.swapScreens.value
    // the buttons drive it even if they start in PLAY: the cursor comes on for the card and goes off after
    // (quietly, so the hint a TRY key leaves isn't covered by a "PLAY" toast)
    DisposableEffect(Unit) {
        val was = Nav.on.value
        if (!was) state.input.setNav(true)
        onDispose { if (!was && Nav.on.value) { Nav.reset(); Nav.on.value = false } }
    }
    BoxWithConstraints(modifier.padding(10.dp).widthIn(max = 680.dp).fillMaxWidth()) {
        val wide = maxWidth >= 560.dp
        Column(Modifier.fillMaxWidth().sheet { state.finishWelcome() }.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (page == 0) "CLAMSHELL BEATS · QUICK START" else "CLAMSHELL BEATS · TOUR", style = Dot.label(Dot.Low),
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                PageDots(page)
            }
            if (page == 0) QuickStart(state, setup, swapped, wide, phone)
            else TourCard(FirstRun.TOUR[page - 1], last = page == FirstRun.LAST)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                HwButton(if (page == 0) "SKIP" else "CLOSE", minHeight = 48.dp, fontSize = 13) { state.finishWelcome() }
                Spacer(Modifier.weight(1f))
                if (page > 0) HwButton("BACK", minHeight = 48.dp, fontSize = 13) { state.welcomePage.intValue = FirstRun.back(page) }
                HwButton(FirstRun.forwardLabel(page), Modifier.widthIn(min = 96.dp), minHeight = 48.dp, fontSize = 13) {
                    if (page == FirstRun.LAST) state.finishWelcome() else state.welcomePage.intValue = FirstRun.next(page)
                }
            }
        }
    }
}

private val bodyStyle get() = Type.body.copy(fontSize = 14.sp, lineHeight = 19.sp, color = Dot.White)
private val hintStyle get() = Type.body.copy(fontSize = 13.sp, lineHeight = 17.sp, color = Dot.Mid)

@Composable
private fun QuickStart(state: AppState, setup: FirstRun.Setup, swapped: Boolean, wide: Boolean, phone: Boolean) {
    val g = state.groove
    val name = state.projects.currentName.value
    val demo = name.equals(com.thorbox.model.DemoSong.NAME, ignoreCase = true)
    val (title, sub) = FirstRun.headline(name, com.thorbox.model.DemoSong.NAME)
    val playing = g.playing.value
    // light means sound: the key is lit while the song plays
    @Composable fun PlayKey(m: Modifier) = HwButton(
        if (playing) (if (demo) "STOP THE DEMO" else "STOP") else (if (demo) "PLAY THE DEMO" else "PLAY"),
        m, active = playing, minHeight = 52.dp, fontSize = 15, hPad = 4.dp) { g.togglePlay() }
    // hear ours, or make yours: the same size, side by side
    @Composable fun Start() = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        PlayKey(Modifier.weight(1f))
        HwButton(FirstRun.BEAT, Modifier.weight(1f), minHeight = 52.dp, fontSize = 15, hPad = 4.dp) { makeBeat(state, phone) }
    }
    @Composable fun TryKey(t: FirstRun.Try, m: Modifier) =
        HwButton(t.label, m, minHeight = 48.dp, fontSize = 13, hPad = 4.dp) { tryFirst(state, t, phone) }

    if (wide) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1.1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = Dot.name(Dot.White, 18.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, style = bodyStyle, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Start()
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("TRY ONE", style = Dot.label())
            for (pair in FirstRun.Try.entries.chunked(2)) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (t in pair) TryKey(t, Modifier.weight(1f))
            }
        }
    } else {
        Text(title, style = Dot.name(Dot.White, 17.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(sub, style = bodyStyle, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Start()
        Text("TRY ONE", style = Dot.label())
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (t in FirstRun.Try.entries) TryKey(t, Modifier.weight(1f))
        }
    }
    Text(FirstRun.screensLine(setup, swapped), style = hintStyle, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun TourCard(c: FirstRun.Card, last: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(c.title, style = Dot.name(Dot.White, 18.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        c.lines.forEachIndexed { n, l ->
            Row(verticalAlignment = Alignment.Top) {
                Text("${n + 1}", style = Dot.name(Dot.Mid, 14.sp), modifier = Modifier.width(22.dp))
                Text(l, style = bodyStyle, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (last) Text(FirstRun.AGAIN, style = hintStyle, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Where you are in the card: a dot per page, the current one lit. */
@Composable
private fun PageDots(page: Int) {
    Canvas(Modifier.size(width = (12 * FirstRun.PAGES).dp, height = 10.dp)) {
        val pitch = size.width / FirstRun.PAGES
        for (k in 0 until FirstRun.PAGES) {
            val c = androidx.compose.ui.geometry.Offset((k + 0.5f) * pitch, size.height / 2f)
            drawCircle(if (k == page) Dot.White else Dot.Dim, if (k == page) 3.5.dp.toPx() else 2.5.dp.toPx(), c)
        }
    }
}

/**
 * One of QUICK START's TRY keys: the music starts, the deck that does it opens (the PLAY page on a phone),
 * the card closes, and a hint goes in the info strip and, for a while, in the deck's status line ([Coach]).
 */
fun tryFirst(state: AppState, t: FirstRun.Try, phone: Boolean) {
    val g = state.groove
    val setup = FirstRun.setup(state.twoScreens.value, state.singleLayout.value, phone)
    if (!g.playing.value) g.togglePlay()
    val deck = when (t) {
        FirstRun.Try.PADS -> { g.scratchMode.value = false; state.selectDeck(Deck.PADS); Deck.PADS }
        FirstRun.Try.CHORDS -> { g.scratchMode.value = false; state.selectDeck(Deck.KEYS); state.chords.layoutChords.value = true; Deck.KEYS }
        FirstRun.Try.SCRATCH -> {
            state.selectDeck(Deck.FX); g.fxXyMode.value = false
            g.scratchOnTop.value = true; g.scratchMode.value = true
            Deck.FX
        }
        FirstRun.Try.FX_XY -> {
            state.selectDeck(Deck.FX); g.scratchMode.value = false
            // XY moves every latched effect: latch a filter and an echo so there's something to move
            for (id in intArrayOf(NativeEngine.Fx.FILTER, NativeEngine.Fx.ECHO))
                if (g.fxLatched.intValue and (1 shl id) == 0) g.toggleLatch(id, 0.5f, 0.5f)
            g.fxXyMode.value = true
            Deck.FX
        }
    }
    if (setup == FirstRun.Setup.PAGES) state.singlePage.value = 1
    state.finishWelcome()
    Coach.show(deck, t.coach)
    Info.toast(t.label, FirstRun.tryHint(t, FirstRun.deckPlace(setup, state.swapScreens.value)))
}

/**
 * MAKE A BEAT: the Boom bap template as a new project (what was open is saved first, as NEW does), DRUMS on both screens with the
 * pads ready to play, and how to record in the status line. If the open project can't be saved nothing moves: PROJECTS asks.
 */
fun makeBeat(state: AppState, phone: Boolean) {
    state.finishWelcome()
    state.projects.newFrom(ProjectTemplates.all.first { it.name == "BOOM BAP" }) {
        val setup = FirstRun.setup(state.twoScreens.value, state.singleLayout.value, phone)
        state.groove.scratchMode.value = false; state.groove.fxXyMode.value = false
        state.setDrumStepMode(false)
        state.selectTop(TopView.DRUM); state.selectDeck(Deck.DRUMS)
        if (setup == FirstRun.Setup.PAGES) state.singlePage.value = 1
        Coach.show(Deck.DRUMS, FirstRun.beatCoach(setup))
        Info.toast(FirstRun.BEAT, FirstRun.beatHint(setup, state.swapScreens.value))
    }
}

/** A short "do this" for a deck, shown in its status line for [MS] after a TRY key (DeckScreen). */
object Coach {
    val deck = mutableStateOf<Deck?>(null)
    val text = mutableStateOf("")
    fun show(d: Deck, t: String) { text.value = t; deck.value = d }
    fun clear() { deck.value = null }
    const val MS = 12_000L
}
