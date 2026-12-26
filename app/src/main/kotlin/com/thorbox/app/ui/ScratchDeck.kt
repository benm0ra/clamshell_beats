// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.AppState
import com.thorbox.app.groove.ScratchMixer
import com.thorbox.app.input.talkSlide
import com.thorbox.app.io.Haptics
import com.thorbox.app.ui.dots.Dot
import com.thorbox.app.ui.dots.DotHoldKey
import com.thorbox.app.ui.dots.DotKey
import com.thorbox.app.ui.dots.Hue
import com.thorbox.app.ui.dots.hueOf
import com.thorbox.engine.NativeEngine
import com.thorbox.model.TrackKind
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** One turn of the platter, in seconds of audio. */
private const val TURN_SECONDS = com.thorbox.app.groove.GrooveController.SCRATCH_TURN_S

/**
 * SCRATCH (FX deck → SCRATCH): pick a track and the deck becomes a turntable.
 *  - Touch the record: it stops under your finger (on the last beat with CUE BEAT, so your first push is a hit).
 *  - Turn it: the track plays at your speed, clockwise forwards, anticlockwise back.
 *  - Let go: it keeps your speed and the motor brings it back to 33⅓ (flick back for a spinback), then it
 *    slips back on the beat.
 *  - CUT (hold) closes the fader; FADER CLOSED flips it (the record only sounds while you hold OPEN);
 *    AUTO chops it in time; HOLD keeps the last bar on the record while the track plays on.
 *  - STOP / START: the turntable's motor (the record winds down, then spins back up), in the TORQ times.
 * Every touch sample goes to the engine with its own timestamp (historical ones too), so the record follows
 * the hand smoothly and fader cuts land exactly where they happened. A haptic notch every eighth of a turn,
 * a heavier one through the cue point (only with HAPTICS on).
 * The top screen shows the record's waveform and the needle while this is open (ScratchTop). Engine: Scratch.h.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)   // PointerInputChange.historical (stable in newer Compose)
@Composable
fun ScratchDeck(state: AppState, modifier: Modifier = Modifier, backLabel: String = "‹ FX",
                /** LIVE's moves, in the room the record leaves: a column at its side (true) or a row under it. */
                moves: (@Composable (Boolean, Modifier) -> Unit)? = null, onBack: () -> Unit) {
    val g = state.groove
    val tracks = state.tracks.value
    val pick = remember { mutableStateOf(g.scratchTrack.intValue.takeIf { it >= 0 } ?: tracks.indexOfFirst { it.kind == TrackKind.DRUMS }.coerceAtLeast(0)) }
    val touching = g.scratchTouching
    val spin = g.scratchSpin                               // [platter angle, last frame time s, strobe angle]: shared with the right stick
    val track = pick.value
    val hue = hueOf(tracks.getOrNull(track)?.kind)
    fun fader() = g.pushScratchFader()
    DisposableEffect(track) {
        g.scratchTrack.intValue = track
        NativeEngine.scratchTrack(track)
        onDispose { NativeEngine.scratchTouch(false); NativeEngine.scratchFader(1f); NativeEngine.scratchMotor(true); g.scratchMotor.value = true; NativeEngine.scratchSource(0); NativeEngine.scratchHold(false); NativeEngine.scratchAuto(0); NativeEngine.scratchTrack(-1); g.scratchTouching.value = false }
    }
    // the deck's settings reach the engine whenever they change (and again when the deck opens)
    LaunchedEffect(g.scratchSource.intValue) { NativeEngine.scratchSource(g.scratchSource.intValue) }
    LaunchedEffect(track, g.scratchHold.value, g.scratchCueNow.value, g.scratchAuto.intValue, g.scratchCurve.intValue, g.scratchReverse.value, g.scratchCutHeld.value) {   // the fader itself pushes its own (timed) moves
        NativeEngine.scratchHold(g.scratchHold.value)
        NativeEngine.scratchCue(if (g.scratchCueNow.value) 1 else 0)
        NativeEngine.scratchAuto(g.scratchAuto.intValue)
        fader()
    }
    LaunchedEffect(g.scratchMotor.value) { NativeEngine.scratchMotor(g.scratchMotor.value) }
    LaunchedEffect(g.scratchTorque.intValue) { val tq = ScratchMixer.torque(g.scratchTorque.intValue); NativeEngine.scratchTorque(tq.startSec, tq.stopSec) }
    LaunchedEffect(Unit) { g.scratchOnTop.value = true }         // opening SCRATCH puts the record on the top screen
    DisposableEffect(Unit) { onDispose { g.scratchHold.value = false } }   // the rest of the setup is kept (and saved with the project)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // which track is on the record: every track that has an instrument, in its colour
        Row(Modifier.fillMaxWidth().height(44.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            DotKey(backLabel, Modifier.fillMaxHeight(), hue = Hue.NEON, size = 12.sp, hPad = 8.dp, navLabel = "BACK") { onBack() }
            val src = g.scratchSource.intValue
            // they share the row while their names fit; with more tracks than that, the names keep their size and the row scrolls
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
            val count = tracks.count { it.kind != TrackKind.EMPTY }.coerceAtLeast(1)
            val each = maxOf((maxWidth - 4.dp * (count - 1)) / count, 64.dp)
            Row(Modifier.fillMaxSize().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            tracks.forEachIndexed { t, info ->
                if (info.kind == TrackKind.EMPTY) return@forEachIndexed
                DotKey(info.name.ifEmpty { "T${t + 1}" }, Modifier.width(each).fillMaxHeight(), selected = t == track && src == 0, hue = hueOf(info.kind),
                    size = 12.sp, hPad = 6.dp, navLabel = "SCRATCH ${info.name}") {
                    if (t != track || src != 0) g.scratchHold.value = false
                    pick.value = t
                    g.scratchSource.intValue = 0
                }
            }
            }
            }
            // the built-in scratch sounds (our own, not samples): a sung "aaah" and a brass stab, through the track's channel
            for ((k, lab) in listOf(1 to "AHH", 2 to "STAB")) {
                DotKey(lab, Modifier.fillMaxHeight(), selected = src == k, hue = Hue.NEON, size = 12.sp, hPad = 8.dp, navLabel = "SCRATCH $lab") {
                    g.scratchHold.value = false
                    g.scratchSource.intValue = if (src == k) 0 else k }
            }
        }
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
        val colW = (maxWidth * 0.4f).coerceAtMost(184.dp)         // the controls give the record room on narrow screens
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                // the biggest square that fits (the deck is narrower than it is tall on some screens)
                val room = if (moves == null) null else com.thorbox.app.live.MovesRoom.of(maxWidth.value, maxHeight.value)
                val side = room?.record?.dp ?: if (maxWidth < maxHeight) maxWidth else maxHeight
                val record: @Composable () -> Unit = {
                Turntable(state, hue, touching.value, spin, Modifier.size(side)
                    .pointerInput(track) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val c = Offset(size.width * 0.47f, size.height * 0.53f)
                            if (hypot(down.position.x - c.x, down.position.y - c.y) > size.width * 0.46f) return@awaitEachGesture
                            down.consume()
                            touching.value = true
                            // every sample with its own time (historical ones too): the engine plays the hand back smoothly
                            val t0 = down.uptimeMillis / 1000.0
                            NativeEngine.scratchTouchAt(true, t0); NativeEngine.scratchPositionAt(0.0, t0)
                            var last = atan2(down.position.y - c.y, down.position.x - c.x)
                            var turned = 0.0
                            var notch = 0
                            var tickNs = 0L
                            fun feed(p: Offset, ms: Long) {
                                val a = atan2(p.y - c.y, p.x - c.x)
                                var d = a - last
                                if (d > PI) d -= (2 * PI).toFloat() else if (d < -PI) d += (2 * PI).toFloat()
                                last = a
                                turned += d                                    // clockwise (y down) = forwards
                                spin[0] += d
                                NativeEngine.scratchPositionAt(turned / (2 * PI) * TURN_SECONDS, ms / 1000.0)
                            }
                            var upMs = down.uptimeMillis
                            while (true) {
                                val ev = awaitPointerEvent()
                                val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                for (h in ch.historical) feed(h.position, h.uptimeMillis)
                                upMs = ch.uptimeMillis
                                if (!ch.pressed) break
                                feed(ch.position, ch.uptimeMillis)
                                // a notch under the finger every eighth of a turn, a heavier one through the cue point
                                val nn = ScratchMixer.notch(turned)
                                if (nn != notch) {
                                    val now = System.nanoTime()
                                    if (now - tickNs > 25_000_000L) {
                                        if ((nn >= 0) != (notch >= 0)) Haptics.detent() else Haptics.step()
                                        tickNs = now
                                    }
                                    notch = nn
                                }
                                if (ch.positionChange() != Offset.Zero) ch.consume()
                            }
                            NativeEngine.scratchTouchAt(false, upMs / 1000.0)
                            touching.value = false
                        }
                    })
                }
                if (moves == null || room == null) record()
                else if (room.column) Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(com.thorbox.app.live.MovesRoom.GAP.dp)) {
                    moves(true, Modifier.width(room.size.dp).fillMaxHeight())
                    Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) { record() }
                } else Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(com.thorbox.app.live.MovesRoom.GAP.dp)) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { record() }
                    moves(false, Modifier.fillMaxWidth().height(room.size.dp))
                }
            }
            Column(Modifier.width(colW).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // CUT: flips the fader while held (open → cut, pulled closed → open), like tapping a crossfader; R2 does the same
                // STOP / START: the turntable's motor; off, the record winds down (a brake), on, it spins back up
                val openNow = g.scratchFaderLevel(flip = false) > 0.5f
                Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    DotHoldKey(if (openNow) "CUT" else "OPEN", g.scratchCutHeld.value, Modifier.weight(1.5f).fillMaxHeight(), hue = hue, size = 18.sp) {
                        g.scratchCutHeld.value = it; fader()
                    }
                    val motor = g.scratchMotor.value
                    DotKey(if (motor) "STOP" else "START", Modifier.weight(1f).fillMaxHeight(), selected = !motor, live = !motor, hue = hue, size = 12.sp, hPad = 4.dp,
                        navLabel = if (motor) "MOTOR STOP" else "MOTOR START") { g.scratchMotor.value = !motor }
                }
                // AUTO: the fader chops in time for you
                Row(Modifier.fillMaxWidth().height(44.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for ((div, lab) in listOf(0 to "AUTO", 8 to "8", 16 to "16", 32 to "32")) {
                        val on = g.scratchAuto.intValue == div
                        DotKey(lab, Modifier.weight(if (div == 0) 1.6f else 1f).fillMaxHeight(), selected = on && div != 0, hue = hue, size = 11.sp, hPad = 2.dp,
                            navLabel = if (div == 0) "AUTO OFF" else "AUTO 1/$div") { g.scratchAuto.intValue = if (on) 0 else div }
                    }
                }
                // CUE: where a touch lands (tap to flip); TORQ: how hard the motor pulls (start and stop times)
                Row(Modifier.fillMaxWidth().height(44.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    val now = g.scratchCueNow.value
                    DotKey(if (now) "CUE NOW" else "CUE BEAT", Modifier.weight(1f).fillMaxHeight(), selected = true, hue = hue, size = 10.sp, hPad = 2.dp,
                        navLabel = "CUE") { g.scratchCueNow.value = !now }
                    DotKey(ScratchMixer.torque(g.scratchTorque.intValue).label, Modifier.weight(1f).fillMaxHeight(), hue = hue, size = 10.sp, hPad = 2.dp,
                        navLabel = "MOTOR TORQUE") { g.scratchTorque.intValue = (g.scratchTorque.intValue + 1) % ScratchMixer.TORQUES.size }
                }
                // HOLD: keep the last bar on the record; VIEW: the record back on the top screen (a screen key moves it away)
                Row(Modifier.fillMaxWidth().height(44.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    DotKey(if (g.scratchHold.value) "HOLDING" else "HOLD BAR", Modifier.weight(1f).fillMaxHeight(), selected = g.scratchHold.value, live = g.scratchHold.value,
                        hue = hue, size = 11.sp, hPad = 4.dp, navLabel = "HOLD BAR") { g.scratchHold.value = !g.scratchHold.value }
                    DotKey("VIEW", Modifier.fillMaxHeight(), selected = g.scratchOnTop.value, hue = hue, size = 11.sp, hPad = 6.dp, navLabel = "RECORD ON TOP") {
                        g.scratchOnTop.value = !g.scratchOnTop.value }
                }
            }
        }
        }
        // the crossfader: drag it (or tap where you want it); the curve key (SMOOTH / DIP / SHARP / HAIR); REV swaps its ends (the hamster switch)
        Row(Modifier.fillMaxWidth().height(48.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            val curve = g.scratchCurve.intValue
            DotKey(ScratchMixer.CURVES[curve.coerceIn(0, 3)], Modifier.fillMaxHeight(), selected = curve >= ScratchMixer.SHARP, hue = hue, size = 10.sp, hPad = 6.dp,
                navLabel = "FADER CURVE") { g.scratchCurve.intValue = (curve + 1) % ScratchMixer.CURVES.size }
            DotKey("REV", Modifier.fillMaxHeight(), selected = g.scratchReverse.value, hue = hue, size = 10.sp, hPad = 6.dp, navLabel = "FADER REVERSE") {
                g.scratchReverse.value = !g.scratchReverse.value }
            Crossfader(state, hue, Modifier.weight(1f).fillMaxHeight())
        }
    }
}

