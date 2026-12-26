// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.input

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.max

/**
 * NAV cursor: every tappable control on both screens is reachable with the Thor's buttons.
 *
 * It doesn't use Android focus at all. Android gives key input to one window at a time (the screen
 * you touched last), and Compose focus doesn't move in a window that doesn't have it, which is why
 * the old cursor couldn't reach the top screen. Instead, every control registers itself here with
 * its screen and on-screen rectangle, and the cursor moves by geometry: D-pad right picks the
 * nearest control to the right, and so on. Off the top edge of the bottom screen, it jumps up to
 * the top screen (and back down), the way the two panels sit on the Thor.
 *
 * All of this runs on the main thread (composition, layout and key events).
 */
class NavTarget internal constructor(val id: Int) {
    var screen = 0
    var bounds = Rect.Zero
    var enabled = true
    var label: String? = null
    /** A: press (fires on the button going down, so it's as quick as a tap). */
    var action: (() -> Unit)? = null
    /** Turned by the right stick, or by the D-pad once grabbed with A. */
    var adjust: ((Float) -> Unit)? = null
    /** X while grabbed: back to the default (a double-tap on screen does the same). */
    var reset: (() -> Unit)? = null
    /** Called when A comes back up, for controls you hold (pads, keys, momentary buttons). */
    var release: (() -> Unit)? = null
    /** A held [Nav.LONG_MS]: the long-press action (then the short press doesn't fire). */
    var longAction: (() -> Unit)? = null
    /** An area with its own cells (pads, keys, FX tiles, steps): A enters it, then the D-pad walks the cells. */
    var grid: NavGrid? = null
    /** Ring shape: corner radius in dp, or [ROUND] for a knob. */
    var corner = 8f
    /** Kept down by TalkBack's Hold action. */
    internal val talkHeld = mutableStateOf(false)

    companion object { const val ROUND = -1f }
}

/**
 * The inside of a grid target. Cells are numbered row by row from the top-left; each grid maps
 * that onto its own order (MPC pads count from the bottom-left). The grid draws its own cursor
 * (the selected pad, the FX outline …) from [get].
 */
class NavGrid(
    val cols: Int,
    val rows: Int,
    val get: () -> Int,
    val set: (Int) -> Unit,
    /** A down on a cell. */
    val down: (Int) -> Unit,
    /** A up (for cells you hold: pads, keys, FX punch-ins). */
    val up: ((Int) -> Unit)? = null,
    /** X on a cell (latch an effect, …). */
    val alt: ((Int) -> Unit)? = null,
    /** What the status line says about a cell. */
    val describe: (Int) -> String = { "${it + 1}" },
    /** What A does in this grid, for the status line. */
    val verb: String = "play",
    /** Lets the grid know it's the one entered ([Nav.enteredTag]), to draw its cell cursor. */
    val tag: String = "",
    /** What X does, for the status line. */
    val altVerb: String = "latch",
    /** Moving with A held slides the held cell along (pads, keys, FX), like a finger. False: moving lets go. */
    val slide: Boolean = true,
    /** ▲▼ on a one-row grid (lanes): edit the cell's value instead of moving (+1 up, −1 down). */
    val vertical: ((cell: Int, dir: Int) -> Unit)? = null,
    /** What TalkBack says about a cell, when the drawing shows more than [describe] does (on or off, how loud). */
    val says: ((Int) -> String)? = null,
)

/** A sheet / dialog: while one is open on a screen, the cursor stays inside it, and B closes it. */
class NavModal internal constructor(val id: Int) {
    var screen = 0
    var bounds = Rect.Zero
    var onClose: (() -> Unit)? = null
}

enum class NavDir { UP, DOWN, LEFT, RIGHT }

object Nav {
    private var nextId = 1
    private val targets = LinkedHashMap<Int, NavTarget>()
    private val modals = LinkedHashMap<Int, NavModal>()      // insertion order = stacking order
    /** Window size per screen (0 = top, 1 = bottom), for the on-screen check and screen hops. */
    val screenSize = arrayOf(Size.Zero, Size.Zero)

