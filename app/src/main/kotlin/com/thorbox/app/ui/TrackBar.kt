// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.AppState
import com.thorbox.app.Flow
import com.thorbox.app.input.navClickable
import com.thorbox.app.ui.dots.Dot
import com.thorbox.app.ui.dots.DotGlyph
import com.thorbox.app.ui.dots.DotIcon
import com.thorbox.app.ui.dots.dotKeyFace
import com.thorbox.app.ui.dots.hueOf
import com.thorbox.app.ui.phosphor.meterUnit
import com.thorbox.model.TrackKind
import kotlin.math.ceil

/** True where a track bar is already on show, so the screens inside don't draw their own track switches. */
val LocalTrackBar = compositionLocalOf { false }

/** Its width as a column: with it, the Thor's top screen keeps 701 dp, just over what DRUMS' full layout needs (700). */
val TRACK_BAR = 56.dp
/** The least width the top screen's content area must have before the bar takes its share. */
val TRACK_BAR_NEEDS = 420.dp

/**
 * The track bar: every track as a tile, with its short name, its level in its instrument's colour, and whether it's
 * selected, muted or armed. Tap one to select it; tap the lit one to go between its sound and its steps; hold one to
 * mute it. On the buttons: SELECT + L1 / R1, and SELECT + L3 (press or hold). Free slots show one + tile.
 *
 * A column where it's given a tall space (the right edge of the top screen, the rail on a phone), a row in a wide one.
 * Draws nothing where a bar is already on show ([LocalTrackBar]). [playPage]: on PAGES' PLAY page, where the lit
 * tile opens the sound (there's no top screen in view to flip to the steps).
 */
@Composable
fun TrackBar(state: AppState, modifier: Modifier = Modifier, playPage: Boolean = false) {
    if (LocalTrackBar.current) return
    val tracks = state.tracks.value
    val used = tracks.indices.filter { tracks[it].kind != TrackKind.EMPTY }
    if (used.isEmpty()) return
    val room = used.size < tracks.size
    val gap = 4.dp
    val addLen = 40.dp
    BoxWithConstraints(modifier) {
        val tall = maxHeight > maxWidth
        val across = maxWidth
        val space = (if (tall) maxHeight else maxWidth) - (if (room) addLen + gap else 0.dp) - gap * (used.size - 1)
        val len = (space / used.size).coerceIn(0.dp, if (tall) 56.dp else 132.dp)
        val tile = if (tall) Modifier.fillMaxWidth().height(len) else Modifier.width(len).fillMaxHeight()
        val tiles: @Composable () -> Unit = {
            for (t in used) key(t) {
                TrackTile(state, t, if (tall) across else len, if (tall) len else maxHeight, playPage, tile)
            }
            if (room) Box((if (tall) Modifier.fillMaxWidth().height(addLen) else Modifier.width(addLen).fillMaxHeight())
                .navClickable(label = "ADD TRACK") { Info.show("ADD TRACK"); state.openAddTrack() },
                contentAlignment = Alignment.Center) { DotIcon(DotGlyph.PLUS, Dot.Mid, Modifier.size(20.dp)) }
        }
        if (tall) Column(verticalArrangement = Arrangement.spacedBy(gap)) { tiles() }
        else Row(Modifier.fillMaxHeight(), horizontalArrangement = Arrangement.spacedBy(gap)) { tiles() }
    }
}

/**
 * One track: its name over its level. Only the selected tile has a face, so the bar reads as one lit tile beside the
 * screen, not as eight more boxes. A muted track says MUTE in its level's place; a tile too short for that (under
 * 40 dp) has its name struck through.
 */
@Composable
private fun TrackTile(state: AppState, t: Int, w: Dp, h: Dp, playPage: Boolean, modifier: Modifier) {
    val g = state.groove
    val tr = state.tracks.value[t]
    val on = t == state.selectedTrack
    // derived: volume automation remakes the channels every frame, and the tile shows only these two
    val muted by remember(g, t) { derivedStateOf { g.channels.value[t].mute } }
    val silent by remember(g, t) { derivedStateOf { val c = g.channels.value; c[t].mute || (!c[t].solo && c.any { it.solo }) } }          // another track's solo quiets it too
    val armed = on && g.recording.value
    val scale = LocalDensity.current.fontScale
    val two = h >= 40.dp * scale                                 // room for a second line of type
    // Doto is monospaced: how many 12 sp characters fit
    val chars = ((w - 8.dp).value / (CHAR_DP * scale)).toInt().coerceIn(2, 12)
    val style = Dot.label(if (on) Dot.White else Dot.Mid).copy(letterSpacing = 0.5.sp)
    Box(
        modifier.then(if (on) Modifier.dotKeyFace(selected = true, record = armed) else Modifier)
            .navClickable(label = "TRACK ${t + 1} ${tr.name}", selected = on,
                state = listOfNotNull("muted".takeIf { muted }, "quiet, another track is soloed".takeIf { silent && !muted }, "recording".takeIf { armed })
                    .joinToString().ifEmpty { null },
                longLabel = if (muted) "Unmute" else "Mute", onLongClick = { state.toggleTrackMute(t) }) {
                Info.show("TRACK BAR"); state.tapTrack(t, playPage)
            }
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FitText(Flow.shortName(tr.name, chars), style, Modifier.drawWithContent {
                drawContent()
                if (muted && !two) {
                    val pitch = 4.dp.toPx()
                    var x = pitch / 2f
                    while (x < size.width) { drawCircle(Dot.White, 1.dp.toPx(), Offset(x, size.height / 2f)); x += pitch }
                }
            }, minSize = 12f)
            if (muted && two) Text("MUTE", style = style, maxLines = 1, softWrap = false)
            else Level(state, t, silent)
        }
    }
}

/** The track's level as five dots in its instrument's colour, the last one red when it clips. Only this redraws. */
@Composable
private fun Level(state: AppState, t: Int, silent: Boolean) {
    val hue = hueOf(state.trackKind(t))
    Canvas(Modifier.width(30.dp).height(5.dp).graphicsLayer { }) {
        state.telemetry.frame.longValue
        val m = state.groove.meters
        val peak = if (silent) 0f else maxOf(m[2 * t], m[2 * t + 1])
        val lit = ceil(meterUnit(peak) * LEVELS).toInt()
        val pitch = size.width / LEVELS
        for (i in 0 until LEVELS) drawCircle(
            when {
                i == LEVELS - 1 && peak >= 0.99f -> Dot.Record
                i < lit -> hue.at(0.25f + 0.75f * i / (LEVELS - 1))
                silent -> Dot.Off
                else -> hue.at(0.3f).copy(alpha = 0.35f)            // at rest: still says which instrument it is
            }, 2.dp.toPx(), Offset((i + 0.5f) * pitch, size.height / 2f))
    }
}

private const val LEVELS = 5
/** The advance of one 12 sp Doto character with 0.5 sp of tracking, in dp at font scale 1. */
private const val CHAR_DP = 7.5f
