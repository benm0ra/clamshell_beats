// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.AppState
import com.thorbox.app.ui.dots.Dot
import com.thorbox.app.ui.dots.DotHoldKey
import com.thorbox.app.ui.dots.DotKey
import com.thorbox.app.ui.dots.Hue
import com.thorbox.app.ui.dots.hueOf
import com.thorbox.engine.NativeEngine
import com.thorbox.model.TrackKind
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** One turn of the platter, in seconds of audio: a 33⅓ rpm record. */
private const val TURN_SECONDS = 1.8

/**
 * SCRATCH (FX deck → SCRATCH): pick a track and the deck becomes a record. Touch the platter and the
 * track stops under your finger; move it and it plays at your speed, forwards or back. Let go and the
 * track is back where it would have been (slip, like a CDJ), so the beat never drifts. Hold CUT to
 * close the fader for chops. Engine side: Scratch.h.
 */
@Composable
fun ScratchDeck(state: AppState, modifier: Modifier = Modifier, onBack: () -> Unit) {
    val tracks = state.tracks.value
    val pick = remember { mutableStateOf(state.groove.scratchTrack.intValue.takeIf { it >= 0 } ?: tracks.indexOfFirst { it.kind == TrackKind.DRUMS }.coerceAtLeast(0)) }
    val cut = remember { mutableStateOf(false) }               // the CUT/OPEN key is held
    // the fader: CUT = open, hold to close (cut the sound out); OPEN = closed, hold to open (chirps,
    // transforms: the hip-hop way, the record only sounds while your fader hand lets it)
    val openMode = remember { mutableStateOf(false) }
    fun fader() = NativeEngine.scratchCut(if (openMode.value) !cut.value else cut.value)
    val touching = remember { mutableStateOf(false) }
    val angle = remember { FloatArray(2) }                 // [platter angle, last frame time s]
    val track = pick.value
    val hue = hueOf(tracks.getOrNull(track)?.kind)
    DisposableEffect(track) {
        state.groove.scratchTrack.intValue = track
        NativeEngine.scratchTrack(track)
        onDispose { NativeEngine.scratchTouch(false); NativeEngine.scratchCut(false); NativeEngine.scratchTrack(-1) }
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // which track is on the record: every track that has an instrument, in its colour
        Row(Modifier.fillMaxWidth().height(44.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            DotKey("‹ FX", Modifier.fillMaxHeight(), hue = Hue.NEON, size = 12.sp, hPad = 8.dp, navLabel = "BACK TO FX") { onBack() }
            tracks.forEachIndexed { t, info ->
                if (info.kind == TrackKind.EMPTY) return@forEachIndexed
                DotKey(info.name.ifEmpty { "T${t + 1}" }, Modifier.weight(1f).fillMaxHeight(), selected = t == track, hue = hueOf(info.kind),
                    size = 12.sp, hPad = 6.dp, navLabel = "SCRATCH ${info.name}") { pick.value = t }
            }
        }
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                Platter(state, hue, touching.value, angle, Modifier.fillMaxHeight().aspectRatio(1f, matchHeightConstraintsFirst = true)
                    .pointerInput(track) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val c = Offset(size.width / 2f, size.height / 2f)
                            if (hypot(down.position.x - c.x, down.position.y - c.y) > size.width * 0.5f) return@awaitEachGesture
                            down.consume()
                            touching.value = true
                            NativeEngine.scratchPosition(0.0); NativeEngine.scratchTouch(true)
                            var last = atan2(down.position.y - c.y, down.position.x - c.x)
                            var turned = 0.0
                            while (true) {
                                val ev = awaitPointerEvent()
                                val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                if (!ch.pressed) break
                                val a = atan2(ch.position.y - c.y, ch.position.x - c.x)
                                var d = a - last
                                if (d > PI) d -= (2 * PI).toFloat() else if (d < -PI) d += (2 * PI).toFloat()
                                last = a
                                turned += d                                    // clockwise (y down) = forward
                                angle[0] += d
                                NativeEngine.scratchPosition(turned / (2 * PI) * TURN_SECONDS)
                                if (ch.positionChange() != Offset.Zero) ch.consume()
                            }
                            NativeEngine.scratchTouch(false)
                            touching.value = false
                        }
                    })
            }
            Column(Modifier.width(112.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // CUT: the crossfader, closed while held
                DotHoldKey(if (openMode.value) "OPEN" else "CUT", cut.value, Modifier.fillMaxWidth().weight(1f), hue = hue, size = 16.sp) {
                    cut.value = it; fader()
                }
                DotKey(if (openMode.value) "FADER: CLOSED" else "FADER: OPEN", Modifier.fillMaxWidth().height(44.dp), selected = openMode.value, hue = hue,
                    size = 10.sp, hPad = 4.dp, navLabel = "FADER MODE") { openMode.value = !openMode.value; fader() }
                BasicText("TOUCH TO STOP\nTURN TO SCRATCH\nLET GO: ON BEAT", style = Dot.name(Dot.Mid, 10.sp).copy(lineHeight = 14.sp),
                    modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

/**
 * The record, in dots: grooves as rings of dim dots, the label in the track's colour with a white marker
 * so you can see it turn, the spindle. It turns at 33⅓ while the transport runs and follows your finger
 * while you hold it; the grooves light in the track's colour while the record is what you hear.
 */
@Composable
private fun Platter(state: AppState, hue: Hue, touching: Boolean, angle: FloatArray, modifier: Modifier) {
    Canvas(modifier) {
        state.telemetry.frame.longValue
        val now = state.telemetry.timeSec
        val dt = if (angle[1] == 0f) 0f else (now - angle[1]).coerceIn(0f, 0.1f)
        angle[1] = now
        if (!touching && state.groove.playing.value) angle[0] += (dt * 2 * PI / TURN_SECONDS).toFloat()
        val mix = NativeEngine.scratchMix()
        val c = Offset(size.width / 2f, size.height / 2f)
        val r = size.minDimension / 2f
        val pitch = 6.dp.toPx(); val dot = 1.1f.dp.toPx()
        // the grooves: rings of dots from the rim in to the label, a little brighter every fourth ring
        var ring = r - pitch * 0.6f; var k = 0
        val label = r * 0.36f
        while (ring > label + pitch * 0.5f) {
            val n = (2 * PI * ring / pitch).toInt().coerceAtLeast(8)
            val base = if (k % 4 == 0) Dot.Low else Dot.Dim
            val col = if (mix > 0.05f) lerp(base, hue.at(0.55f), mix * 0.6f) else base
            for (i in 0 until n) {
                val a = angle[0] + i * 2 * PI.toFloat() / n
                drawCircle(col, dot, Offset(c.x + ring * cos(a), c.y + ring * sin(a)))
            }
            ring -= pitch; k++
        }
        // the label: a field of the track's colour, a white marker at its edge, the spindle
        var lr = label; var j = 0
        while (lr > pitch) {
            val n = (2 * PI * lr / (pitch * 0.9f)).toInt().coerceAtLeast(6)
            val col = hue.at(0.25f + 0.5f * (lr / label)).copy(alpha = if (touching) 1f else 0.8f)
            for (i in 0 until n) { val a = angle[0] + i * 2 * PI.toFloat() / n; drawCircle(col, dot * 1.25f, Offset(c.x + lr * cos(a), c.y + lr * sin(a))) }
            lr -= pitch * 0.9f; j++
        }
        for (s in 0 until 4) {
            val m = label + pitch * (0.2f + s * 0.9f)
            drawCircle(Dot.White, dot * 1.6f, Offset(c.x + m * cos(angle[0]), c.y + m * sin(angle[0])))
        }
        drawCircle(Color.Black, pitch * 0.8f, c); drawCircle(Dot.White, dot * 1.8f, c)
        // the rim: a dotted ring, white while your finger is on the record
        val n = (2 * PI * r / (pitch * 0.8f)).toInt()
        for (i in 0 until n) { val a = i * 2 * PI.toFloat() / n; drawCircle(if (touching) Dot.White else Dot.Low, dot, Offset(c.x + (r - 1.5f) * cos(a), c.y + (r - 1.5f) * sin(a))) }
    }
}

private fun lerp(a: Color, b: Color, t: Float) = Color(a.red + (b.red - a.red) * t, a.green + (b.green - a.green) * t, a.blue + (b.blue - a.blue) * t, 1f)
