// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.AppState
import com.thorbox.app.groove.crossed
import com.thorbox.app.groove.fitWords
import com.thorbox.app.input.navTarget
import com.thorbox.app.io.Haptics
import com.thorbox.app.ui.dots.Dot
import com.thorbox.app.ui.dots.dotKeyFace
import com.thorbox.app.ui.dots.keyInk
import com.thorbox.app.ui.phosphor.Ph

/*
 * Shared by the many-track screens (STEPS → ALL, MIXER): one finger on a row of steps, one finger swiped across
 * the M / S keys, text that never clips on a narrow strip, and the zoom between ALL and one track.
 */

/** How long a finger rests on a step before it means "hold". */
const val STEP_HOLD_MS = 420L

/** What a finger does on a row or grid of steps. [move] starts once it has left the spot; a [hold] replaces the tap. */
class StepTouch(
    val down: (Offset, IntSize) -> Unit = { _, _ -> },
    val move: (Offset, IntSize) -> Unit = { _, _ -> },
    val hold: (Offset, IntSize) -> Unit = { _, _ -> },
    val tap: (Offset, IntSize) -> Unit = { _, _ -> },
)

@Composable
fun Modifier.stepTouch(touch: StepTouch): Modifier {
    val cb by rememberUpdatedState(touch)
    return this.then(Modifier.pointerInput(Unit) {
        awaitEachGesture {
            val d = awaitFirstDown()
            d.consume()
            cb.down(d.position, size)
            var moved = false
            var held = false
            var last = d.uptimeMillis
            while (true) {
                val ev = if (moved || held) awaitPointerEvent()
                    else withTimeoutOrNull((STEP_HOLD_MS - (last - d.uptimeMillis)).coerceAtLeast(1L)) { awaitPointerEvent() }
                if (ev == null) { held = true; cb.hold(d.position, size); continue }
                val ch = ev.changes.firstOrNull { it.id == d.id } ?: break
                last = ch.uptimeMillis
                if (!ch.pressed) { if (!moved && !held) cb.tap(d.position, size); ch.consume(); break }
                if (!moved && !held && (ch.position - d.position).getDistance() > viewConfiguration.touchSlop) moved = true
                if (moved) cb.move(ch.position, size)
                ch.consume()
            }
        }
    })
}

/**
 * Keys you can swipe across: press one and it flips at once (no waiting for the finger to lift); keep the finger
 * down and slide over its neighbours and they take the same state. Several fingers can each do their own.
 * The keys are [PaintKey]s; the parent that holds them all has [paintBoard].
 */
class PaintBoard {
    internal val keys = LinkedHashMap<Pair<Int, Int>, LayoutCoordinates>()
    internal var home: LayoutCoordinates? = null

    /** Where [group]'s keys are, in the board's own coordinates (read at the touch, so never stale). */
    private fun rects(group: Int): List<Pair<Int, FloatArray>> {
        val h = home?.takeIf { it.isAttached } ?: return emptyList()
        return keys.entries.filter { it.key.first == group && it.value.isAttached }.map { (k, c) ->
            val b = h.localBoundingBoxOf(c, false)
            k.second to floatArrayOf(b.left, b.top, b.right, b.bottom)
        }
    }
    internal fun groups(): List<Int> = keys.keys.map { it.first }.distinct()
    internal fun crossedBy(group: Int, a: Offset, b: Offset): List<Int> {
        val r = rects(group)
        return crossed(r.map { it.second }, a.x, a.y, b.x, b.y).map { r[it].first }
    }
}

private class PaintStroke(val group: Int, val on: Boolean, var last: Offset) { val done = HashSet<Int>() }

