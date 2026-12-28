// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.AppState
import com.thorbox.app.input.navAdjustable
import com.thorbox.app.input.navClickable
import com.thorbox.app.sampler.PitchTime
import com.thorbox.app.sampler.StretchMode
import com.thorbox.app.ui.dots.Dot
import com.thorbox.app.ui.dots.DotDial
import com.thorbox.app.ui.dots.DotKey
import com.thorbox.app.ui.dots.Hue
import com.thorbox.app.ui.dots.dotKeyFace
import com.thorbox.model.PitchClass
import com.thorbox.model.ScaleMode
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/*
 * PITCH + TIME: the whole sample's key and tempo, in the waveform's place. The key is picked on a keyboard and the tempo by
 * pulling the end of the sample along the project's bars. Side by side where there's room, one at a time where there isn't.
 */

/** Which of the two a narrow page shows. */
internal val pitchTimeFace = mutableStateOf(0)

/** The rows both share (METHOD and the rest) are showing in place of the controls under the keyboard and the wave (and of those two on a narrow page): where there's no room for all. */
internal val pitchTimeMore = mutableStateOf(false)

/** The least height the keyboard and the wave can have: two rows of keys a finger can hit. */
private val MAIN = 92.dp
/** The dials over them and the controls under them, with the gaps between. */
private val ROUND = 100.dp
/** What the page needs to show everything at once; with less, the row for both waits behind MORE. */
internal val PITCH_TIME_ALL = MAIN + ROUND + 56.dp

/** [room]: the height there is, or null when the screen round it scrolls and the page is as tall as it needs. */
@Composable
internal fun PitchTimePage(state: AppState, choosing: Choosing, choose: (Choosing) -> Unit, modifier: Modifier, room: Dp?) {
    BoxWithConstraints(modifier) {
        val wide = maxWidth >= 400.dp * LocalDensity.current.fontScale
        val method = choosing == Choosing.METHOD
        val all = room == null || room >= PITCH_TIME_ALL
        val more = !all && pitchTimeMore.value
        // the methods take the place of the controls, and of the whole page where it's small
        val rest = if (method) 156.dp else if (all) ROUND + 56.dp else ROUND
        val main = ((room ?: 0.dp) - rest).coerceAtLeast(MAIN)
        Column(Modifier.fillMaxWidth().then(if (room != null) Modifier.verticalScroll(rememberScrollState()) else Modifier)) {
            if (method) { MethodChoices(state) { choose(Choosing.NOTHING) }; if (!all) return@Column; Spacer(Modifier.height(8.dp)) }
            val under = !method && !more
            if (wide) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth().height(44.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) { KeyDial(state, Modifier.weight(1f)); MatchKey(state) }
                    KeyPicker(state, Modifier.fillMaxWidth().height(main))
                    if (under) Panel(cells = octaveAndDetune(state))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth().height(44.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) { TempoDial(state, Modifier.weight(1f)); LinkKey(state) }
                    StretchWave(state, Modifier.fillMaxWidth().height(main))
                    if (under) TimeControls(state, choosing, choose, emptyList())
                }
            } else Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                // the one showing has its dial up here, the other says where it is and opens
                val tempo = pitchTimeFace.value == 1
                Row(Modifier.fillMaxWidth().height(44.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (tempo) FaceKey(if (state.sampler.info?.key != null) "KEY" else "PITCH", keyWords(state, short = true), Modifier.weight(1f)) { pitchTimeFace.value = 0 }
                    else KeyDial(state, Modifier.weight(1f))
                    if (tempo) TempoDial(state, Modifier.weight(1f)) else FaceKey("TEMPO", tempoWords(state), Modifier.weight(1f)) { pitchTimeFace.value = 1 }
                }
                // the shared keys take two rows here, so they get the keyboard's place too
                if (more) Unit else if (tempo) StretchWave(state, Modifier.fillMaxWidth().height(main)) else KeyPicker(state, Modifier.fillMaxWidth().height(main))
                if (under) {
                    if (tempo) TimeControls(state, choosing, choose, listOf(Cell(44f) { m -> LinkKey(state, m) }))
                    else Panel(cells = listOf(Cell(78f) { m -> MatchKey(state, m) }) + octaveAndDetune(state))
                }
            }
            if (!method && (all || more)) { Spacer(Modifier.height(if (more && wide) 4.dp else 8.dp)); BothPanel(state, choose) }
        }
    }
}

