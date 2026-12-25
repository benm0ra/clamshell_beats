// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.live

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.AppState
import com.thorbox.app.input.navClickable
import com.thorbox.app.input.navTarget
import com.thorbox.app.ui.FitText
import com.thorbox.app.ui.dots.Dot
import com.thorbox.app.ui.dots.Hue
import com.thorbox.app.ui.dots.dotGridPath
import com.thorbox.app.ui.dots.dotKeyFace
import com.thorbox.app.ui.dots.dottedOutline
import com.thorbox.app.ui.dots.hueOf
import com.thorbox.app.ui.phosphor.levelUnit
import com.thorbox.model.PPQN
import kotlin.math.floor

/*
 * The pieces LIVE and SONG share: a key that knows when it goes down and comes up (touch, any number of
 * fingers; the NAV cursor's A; TalkBack), and a pattern pad that looks the same wherever patterns are launched.
 */

/** Down and up, straight away, each finger on its own key. [says] is its state, for TalkBack. */
fun Modifier.pressable(label: String, says: String = "", onHold: (Boolean) -> Unit): Modifier = composed {
    val cb by rememberUpdatedState(onHold)
    this.navTarget(label, action = { cb(true) }, release = { cb(false) })
        .semantics(mergeDescendants = true) {
            role = Role.Button; contentDescription = label
            if (says.isNotEmpty()) stateDescription = says
            onClick { cb(true); cb(false); true }
        }
        .pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                down.consume()
                cb(true)
                try {
                    while (true) {
                        val ch = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                        if (ch == null || !ch.pressed) break          // sliding off a held key doesn't let it go
                        ch.consume()
                    }
                } finally { cb(false) }
            }
        }
}

/** 1 on the beat, falling to 0 before the next (every other beat above 170 BPM, so nothing blinks faster than 3 a second). */
internal fun pulse(state: AppState): Float {
    val g = state.groove
    val span = PPQN * if (g.groove.value.bpm > 170f) 2.0 else 1.0
    val f = ((g.transport[0] / span) % 1.0).toFloat()
    return (1f - f) * (1f - f)
}

/** The face of a key whose light is worked out every frame, and redrawn (in its own layer) only when it changes. */
internal data class Face(val outline: Color, val field: Color = Color.Transparent, val fill: Float = 1f, val wash: Color = Color.Transparent)
internal fun Modifier.liveFace(state: AppState, face: () -> Face): Modifier = graphicsLayer { }.drawWithCache {
    val dots = dotGridPath(size, 5.dp.toPx(), 1.dp.toPx(), 8.dp.toPx(), 4.dp.toPx())
    val now = derivedStateOf { state.telemetry.frame.longValue; face() }
    onDrawBehind {
        val f = now.value
        drawRoundRect(Color(0xFF090C10), cornerRadius = CornerRadius(8.dp.toPx()))
        if (f.wash.alpha > 0f) drawRoundRect(f.wash, size = Size(size.width * f.fill.coerceIn(0f, 1f), size.height), cornerRadius = CornerRadius(8.dp.toPx()))
        if (f.field.alpha > 0f) {
            if (f.fill >= 1f) drawPath(dots, f.field) else if (f.fill > 0f) clipRect(right = size.width * f.fill) { drawPath(dots, f.field) }
        }
        dottedOutline(f.outline, 8.dp)
    }
}

/**
 * A pattern, wherever you launch one. Its number leads; a dot per track that has notes; a ring when the song uses
 * it. Playing: neon, filling as it goes round. Waiting: white, blinking on the beat, with the beats left to go.
 * Empty: dark. [picked] draws the buttons' cursor.
 */
