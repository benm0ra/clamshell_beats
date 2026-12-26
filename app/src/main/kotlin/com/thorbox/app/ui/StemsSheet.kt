// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.AppState
import com.thorbox.app.stems.StemController
import java.util.Locale
import kotlin.math.log10

/** Each stem's colour (pad colours, so they match the pads they'll be chopped onto). */
fun stemColor(name: String): Color = when (name) {
    "drums" -> Tb.Pads[0]; "bass" -> Tb.Pads[5]; "vocals" -> Tb.Pads[7]; else -> Tb.Pads[3]
}

/**
 * STEMS: split the sampler track's sample into drums / bass / other / vocals on the device, then keep
 * one, rebalance them, or send them to their own tracks. Chops and pad settings stay in every case.
 */
@Composable
fun StemsSheet(state: AppState, modifier: Modifier = Modifier) {
    val st = state.stems
    val t = st.sheet.intValue
    if (t < 0) return
    val sm = state.samplerFor(t)
    val set = st.sets[t]
    val job = st.job.value
    val close = { st.close() }
    val trackName = state.tracks.value.getOrNull(t)?.name ?: "T${t + 1}"

    Column(modifier.sheet(onClose = close).width(720.dp).padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("STEMS", style = Type.title)
            Text("$trackName · ${set?.originalName ?: sm.info?.name ?: "no sample"}", color = Tb.Muted, fontSize = 12.sp, maxLines = 1, modifier = Modifier.weight(1f))
            HwButton("✕", Modifier.width(44.dp), minHeight = 34.dp, fontSize = 14, onClick = close)
        }
        when {
            job != null && job.track == t -> Running(job) { st.cancel() }
            set != null -> Mixer(state, t, set)
            else -> Start(state, t, job)
        }
    }
}

