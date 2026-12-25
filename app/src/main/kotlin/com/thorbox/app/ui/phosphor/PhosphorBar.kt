// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui.phosphor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.AppState
import com.thorbox.app.groove.STEP_TICKS
import com.thorbox.app.ui.Info
import com.thorbox.app.input.navAdjustable
import com.thorbox.app.input.navClickable
import com.thorbox.model.PPQN
import com.thorbox.model.TRACK_COUNT
import java.util.Locale
import kotlin.math.floor
import kotlin.math.log10

/*
 * PHOSPHOR, phase 2: the top bar. One line above every top-screen view, everything live drawn in dots:
 *
 *   ▶ 2.3  [16 step dots]   92.0 bpm   c minor   swing 54%   pat 1   [master L/R]
 *
 * On a narrow screen the later fields drop off (the transport, position and BPM always stay).
 * Tap the transport to play / stop, drag the BPM sideways (double-tap rounds it), tap the key for the key
 * sheet. Only the playhead glows orange: the bar is otherwise white dots on black.
 */

/** A frame clock for a dot canvas: milliseconds since the last frame (0 on the first). */
class DotClock { private var last = -1f
    fun dt(now: Float): Float { val d = if (last < 0f) 0f else ((now - last) * 1000f).coerceIn(0f, 100f); last = now; return d }
}

/**
 * A live readout in the 5 × 7 dot font, right-aligned in room for [widest]. [text] and [slot] are read
 * every frame (draw phase only: no recomposition at 120 Hz). Like every live canvas here it has a layer of its own,
 * so its redraw doesn't re-record what's around it.
 */
@Composable
fun DotText(state: AppState, widest: String, modifier: Modifier, slot: () -> Int = { 0 }, level: () -> Float = { 1f }, text: () -> String) {
    val cols = DotFont.width(widest)
    val field = remember(cols) { DotField(cols, DotFont.H, tauMs = 140f) }
    val paints = remember { DotPaints() }
    val clock = remember { DotClock() }
    val tel = state.telemetry
    Canvas(modifier.aspectRatio(cols / DotFont.H.toFloat()).graphicsLayer { }) {
        tel.frame.longValue
        field.clear()
        val t = text()
        DotFont.write(field, t, cols - DotFont.width(t), 0, level(), slot())
        field.step(clock.dt(tel.timeSec))
        val pitch = minOf(size.height / DotFont.H, size.width / cols)
        field.draw(this, Offset(size.width - cols * pitch, (size.height - DotFont.H * pitch) / 2f), pitch, paints)
    }
}

/** dB → 0..1 on a −48…+3 dB meter scale. */
fun meterUnit(peak: Float): Float = if (peak <= 1e-5f) 0f else ((20f * log10(peak) + 48f) / 51f).coerceIn(0f, 1f)
/** Colour slot for a meter dot at [unit] on that scale: white, caution from −6 dBFS, record from −1. */
fun meterSlot(unit: Float): Int { val db = unit * 51f - 48f; return if (db > -1f) 2 else if (db > -6f) 3 else 0 }

/** A horizontal stereo dot meter (two rows), peak hold dot per side, clip glows record red. */
@Composable
fun DotMeterH(state: AppState, left: () -> Float, right: () -> Float, cols: Int, modifier: Modifier) {
    val field = remember(cols) { DotField(cols, 2, tauMs = 180f) }
    val paints = remember { DotPaints(0.7f) }
    val clock = remember { DotClock() }
    val hold = remember { FloatArray(4) }
    val tel = state.telemetry
    Canvas(modifier.aspectRatio(cols / 2.6f).graphicsLayer { }) {
        tel.frame.longValue
        val now = tel.timeSec
        field.clear()
        for (r in 0..1) {
            val u = meterUnit(if (r == 0) left() else right())
            val lit = (u * cols).toInt()
            for (c in 0 until lit) field.lift(c, r, 0.9f, meterSlot((c + 0.5f) / cols))
            if (u >= hold[r] || now - hold[2 + r] > 1.2f) { if (u >= hold[r]) hold[2 + r] = now; hold[r] = if (u >= hold[r]) u else maxOf(u, hold[r] - 0.01f) }
            val hc = (hold[r] * cols).toInt().coerceAtMost(cols - 1)
            if (hold[r] > 0.02f) field.lift(hc, r, 1f, meterSlot((hc + 0.5f) / cols))
        }
        field.step(clock.dt(now))
        val pitch = minOf(size.width / cols, size.height / 2f)
        field.draw(this, Offset(0f, (size.height - 2 * pitch) / 2f), pitch, paints)
    }
}