/**
 * The crossfader: a dotted slot, the cap a block of white dots. The record sounds with the cap at the open
 * end (left, or right with REV); the last 4 % at the closed end is the cut-in.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun Crossfader(state: AppState, hue: Hue, modifier: Modifier) {
    val g = state.groove
    Canvas(modifier.semantics {
        contentDescription = "Crossfader"
        stateDescription = if (g.scratchFaderLevel() > 0.5f) "open" else "closed"
        talkSlide(g.scratchFaderPos.floatValue, null) { d -> g.scratchFaderPos.floatValue = (g.scratchFaderPos.floatValue + d).coerceIn(0f, 1f); g.pushScratchFader() }
    }.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            // each sample with its time, so a cut lands exactly where it happened against the record
            fun set(x: Float, ms: Long) { g.scratchFaderPos.floatValue = (x / size.width).coerceIn(0f, 1f); g.pushScratchFader(ms / 1000.0) }
            set(down.position.x, down.uptimeMillis); down.consume()
            while (true) {
                val ev = awaitPointerEvent()
                val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                for (h in ch.historical) set(h.position.x, h.uptimeMillis)
                if (!ch.pressed) break
                set(ch.position.x, ch.uptimeMillis); ch.consume()
            }
        }
    }) {
        val pitch = 5.dp.toPx(); val dot = 1.1f.dp.toPx()
        val cy = size.height / 2f
        val lv = g.scratchFaderLevel()
        var x = pitch / 2
        while (x < size.width) { drawCircle(Dot.Dim, dot, Offset(x, cy)); x += pitch }
        // the open end, in the track's colour
        val openRight = g.scratchReverse.value
        for (k in 0 until 4) drawCircle(hue.at(0.6f), dot * 1.3f, Offset(if (openRight) size.width - pitch / 2 - k * pitch else pitch / 2 + k * pitch, cy - pitch * 1.6f))
        val cx = g.scratchFaderPos.floatValue * size.width
        for (i in -2..2) for (j in -3..3) drawCircle(if (lv > 0.5f) Dot.White else Dot.Mid, dot * 1.2f, Offset((cx + i * pitch * 0.8f).coerceIn(dot, size.width - dot), cy + j * pitch * 0.8f))
    }
}

/**
 * The turntable, in dots: the platter's strobe dots round the rim (they stand still at 33⅓ and drift when the
 * speed is off, like a Technics), the record's grooves (lit in the track's colour while it's what you hear),
 * the label with a white sticker so you can see where you are, the spindle, and the tonearm. It turns at the
 * record's real speed: 33⅓ with the transport, your speed under your finger, spinning back up after a flick.
 */
