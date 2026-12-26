// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.AppState
import com.thorbox.app.groove.Automation
import kotlinx.coroutines.delay
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue

/**
 * This track's automation, right under its knobs (synth and drum screens), so recording a sweep
 * never means leaving the sound you're shaping:
 *
 *   [● REC]  ~~~ every lane of this track, one line each, in its knob's colour, with the playhead ~~~  [CLEAR]
 *
 * REC + play, then turn any knob: the move loops with the pattern. Touch the knob again to take
 * over. CLEAR asks once ("SURE?") and only clears this track. Empty, the strip says how it works.
 */
@Composable
fun TrackLanes(state: AppState, track: Int, modifier: Modifier = Modifier, height: Dp = 32.dp,
               dots: com.thorbox.app.ui.dots.Hue? = null) {
    @Suppress("NAME_SHADOWING") val dots = dots ?: if (com.thorbox.app.ui.phosphor.phosphorOn) com.thorbox.app.ui.dots.LocalHue.current else null
    val g = state.groove
    val all = g.auto.lanes.value
    val keys = all.keys.filter { Automation.trackOf(it) == track }.sorted()
    val rec = g.recording.value
    var confirm by remember { mutableStateOf(false) }
    LaunchedEffect(confirm) { if (confirm) { delay(2500); confirm = false } }
    val path = remember { Path() }

    if (dots != null) { DotLanes(state, track, keys, rec, confirm, { confirm = it }, path, dots, modifier, height); return }
    Row(modifier.fillMaxWidth().height(height), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        HwButton(if (rec) "● REC" else "○ REC", Modifier.width(78.dp).fillMaxHeight(), active = rec, accent = Tb.Warn, minHeight = height, fontSize = 11, hPad = 4.dp) {
            g.toggleRecord()
        }
        Box(Modifier.weight(1f).fillMaxHeight().background(Tb.Void.copy(alpha = 0.6f), RoundedCornerShape(6.dp))) {
            if (keys.isEmpty()) {
                Text(if (rec) "Recording: press ▶ and turn any knob" else "AUTOMATION · REC + ▶, then turn a knob: the move loops with the pattern",
                    color = if (rec) Tb.Warn else Tb.Dim, fontSize = 11.sp, maxLines = 1,
                    modifier = Modifier.align(Alignment.CenterStart).padding(horizontal = 10.dp))
            } else Canvas(Modifier.fillMaxWidth().fillMaxHeight().padding(horizontal = 6.dp, vertical = 4.dp)) {
                state.telemetry.frame.longValue
                val len = g.loopLen(track).toFloat().coerceAtLeast(1f)
                for (key in keys) {
                    val pts = all[key].orEmpty(); if (pts.isEmpty()) continue
                    val (lo, hi) = Automation.range(key)
                    fun y(v: Float) = size.height * (1f - ((v - lo) / (hi - lo)).coerceIn(0f, 1f))
                    path.reset()
                    var prev = pts.last().value
                    path.moveTo(0f, y(prev))
                    for (p in pts) { val x = size.width * p.tick / len; path.lineTo(x, y(prev)); path.lineTo(x, y(p.value)); prev = p.value }
                    path.lineTo(size.width, y(prev))
                    drawPath(path, laneColor(key), style = Stroke(2.dp.toPx()))
                }
                if (g.transport[1] != 0.0) {
                    val x = size.width * ((g.loopTick % len) / len).toFloat()
                    drawLine(if (rec) Tb.Warn else Tb.Text, Offset(x, 0f), Offset(x, size.height), 1.5.dp.toPx())
                }
            }
        }
        if (keys.isNotEmpty()) {
            Text("${keys.size}", color = Tb.Muted, fontSize = 11.sp, fontFamily = Tb.Mono)
            HwButton(if (confirm) "SURE?" else "CLEAR", Modifier.width(70.dp).fillMaxHeight(), active = confirm, accent = Tb.Warn, minHeight = height, fontSize = 11, hPad = 4.dp) {
                if (confirm) { g.auto.clearTrack(track); confirm = false } else confirm = true
            }
        }
    }
}

/**
 * DOTTED OUT: REC as a dot key (red while recording), the lanes on a black field in the instrument's
 * colours (knob 1 deep … knob 4 hot), a short hint when there are none, and CLEAR → SURE?.
 */