// ================================================================================ words

private fun semis(v: Double) = if (abs(v - v.roundToInt()) < 0.005) String.format(Locale.US, "%+d st", v.roundToInt()) else String.format(Locale.US, "%+.2f st", v)

/** "C MINOR", or how far it has moved when the sample has no key. */
private fun keyWords(state: AppState, short: Boolean): String {
    val sm = state.sampler
    val key = sm.keyNow() ?: return semis(sm.pitchNow())
    val mode = if (short) when (key.mode) { ScaleMode.MAJOR -> "MAJ"; else -> "MIN" } else key.mode.name
    return "${noteName(key.root)} $mode"
}
/** "93.5", or the speed in percent when the sample has no tempo. */
private fun tempoWords(state: AppState): String {
    val sm = state.sampler
    return sm.bpmNow()?.let { "${tempo((it * 10f).roundToInt() / 10f)} BPM" } ?: "${(sm.stretchTempo() * 100).roundToInt()}%"
}
internal fun noteName(p: PitchClass) = p.name.replace("s", "#")

// ================================================================================ the key

/** The key it plays in now, a semitone at a time. */
@Composable
private fun KeyDial(state: AppState, modifier: Modifier) {
    val sm = state.sampler
    val keyed = sm.info?.key != null
    DotDial(if (keyed) "KEY ${semis(sm.pitchNow())}" else "PITCH", keyWords(state, short = false), modifier, ends = true, info = "KEY SHIFT",
        step = { sm.setShift(sm.shiftNow() + it) }) { sm.setShift(0) }
}

@Composable
private fun MatchKey(state: AppState, modifier: Modifier = Modifier) {
    val sm = state.sampler
    val s by state.sample.collectAsState()
    DotKey("KEY MATCH", modifier.heightIn(min = 44.dp), selected = sm.keyMatch.value, enabled = s?.key != null, hue = Hue.AURORA, size = 12.sp, hPad = 4.dp) {
        Info.show("KEY MATCH"); sm.toggleKeyMatch()
    }
}

private fun octaveAndDetune(state: AppState): List<Cell> {
    val sm = state.sampler
    val ct = sm.detune.intValue
    return listOf(
        action("OCT-", info = "KEY SHIFT") { sm.octave(-1) },
        dial("DETUNE", String.format(Locale.US, "%+d ct", ct), 7, (ct + 100) / 200f, centred = true, info = "SAMPLE DETUNE", step = { sm.setDetune(sm.detune.intValue + it) }) { sm.setDetune(0) },
        action("OCT+", info = "KEY SHIFT") { sm.octave(1) },
    )
}

/**
 * One octave of keys: press the key you want the sample in and it goes there the shortest way. The lit one is where it is,
 * WAS where it was recorded, SONG where it would fit your project. A sample with no key of its own gets a ladder of semitones.
 */
