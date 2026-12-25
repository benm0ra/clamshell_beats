// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.input

import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription

/*
 * What TalkBack can do with the drawn controls (docs/DESIGN.md, "Names for TalkBack"). [navTarget] uses these, so every
 * pad, key, grid, knob and fader the NAV cursor reaches has them. Semantics only: nothing here takes a touch or draws,
 * and nothing here may read a value that changes every frame (telemetry, the playhead, a meter): a semantics block that
 * does is worked out again at the display's rate. For those there is [talkAsk], which answers when it's asked.
 */

/** TalkBack's double-tap on something you hold: down, then up a moment later, so a pad or a key is heard. One at a time. */
internal object TalkTap {
    private const val TAP_MS = 150L                 // well under the 250 ms that RPT counts as a tap, on a busy phone too
    private val handler by lazy { Handler(Looper.getMainLooper()) }
    private var up: (() -> Unit)? = null
    private val late = Runnable { letGo() }

    fun letGo() { handler.removeCallbacks(late); val u = up; up = null; u?.invoke() }
    fun tap(down: () -> Unit, release: () -> Unit) {
        letGo()
        down()
        up = release
        handler.postDelayed(late, TAP_MS)
    }
}

/** A key you hold: double-tap plays it for a moment, and Hold / Let go keep it down. */
internal fun SemanticsPropertyReceiver.talkHold(held: MutableState<Boolean>, down: () -> Unit, up: () -> Unit) {
    fun letGo() { held.value = false; up() }
    role = Role.Button
    onClick { if (held.value) letGo() else TalkTap.tap(down, up); true }
    customActions = listOf(CustomAccessibilityAction(if (held.value) "Let go" else "Hold") {
        if (held.value) letGo() else { TalkTap.letGo(); held.value = true; down() }
        true
    })
}

/**
 * A knob or a fader: TalkBack's slider, a twentieth of its travel at a time, with a finer step and Reset as actions.
 * [at] is where it sits, 0..1; null when only its words are known, and then it can always go both ways.
 */
internal fun SemanticsPropertyReceiver.talkSlide(at: Float?, reset: (() -> Unit)?, turn: (Float) -> Unit) {
    val now = at?.takeIf { !it.isNaN() }?.coerceIn(0f, 1f) ?: 0.5f
    progressBarRangeInfo = ProgressBarRangeInfo(now, 0f..1f)
    setProgress { to -> turn(to - now); true }
    customActions = listOfNotNull(
        CustomAccessibilityAction("A little more") { turn(Nav.FINE); true },
        CustomAccessibilityAction("A little less") { turn(-Nav.FINE); true },
        if (reset != null) CustomAccessibilityAction("Reset") { reset(); true } else null)
}

/**
 * A drawn grid as one control: it says the cell you're on, double-tap does what A does to it, and the actions move to
 * another cell. [live] is the grid as it is when the action runs; [g] the one these words were made from.
 */
internal fun SemanticsPropertyReceiver.talkGrid(g: NavGrid, live: () -> NavGrid?) {
    fun act(name: String, f: (NavGrid) -> Unit) = CustomAccessibilityAction(name) { live()?.let(f); true }
    onClick(label = g.verb.substringBefore(" ·")) {
        live()?.let { n -> val c = n.get(); TalkTap.tap({ n.down(c) }, { n.up?.invoke(c) }) }
        true
    }
    customActions = buildList {
        if (g.cols > 1) { add(act("Next") { it.walk(1, 0) }); add(act("Previous") { it.walk(-1, 0) }) }
        if (g.rows > 1) { add(act("Row down") { it.walk(0, 1) }); add(act("Row up") { it.walk(0, -1) }) }
        if (g.vertical != null) { add(act("More") { it.vertical?.invoke(it.get(), 1) }); add(act("Less") { it.vertical?.invoke(it.get(), -1) }) }
        if (g.alt != null) add(act(g.altVerb) { it.alt?.invoke(it.get()) })
    }
}

/** What TalkBack says about the cell the grid is on. Words must never crash a screen, so a cell that has just gone says nothing. */
internal fun NavGrid.said(): String = runCatching { val c = get(); (says ?: describe)(c) }.getOrDefault("")

private fun NavGrid.walk(right: Int, down: Int) {
    val c = get()
    val n = (c / cols + down).coerceIn(0, rows - 1) * cols + (c % cols + right).coerceIn(0, cols - 1)
    if (n != c) set(n)
}

/** A held key the NAV cursor doesn't know: its name and state, and the same double-tap, Hold and Let go. */
fun Modifier.talkPress(label: String, state: String? = null, onHold: (Boolean) -> Unit): Modifier = composed {
    val cb by rememberUpdatedState(onHold)
    val held = remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { if (held.value) { held.value = false; cb(false) } } }
    semantics(mergeDescendants = true) {
        contentDescription = label
        if (state != null) stateDescription = state
        talkHold(held, { cb(true) }, { cb(false) })
    }
}

/** A drawn readout that changes too often to follow (the position, a level, a countdown): it has a name, and says [words] when asked. */
fun Modifier.talkAsk(name: String, words: () -> String): Modifier = composed {
    val view = LocalView.current
    val now by rememberUpdatedState(words)
    semantics(mergeDescendants = true) {
        contentDescription = name
        onClick(label = "hear it") { view.announceForAccessibility(now()); true }
    }
}

/**
 * Names for a drawn field of equal cells, row by row from the top left. It takes no touches, so put it BEFORE the canvas
 * in the same Box: the canvas stays on top and is hit first, exactly as without it.
 */
@Composable
fun TalkCells(cols: Int, rows: Int, cell: SemanticsPropertyReceiver.(Int) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        for (r in 0 until rows) Row(Modifier.weight(1f).fillMaxWidth()) {
            for (c in 0 until cols) Box(Modifier.weight(1f).fillMaxHeight().semantics(mergeDescendants = true) { cell(r * cols + c) })
        }
    }
}