@Composable
fun Modifier.paintBoard(board: PaintBoard, isOn: (group: Int, id: Int) -> Boolean, set: (group: Int, id: Int, on: Boolean) -> Unit): Modifier {
    val on by rememberUpdatedState(isOn)
    val put by rememberUpdatedState(set)
    return this.onGloballyPositioned { board.home = it }.then(Modifier.pointerInput(board) {
        awaitPointerEventScope {
            val strokes = HashMap<PointerId, PaintStroke>()
            while (true) {
                val ev = awaitPointerEvent(PointerEventPass.Initial)
                for (ch in ev.changes) {
                    val s = strokes[ch.id]
                    if (s == null) {
                        if (!ch.pressed || ch.previousPressed) continue
                        for (g in board.groups()) {
                            val id = board.crossedBy(g, ch.position, ch.position).firstOrNull() ?: continue
                            val fresh = PaintStroke(g, !on(g, id), ch.position)
                            fresh.done.add(id)
                            strokes[ch.id] = fresh
                            put(g, id, fresh.on); Haptics.step(); ch.consume()
                            break
                        }
                    } else {
                        if (ch.pressed) {
                            for (id in board.crossedBy(s.group, s.last, ch.position))
                                if (s.done.add(id) && on(s.group, id) != s.on) { put(s.group, id, s.on); Haptics.step() }
                            s.last = ch.position
                        } else strokes.remove(ch.id)
                        ch.consume()
                    }
                }
            }
        }
    })
}

/**
 * One key on a [PaintBoard] (touch is the board's; A on the gamepad presses it). There are up to sixteen on a
 * screen, so at rest it is a letter on a faint plate, no outline: only the ones that are on stand out.
 */
@Composable
fun PaintKey(board: PaintBoard, group: Int, id: Int, label: String, on: Boolean, navLabel: String, modifier: Modifier, onNav: () -> Unit) {
    DisposableEffect(board, group, id) { onDispose { board.keys.remove(group to id) } }
    val warn = group == PAINT_MUTE
    Box(modifier.onGloballyPositioned { board.keys[group to id] = it }
        .then(if (on) Modifier.dotKeyFace(selected = !warn, record = warn) else Modifier.drawBehind { drawRoundRect(Ph.S2, cornerRadius = CornerRadius(6.dp.toPx())) })
        .semantics { contentDescription = navLabel; stateDescription = if (on) "on" else "off"; role = Role.Switch; onClick { onNav(); true } }
        .navTarget(navLabel, action = onNav), contentAlignment = Alignment.Center) {
        Text(label, style = Dot.name(if (on) Dot.White else Dot.Mid, 13.sp), maxLines = 1, softWrap = false)
    }
}

/** The groups of keys a track has on a [PaintBoard]. */
const val PAINT_MUTE = 0
const val PAINT_SOLO = 1

/** Mute / solo from the mixer and from STEPS → ALL: the one place both go through. */
fun setTrackKey(state: AppState, group: Int, track: Int, on: Boolean) =
    state.groove.setChannel(track) { if (group == PAINT_MUTE) it.copy(mute = on) else it.copy(solo = on) }
fun trackKeyOn(state: AppState, group: Int, track: Int): Boolean =
    state.groove.channels.value.getOrNull(track)?.let { if (group == PAINT_MUTE) it.mute else it.solo } ?: false

/** Can [track] be heard: not muted, and not left out by another track's solo. */
fun trackAudible(state: AppState, track: Int): Boolean {
    val ch = state.groove.channels.value
    return !ch[track].mute && (ch[track].solo || ch.none { it.solo })
}

/** ERASE: held while the pattern plays, it wipes what you're editing as the playhead reaches it. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun EraseKey(state: AppState, modifier: Modifier = Modifier) {
    val g = state.groove
    val held = g.eraseHeld.value
    DisposableEffect(Unit) { onDispose { g.holdErase(false) } }
    Box(modifier.dotKeyFace(record = held)
        .semantics { contentDescription = "Erase, hold while playing"; role = Role.Button }
        .navTarget("ERASE", action = { g.holdErase(true) }, release = { g.holdErase(false) })
        .pointerInteropFilter { ev ->
            when (ev.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> { Info.show("ERASE"); g.holdErase(true) }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> g.holdErase(false)
            }
            true
        }, contentAlignment = Alignment.Center) {
        Text("ERASE", style = Dot.name(keyInk(false, false, held), 12.sp), maxLines = 1, softWrap = false)
    }
}

/** Text that always fits its width in [maxLines]: words go first, then letters (see [fitWords]), never a cut letter or dots. */
@Composable
fun FitLines(text: String, style: TextStyle, modifier: Modifier = Modifier, maxLines: Int = 1, align: TextAlign = TextAlign.Center) {
    val tm = rememberTextMeasurer(cacheSize = 4)
    androidx.compose.foundation.layout.BoxWithConstraints(modifier) {
        val w = constraints.maxWidth
        val shown = remember(text, style, w, maxLines) { fitWords(text) { !tm.measure(it, style, maxLines = maxLines, constraints = Constraints(maxWidth = w)).hasVisualOverflow } }
        Text(shown, style = style, maxLines = maxLines, textAlign = align, modifier = Modifier.fillMaxWidth())
    }
}