@Composable
private fun KeyPicker(state: AppState, modifier: Modifier) {
    val sm = state.sampler
    val s by state.sample.collectAsState()
    val was = s?.key
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (was == null) {
            val now = sm.shiftNow()
            for (row in listOf(0..6, -7..-1)) Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                for (st in row) NoteKey(if (st == 0) "0" else String.format(Locale.US, "%+d", st), null, now == st, Modifier.weight(1f)) { sm.setShift(st) }
            }
            return@Column
        }
        val now = sm.keyNow()?.root
        val project = state.projectKey()
        val song = if (project.mode == ScaleMode.CHROMATIC) null else PitchTime.moved(was.root, sm.keyShift())
        @Composable fun key(p: PitchClass, m: Modifier) = NoteKey(noteName(p), when (p) { was.root -> "WAS".takeIf { was.root != now }; song -> "SONG"; else -> null }, p == now, m) { sm.shiftTo(p) }
        // the sharps, over the gaps between the naturals (none between E and F)
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            Spacer(Modifier.weight(0.5f))
            key(PitchClass.Cs, Modifier.weight(1f)); key(PitchClass.Ds, Modifier.weight(1f))
            Spacer(Modifier.weight(1f))
            key(PitchClass.Fs, Modifier.weight(1f)); key(PitchClass.Gs, Modifier.weight(1f)); key(PitchClass.As, Modifier.weight(1f))
            Spacer(Modifier.weight(0.5f))
        }
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            for (p in PitchClass.entries) if (p.name.length == 1) key(p, Modifier.weight(1f))
        }
    }
}

@Composable
private fun NoteKey(name: String, mark: String?, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.fillMaxHeight().dotKeyFace(live = on, hue = Hue.AURORA)
        .navClickable(label = name, selected = on, state = when (mark) { "WAS" -> "as recorded"; "SONG" -> "your song's key"; else -> null }) { Info.show("KEY SHIFT"); onClick() },
        contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            FitText(name, Dot.name(if (on) Dot.White else Dot.Mid, 15.sp), minSize = 12f)
            if (mark != null) FitText(mark, Dot.label(if (on) Dot.White else Hue.AURORA.at(0.7f)).copy(letterSpacing = 0.sp), minSize = 10f)
        }
    }
}

// ================================================================================ the tempo

/** The tempo it plays at now, half a BPM (or one percent) at a time. */
@Composable
private fun TempoDial(state: AppState, modifier: Modifier) {
    val sm = state.sampler
    val known = sm.info?.bpm != null
    val t = sm.stretchTempo()
    DotDial(if (known) "TEMPO ${(t * 100).roundToInt()}%" else "SPEED", tempoWords(state), modifier, ends = true, info = "FREE TEMPO", step = { sm.nudgeSpeed(it) }) { sm.setSpeed(1f) }
}

@Composable
private fun LinkKey(state: AppState, modifier: Modifier = Modifier) {
    val sm = state.sampler
    DotKey("LINK", modifier.heightIn(min = 44.dp), selected = sm.link.value, hue = Hue.AURORA, size = 12.sp, hPad = 4.dp) { Info.show("LINK PITCH"); sm.setLink(!sm.link.value) }
}

/** How the tempo is set for you. The lit one, pressed again, is off; FIT opens its bars right here. */
@Composable
private fun TimeControls(state: AppState, choosing: Choosing, choose: (Choosing) -> Unit, before: List<Cell>) {
    if (choosing == Choosing.STRETCH) { FitChoices(state) { choose(Choosing.NOTHING) }; return }
    val sm = state.sampler
    val s by state.sample.collectAsState()
    val cur = sm.stretch.value
    fun toggle(m: StretchMode) = sm.setStretch(if (cur == m) StretchMode.OFF else m)
    Panel(cells = before + listOf(
        action("SYNC", cur == StretchMode.SYNC, enabled = s?.bpm != null, group = before.isNotEmpty(), info = "BPM SYNC") { toggle(StretchMode.SYNC) },
        action("HALF", cur == StretchMode.HALF, info = "STRETCH") { toggle(StretchMode.HALF) },
        action("DOUBLE", cur == StretchMode.DOUBLE, info = "STRETCH") { toggle(StretchMode.DOUBLE) },
        action(if (cur == StretchMode.FIT) "FIT ${sm.fitBars.intValue}" else "FIT", cur == StretchMode.FIT) { choose(Choosing.STRETCH) },
    ))
}

/**
 * The sample at the length it has now, over your project's bars: pull it sideways and it stretches, longer to the right.
 * The dim line is where it ended as recorded. Tap to hear it, double-tap for the length it came with.
 */