    val on = mutableStateOf(false)
    /** Id of the control under the cursor (0 = none). */
    val current = mutableIntStateOf(0)
    /** Screen the cursor is on. */
    val screen = mutableIntStateOf(0)
    private var lastCenter = Offset.Zero
    /** Id of the knob / slider grabbed with A (0 = none): the D-pad turns it until A or B lets go. */
    val grabbed = mutableIntStateOf(0)
    /** Id of the grid entered with A (0 = none): the D-pad walks its cells until B. */
    val entered = mutableIntStateOf(0)
    /** Bumped when the status line should re-read (cell moved, value turned). */
    val tick = mutableIntStateOf(0)

    internal fun newId() = nextId++
    internal fun add(t: NavTarget) { targets[t.id] = t }
    internal fun remove(t: NavTarget) {
        targets.remove(t.id)
        if (current.intValue == t.id) {
            // The control went away (view switched, sheet closed): land on whatever is now nearest.
            current.intValue = 0
            android.os.Handler(android.os.Looper.getMainLooper()).post { if (on.value && current.intValue == 0) land(screen.intValue, lastCenter) }
        }
    }
    internal fun addModal(m: NavModal) {
        modals[m.id] = m
        // a sheet opened: once it's laid out, move the cursor into it (the control behind can't be used now)
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            if (on.value && modals.containsKey(m.id) && cur() == null) land(m.screen, m.bounds.center)
        }, 120)
    }
    internal fun removeModal(m: NavModal) {
        modals.remove(m.id)
        android.os.Handler(android.os.Looper.getMainLooper()).post { if (on.value && cur() == null) land(screen.intValue, lastCenter) }
    }

    private fun topModal(s: Int) = modals.values.lastOrNull { it.screen == s && it.bounds.width > 1f }

    private fun eligible(t: NavTarget): Boolean {
        if (!t.enabled || t.bounds.width < 2f || t.bounds.height < 2f) return false
        if (t.action == null && t.adjust == null && t.grid == null && t.longAction == null) return false
        val sz = screenSize[t.screen]
        val c = t.bounds.center
        if (sz.width > 0f && (c.x < 0f || c.y < 0f || c.x > sz.width || c.y > sz.height)) return false
        val m = topModal(t.screen)
        return m == null || m.bounds.contains(c)
    }

    private fun candidates(s: Int) = targets.values.filter { it.screen == s && eligible(it) }
    private fun hasScreen(s: Int) = targets.values.any { it.screen == s && eligible(it) }

    fun cur(): NavTarget? = targets[current.intValue]?.takeIf { eligible(it) }

    private fun select(t: NavTarget) {
        if (current.intValue != t.id) { grabbed.intValue = 0; entered.intValue = 0; cancelLong() }
        current.intValue = t.id; screen.intValue = t.screen; lastCenter = t.bounds.center
        tick.intValue++
    }

    /** The status line while NAV is on: what's under the cursor and what A does to it. */
    fun status(): Pair<String, String>? {
        val t = cur() ?: return null
        val name = t.label ?: "control"
        val g = t.grid
        return when {
            g != null && entered.intValue == t.id ->
                "$name · ${g.describe(g.get())}" to "${if (g.vertical != null) "◀▶ step · ▲▼ value" else "D-pad move"} · A ${g.verb}${if (g.alt != null) " · X ${g.altVerb}" else ""} · B out"
            g != null -> name to "A enter · then the D-pad picks"
            grabbed.intValue == t.id -> "$name ◆" to "◀▶ fine · ▲▼ coarse${if (t.reset != null) " · X reset" else ""} · A/B let go"
            t.adjust != null && t.action == null -> name to "A grab · R-stick turn"
            t.longAction != null -> name to "A press · hold for more"
            t.release != null -> name to "A hold to play"
            else -> name to "A press"
        }
    }

    /** Put the cursor on screen [s], on the control nearest [near] (default: top-left). */
    fun land(s: Int, near: Offset = Offset.Zero): Boolean {
        val target = if (hasScreen(s)) s else if (hasScreen(1 - s)) 1 - s else return false
        val best = candidates(target).minByOrNull { (it.bounds.center - near).getDistanceSquared() } ?: return false
        select(best)
        return true
    }

    /** Move the cursor one control in [dir]; hops between the screens at their facing edges. */
    fun move(dir: NavDir): Boolean {
        val c = cur() ?: return land(screen.intValue, lastCenter)
        val f = c.bounds
        var best: NavTarget? = null
        var bestScore = Float.MAX_VALUE
        for (t in candidates(c.screen)) {
            if (t === c) continue
            val b = t.bounds
            // gap along the direction (must be ahead of us), and how far off-axis it sits
            val (ahead, gap, off) = when (dir) {
                NavDir.RIGHT -> Triple(b.center.x > f.center.x + 1f, max(0f, b.left - f.right), axisGap(f.top, f.bottom, b.top, b.bottom))
                NavDir.LEFT -> Triple(b.center.x < f.center.x - 1f, max(0f, f.left - b.right), axisGap(f.top, f.bottom, b.top, b.bottom))
                NavDir.DOWN -> Triple(b.center.y > f.center.y + 1f, max(0f, b.top - f.bottom), axisGap(f.left, f.right, b.left, b.right))
                NavDir.UP -> Triple(b.center.y < f.center.y - 1f, max(0f, f.top - b.bottom), axisGap(f.left, f.right, b.left, b.right))
            }
            if (!ahead) continue
            val centreOff = if (dir == NavDir.LEFT || dir == NavDir.RIGHT) abs(b.center.y - f.center.y) else abs(b.center.x - f.center.x)
            val score = gap + off * 3f + centreOff * 0.15f
            if (score < bestScore) { bestScore = score; best = t }
        }
        best?.let { select(it); return true }
        // Off the facing edges: bottom screen ↑ → top screen, top screen ↓ → bottom screen.
        val other = when {
            dir == NavDir.UP && c.screen == 1 -> 0
            dir == NavDir.DOWN && c.screen == 0 -> 1
            else -> return false
        }
        if (!hasScreen(other)) return false
        val from = screenSize[c.screen]; val to = screenSize[other]
        val xn = if (from.width > 0f) f.center.x / from.width else 0.5f
        val y = if (other == 0) to.height else 0f
        return land(other, Offset(xn * to.width, y))
    }

    private fun axisGap(a0: Float, a1: Float, b0: Float, b1: Float) = when {
        b1 < a0 -> a0 - b1
        b0 > a1 -> b0 - a1
        else -> 0f
    }

    fun adjust(d: Float): Boolean { val t = cur() ?: return false; t.adjust?.invoke(d) ?: return false; tick.intValue++; return true }
    fun canAdjust() = cur()?.adjust != null && entered.intValue == 0

    // ---- A / B / X / D-pad, as the router hands them over ----
    private var holding: NavTarget? = null
    private var gridHeld = -1
    private var gridAt: NavTarget? = null                  // the grid [gridHeld] is in: it lets go there, even if the cursor has left it
    private var longPending: NavTarget? = null
    private var longFired = false
    private val handler by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }
    private val longRunnable = Runnable {
        val t = longPending ?: return@Runnable
        longFired = true; longPending = null
        t.longAction?.invoke(); tick.intValue++
    }
    private fun cancelLong() { longPending = null; handler.removeCallbacks(longRunnable) }

    /** A went down. */
    fun aDown() {
        val t = cur() ?: return
        val g = t.grid
        when {
            g != null && entered.intValue == t.id -> { val c = g.get(); gridHeld = c; gridAt = t; g.down(c) }
            g != null -> entered.intValue = t.id
            grabbed.intValue == t.id -> grabbed.intValue = 0
            t.adjust != null && t.action == null -> grabbed.intValue = t.id
            t.longAction != null -> { longPending = t; longFired = false; handler.postDelayed(longRunnable, LONG_MS) }
            else -> { t.action?.invoke(); if (t.release != null) holding = t }
        }
        tick.intValue++
    }

    /** A came back up. */
    fun aUp() {
        releaseGrid()
        longPending?.let { p -> cancelLong(); if (!longFired) p.action?.invoke() }
        holding?.let { it.release?.invoke(); holding = null }
        tick.intValue++
    }

    /** B: let go of a grabbed control, or step out of a grid. False when there was nothing to step out of. */
    fun back(): Boolean = when {
        grabbed.intValue != 0 -> { grabbed.intValue = 0; tick.intValue++; true }
        entered.intValue != 0 -> { releaseGrid(); entered.intValue = 0; tick.intValue++; true }
        else -> false
    }

    /** X: reset a grabbed control, or the grid's second action. False when X means nothing here. */
    fun x(): Boolean {
        val t = cur() ?: return false
        return when {
            grabbed.intValue == t.id -> { t.reset?.invoke(); tick.intValue++; true }
            entered.intValue == t.id -> { t.grid?.alt?.let { it(t.grid!!.get()); tick.intValue++; true } ?: true }
            else -> false
        }
    }

    /** D-pad: walks the grid / turns the grabbed control / moves the cursor. */
    fun dpad(dir: NavDir): Boolean {
        val t = cur()
        if (t != null && grabbed.intValue == t.id) {
            adjust(when (dir) { NavDir.RIGHT -> FINE; NavDir.LEFT -> -FINE; NavDir.UP -> COARSE; NavDir.DOWN -> -COARSE })
            return true
        }
        val g = t?.grid
        if (t != null && g != null && entered.intValue == t.id) {
            val c = g.get(); val col = c % g.cols; val row = c / g.cols
            val v = g.vertical
            if (v != null && (dir == NavDir.UP || dir == NavDir.DOWN)) { v(c, if (dir == NavDir.UP) 1 else -1); tick.intValue++; return true }
            val n = when (dir) {
                NavDir.LEFT -> if (col > 0) c - 1 else c
                NavDir.RIGHT -> if (col < g.cols - 1) c + 1 else c
                NavDir.UP -> if (row > 0) c - g.cols else c
                NavDir.DOWN -> if (row < g.rows - 1) c + g.cols else c
            }
            if (n != c) {
                // slide while held, like a finger across pads / keys; grids you toggle (steps, notes) don't paint
                if (gridHeld >= 0) {
                    val held = gridHeld
                    g.up?.invoke(held)
                    gridHeld = if (g.up != null && g.slide) { g.down(n); n } else -1
                }
                g.set(n)
            }
            tick.intValue++
            return true
        }
        return move(dir)
    }

    private fun releaseGrid() {
        val at = gridAt; gridAt = null
        if (gridHeld >= 0) { val c = gridHeld; gridHeld = -1; at?.grid?.up?.invoke(c) }
    }

    /** The buttons went away under it: what A holds lets go, and a press that was still waiting for its release doesn't happen. */
    fun letGo() { cancelLong(); aUp() }

    /** B with nothing grabbed: close the top sheet (on the cursor's screen first). */
    fun closeTop(): Boolean {
        val m = modals.values.lastOrNull { it.screen == screen.intValue && it.onClose != null && it.bounds.width > 1f }
            ?: modals.values.lastOrNull { it.onClose != null && it.bounds.width > 1f } ?: return false
        m.onClose?.invoke()
        return true
    }

    /** Tag of the grid the cursor is inside (for grids that draw their own cell cursor), or null. */
    fun enteredTag(): String? = if (on.value) targets[entered.intValue]?.grid?.tag else null

    /** NAV switched off: let go of everything held. */
    fun reset() { aUp(); grabbed.intValue = 0; releaseGrid(); entered.intValue = 0 }

    const val LONG_MS = 500L
    const val FINE = 0.01f
    const val COARSE = 0.08f
}