/** The first of [options] (longest first) that fits on one line. */
@Composable
fun FirstFit(options: List<String>, style: TextStyle, modifier: Modifier = Modifier, align: TextAlign = TextAlign.Center) {
    val tm = rememberTextMeasurer(cacheSize = 8)
    androidx.compose.foundation.layout.BoxWithConstraints(modifier) {
        val w = constraints.maxWidth
        val shown = remember(options, style, w) { options.firstOrNull { tm.measure(it, style, maxLines = 1, softWrap = false).size.width <= w } ?: "" }
        Text(shown, style = style, maxLines = 1, softWrap = false, textAlign = align, modifier = Modifier.fillMaxWidth())
    }
}

/**
 * "NAME · THIS · THAT" on one line: whole parts go from the end until it fits, never half a word and "…". If even
 * the first part is too long (a sample's file name), it's shortened the way a mixer strip's name is.
 */
@Composable
fun FitParts(text: String, style: TextStyle, modifier: Modifier = Modifier) {
    val tm = rememberTextMeasurer(cacheSize = 8)
    androidx.compose.foundation.layout.BoxWithConstraints(modifier) {
        val w = constraints.maxWidth
        val shown = remember(text, style, w) {
            fun fits(s: String) = tm.measure(s, style, maxLines = 1, softWrap = false).size.width <= w
            val parts = text.split(" · ")
            (parts.size downTo 1).map { parts.take(it).joinToString(" · ") }.firstOrNull { fits(it) } ?: fitWords(parts[0]) { fits(it) }
        }
        Text(shown, style = style, maxLines = 1, softWrap = false)
    }
}

/**
 * Zooming between ALL and one track: when [key] changes, the new content grows (or shrinks) into place from
 * [from] × its height around [originY] (0..1: the track's row), fading up with it. Only the drawing is scaled:
 * the controls are where they will end up from the first frame, for touch and for the NAV cursor. With the
 * system's Remove animations on, it just changes.
 */
@Composable
fun Modifier.zoomSwitch(key: Any, from: Float, originY: Float): Modifier {
    val start = remember { longArrayOf(0L) }          // when the key last changed (0: never)
    val prev = remember { arrayOf<Any?>(key) }
    val tick = remember { mutableIntStateOf(0) }
    if (prev[0] != key) { prev[0] = key; start[0] = if (android.animation.ValueAnimator.areAnimatorsEnabled()) System.nanoTime() else 0L }
    LaunchedEffect(key) {
        while (start[0] != 0L && System.nanoTime() - start[0] < 260_000_000L) withFrameNanos { tick.intValue++ }
        tick.intValue++
    }
    fun progress(): Float {
        val s0 = start[0]
        val f = if (s0 == 0L) 1f else ((System.nanoTime() - s0) / 200e6f).coerceIn(0f, 1f)
        return 1f - (1f - f) * (1f - f) * (1f - f)
    }
    return this.then(Modifier.graphicsLayer { tick.intValue; alpha = progress() }.drawWithContent {
        tick.intValue
        val p = progress()
        if (p >= 1f) drawContent()
        else scale(1f, from + (1f - from) * p, Offset(size.width / 2f, size.height * originY)) { this@drawWithContent.drawContent() }
    })
}
