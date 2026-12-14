// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
                if (state.singlePage.value == 0) TopScreen(state) else DeckScreen(state)
            }
            Box(Modifier.width(1.dp).fillMaxHeight().background(Tb.Line))
            PageRail(state, Modifier.width(56.dp).fillMaxHeight())
        }
        Scanlines()
    } else if (role == ScreenRole.SESSION) {
        Row(Modifier.fillMaxSize().background(Tb.Bg)) {
            Box(Modifier.weight(1.6f).fillMaxHeight()) { TopScreen(state) }
            Box(Modifier.width(1.dp).fillMaxHeight().background(Tb.Line))
            Box(Modifier.weight(1f).fillMaxHeight()) { DeckScreen(state) }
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
        Box(Modifier.fillMaxSize().reportsNavSize(screen)) { content() }
    }
}

/** Tells NAV how big screen [screen] is (it keeps the cursor on it). */
private fun Modifier.reportsNavSize(screen: Int): Modifier =
    this.onSizeChanged { com.thorbox.app.input.Nav.screenSize[screen] = androidx.compose.ui.geometry.Size(it.width.toFloat(), it.height.toFloat()) }

/**
 * PAGES (one screen): SHAPE and PLAY, the page you're on lit; SPLIT puts both side by side (LAYOUT in SET → LOOK).
 * The Thor's two screens, one at a time: SHAPE is the top screen, PLAY the deck.
 */
@Composable
private fun PageRail(state: AppState, modifier: Modifier) {
    Column(modifier.background(Tb.Panel).padding(vertical = 8.dp, horizontal = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((i, name) in listOf("SHAPE", "PLAY").withIndex()) {
            val on = state.singlePage.value == i
            HwButton(name, Modifier.fillMaxWidth().weight(1f), active = on, accent = if (i == 0) Tb.Key else Tb.Good, minHeight = 48.dp, fontSize = 11, hPad = 0.dp) {
                state.singlePage.value = i
            }
        }
        HwButton("SPLIT", Modifier.fillMaxWidth().height(44.dp), minHeight = 40.dp, fontSize = 10, hPad = 0.dp) {
            state.setSingleLayout("SPLIT"); Info.toast("SPLIT", "SHAPE and PLAY side by side. Back to pages: SET → LOOK → LAYOUT")
        }
    }
}