/** Which screen (0 top, 1 bottom) the controls inside belong to. Set per window by the layout. */
val LocalNavScreen = compositionLocalOf { 0 }

/**
 * Registers this control with the NAV cursor (its screen, rectangle and what A / the right stick
 * do) and draws the cursor ring on it while it's selected. Cheap: nothing recomposes when the
 * cursor moves; only the ring redraws.
 */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.navTarget(
    label: String?,
    enabled: Boolean = true,
    action: (() -> Unit)? = null,
    adjust: ((Float) -> Unit)? = null,
    reset: (() -> Unit)? = null,
    release: (() -> Unit)? = null,
    longAction: (() -> Unit)? = null,
    grid: NavGrid? = null,
    corner: Float = 8f,
    /** For TalkBack: whether it's the chosen one (null: it can't be), and any other state in words ("muted"). */
    selected: Boolean? = null,
    state: String? = null,
    /** For TalkBack: where a knob or fader sits, 0..1. */
    at: Float? = null,
    /** False: something else names it for TalkBack ([TalkCells]). */
    talk: Boolean = true,
): Modifier = composed {
    val screen = LocalNavScreen.current
    val t = remember { NavTarget(Nav.newId()) }
    SideEffect {
        // TalkBack's Hold ends when the key turns into another (STOP became PLAY): the next press is a new one
        if (t.talkHeld.value && t.label != label) { t.talkHeld.value = false; t.release?.invoke() }
        t.screen = screen; t.label = label; t.enabled = enabled; t.action = action; t.adjust = adjust
        t.reset = reset; t.release = release; t.longAction = longAction; t.grid = grid; t.corner = corner
    }
    DisposableEffect(t) { Nav.add(t); onDispose { if (t.talkHeld.value) { t.talkHeld.value = false; t.release?.invoke() }; Nav.remove(t) } }
    val bring = remember { BringIntoViewRequester() }
    LaunchedEffect(t) {
        // Scroll it into view with some of its neighbours, so the next row of a list is on screen
        // (and reachable) too: a row that's fully scrolled away isn't laid out yet.
        snapshotFlow { Nav.on.value && Nav.current.intValue == t.id }.collect {
            if (it) runCatching {
                val h = t.bounds.height
                bring.bringIntoView(Rect(0f, -h * 0.8f, t.bounds.width, h * 1.8f))
            }
        }
    }
    this.bringIntoViewRequester(bring)
        // TalkBack says the same name the NAV status line does, and can do what A and the D-pad do (Talk.kt)
        .then(if (!talk) Modifier else Modifier.semantics(mergeDescendants = adjust != null || release != null || grid != null) {
            if (!label.isNullOrEmpty()) contentDescription = label
            if (selected != null) this.selected = selected
            // words of its own replace TalkBack's "selected", so they have to say it too
            val said = (state ?: grid?.said()).orEmpty()
            if (said.isNotEmpty()) stateDescription = if (selected == true) "selected, $said" else said
            if (!enabled) disabled()
            else if (grid != null) talkGrid(grid) { t.grid }
            else if (adjust != null && (state != null || at != null)) talkSlide(at, if (reset != null) ({ t.reset?.invoke(); Unit }) else null) { d -> t.adjust?.invoke(d) }
            else if (adjust != null) customActions = buildList {
                add(CustomAccessibilityAction("More") { t.adjust?.invoke(Nav.COARSE); true })
                add(CustomAccessibilityAction("Less") { t.adjust?.invoke(-Nav.COARSE); true })
                if (reset != null) add(CustomAccessibilityAction("Reset") { t.reset?.invoke(); true })
            }
            else if (release != null) talkHold(t.talkHeld, { t.action?.invoke() }, { t.release?.invoke() })
        })
        .onGloballyPositioned { t.bounds = it.boundsInWindow() }
        .drawWithContent {
            drawContent()
            if (Nav.on.value && Nav.current.intValue == t.id && Nav.cur() === t)   // not behind an open sheet
                drawNavRing(t.corner, grabbed = Nav.grabbed.intValue == t.id, entered = Nav.entered.intValue == t.id)
        }
}

