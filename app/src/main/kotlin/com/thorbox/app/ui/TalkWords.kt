// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.thorbox.app.AppState
import com.thorbox.app.groove.FX_INFO
import com.thorbox.app.groove.GrooveController
import com.thorbox.app.groove.Steps
import com.thorbox.app.groove.fxReadout
import com.thorbox.app.input.TalkCells
import com.thorbox.app.input.TalkTap
import com.thorbox.app.levels.LevelMode
import com.thorbox.app.levels.Levels
import com.thorbox.app.live.heldFx
import com.thorbox.app.live.waitWords
import com.thorbox.app.sampler.PadTool
import com.thorbox.model.PPQN
import com.thorbox.model.TRACK_COUNT
import java.util.Locale
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.roundToInt

/* What TalkBack says about the drawn screens, and the names of the drawn pads. Words only; the gestures are in input/Talk.kt. */

/** The bar and beat, for a drawn position: read when it's asked for. */
internal fun positionWords(state: AppState): String {
    val g = state.groove
    if (!g.playing.value) return "stopped"
    val beat = floor(g.loopTick / PPQN).toInt()
    return "bar ${beat / 4 + 1}, beat ${beat % 4 + 1}"
}

/** The master's level now, for a drawn meter. */
internal fun levelWords(state: AppState): String {
    val m = state.groove.meters
    val peak = maxOf(m[2 * TRACK_COUNT], m[2 * TRACK_COUNT + 1])
    return if (peak < 0.001f) "silent" else "${(20f * log10(peak)).roundToInt()} dB"
}

/** VISUAL's LIVE board. */
internal fun boardWords(state: AppState): String =
    "${positionWords(state)}, ${String.format(Locale.US, "%.1f", state.groove.groove.value.bpm)} BPM, level ${levelWords(state)}"

/** LIVE's stage display: the pattern, what's coming and when, what's thrown at the mix. */
internal fun stageWords(state: AppState): String {
    val g = state.groove; val s = state.stage
    val next = g.queuedPattern.intValue
    return listOfNotNull(
        g.patternName(g.patternIdx.intValue), positionWords(state),
        when {
            s.toDrop() >= 0 -> "drop in ${waitWords(s.toDrop())}"
            s.dropHeld.value -> "the mix is cut until you let go of DROP"
            s.toReturn() >= 0 -> "the mix is back in ${waitWords(s.toReturn())}"
            else -> null
        },
        if (next >= 0) g.patternName(next) + (if (s.toLaunch() >= 0) " in ${waitWords(s.toLaunch())}" else " next") else null,
        heldFx(state).joinToString().ifEmpty { null },
        if (state.live.jam.value) "recording the set" else null,
    ).joinToString(". ")
}

/** An FX tile: its name, whether it's latched, what it does where it's set, and its track when it isn't the whole mix. */
internal fun fxWords(state: AppState, id: Int): String {
    val g = state.groove
    val (x, y) = fxReadout(id, g.fxEffX(id), g.fxEffY(id))
    val to = g.fxTarget.value[id]
    return listOfNotNull(FX_INFO[id]?.name, if (g.fxLatched.intValue and (1 shl id) != 0) "latched" else "off", x, y,
        if (to >= 0) "on " + state.tracks.value.getOrNull(to)?.name.orEmpty() else null).joinToString()
}

/** A step of a drawn row or grid, in words; [velocity] is null when it is empty. */
internal fun stepWords(step: Int, velocity: Float?): String =
    "step ${step + 1}, " + if (velocity == null) "off" else "on, velocity ${(velocity * 100).roundToInt()}%"

/** The loudest hit of [note] on [step], or null. */
internal fun hitOn(g: GrooveController, track: Int, note: Int, step: Int): Float? {
    val c = g.clips.value[track]
    return c.notes.filter { it.note == note && Steps.stepOf(it, c.lengthTicks) == step }.maxOfOrNull { it.velocity }
}