@Composable
private fun Turntable(state: AppState, hue: Hue, touching: Boolean, spin: FloatArray, modifier: Modifier) {
    Box(modifier.semantics { contentDescription = "Record. Turn it with a finger" }) {
        Canvas(Modifier.fillMaxSize()) {
            state.telemetry.frame.longValue
            val now = state.telemetry.timeSec
            val dt = if (spin[1] == 0f) 0f else (now - spin[1]).coerceIn(0f, 0.1f)
            spin[1] = now
            val mix = NativeEngine.scratchMix()
            val rate = when { touching -> 0f; mix > 0.02f -> NativeEngine.scratchRate(); state.groove.playing.value -> 1f; else -> 0f }
            if (!touching) spin[0] += (dt * 2 * PI / TURN_SECONDS * rate).toFloat()
            spin[2] += (dt * 2 * PI / TURN_SECONDS * (if (touching) 0f else rate - (if (state.groove.playing.value || mix > 0.02f) 1f else 0f))).toFloat()
            val c = Offset(size.width * 0.47f, size.height * 0.53f)
            val r = size.width * 0.46f
            val pitch = 5.5f.dp.toPx(); val dot = 1.05f.dp.toPx()
            // the platter's strobe: two rings of dots on the rim
            for (ring in 0..1) {
                val rr = r - ring * 2.2f.dp.toPx()
                val n = 72
                for (i in 0 until n) {
                    if ((i + ring) % 2 == 1) continue
                    val a = spin[2] + i * 2 * PI.toFloat() / n
                    drawCircle(if (touching) Dot.White else Dot.Low, dot, Offset(c.x + rr * cos(a), c.y + rr * sin(a)))
                }
            }
            // the record: grooves, a little brighter every fourth, lit in the track's colour while it's what you hear
            var ring = r - 6.dp.toPx(); var k = 0
            val label = r * 0.34f
            val lit = (mix * 0.7f).coerceIn(0f, 0.7f)
            while (ring > label + pitch * 0.5f) {
                val n = (2 * PI * ring / pitch).toInt().coerceAtLeast(8)
                val base = if (k % 4 == 0) Dot.Low else Dot.Dim
                val col = if (lit > 0.02f) lerpC(base, hue.at(0.6f), lit) else base
                for (i in 0 until n) {
                    val a = spin[0] + i * 2 * PI.toFloat() / n
                    drawCircle(col, dot, Offset(c.x + ring * cos(a), c.y + ring * sin(a)))
                }
                ring -= pitch; k++
            }
            // the label in the track's colour, with a white sticker from the spindle out: where you are on the record
            var lr = label
            while (lr > pitch) {
                val n = (2 * PI * lr / (pitch * 0.85f)).toInt().coerceAtLeast(6)
                val col = hue.at(0.3f + 0.5f * (lr / label))
                for (i in 0 until n) { val a = spin[0] + i * 2 * PI.toFloat() / n; drawCircle(col, dot * 1.2f, Offset(c.x + lr * cos(a), c.y + lr * sin(a))) }
                lr -= pitch * 0.85f
            }
            var m = pitch * 1.2f
            while (m < r - 8.dp.toPx()) {
                drawCircle(Dot.White, dot * 1.5f, Offset(c.x + m * cos(spin[0]), c.y + m * sin(spin[0])))
                m += pitch * 0.9f
            }
            drawCircle(Color.Black, pitch * 0.8f, c); drawCircle(Dot.White, dot * 1.8f, c)
            // the tonearm: pivot top right, needle in the run-in groove
            val pivot = Offset(size.width * 0.97f, size.height * 0.07f)
            val na = (-55f) * PI.toFloat() / 180f
            val needle = Offset(c.x + r * 0.84f * cos(na), c.y + r * 0.84f * sin(na))
            drawCircle(Dot.Mid, 4.dp.toPx(), pivot); drawCircle(Color.Black, 2.dp.toPx(), pivot)
            val len = hypot(needle.x - pivot.x, needle.y - pivot.y); val steps = (len / (3.dp.toPx())).toInt()
            for (i in 0..steps) { val t = i / steps.toFloat(); drawCircle(Dot.Mid, dot * 1.2f, Offset(pivot.x + (needle.x - pivot.x) * t, pivot.y + (needle.y - pivot.y) * t)) }
            for (i in -2..2) for (j in -1..1) drawCircle(if (mix > 0.02f) Dot.White else Dot.Mid, dot, Offset(needle.x + i * 2.4f.dp.toPx(), needle.y + j * 2.4f.dp.toPx()))
        }
    }
}