/** The bar's current step in the loop, as 16 dots: the playhead glows, the bar's beats are brighter. */
@Composable
fun StepDots(state: AppState, modifier: Modifier) {
    val field = remember { DotField(16, 1, tauMs = 220f) }
    val paints = remember { DotPaints(0.66f) }
    val clock = remember { DotClock() }
    val tel = state.telemetry
    val g = state.groove
    Canvas(modifier.aspectRatio(16f / 1.6f).graphicsLayer { }) {
        tel.frame.longValue
        field.clear()
        for (c in 0 until 16) field.lift(c, 0, if (c % 4 == 0) 0.32f else 0.14f)
        if (g.playing.value) {
            val step = floor(g.loopTick / STEP_TICKS).toInt() % 16
            field.lift(step, 0, 1f, 1)
        }
        field.step(clock.dt(tel.timeSec))
        val pitch = minOf(size.width / 16f, size.height)
        field.draw(this, Offset(0f, (size.height - pitch) / 2f), pitch, paints)
    }
}

private val labelStyle get() = TextStyle(color = Ph.TextLow, fontFamily = Ph.Mono, fontSize = 8.sp, letterSpacing = 0.5.sp, lineHeight = 9.sp)
private val valueStyle get() = TextStyle(color = Ph.TextHigh, fontFamily = Ph.Mono, fontWeight = FontWeight.Medium, fontSize = 12.sp)

@Composable
private fun Field(label: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(modifier.fillMaxHeight(), verticalArrangement = Arrangement.Center) {
        Text(label, style = labelStyle, maxLines = 1)
        content()
    }
}

/**
 * PHOSPHOR's top bar (see the file comment). It fits the width it gets: transport, position and BPM always;
 * then, as room allows, the steps, the key, the master meter, swing and the pattern.
 */
@Composable
fun PhosphorBar(state: AppState, modifier: Modifier = Modifier, height: Dp = 34.dp) {
    val g = state.groove
    val playing = g.playing.value
    val gr = g.groove.value
    val bpmNow = rememberUpdatedState(gr.bpm)
    val acc = remember { FloatArray(1) }
    val digits = 18.dp
    androidx.compose.foundation.layout.BoxWithConstraints(
        modifier.height(height).background(Ph.S1, RoundedCornerShape(10.dp)).border(1.dp, Ph.Hairline, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 3.dp),
    ) {
        val w = maxWidth
        Row(Modifier.fillMaxHeight(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // transport: ▶ / ■ and bar.beat; the playhead is the one thing that glows
            Row(Modifier.fillMaxHeight().navClickable(label = if (playing) "STOP" else "PLAY") { g.togglePlay() },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                DotText(state, ">", Modifier.height(digits), slot = { if (g.playing.value) 1 else 0 }) { if (g.playing.value) ">" else "#" }
                DotText(state, "64.4", Modifier.height(digits)) {
                    val beat = floor(g.loopTick / PPQN).toInt()
                    "${beat / 4 + 1}.${beat % 4 + 1}"
                }
            }
            if (w >= 360.dp) StepDots(state, Modifier.width(84.dp).height(9.dp))
            // BPM: drag sideways (a tenth per 6 dp), double-tap rounds to a whole BPM
            Row(Modifier.fillMaxHeight()
                .navAdjustable("BPM", onReset = { g.nudgeBpm(Math.round(bpmNow.value) - bpmNow.value) }) { d -> state.midi.learn.touched(com.thorbox.app.io.MidiLearn.TEMPO); g.nudgeBpm(d * 20f) }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(onDragStart = { acc[0] = 0f; state.midi.learn.touched(com.thorbox.app.io.MidiLearn.TEMPO) }) { ch, dx ->
                        ch.consume(); acc[0] += dx
                        val steps = (acc[0] / 6.dp.toPx()).toInt()
                        if (steps != 0) { acc[0] -= steps * 6.dp.toPx(); g.nudgeBpm(steps * 0.1f) }
                    }
                }
                .pointerInput(Unit) { detectTapGestures(onDoubleTap = { g.nudgeBpm(Math.round(bpmNow.value) - bpmNow.value) }) },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                DotText(state, "300.0", Modifier.height(digits)) { String.format(Locale.US, "%.1f", g.groove.value.bpm) }
                // Ableton Link: the tempo is the session's (LINK, then how many others are in it; "wait" while PLAY waits for its bar)
                val lk = state.link
                val midiIn = state.midi.externalBpm.value != null       // SYNC IN: following an outside MIDI clock
                Text(when {
                    midiIn -> "midi in"
                    !lk.on.value -> "bpm"
                    lk.waiting.value -> "link · wait"
                    lk.peers.intValue > 0 -> "link · ${lk.peers.intValue}"
                    else -> "link"
                }, style = labelStyle, color = if (midiIn || (lk.on.value && lk.peers.intValue > 0)) Ph.Accent else androidx.compose.ui.graphics.Color.Unspecified)
            }
            if (w >= 400.dp) Field("key", Modifier.navClickable(label = "KEY") { state.showKeySheet.value = true }) {
                Text(g.key().label().lowercase(), style = valueStyle, maxLines = 1)
            }
            if (w >= 540.dp) Field("swing") { Text("${(gr.swing * 100).toInt()}%", style = valueStyle, maxLines = 1) }
            if (w >= 620.dp) Field("pattern") { Text(g.patternName(g.patternIdx.intValue).lowercase(), style = valueStyle, maxLines = 1) }
            Box(Modifier.weight(1f))
            if (w >= 470.dp) DotMeterH(state, { g.meters[2 * TRACK_COUNT] }, { g.meters[2 * TRACK_COUNT + 1] }, 24, Modifier.height(10.dp))
        }
    }
}