@Composable
private fun StretchWave(state: AppState, modifier: Modifier) {
    val sm = state.sampler
    val peaks by state.peaks.collectAsState()
    val info by state.sample.collectAsState()
    val groove = state.groove.groove.value
    val tm = rememberTextMeasurer(cacheSize = 32)
    val secs = info?.seconds ?: 0.0
    val tempo = sm.stretchTempo()
    val now = secs / tempo
    val window = maxOf(secs, now) * 1.08
    val turn = remember { floatArrayOf(0f) }
    Box(modifier.clip(RoundedCornerShape(8.dp)).background(Dot.Black)
        .semantics { contentDescription = "Length of the sample" }
        .navAdjustable("LENGTH", onReset = { sm.setSpeed(1f) }, state = String.format(Locale.US, "%.2f seconds", now)) { d ->
            turn[0] -= d / com.thorbox.app.input.Nav.FINE                       // right is longer, as with a finger
            val n = turn[0].toInt()
            if (n != 0) { turn[0] -= n; sm.nudgeSpeed(n) }
        }
        .pointerInput(sm) {
            var from = 1f; var gone = 0f
            detectHorizontalDragGestures(onDragStart = { from = sm.stretchTempo().toFloat(); gone = 0f; Info.show("STRETCH WAVE") }) { change, dx ->
                change.consume(); gone += dx
                sm.setSpeed(PitchTime.pulled(from, sm.info?.bpm, gone / size.width.coerceAtLeast(1)))
            }
        }
        .pointerInput(sm) {
            detectTapGestures(onDoubleTap = { sm.setSpeed(1f) }, onTap = { if (state.playhead.floatValue >= 0f) sm.stopAll() else sm.togglePreview(true) })
        }
        .drawWithCache {
            // built once per (peaks, tempo, size); only the playhead moves
            val ruler = 18.dp.toPx()
            val w = size.width; val wh = size.height - ruler
            val mid = wh / 2f; val amp = wh * 0.44f
            val perSec = if (window > 0) (w / window).toFloat() else 0f
            val end = (now * perSec).toFloat(); val was = (secs * perSec).toFloat()
            val outer = Path(); val inner = Path()
            val p = 4.dp.toPx()
            val src = peaks
            if (src != null && src.size >= 3 && end > p) {
                val buckets = src.size / 3
                for (col in 0 until (end / p).toInt()) {
                    val b0 = (col * p / end * buckets).toInt().coerceIn(0, buckets - 1)
                    val b1 = ((col + 1) * p / end * buckets).toInt().coerceIn(b0 + 1, buckets)
                    var mn = 0f; var mx = 0f; var sq = 0f
                    for (b in b0 until b1) { mn = minOf(mn, src[3 * b]); mx = maxOf(mx, src[3 * b + 1]); sq += src[3 * b + 2] * src[3 * b + 2] }
                    val rms = sqrt(sq / (b1 - b0))
                    fun dots(path: Path, up: Float, down: Float, r: Float) {
                        for (k in kotlin.math.ceil(-up / p - 0.5f).toInt()..kotlin.math.floor(down / p + 0.5f).toInt()) path.addOval(Rect(Offset((col + 0.5f) * p, mid + k * p), r))
                    }
                    dots(outer, mx * amp, -mn * amp, p * 0.2f)
                    if (rms * amp > p * 0.3f) dots(inner, rms * amp, rms * amp, p * 0.34f)
                }
            }
            val hot = Brush.verticalGradient(0f to Hue.AURORA.at(1f), 0.5f to Hue.AURORA.at(0.25f), 1f to Hue.AURORA.at(1f), startY = mid - amp, endY = mid + amp)
            val bar = (240.0 / groove.bpm.coerceAtLeast(1f) * perSec).toFloat()
            val every = if (bar > 0f) generateSequence(1) { it * 2 }.first { bar * it >= 44.dp.toPx() || it >= 1024 } else 1
            val numbers = ArrayList<Pair<Float, TextLayoutResult>>()
            if (bar * every >= 1f) { var k = 0; while (k * bar * every < w && numbers.size < 64) { numbers += k * bar * every to tm.measure(if (k == 0) "BAR 1" else "${k * every + 1}", Dot.label(Dot.Mid)); k++ } }
            val length = tm.measure(String.format(Locale.US, if (now < 10) "%.2f s" else "%.1f s", now), Dot.label(Dot.Black))
            onDrawBehind {
                if (bar >= 6.dp.toPx()) {
                    val beats = bar >= 56.dp.toPx()
                    var k = 0; val each = if (beats) bar / 4f else bar
                    while (k * each <= w) { drawLine(Dot.White.copy(alpha = if (!beats || k % 4 == 0) 0.2f else 0.07f), Offset(k * each, 0f), Offset(k * each, wh), 1f); k++ }
                }
                drawPath(outer, Dot.White.copy(alpha = 0.5f)); drawPath(inner, hot)
                if (abs(was - end) > 3.dp.toPx()) dottedLine(Dot.Mid, was, 0f, wh)
                dottedLine(Dot.White, end.coerceIn(1f, w - 1f), 0f, wh)
                // the length, on a flag at the end you pull
                val fw = length.size.width + 8.dp.toPx(); val fh = 20.dp.toPx()
                val fx = (end - fw).coerceAtLeast(0f)
                drawRoundRect(Dot.White, Offset(fx, 0f), androidx.compose.ui.geometry.Size(fw, fh), androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()))
                drawText(length, topLeft = Offset(fx + 4.dp.toPx(), (fh - length.size.height) / 2f))
                for ((x, t) in numbers) if (x + t.size.width + 4.dp.toPx() <= w) drawText(t, topLeft = Offset(x + 4.dp.toPx(), wh + (ruler - t.size.height) / 2f))
            }
        }) {
        Canvas(Modifier.fillMaxSize()) {
            state.telemetry.frame.longValue
            val at = sm.playheadFrame(state.playhead.floatValue, state.groove.transport[14].toInt())
            if (at >= 0 && sm.originalFrames > 0 && window > 0) {
                val x = (at / sm.originalFrames * now / window * size.width).toFloat()
                drawLine(Dot.White, Offset(x, 0f), Offset(x, size.height - 18.dp.toPx()), 2.dp.toPx())
            }
        }
        if (sm.rendering.value) Working(state, "RENDERING", Modifier.align(Alignment.Center))
    }
}