@Composable
internal fun PatternPad(state: AppState, p: Int, modifier: Modifier, picked: Boolean, inSong: Boolean, size: TextUnit = 20.sp) {
    val g = state.groove
    g.bankVersion.intValue; g.clips.value                     // notes came or went
    val cur = p == g.patternIdx.intValue
    val waits = p == g.queuedPattern.intValue
    val tracks = g.tracksIn(p)
    val named = g.patternNames.value.getOrNull(p).orEmpty()
    val live = Hue.NEON.live
    Box(modifier.liveFace(state) {
        val playing = g.playing.value
        when {
            waits -> { val a = pulse(state); Face(Dot.White, Dot.White.copy(alpha = 0.12f + 0.3f * a)) }
            cur && playing -> { val len = g.patternTicks(p).toDouble(); Face(live, live.copy(alpha = 0.6f), ((g.loopTick % len) / len).toFloat(), live.copy(alpha = 0.2f)) }
            cur -> Face(Dot.White, Dot.White.copy(alpha = 0.18f))
            tracks != 0 -> Face(Dot.Dim)
            else -> Face(Dot.Off)
        }
    }.then(if (picked) Modifier.cursorRing() else Modifier)) {
        Text("${p + 1}", style = Dot.name(if (cur || waits) Color.White else if (tracks != 0) Dot.White else Dot.Low, size), maxLines = 1, softWrap = false,
            modifier = Modifier.align(Alignment.TopStart).padding(start = 8.dp, top = 3.dp))
        // the wait, in the corner the track dots leave free: beside the number it would read as one
        if (waits) {
            val left by remember(state) { derivedStateOf { state.telemetry.frame.longValue; beatsLeft(state.stage.toLaunch()) } }
            Text(if (left > 16) "NEXT" else "IN $left", style = Dot.name(Color.White, 14.sp).copy(letterSpacing = 0.sp), maxLines = 1, softWrap = false,
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 6.dp, bottom = 3.dp))
        } else if (named.isNotBlank()) FitText(named.uppercase(), Dot.label(if (cur) Color.White else Dot.Mid),
            Modifier.align(Alignment.TopEnd).padding(start = 34.dp, end = 6.dp, top = 6.dp), minSize = 12f)
        val kinds = state.tracks.value
        if (!waits) Canvas(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 8.dp).padding(bottom = 6.dp).height(6.dp)) {
            val r = this.size.height / 2f
            // eight tracks and the ring share whatever width the pad has
            val room = this.size.width - r * 2f - (if (inSong) r * 3f else 0f)
            val step = minOf(r * 2.6f, room / (Integer.bitCount(tracks) - 1).coerceAtLeast(1))
            var x = r
            for (t in kinds.indices) if (tracks and (1 shl t) != 0) { drawCircle(hueOf(kinds[t].kind).at(0.7f), minOf(r * 0.85f, step * 0.42f), Offset(x, r)); x += step }
            if (inSong) drawCircle(Hue.NEON.at(0.8f), r * 0.8f, Offset(this.size.width - r, r), style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
        }
    }
}

/** What TalkBack says a pattern pad is doing. */
internal fun padSays(state: AppState, p: Int): String {
    val g = state.groove
    return when { p == g.queuedPattern.intValue -> "waiting to start"; p == g.patternIdx.intValue -> if (g.playing.value) "playing" else "selected"
        g.hasNotes(p) -> "has notes"; else -> "empty" }
}

/** The buttons' place on the pads: brackets of dots just inside the edge, like the NAV cursor. */
internal fun Modifier.cursorRing(): Modifier = drawWithCache {
    val L = minOf(12.dp.toPx(), size.width / 3f, size.height / 3f); val pitch = 4.dp.toPx(); val r = 1.6.dp.toPx(); val o = 2.dp.toPx()
    val pts = ArrayList<Offset>()
    var d = 0f
    while (d <= L) {
        for (x in floatArrayOf(o + d, size.width - o - d)) for (y in floatArrayOf(o, size.height - o)) pts += Offset(x, y)
        for (x in floatArrayOf(o, size.width - o)) for (y in floatArrayOf(o + d, size.height - o - d)) pts += Offset(x, y)
        d += pitch
    }
    onDrawWithContent { drawContent(); for (c in pts) drawCircle(Color.White, r, c) }
}

/**
 * One track: its name, its level lit across the key in its instrument's colour, and what you've asked for. A
 * change still waiting blinks on the beat; a muted track is dark and says so.
 */