/**
 * The cursor, in the dot language: four corner brackets of white dots on the control's edge, nothing over
 * its face (the old dark halo sat ~6 dp inside and covered labels). Grabbed: a full dotted frame joins
 * them; inside a grid the brackets dim and the grid shows its own cell. Small targets (under 30 dp) get
 * them just outside, so the label stays readable. Knobs get a dotted circle.
 */
fun androidx.compose.ui.graphics.drawscope.DrawScope.drawNavRing(cornerDp: Float, grabbed: Boolean = false, entered: Boolean = false) {
    val ink = com.thorbox.app.ui.dots.Dot.White.copy(alpha = if (entered) 0.6f else 1f)
    val pitch = 4.dp.toPx()
    val r = (if (grabbed) 1.6f else 1.35f).dp.toPx()
    val small = minOf(size.width, size.height) < 30.dp.toPx()
    val inset = if (small) -3.dp.toPx() else r
    val o = Offset(inset, inset)
    val sz = Size(size.width - 2 * inset, size.height - 2 * inset)
    if (sz.width <= 0f || sz.height <= 0f) return
    val roundish = cornerDp == NavTarget.ROUND && kotlin.math.abs(sz.width - sz.height) <= 0.15f * maxOf(sz.width, sz.height)
    if (roundish) {
        val rad = minOf(sz.width, sz.height) / 2f
        val n = (2 * Math.PI * rad / pitch).toInt().coerceAtLeast(12)
        for (i in 0 until n) {
            val a = (i * 2 * Math.PI / n).toFloat()
            val on = grabbed || (i * 8 / n) % 2 == 0                          // four arcs, or the whole ring when grabbed
            if (on) drawCircle(ink, r, Offset(center.x + rad * kotlin.math.cos(a), center.y + rad * kotlin.math.sin(a)))
        }
        return
    }
    val x0 = o.x; val y0 = o.y; val x1 = o.x + sz.width; val y1 = o.y + sz.height
    fun run(ax: Float, ay: Float, bx: Float, by: Float) {
        val len = kotlin.math.hypot(bx - ax, by - ay); val n = (len / pitch).toInt()
        for (i in 0..n) { val t = if (n == 0) 0f else i / n.toFloat(); drawCircle(ink, r, Offset(ax + (bx - ax) * t, ay + (by - ay) * t)) }
    }
    if (grabbed) { run(x0, y0, x1, y0); run(x0, y1, x1, y1); run(x0, y0, x0, y1); run(x1, y0, x1, y1); return }
    val L = minOf(12.dp.toPx(), sz.width / 3f, sz.height / 3f)
    run(x0, y0, x0 + L, y0); run(x0, y0, x0, y0 + L)
    run(x1, y0, x1 - L, y0); run(x1, y0, x1, y0 + L)
    run(x0, y1, x0 + L, y1); run(x0, y1, x0, y1 - L)
    run(x1, y1, x1 - L, y1); run(x1, y1, x1, y1 - L)
}

