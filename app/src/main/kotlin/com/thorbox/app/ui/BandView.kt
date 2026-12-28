// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.AppState
import com.thorbox.app.input.navClickable
import com.thorbox.app.ui.dots.Dot
import com.thorbox.app.ui.dots.DotKey
import com.thorbox.app.ui.phosphor.Character
import com.thorbox.app.ui.phosphor.CrewPortrait
import com.thorbox.app.ui.phosphor.engineCharacter
import com.thorbox.app.ui.phosphor.engineOf
import com.thorbox.app.ui.scenes.TrackMachine
import com.thorbox.app.ui.scenes.trackPick
import com.thorbox.model.TrackKind

/** Keep the musicians in track order. A second row starts at four on a narrow screen. */
internal fun bandColumns(count: Int, wide: Boolean): Int = when {
    count <= 3 -> count.coerceAtLeast(1)
    count == 4 && wide -> 4
    else -> (count + 1) / 2
}

@Composable
internal fun BandView(state: AppState, modifier: Modifier = Modifier) {
    val tracks = state.tracks.value
    val active = tracks.indices.filter { tracks[it].kind != TrackKind.EMPTY }
    val channels = state.groove.channels.value
    val hasSolo = active.any { channels[it].solo }
    val take = state.live
    Column(modifier.padding(horizontal = 6.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            val columns = bandColumns(active.size, maxWidth >= 680.dp)
            if (active.isEmpty()) {
                CrewPortrait(state, Character.BLIP, false, Modifier.fillMaxSize())
            } else Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                active.chunked(columns).forEach { row ->
                    Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        row.forEach { track ->
                            key(track) { BandMember(state, track, hasSolo, Modifier.weight(1f).fillMaxHeight()) }
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(if (take.jam.value) "REC ${com.thorbox.app.clock(take.seconds.intValue.toDouble())}" else "TAP A TRACK TO EDIT",
                style = Dot.label(if (take.jam.value) Dot.Record else Dot.Mid),
                modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            DotKey(if (take.jam.value) "KEEP JAM" else if (take.saving.value) "SAVING" else "REC JAM",
                Modifier.height(46.dp), enabled = !take.saving.value, record = take.jam.value) { take.toggleJam() }
        }
    }
}

@Composable
private fun BandMember(state: AppState, t: Int, hasSolo: Boolean, modifier: Modifier) {
    val g = state.groove
    val channel = g.channels.value[t]
    val kind = state.trackKind(t)
    val hero = if (kind == TrackKind.SYNTH) engineCharacter(engineOf(state.synthPatchFor(t))) else Character.of(kind)
    val label = state.tracks.value[t].name
    val audible = !channel.mute && (!hasSolo || channel.solo)
    val ink = if (audible) Dot.White else Dot.Mid
    Column(modifier.clip(RoundedCornerShape(10.dp)).background(Color(0xFF090B0F))) {
        Column(Modifier.fillMaxWidth().weight(1f)
            .navClickable(label = "EDIT ${t + 1} $label") { state.selectTrack(t) }
            .padding(horizontal = 6.dp, vertical = 3.dp)) {
            Text("${t + 1}  $label", style = Dot.name(ink, 13.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            val machine = trackPick(state, t)
            if (machine == null) CrewPortrait(state, hero, audible, Modifier.fillMaxWidth().weight(1f), if (audible) 1f else 0.24f, track = t)
            else BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                // a small window gets the mixer's bigger dots
                TrackMachine(state, t, machine, maxWidth < 200.dp || maxHeight < 100.dp, if (audible) 1f else 0.3f, Modifier.fillMaxSize())
            }
            Canvas(Modifier.fillMaxWidth().height(7.dp)) {
                state.telemetry.frame.longValue
                val peak = if (audible) maxOf(g.meters[t * 2], g.meters[t * 2 + 1]) else 0f
                val cells = (size.width / 6.dp.toPx()).toInt().coerceAtLeast(1)
                val pitch = size.width / cells
                val level = kotlin.math.sqrt(peak.coerceIn(0f, 1f)) * cells
                for (i in 0 until cells) drawCircle(
                    when {
                        i >= level -> Dot.Off
                        i == cells - 1 && peak >= 0.999f -> Dot.Record
                        else -> ink
                    }, 1.5.dp.toPx(), Offset((i + 0.5f) * pitch, size.height / 2))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            DotKey("M", Modifier.weight(1f), record = channel.mute, hPad = 0.dp, navLabel = "MUTE $label") {
                g.setChannel(t) { it.copy(mute = !it.mute) }
            }
            DotKey("S", Modifier.weight(1f), selected = channel.solo, hPad = 0.dp, navLabel = "SOLO $label") {
                g.setChannel(t) { it.copy(solo = !it.solo) }
            }
        }
    }
}