@Composable
private fun DotLanes(state: AppState, track: Int, keys: List<String>, rec: Boolean, confirm: Boolean, setConfirm: (Boolean) -> Unit,
                     path: Path, hue: com.thorbox.app.ui.dots.Hue, modifier: Modifier, height: Dp) {
    val g = state.groove
    val all = g.auto.lanes.value
    val D = com.thorbox.app.ui.dots.Dot
    Row(modifier.fillMaxWidth().height(height), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        com.thorbox.app.ui.dots.DotKey("REC", Modifier.fillMaxHeight(), record = rec, navLabel = "RECORD MOVES") { g.toggleRecord() }
        // empty, the row lets the floor's landscape through (only the hint keeps a black field); with lanes, it's black
        Box(Modifier.weight(1f).fillMaxHeight().then(if (keys.isEmpty()) Modifier else Modifier.background(D.Black, RoundedCornerShape(8.dp)))) {
            if (keys.isEmpty()) {
                androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().fillMaxHeight()) {
                    // whole, or shorter, or not at all: beside the bar pager in SPLIT, on a phone above all, it was cut mid-word
                    val room = maxWidth - 14.dp
                    val density = androidx.compose.ui.platform.LocalDensity.current
                    val words = (if (rec) listOf("RECORDING: TURN A KNOB", "TURN A KNOB") else listOf("REC, PLAY, TURN A KNOB", "REC, TURN A KNOB"))
                        .firstOrNull { with(density) { (it.length * 8.2f).sp.toDp() } <= room }           // 12 sp Doto: 7.2 wide, 1 apart
                    if (words != null) Text(words,
                        style = D.label(if (rec) D.Record else D.Low), maxLines = 1, softWrap = false,
                        modifier = Modifier.align(Alignment.CenterStart).padding(start = 6.dp)
                            .background(D.Black, RoundedCornerShape(4.dp)).padding(horizontal = 4.dp, vertical = 1.dp))
                }
            } else Canvas(Modifier.fillMaxWidth().fillMaxHeight().padding(horizontal = 6.dp, vertical = 6.dp)) {
                state.telemetry.frame.longValue
                val len = g.loopLen(track).toFloat().coerceAtLeast(1f)
                for (key in keys) {
                    val pts = all[key].orEmpty(); if (pts.isEmpty()) continue
                    val (lo, hi) = Automation.range(key)
                    fun y(v: Float) = size.height * (1f - ((v - lo) / (hi - lo)).coerceIn(0f, 1f))
                    path.reset()
                    var prev = pts.last().value
                    path.moveTo(0f, y(prev))
                    for (p in pts) { val x = size.width * p.tick / len; path.lineTo(x, y(prev)); path.lineTo(x, y(p.value)); prev = p.value }
                    path.lineTo(size.width, y(prev))
                    val knob = laneKnob(key)
                    val c = if (knob == null) D.Mid else hue.at(0.2f + 0.25f * knob)
                    drawPath(path, c, style = Stroke(2.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round,
                        pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(0f, 5.dp.toPx()), 0f)))
                }
                if (g.transport[1] != 0.0) {
                    val x = size.width * ((g.loopTick % len) / len).toFloat()
                    drawLine(if (rec) D.Record else D.White, Offset(x, 0f), Offset(x, size.height), 1.5.dp.toPx())
                }
            }
        }
        if (keys.isNotEmpty()) {
            Text("${keys.size}", style = D.label(), maxLines = 1)
            com.thorbox.app.ui.dots.DotKey(if (confirm) "SURE?" else "CLEAR", Modifier.fillMaxHeight(), record = confirm, navLabel = "CLEAR MOVES") {
                if (confirm) { g.auto.clearTrack(track); setConfirm(false) } else setConfirm(true)
            }
        }
    }
}

private fun laneKnob(key: String): Int? {
    val p = key.split(":")
    return when (p.getOrNull(1)) { "syn" -> p.getOrNull(3)?.toIntOrNull(); "drm" -> p.getOrNull(4)?.toIntOrNull(); else -> null }
}

/** A lane is drawn in the colour of the knob it moves (blue / green / white / orange), mixer lanes muted. */
private fun laneColor(key: String): Color {
    val p = key.split(":")
    val knob = when (p.getOrNull(1)) {
        "syn" -> p.getOrNull(3)?.toIntOrNull()
        "drm" -> p.getOrNull(4)?.toIntOrNull()
        else -> null
    }
    return when (knob) {
        0 -> Tb.EncBlue; 1 -> Tb.EncGreen; 2 -> Tb.EncWhite; 3 -> Tb.EncOrange
        else -> if (key.endsWith(":pitch")) Tb.Key else Tb.Muted
    }
}