// ================================================================================ both

/** What the key and the tempo share: the method, the turntable transpose, and the two ways back. */
@Composable
private fun BothPanel(state: AppState, choose: (Choosing) -> Unit) {
    val sm = state.sampler
    val tr = sm.transpose.intValue
    Panel(cells = listOf(
        Cell(116f) { m -> MethodKey(sm.algo.value, m, false, "METHOD") { Info.show("METHOD"); choose(Choosing.METHOD) } },
        dial("ALL PADS", String.format(Locale.US, "%+d st", tr), 6, (tr + 24) / 48f, centred = true, group = true, info = "TRANSPOSE",
            step = { sm.setTranspose(sm.transpose.intValue + it) }) { sm.setTranspose(0) },
        action("USE KEY+BPM", group = true, info = "USE SAMPLE KEY+BPM") { state.setProjectFromSample() },
        action("RESET", enabled = sm.pitchTimeSet(), info = "RESET PITCH + TIME") { sm.resetPitchTime() },
    ))
}

/** Narrow: the one of the two that isn't showing, and where it is; press it to change over. */
@Composable
private fun FaceKey(name: String, value: String, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.fillMaxHeight().dotKeyFace().semantics { role = Role.Button }
        .navClickable(label = "$name $value", onClick = onClick).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(name, style = Dot.label(), maxLines = 1)
            FitText(value, Dot.name(Dot.White, 14.sp), minSize = 12f)
        }
    }
}