@Composable
internal fun TrackPad(state: AppState, t: Int, modifier: Modifier, picked: Boolean, narrow: Boolean = false) {
    val stage = state.stage
    val info = state.tracks.value.getOrNull(t)
    val hue = hueOf(info?.kind)
    val w = stage.want.value
    val bit = 1 shl t
    val on = w.audible(t)
    val soloed = w.solos and bit != 0
    Box(modifier.liveFace(state) {
        val now = stage.audible and bit != 0
        val m = state.groove.meters
        when {
            now != on && stage.mixWaiting.value -> { val a = pulse(state); Face(Dot.White, (if (on) hue.live else Dot.White).copy(alpha = 0.1f + 0.4f * a)) }
            now -> Face(if (soloed) Dot.White else hue.at(0.45f), hue.at(0.6f).copy(alpha = 0.6f), levelUnit(maxOf(m[2 * t], m[2 * t + 1])), hue.live.copy(alpha = 0.16f))
            else -> Face(Dot.Off)
        }
    }.then(if (picked) Modifier.cursorRing() else Modifier).padding(horizontal = if (narrow) 2.dp else 5.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(1.dp)) {
            val label = (info?.name?.ifBlank { null } ?: "T${t + 1}").uppercase()
            val ink = if (on) Color.White else Dot.Low
            // a narrow key: a long name takes two lines rather than losing its end
            if (narrow) Text(label, style = Dot.name(ink, 12.sp).copy(letterSpacing = 0.sp, lineHeight = 13.sp), maxLines = 2, softWrap = label.length > 5,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            else FitText(label, Dot.name(ink, 14.sp), minSize = 12f)
            val word = if (w.mutes and bit != 0) "MUTE" else if (soloed) "SOLO" else ""
            if (word.isNotEmpty()) Text(word, style = Dot.label(if (soloed && on) Dot.White else Dot.Mid), maxLines = 1, softWrap = false)
        }
    }
}

/** A big performance key: what it does, the button that does it too, and a line that says what's happening. */
@Composable
internal fun MoveKey(state: AppState, label: String, button: String, modifier: Modifier, lit: Boolean, size: TextUnit = 18.sp, note: String = "",
                     fill: () -> Float = { 1f }, onHold: (Boolean) -> Unit) {
    val live = Hue.NEON.live
    Box(modifier.liveFace(state) { if (lit) Face(live, live.copy(alpha = 0.55f), fill(), live.copy(alpha = 0.22f)) else Face(Dot.Dim) }
        .pressable(label, if (lit) "on" else "off", onHold).padding(horizontal = if (size.value >= 16f) 6.dp else 2.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            FitText(label, Dot.name(if (lit) Color.White else Color(0xFFC4CDD6), size), minSize = 12f)
            // a small key without the room for its second word goes without it, never with half of it
            if (note.isNotEmpty()) com.thorbox.app.ui.FirstFit(listOf(note, ""), Dot.label(if (lit) Color.White else Dot.Mid).copy(letterSpacing = if (size.value >= 16f) 0.5.sp else 0.sp))
        }
        // the button, small, in the corner: the hint is on the control itself
        if (button.isNotEmpty() && size.value >= 16f) Text(button, style = Dot.label(if (lit) Color.White else Dot.Low), maxLines = 1, softWrap = false,
            modifier = Modifier.align(Alignment.TopEnd).padding(top = 3.dp))
    }
}

/** A setting you step through: what it is on top, how it's set under it. [says] is the whole of it in words. */
@Composable
internal fun RowScope.QuantKey(what: String, value: String, says: String, onClick: () -> Unit) {
    Box(Modifier.weight(1.25f).fillMaxHeight().dotKeyFace().navClickable(label = says.uppercase(), onClick = onClick).padding(horizontal = 3.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            FitText(what, Dot.label(), minSize = 12f)
            FitText(value, Dot.name(Color.White, 15.sp), minSize = 12f)
        }
    }
}

/** Beats into the bar, 0..3. */
internal fun beatOf(tick: Double): Int = floor(tick / PPQN).toInt().mod(4)