/** The 16 sampler pads' names (Pad16Deck draws and plays them). */
@Composable
internal fun PadsTalk(state: AppState) {
    val sm = state.sampler
    TalkCells(4, 4) { c ->
        val k = (3 - c / 4) * 4 + c % 4                       // pad 1 is bottom left
        val lm = state.levelMode.value
        val tool = state.padTools.tool.value
        val region = sm.regions.value.getOrNull(sm.sliceOf(k))
        role = Role.Button
        contentDescription = if (lm == LevelMode.OFF) "Pad ${k + 1}" else "Pad ${k + 1}, ${Levels.label(lm, k)}"
        val words = if (lm != LevelMode.OFF) "" else listOfNotNull(
            "selected".takeIf { sm.selected.intValue == k }, "empty".takeIf { region == null },
            "muted".takeIf { sm.pads.value[k].mute }, "plays the keys".takeIf { sm.keysPad.intValue == k }).joinToString()
        if (words.isNotEmpty()) stateDescription = words
        onClick(label = if (tool == PadTool.NONE) "play" else tool.name.lowercase()) {
            var played = false
            TalkTap.tap({ if (!state.padTools.hit(k)) { played = true; state.padDown(k, 0.85f) } }, { if (played) state.padUp(k) })
            true
        }
        if (lm == LevelMode.OFF) customActions = listOf(
            CustomAccessibilityAction("Select") { sm.selected.intValue = k; true },
            CustomAccessibilityAction(if (sm.pads.value[k].mute) "Unmute" else "Mute") { sm.toggleMute(k); true })
    }
}

/** The DRUMS deck's 16 cells: the drum pads, or the selected drum's steps (DrumCells draws and plays them). */
@Composable
internal fun DrumPadsTalk(state: AppState, stepMode: Boolean) {
    val dc = state.drums; val g = state.groove; val track = dc.track
    TalkCells(4, 4) { c ->
        role = Role.Button
        val voices = dc.kit.value.voices
        if (stepMode) {
            // the step it names is the step it changes, whatever bar the playhead has moved on to since
            val step = g.pageStart(track, 16) + c
            val drum = dc.selected.intValue
            contentDescription = voices.getOrNull(drum)?.name.orEmpty()
            if (step >= Steps.count(g.clips.value[track].lengthTicks)) { stateDescription = "past the end of the pattern"; disabled(); return@TalkCells }
            stateDescription = stepWords(step, hitOn(g, track, drum, step))
            onClick(label = "toggle") { g.drumToggle(step, drum); g.cursor.intValue = step; true }
        } else {
            val k = (3 - c / 4) * 4 + c % 4
            val lm = state.levelMode.value
            contentDescription = if (lm == LevelMode.OFF) voices.getOrNull(k)?.name ?: "Pad ${k + 1}" else "Pad ${k + 1}, ${Levels.label(lm, k)}"
            if (lm == LevelMode.OFF && dc.selected.intValue == k) stateDescription = "selected"
            onClick(label = "play") {
                if (lm != LevelMode.OFF) dc.hitLevel(state.levelSrc.intValue, k, lm, 0.85f)
                else TalkTap.tap({ dc.hit(k, 0.85f) }, { dc.release(k) })
                true
            }
        }
    }
}

/** The XY pad: every latched effect moves together, a tenth at a time; double-tap says where they are. */
internal fun Modifier.xyTalk(state: AppState): Modifier = composed {
    val view = LocalView.current
    val g = state.groove
    semantics(mergeDescendants = true) {
        val on = FX_INFO.keys.filter { g.fxLatched.intValue and (1 shl it) != 0 }
        contentDescription = "XY pad"
        stateDescription = on.joinToString { FX_INFO[it]?.name.orEmpty() }.ifEmpty { "nothing latched" }
        onClick(label = "hear it") { view.announceForAccessibility(on.joinToString(". ") { fxWords(state, it) }); true }
        fun move(name: String, dx: Float, dy: Float) = CustomAccessibilityAction(name) {
            val id = on.firstOrNull()
            if (id != null) g.fxMoveLatched((g.fxX[id] + dx).coerceIn(0f, 1f), (g.fxY[id] + dy).coerceIn(0f, 1f))
            id != null
        }
        customActions = listOf(move("Right", 0.1f, 0f), move("Left", -0.1f, 0f), move("Up", 0f, 0.1f), move("Down", 0f, -0.1f)) +
            on.map { id -> CustomAccessibilityAction("Unlatch ${FX_INFO[id]?.name.orEmpty()}") { if (g.fxLatched.intValue and (1 shl id) != 0) g.toggleLatch(id); true } }
    }
}