// --------------------------------------------------------------------------- PHOSPHOR, phase 3: mixer

/** One strip's dot fields (fader + meters, pan), remade when the strip's size changes. */
class StripDots {
    var body: DotField? = null
    var pan: DotField? = null
    val paints = DotPaints(0.64f)
    val clock = DotClock()
    val panClock = DotClock()
    /** [peakL, peakR, timeL, timeR, clip time] */
    val hold = floatArrayOf(0f, 0f, 0f, 0f, -10f)
    /** One look: the selected strip's fader cap and pan bar light in its track's colour (null: the accent). */
    var tint: androidx.compose.ui.graphics.Color? = null
}

/** Fader rows run on the same law as the classic fader: 0 dB at 75% of the travel. */
private fun bodyField(d: StripDots, rows: Int): DotField =
    d.body?.takeIf { it.rows == rows } ?: DotField(BODY_COLS, rows, tauMs = 170f).also { d.body = it }

const val BODY_COLS = 6

/**
 * The strip's fader and meters as dots, laid out in [x0]..right of the canvas: three fader columns (a dim
 * column below the cap, the cap a bar of three dots, orange on the selected strip), a gap, then L and R
 * meters: white, caution yellow from −6 dBFS, record red from −1, peak-hold dot per side, a red top row
 * after a clip. Falling levels fade like phosphor. Returns the dot pitch and the field's top, for the scale.
 */
fun DrawScope.phosphorFader(
    d: StripDots, x0: Float, faderUnit: Float, meterL: Float, meterR: Float, selected: Boolean, now: Float,
    meterToUnit: (Float) -> Float,
): Pair<Float, Float> {
    // never draws outside the canvas: a short strip gets fewer rows, and below 4 rows smaller dots
    // (it used to keep 8 rows whatever the height and spill up over the dB readout)
    val across = ((size.width - x0) / BODY_COLS).coerceAtLeast(1f)          // never 0: that would be endless rows
    val rows = maxOf(4, ((size.height - 4.dp.toPx()) / minOf(6.dp.toPx(), across)).toInt())
    val pitch = minOf(6.dp.toPx(), across, size.height / rows)
    val f = bodyField(d, rows)
    val top = (size.height - rows * pitch) / 2f
    f.clear()
    d.tint?.let { f.colors[1] = it }
    val y = (rows - 1) * (1f - faderUnit.coerceIn(0f, 1f))
    for (r in (y + 1).toInt().coerceAtLeast(0) until rows) f.lift(1, r, 0.26f)
    for (c in 0..2) f.splat(c.toFloat(), y, 1f, if (selected) 1 else 0)
    for (side in 0..1) {
        val p = if (side == 0) meterL else meterR
        if (p >= 0.99f) d.hold[4] = now
        val u = meterToUnit(p)
        val col = 4 + side
        val lit = (u * rows).toInt()
        for (k in 0 until lit) { val r = rows - 1 - k; f.lift(col, r, 0.9f, meterSlotFader((k + 0.5f) / rows)) }
        if (u >= d.hold[side] || now - d.hold[2 + side] > 1.2f) {
            if (u >= d.hold[side]) { d.hold[side] = u; d.hold[2 + side] = now } else d.hold[side] = maxOf(u, d.hold[side] - 0.012f)
        }
        if (d.hold[side] > 0.02f) {
            val k = (d.hold[side] * rows).toInt().coerceIn(0, rows - 1)
            f.lift(col, rows - 1 - k, 1f, meterSlotFader((k + 0.5f) / rows))
        }
        if (now - d.hold[4] < 2f) f.lift(col, 0, 1f, 2)
    }
    f.step(d.clock.dt(now))
    f.draw(this, Offset(x0, top), pitch, d.paints)
    return pitch to top
}