@Composable
private fun Start(state: AppState, t: Int, other: StemController.Job?) {
    val st = state.stems
    val s = state.samplerFor(t).info
    val why = st.blocked(t)
    Text(buildString {
        append("Splits ")
        append(s?.let { "${it.name} (${stemClock(it.seconds)})" } ?: "the sample")
        append(" into drums, bass, other and vocals, right here on the device; nothing leaves it. ")
        append("The four stems are saved as WAVs in Music/Clamshell Beats/Stems and always add back up to the original. ")
        append("Then use one, rebalance them, or give each its own track: your chops and pads stay as they are.")
    }, color = Tb.Muted, fontSize = 12.sp, lineHeight = 16.sp)
    if (other != null) Text("Splitting ${other.name} on another track first.", color = Tb.Warn, fontSize = 12.sp)
    else if (why != null) Text(why, color = Tb.Warn, fontSize = 12.sp)
    // the whole sample, or just the selected pad's slice (much quicker on a long song)
    val slice = st.slice(t)
    val rate = s?.sampleRate ?: 44100
    Row(Modifier.fillMaxWidth().height(52.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        HwButton("SPLIT WHOLE SAMPLE" + (s?.let { " · ${stemClock(it.seconds)}" } ?: ""), Modifier.weight(1f).fillMaxHeight(), active = why == null,
            enabled = why == null, accent = Tb.Good, minHeight = 48.dp, fontSize = 13) { st.split(t) }
        if (slice != null) HwButton("SPLIT PAD ${slice.first + 1} SLICE · ${stemClock(slice.second.length.toDouble() / rate)}", Modifier.weight(1f).fillMaxHeight(),
            active = why == null, enabled = why == null, accent = Tb.Key, minHeight = 48.dp, fontSize = 13) { st.split(t, slice.first) }
    }
    if (slice != null) Text("A slice: only that stretch is separated; the stems stay the sample's length, and everywhere else the audio stays in OTHER.",
        color = Tb.Dim, fontSize = 11.sp, lineHeight = 14.sp)
}

@Composable
private fun Running(job: StemController.Job, onCancel: () -> Unit) {
    var now by remember { mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
    LaunchedEffect(job) { while (true) { kotlinx.coroutines.delay(500); now = android.os.SystemClock.elapsedRealtime() } }
    val p = job.progress.floatValue
    val el = (now - job.started) / 1000.0
    val left = if (p > 0.04f) el * (1 - p) / p else null
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(job.stage.value.label.uppercase() + (job.slice?.let { " · ${it.uppercase()} SLICE" } ?: ""), style = Type.label, modifier = Modifier.weight(1f))
        Text(String.format(Locale.US, "%d%%", (p * 100).toInt()), style = Type.valueLg)
    }
    Box(Modifier.fillMaxWidth().height(14.dp).background(Tb.Raised, RoundedCornerShape(7.dp))) {
        Box(Modifier.fillMaxWidth(p.coerceIn(0f, 1f)).fillMaxHeight().background(Tb.Good, RoundedCornerShape(7.dp)))
    }
    Text(buildString {
        append(stemClock(el)).append(" so far")
        left?.let { append(" · about ").append(stemClock(it)).append(" to go") }
        append(". It keeps going if you close this; playback works meanwhile, though the CPU is busy.")
    }, color = Tb.Muted, fontSize = 12.sp)
    HwButton("CANCEL", Modifier.fillMaxWidth().height(46.dp), accent = Tb.Warn, minHeight = 44.dp, fontSize = 13, onClick = onCancel)
}

@Composable
private fun Mixer(state: AppState, t: Int, set: StemController.StemSet) {
    val st = state.stems
    val playing = set.playing.intValue
    if (set.regionLabel != null) Text("${set.regionLabel.uppercase()} SLICE SEPARATED · the rest of the sample is in OTHER", style = Type.label, color = Tb.Muted)
    for (i in set.names.indices) {
        val name = set.names[i]
        val c = stemColor(name)
        val g = set.gains[i]
        Row(Modifier.fillMaxWidth().height(46.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(6.dp).fillMaxHeight().background(c, RoundedCornerShape(3.dp)))
            Text(name.uppercase(), color = Tb.Text, fontWeight = FontWeight.Black, fontSize = 14.sp, maxLines = 1, softWrap = false, modifier = Modifier.width(70.dp))
            // ▶: hear this stem now (the track switches to it and plays it from the top); ■ stops
            HwButton(if (st.listening.intValue == i) "■" else "▶", Modifier.width(48.dp).fillMaxHeight(), active = st.listening.intValue == i, accent = c,
                minHeight = 40.dp, fontSize = 14, hPad = 2.dp) { st.listen(t, i) }
            HwButton(if (playing == i) "PLAYING" else "USE", Modifier.width(80.dp).fillMaxHeight(), hPad = 6.dp, active = playing == i, accent = c,
                minHeight = 40.dp, fontSize = 12) { st.keep(t, i) }
            DragValue("LEVEL", if (g <= 0f) "OFF" else String.format(Locale.US, "%+.1f dB", 20 * log10(g)), c,
                Modifier.weight(1f).fillMaxHeight(), pxPerUnit = 300f, compact = true, navFine = 0.02f,
                onDelta = { d -> set.gains[i] = (set.gains[i] + d).coerceIn(0f, 2f) }, onReset = { set.gains[i] = 1f })
            HwButton("M", Modifier.width(48.dp).fillMaxHeight(), active = set.muted[i], accent = Tb.Warn, minHeight = 40.dp, fontSize = 14, hPad = 2.dp) {
                set.muted[i] = !set.muted[i]
            }
            HwButton("S", Modifier.width(48.dp).fillMaxHeight(), active = set.solo[i], accent = Tb.Key, minHeight = 40.dp, fontSize = 14, hPad = 2.dp) {
                set.solo[i] = !set.solo[i]
            }
        }
    }
    val here = state.tracks.value.getOrNull(t)?.name ?: "this track"
    Text("USE plays just that stem on this track. Set levels (M mutes, S solos), then APPLY MIX to hear that balance, or TO TRACKS: " +
        "each stem you can hear gets its own sampler track playing the same notes, and $here is muted. Chops stay either way.",
        color = Tb.Muted, fontSize = 12.sp, lineHeight = 16.sp)
    Row(Modifier.fillMaxWidth().height(50.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        HwButton(if (playing == -1) "ORIGINAL ✓" else "ORIGINAL", Modifier.weight(1f).fillMaxHeight(), active = playing == -1, accent = Tb.EncWhite,
            minHeight = 46.dp, fontSize = 13) { st.original(t) }
        HwButton(if (st.busy.value) "PRINTING…" else if (playing == StemController.StemSet.MIX) "APPLY MIX ✓" else "APPLY MIX",
            Modifier.weight(1.2f).fillMaxHeight(), active = playing == StemController.StemSet.MIX, enabled = !st.busy.value, accent = Tb.Good,
            minHeight = 46.dp, fontSize = 13) { st.applyMix(t) }
        HwButton("TO TRACKS", Modifier.weight(1.2f).fillMaxHeight(), active = true, accent = Tb.Key, minHeight = 46.dp, fontSize = 13) { st.toTracks(t) }
        if (st.canSplit) HwButton("NEW SPLIT", Modifier.weight(0.9f).fillMaxHeight(), minHeight = 46.dp, fontSize = 12) { st.newSplit(t) }
    }
}

private fun stemClock(s: Double): String { val x = s.toLong().coerceAtLeast(0); return "${x / 60}:${String.format(Locale.US, "%02d", x % 60)}" }
