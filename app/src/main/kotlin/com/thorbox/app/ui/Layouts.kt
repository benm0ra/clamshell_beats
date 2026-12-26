// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import com.thorbox.app.AppState
import com.thorbox.app.ScreenRole

/** What a screen shows, by role (Session = wide top panel, Deck = near-square bottom panel). */
@Composable
fun RoleContent(role: ScreenRole, state: AppState) = NavWindow(state, intArrayOf(role.ordinal)) {
    Box(Modifier.fillMaxSize().background(Tb.Void)) {
        when (role) {
            ScreenRole.SESSION -> TopScreen(state)
            ScreenRole.DECK -> DeckScreen(state)
        }
        Scanlines()
        if (state.exporter.active.value) ExportProgress(state, compact = role == ScreenRole.DECK)
    }
}

/** No second panel available (lid half-closed, display off, emulator): squeeze both onto one. */
@Composable
fun SingleScreenContent(role: ScreenRole, state: AppState) = NavWindow(state, intArrayOf(0, 1)) {
    Box(Modifier.fillMaxSize()) {
    val phone = androidx.compose.ui.platform.LocalConfiguration.current.smallestScreenWidthDp < 600
    val pages = when (state.singleLayout.value) { "PAGES" -> true; "SPLIT" -> false; else -> phone }
    if (pages) {
        // a phone: SHAPE and PLAY a full screen each (both were drawn for landscape: the top screen is 16:9,
        // and the deck keeps its pads square on a wide panel), switched from the rail
        Row(Modifier.fillMaxSize().background(Tb.Bg)) {
            Box(Modifier.weight(1f).fillMaxHeight()) {
                if (state.singlePage.value == 0) TopScreen(state, barOutside = true) else DeckScreen(state)
            }
            Box(Modifier.width(1.dp).fillMaxHeight().background(Tb.Line))
            PageRail(state, Modifier.width(56.dp).fillMaxHeight())
        }
        Scanlines()
    } else if (role == ScreenRole.SESSION) {
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().background(Tb.Bg)) {
        // a phone is as wide as the Thor's top screen but much shorter: the shares follow, and the screens use their short layouts
        // (measured with the density in use now: this activity isn't recreated when the display size changes, and maxHeight alone
        // keeps its old value while the pixels stay the same)
        val density = androidx.compose.ui.platform.LocalDensity.current
        val short = SplitFit.short(constraints.maxHeight / density.density)
        val deckW = SplitFit.deck(constraints.maxWidth / density.density, state.stage.on.value).dp
        androidx.compose.runtime.CompositionLocalProvider(LocalShortSplit provides short) {
        Row(Modifier.fillMaxSize()) {
            // the track bar stands between the two panes and serves both
            val bar = com.thorbox.app.Flow.showsTrackBar(state.topView.value) && !state.stage.on.value        // LIVE's own keys are the tracks
            Box((if (short) Modifier.weight(1f) else Modifier.weight(1.65f)).fillMaxHeight()) { TopScreen(state, barOutside = true) }
            if (bar) TrackBar(state, Modifier.width(40.dp).fillMaxHeight().padding(vertical = 6.dp))
            else Box(Modifier.width(1.dp).fillMaxHeight().background(Tb.Line))
            Box((if (short) Modifier.width(deckW) else Modifier.weight(1f)).fillMaxHeight()) { DeckScreen(state) }
        }
        }
        }
        Scanlines()
    } else {
        Column(Modifier.fillMaxSize().background(Tb.Bg)) {
            Box(Modifier.weight(1f).fillMaxWidth()) { TopScreen(state) }
            Box(Modifier.weight(1f).fillMaxWidth()) { DeckScreen(state) }
        }
        Scanlines()
    }
    if (state.exporter.active.value) ExportProgress(state)
}
}

/**
 * Tells every control inside which screen it's on (for the NAV cursor) and records the window's
 * size, so the cursor can hop between the two panels at their facing edges.
 */
@Composable
private fun NavWindow(state: AppState, roles: IntArray, content: @Composable () -> Unit) {
    val screen = roles.first()
    androidx.compose.runtime.CompositionLocalProvider(com.thorbox.app.input.LocalNavScreen provides screen) {
        // a phone's camera cutout sits at one end in landscape: nothing goes under it. Padded inside the measured box,
        // because the cursor compares controls' places in the window with the whole window's size.
        Box(Modifier.fillMaxSize().background(Tb.Void).reportsNavSize(screen).displayCutoutPadding()) { content() }
    }
}

/** Tells NAV how big screen [screen] is (it keeps the cursor on it). */
private fun Modifier.reportsNavSize(screen: Int): Modifier =
    this.onSizeChanged { com.thorbox.app.input.Nav.screenSize[screen] = androidx.compose.ui.geometry.Size(it.width.toFloat(), it.height.toFloat()) }

/**
 * PAGES (one screen): SHAPE and PLAY, the page you're on lit, then the track bar, in reach on both pages. SHAPE is the
 * Thor's top screen, PLAY the deck. Both side by side is SET → LOOK → LAYOUT → SPLIT.
 */
@Composable
private fun PageRail(state: AppState, modifier: Modifier) {
    Column(modifier.background(Tb.Panel).padding(vertical = 4.dp, horizontal = 3.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for ((i, name) in listOf("SHAPE", "PLAY").withIndex()) {
            val on = state.singlePage.value == i
            HwButton(name, Modifier.fillMaxWidth().height(44.dp), active = on, accent = if (i == 0) Tb.Key else Tb.Good, minHeight = 44.dp, fontSize = 11, hPad = 0.dp) {
                state.singlePage.value = i
            }
        }
        if (!state.stage.on.value) TrackBar(state, Modifier.fillMaxWidth().weight(1f), playPage = state.singlePage.value == 1)
    }
}