/** Meter rows on the fader law: −1 dB and up record red, −6 caution, below white. */
private fun meterSlotFader(n: Float): Int {
    val db = com.thorbox.app.ui.faderToDb(n)
    return if (db > -1f) 2 else if (db > -6f) 3 else 0
}

/** Pan as a row of dots: centre marked, a dim run from the centre, the position a 3-dot bar. */
fun DrawScope.phosphorPan(d: StripDots, pan: Float, selected: Boolean, now: Float) {
    val pitch = 5.dp.toPx()
    val cols = maxOf(7, (size.width / pitch).toInt().let { if (it % 2 == 0) it - 1 else it })
    val f = d.pan?.takeIf { it.cols == cols } ?: DotField(cols, 3, tauMs = 120f).also { d.pan = it }
    f.clear()
    d.tint?.let { f.colors[1] = it }
    val mid = (cols - 1) / 2
    f.lift(mid, 0, 0.3f); f.lift(mid, 2, 0.3f)
    val x = mid + pan.coerceIn(-1f, 1f) * mid
    val lo = minOf(mid.toFloat(), x).toInt(); val hi = maxOf(mid.toFloat(), x).toInt()
    for (c in lo..hi) f.lift(c, 1, 0.24f)
    for (r in 0..2) f.splat(x, r.toFloat(), 1f, if (selected) 1 else 0)
    f.step(d.panClock.dt(now))
    f.draw(this, Offset((size.width - cols * pitch) / 2f, (size.height - 3 * pitch) / 2f), pitch, d.paints)
}

/** The rail's output meter as two dot columns. */
@Composable
fun DotMeterV(state: AppState, level: () -> Float, modifier: Modifier) {
    val d = remember { StripDots() }
    val tel = state.telemetry
    Canvas(modifier.graphicsLayer { }) {
        tel.frame.longValue
        val now = tel.timeSec
        val pitch = minOf(6.dp.toPx(), size.width / 3f).coerceAtLeast(1f)
        val rows = maxOf(4, (size.height / pitch).toInt())
        val f = d.body?.takeIf { it.rows == rows && it.cols == 2 } ?: DotField(2, rows, tauMs = 170f).also { d.body = it }
        f.clear()
        val l = level().coerceIn(0f, 1f)
        val lit = (l * rows).toInt()
        for (k in 0 until lit) for (c in 0..1) f.lift(c, rows - 1 - k, 0.9f, if (l > 0.98f && k >= rows - 2) 2 else 0)
        f.step(d.clock.dt(now))
        f.draw(this, Offset((size.width - 2 * pitch) / 2f, size.height - rows * pitch), pitch, d.paints)
    }
}

/**
 * The view change: a screen of void-black dots covers the new view and shrinks away over 220 ms, so it
 * appears through a dot screen (halftone), like the device's display warming up. Starts again whenever
 * [key] changes; draws nothing the rest of the time.
 */
@Composable
fun DotDissolve(key: Any, modifier: Modifier) {
    val p = remember { androidx.compose.animation.core.Animatable(1f) }
    val first = remember { BooleanArray(1) { true } }
    androidx.compose.runtime.LaunchedEffect(key) {
        if (first[0]) { first[0] = false; return@LaunchedEffect }
        p.snapTo(0f); p.animateTo(1f, androidx.compose.animation.core.tween(220, easing = androidx.compose.animation.core.FastOutSlowInEasing))
    }
    val pts = remember { ArrayList<Offset>() }
    val sparks = remember { ArrayList<Offset>() }
    val sizeKey = remember { FloatArray(2) }
    Canvas(modifier) {
        val t = p.value
        if (t >= 1f) return@Canvas
        val pitch = 10.dp.toPx()
        if (sizeKey[0] != size.width || sizeKey[1] != size.height) {
            sizeKey[0] = size.width; sizeKey[1] = size.height; pts.clear(); sparks.clear()
            var y = pitch / 2; while (y < size.height + pitch) { var x = pitch / 2; while (x < size.width + pitch) { pts += Offset(x, y); x += pitch }; y += pitch }
            pts.forEachIndexed { i, o -> if (i % 23 == 0) sparks += o }
        }
        val r = pitch * 0.75f * (1f - t)
        drawPoints(pts, androidx.compose.ui.graphics.PointMode.Points, Ph.Void, strokeWidth = 2f * r, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        // the first half lights a few of them orange: the one thing that glows, for a moment
        if (t < 0.5f) drawPoints(sparks, androidx.compose.ui.graphics.PointMode.Points, Ph.Accent.copy(alpha = 0.35f * (1f - 2f * t)),
            strokeWidth = pitch * 0.3f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
    }
}