/** Marks a sheet / dialog: while it's open, the NAV cursor stays inside it on that screen, and B runs [onClose]. */
fun Modifier.navModal(onClose: (() -> Unit)? = null): Modifier = composed {
    val screen = LocalNavScreen.current
    val m = remember { NavModal(Nav.newId()) }
    SideEffect { m.screen = screen; m.onClose = onClose }
    DisposableEffect(m) { Nav.addModal(m); onDispose { Nav.removeModal(m) } }
    onGloballyPositioned { m.bounds = it.boundsInWindow() }
}

/** Drop-in for clickable / combinedClickable that the NAV cursor can reach and press with A, and TalkBack can name. */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.navClickable(enabled: Boolean = true, label: String? = null, corner: Float = 8f, selected: Boolean? = null, state: String? = null,
                          longLabel: String? = null, onLongClick: (() -> Unit)? = null, onClick: () -> Unit): Modifier =
    navTarget(label, enabled, action = onClick, longAction = onLongClick, corner = corner, selected = selected, state = state)
        .combinedClickable(enabled = enabled, role = Role.Button, onLongClickLabel = longLabel, onLongClick = onLongClick, onClick = onClick)

/**
 * Makes a knob / slider / fader reachable by the NAV cursor: A grabs it, then the D-pad (or the right stick) turns it.
 * For TalkBack, [state] is its value in words, with the unit, and [at] where it sits, 0..1.
 */
fun Modifier.navAdjustable(label: String, onReset: (() -> Unit)? = null, corner: Float = 8f, state: String? = null, at: Float? = null, onDelta: (Float) -> Unit): Modifier =
    navTarget(label, adjust = onDelta, reset = onReset, corner = corner, state = state, at = at)