/**
 * The top screen while SCRATCH is open: the last 4 s of the track as a dot waveform (newest at the right),
 * the needle where the record is (white, only while it's what you hear), a beat grid, and readouts: the
 * record's speed, the bar held (HOLD), AUTO.
 */
@Composable
fun ScratchTop(state: AppState) {
    val g = state.groove
    val tracks = state.tracks.value
    val hue = hueOf(tracks.getOrNull(scratchedTrack(state))?.kind)
    val picture = remember { ScratchPicture() }
    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            BasicText("SCRATCH", style = Dot.name(Dot.Mid, 14.sp))
            BasicText(scratchedName(state), style = Dot.name(hue.at(0.7f), 22.sp))
            Box(Modifier.weight(1f))
            if (g.scratchHold.value) BasicText("HOLDING BAR", style = Dot.name(hue.at(0.9f), 14.sp))
            if (g.scratchAuto.intValue > 0) BasicText("AUTO 1/${g.scratchAuto.intValue}", style = Dot.name(Dot.White, 14.sp))
        }
        Canvas(Modifier.fillMaxWidth().weight(0.38f)) {
            state.telemetry.frame.longValue
            picture.readWave(state)
            scratchWave(picture, hue, 6.dp.toPx(), 1.4f.dp.toPx(), columns = 128)
        }
        Canvas(Modifier.fillMaxWidth().weight(0.62f)) {
            state.telemetry.frame.longValue
            picture.readHand()
            scratchNotation(picture, hue, 6.dp.toPx(), 1.2f.dp.toPx())
        }
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
            val rate = if (NativeEngine.scratchMix() > 0.02f) NativeEngine.scratchRate() else if (g.playing.value) 1f else 0f
            state.telemetry.frame.longValue
            BasicText(String.format(java.util.Locale.ROOT, "%+.1f×", rate), style = Dot.name(if (abs(rate - 1f) < 0.05f) Dot.Mid else Dot.White, 18.sp))
            BasicText(if (g.scratchCueNow.value) "CUE NOW" else "CUE BEAT", style = Dot.name(Dot.Mid, 12.sp))
            BasicText(ScratchMixer.CURVES[g.scratchCurve.intValue.coerceIn(0, 3)], style = Dot.name(Dot.Mid, 12.sp))
            BasicText(ScratchMixer.torque(g.scratchTorque.intValue).label, style = Dot.name(Dot.Mid, 12.sp))
            if (!g.scratchMotor.value) BasicText("MOTOR OFF", style = Dot.name(hue.at(0.9f), 12.sp))
            if (g.scratchReverse.value) BasicText("REV", style = Dot.name(Dot.Mid, 12.sp))
        }
    }
}

private fun lerpC(a: Color, b: Color, t: Float) = Color(a.red + (b.red - a.red) * t, a.green + (b.green - a.green) * t, a.blue + (b.blue - a.blue) * t, 1f)
