// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.live

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.AppState
import com.thorbox.app.groove.FX_NAMES
import com.thorbox.app.input.navClickable
import com.thorbox.app.ui.FitText
import com.thorbox.app.ui.FxDeck
import com.thorbox.app.ui.Info
import com.thorbox.app.ui.NAV_BAR
import com.thorbox.app.ui.NavBadge
import com.thorbox.app.ui.ScratchDeck
import com.thorbox.app.ui.LocalShortSplit
import com.thorbox.app.ui.dots.DeckStatusDots
import com.thorbox.app.ui.dots.Dot
import com.thorbox.app.ui.dots.DotGlyph
import com.thorbox.app.ui.dots.DotIcon
import com.thorbox.app.ui.dots.DotKey
import com.thorbox.app.ui.dots.Hue
import com.thorbox.app.ui.dots.LocalHue
import com.thorbox.app.ui.dots.dotKeyFace
import com.thorbox.engine.NativeEngine
import com.thorbox.engine.NativeEngine.BuildPart
import com.thorbox.model.PPQN
import com.thorbox.model.TRACK_COUNT
import com.thorbox.model.TrackKind
import kotlinx.coroutines.delay

/**
 * LIVE's bottom screen: everything a performance needs under one pair of thumbs, with nothing on it that edits.
 *
 *   top      back · PLAY (hold to stop) · when patterns and tracks change · FX · SCRATCH · SETUP
 *   left     one field, four across: the 16 patterns, then the 8 tracks under them
 *   right    the moves: DROP (biggest), BUILD, FILL, ROLL
 *   foot     the stored mixes A–D, ALL IN, CLEAN, REC JAM
 *
 * The same pieces re-flow for three shapes: the Thor's near-square deck, a narrow split pane, and a wide phone.
 */
@Composable
fun LiveDeck(state: AppState) {
    val stage = state.stage
    val page = stage.page.value
    val nav = state.input.navMode.value
    androidx.compose.runtime.CompositionLocalProvider(LocalHue provides Hue.NEON) {
        BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
            val narrow = maxWidth < 420.dp
            // (a phone's SPLIT has no height for a foot, so it takes the wide shape sooner)
            val wide = maxWidth > maxHeight * if (LocalShortSplit.current) 1f else 1.45f
            val status = nav || (!narrow && maxHeight >= 440.dp)
            Column(Modifier.fillMaxSize().padding(start = 8.dp, top = 8.dp, end = 8.dp, bottom = if (status) 0.dp else 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TopKeys(state, narrow)
                when (page) {
                    LivePage.FX -> FxDeck(state, Modifier.weight(1f).fillMaxWidth())
                    LivePage.SCRATCH -> ScratchDeck(state, Modifier.weight(1f).fillMaxWidth(), backLabel = "‹ PADS") { stage.show(LivePage.PADS) }
                    LivePage.SETUP -> Setup(state, Modifier.weight(1f).fillMaxWidth())
                    LivePage.PADS -> {
                        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Fields(state, Modifier.weight(if (wide) 1.9f else if (narrow) 2.1f else 1.8f).fillMaxHeight(), narrow)
                            Moves(state, Modifier.weight(1f).fillMaxHeight())
                            if (wide) Column(Modifier.weight(0.8f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) { MixKey(state, 0); MixKey(state, 1) }
                                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) { MixKey(state, 2); MixKey(state, 3) }
                                Row(Modifier.weight(1f).fillMaxWidth()) { AllInKey(state) }
                                Row(Modifier.weight(1f).fillMaxWidth()) { CleanKey(state) }
                                Row(Modifier.weight(1f).fillMaxWidth()) { JamKey(state) }
                            }
                        }
                        if (!wide) Row(Modifier.fillMaxWidth().height(48.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            for (i in 0 until LiveController.MIXES) MixKey(state, i)
                            AllInKey(state, 1.5f)
                            if (!narrow) { CleanKey(state, 1.4f); JamKey(state, 1.7f) }
                        }
                    }
                }
                if (status) DeckStatusDots(state, "LIVE", statusWords(state), Hue.NEON, Modifier.height(NAV_BAR))
            }
            NavBadge(state, 1)
        }
    }
}

/** Off to the side of the field: one line of keys that never moves, whatever page is under it. */
@Composable
private fun TopKeys(state: AppState, narrow: Boolean) {
    val stage = state.stage
    val page = stage.page.value
    val quants: @Composable RowScope.() -> Unit = {
        QuantKey("PATTERNS", stage.patternQuant.value.label, "patterns change ${stage.patternQuant.value.says}") { stage.patternQuant.value = stage.patternQuant.value.next(); Info.toast("PATTERNS CHANGE", stage.patternQuant.value.says) }
        QuantKey("TRACKS", stage.trackQuant.value.label, "tracks change ${stage.trackQuant.value.says}") {
            val all = Quant.forTracks
            stage.trackQuant.value = all[(all.indexOf(stage.trackQuant.value) + 1) % all.size]; Info.toast("TRACKS CHANGE", stage.trackQuant.value.says)
        }
    }
    val pages: @Composable RowScope.() -> Unit = {
        for ((p, name) in listOf(LivePage.FX to "FX", LivePage.SCRATCH to "SCRATCH", LivePage.SETUP to "SETUP"))
            Box(Modifier.weight(if (p == LivePage.FX) 0.7f else 1f).fillMaxHeight().dotKeyFace(selected = page == p).navClickable(label = "LIVE $name") { stage.show(p) }.padding(horizontal = 2.dp),
                contentAlignment = Alignment.Center) { FitText(name, Dot.name(if (page == p) Color.White else Color(0xFFC4CDD6), 13.sp).copy(letterSpacing = 0.sp), minSize = 10f) }
    }
    Row(Modifier.fillMaxWidth().height(48.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.width(48.dp).fillMaxHeight().dotKeyFace().navClickable(label = if (page == LivePage.PADS) "LEAVE LIVE" else "BACK TO THE PADS") { stage.back() },
            contentAlignment = Alignment.Center) { DotIcon(DotGlyph.BACK, Dot.White, Modifier.size(20.dp)) }
        PlayKey(state)
        quants()
        if (!narrow) pages()
    }
    if (narrow) Row(Modifier.fillMaxWidth().height(44.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        pages()
        CleanKey(state)
    }
}

/** PLAY starts. Playing, it takes a held press to stop: the key fills while you hold it. */
@Composable
private fun PlayKey(state: AppState) {
    val stage = state.stage
    val playing = state.groove.playing.value
    Box(Modifier.width(56.dp).fillMaxHeight().liveFace(state) {
        val h = stage.stopHold.floatValue
        when { h > 0f -> Face(Dot.White, Dot.White.copy(alpha = 0.6f), h); playing -> Face(Dot.White, Dot.White.copy(alpha = 0.25f)); else -> Face(Dot.Dim) }
    }.pressable(if (playing) "STOP, HOLD" else "PLAY", if (playing) "playing" else "stopped") { stage.play(it) }, contentAlignment = Alignment.Center) {
        DotIcon(if (playing && stage.stopHold.floatValue > 0f) DotGlyph.STOP else DotGlyph.PLAY, if (playing) Dot.White else Dot.Mid, Modifier.size(22.dp))
    }
}

/** The 16 patterns, then the 8 tracks: one field, four across, so the D-pad walks straight through it. */
@Composable
private fun Fields(state: AppState, modifier: Modifier, narrow: Boolean) {
    val stage = state.stage
    val g = state.groove
    val shown = stage.cursorShown.value && !state.input.navMode.value
    val cursor = stage.cursor.intValue
    val used = g.song.value.map { it.pattern }.toSet()
    Column(modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        for (r in 0 until 4) Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            for (c in 0 until 4) {
                val p = r * 4 + c
                PatternPad(state, p, Modifier.weight(1f).fillMaxHeight()
                    .pressable("PATTERN ${p + 1}", padSays(state, p)) { if (it) { stage.cursorShown.value = false; stage.padDown(p) } else stage.padUp(p) },
                    picked = shown && cursor == p, inSong = p in used)
            }
        }
        Box(Modifier.height(3.dp))
        for (r in 0 until 2) Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            for (c in 0 until 4) {
                val t = r * 4 + c
                if (state.trackKind(t) == TrackKind.EMPTY) { Box(Modifier.weight(1f).fillMaxHeight()); continue }
                val w = stage.want.value
                TrackPad(state, t, Modifier.weight(1f).fillMaxHeight()
                    .pressable("TRACK ${t + 1} ${state.tracks.value[t].name}", if (w.audible(t)) "playing" else "muted") { if (it) { stage.cursorShown.value = false; stage.trackDown(t) } else stage.trackUp(t) },
                    picked = shown && cursor == 16 + t, narrow = narrow)
            }
        }
    }
}

/** DROP leads; what brings you to it comes next; the small stuff under it. */
@Composable
private fun Moves(state: AppState, modifier: Modifier) {
    val stage = state.stage
    val beats by remember(state) { derivedStateOf { state.telemetry.frame.longValue; beatsLeft(stage.toReturn()) } }
    val drop by remember(state) { derivedStateOf { state.telemetry.frame.longValue; stage.toDrop().let { if (it < 0) "" else waitWords(it) } } }
    val held = stage.dropHeld.value; val cut = stage.dropped.value
    val building = stage.building.value
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        MoveKey(state, "DROP", "R1", Modifier.weight(1.9f).fillMaxWidth(), lit = cut, size = 30.sp,
            note = if (held) "LET GO" else if (cut && beats > 0) "IN $beats" else "HOLD") { stage.drop(it) }
        MoveKey(state, "BUILD", "Y", Modifier.weight(1.35f).fillMaxWidth(), lit = building, size = 20.sp,
            note = if (building) drop else "${stage.buildBars.intValue} BAR" + if (stage.buildBars.intValue > 1) "S" else "",
            fill = { stage.buildAmount }) { if (it) stage.build() }
        Row(Modifier.weight(1.1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MoveKey(state, "FILL", "", Modifier.weight(1.3f).fillMaxHeight(), lit = stage.fillHeld.value, size = 15.sp, note = "HOLD") { stage.fill(it) }
            // SOLO turns the track keys into solos for as long as it's lit
            Box(Modifier.weight(1.2f).fillMaxHeight().dotKeyFace(selected = stage.solo.value).navClickable(label = "SOLO") { Info.show("SOLO"); stage.solo.value = !stage.solo.value },
                contentAlignment = Alignment.Center) { FitText("SOLO", Dot.name(if (stage.solo.value) Color.White else Color(0xFFC4CDD6), 15.sp), minSize = 12f) }
        }
        val now = stage.rolling.intValue
        for (pair in listOf(listOf(PPQN, PPQN / 2), listOf(PPQN / 4, PPQN / 8))) Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (t in pair) MoveKey(state, rollLabel(t), "", Modifier.weight(1f).fillMaxHeight(), lit = now == t, size = 15.sp, note = "ROLL") { stage.roll(t, it) }
        }
    }
}

/** A stored mix: tap for it, hold to store what you hear now. An empty one stores on the tap. */
@Composable
private fun RowScope.MixKey(state: AppState, i: Int) {
    val stage = state.stage
    val set = stage.mixes.value[i].set
    val on = stage.lastMix.intValue == i
    val name = "${'A' + i}"
    Box(Modifier.weight(1f).fillMaxHeight().liveFace(state) {
        if (on && (stage.gliding || stage.mixWaiting.value)) Face(Dot.White, Dot.White.copy(alpha = 0.4f), if (stage.gliding) stage.glideAmount else 1f)
        else if (on) Face(Dot.White, Dot.White.copy(alpha = 0.18f)) else if (set) Face(Dot.Dim) else Face(Dot.Off)
    }.navClickable(label = if (set) "MIX $name, HOLD TO STORE" else "STORE MIX $name", onLongClick = { stage.store(i) }) { stage.mixPress(i) },
        contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("MIX", style = Dot.label(if (set || on) Dot.Mid else Dot.Low), maxLines = 1, softWrap = false)
            Text(name, style = Dot.name(if (on) Color.White else if (set) Dot.White else Dot.Low, 18.sp), maxLines = 1)
        }
    }
}

@Composable
private fun RowScope.AllInKey(state: AppState, w: Float = 1f) =
    DotKey("ALL IN", Modifier.weight(w).fillMaxHeight(), hue = Hue.NEON, size = 13.sp, hPad = 2.dp) { Info.show("ALL IN"); state.stage.allIn() }
@Composable
private fun RowScope.CleanKey(state: AppState, w: Float = 1f) =
    DotKey("CLEAN", Modifier.weight(w).fillMaxHeight(), hue = Hue.NEON, size = 13.sp, hPad = 2.dp) { state.stage.clean() }
@Composable
private fun RowScope.JamKey(state: AppState, w: Float = 1f) {
    val take = state.live
    val on = take.jam.value
    DotKey(if (on) take.keepLabel() else if (take.saving.value) "SAVING" else "REC JAM", Modifier.weight(w).fillMaxHeight(), record = on, size = 13.sp, hPad = 2.dp,
        navLabel = if (on) "KEEP JAM" else "REC JAM") { Info.show("REC JAM"); take.toggleJam() }
}

/** What the show does by itself, set before you go on. Rows of choices, each named by what it changes. */
@Composable
private fun Setup(state: AppState, modifier: Modifier) {
    val stage = state.stage
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Group("PLAYS THROUGH DROP", "Everything else is cut while you hold it.") {
            val live = (0 until TRACK_COUNT).filter { state.trackKind(it) != TrackKind.EMPTY }
            for (row in live.chunked(4)) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                for (t in row) Choice(state.tracks.value[t].name.ifBlank { "T${t + 1}" }.uppercase(), stage.keep.intValue and (1 shl t) != 0) { stage.toggleKeep(t) }
                repeat(4 - row.size) { Box(Modifier.weight(1f)) }
            }
        }
        Group("BUILD", "Patterns and mutes you press while it runs wait for its drop.") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                for (b in LiveController.BUILD_BARS) Choice(if (b == 1) "1 BAR" else "$b BARS", stage.buildBars.intValue == b) { stage.buildBars.intValue = b }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                for ((bit, name) in listOf(BuildPart.FILTER to "FILTER", BuildPart.ROLL to "ROLL", BuildPart.RISE to "RISE", BuildPart.HIT to "HIT"))
                    Choice(name, stage.buildParts.intValue and bit != 0) { stage.buildParts.intValue = stage.buildParts.intValue xor bit }
            }
        }
        Group("MIXES A–D COME IN", "Tap a letter for its mix. Hold it to store the one you hear.") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                for (b in LiveController.MIX_BARS) Choice(if (b == 0) "JUMP" else if (b == 1) "1 BAR" else "$b BARS", stage.mixBars.intValue == b) { stage.mixBars.intValue = b }
            }
        }
        Group("RECORD THE SET", "REC JAM records everything you hear, for as long as you play. It also writes your patterns and mutes down as a song.") {
            Row(Modifier.fillMaxWidth().height(48.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                JamKey(state)
                val parts = state.live.order.value.size
                DotKey(if (parts > 0) "ADD $parts TO SONG" else "NO TAKE YET", Modifier.weight(1.4f).fillMaxHeight(), enabled = parts > 0, size = 13.sp, hPad = 2.dp) { state.live.appendJam() }
            }
            val set = state.live.set.value
            if (set.isNotEmpty() && !state.live.jam.value) DotKey("SHARE THE SET, ${com.thorbox.app.clock(set.sumOf { it.seconds })}", Modifier.fillMaxWidth().height(48.dp), size = 13.sp, hPad = 2.dp) { state.live.shareSet() }
        }
    }
}

@Composable
private fun Group(name: String, says: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(name, style = Dot.name(Dot.White, 14.sp))
        Text(says, style = Dot.label())
        content()
    }
}

@Composable
private fun RowScope.Choice(name: String, on: Boolean, onClick: () -> Unit) {
    Box(Modifier.weight(1f).height(48.dp).dotKeyFace(selected = on).navClickable(label = name, onClick = onClick).padding(horizontal = 3.dp), contentAlignment = Alignment.Center) {
        FitText(name, Dot.name(if (on) Color.White else Dot.Mid, 13.sp), minSize = 12f)
    }
}

/** One line: the change that's coming, else what's thrown at the mix, else where you are. */
@Composable
private fun statusWords(state: AppState): String {
    val stamp = Info.stamp.intValue
    val fresh = remember { mutableStateOf(false) }
    LaunchedEffect(stamp) { if (Info.body.value != null) { fresh.value = true; delay(3000); fresh.value = false } }
    val line by remember(state) { derivedStateOf {
        state.telemetry.frame.longValue
        val g = state.groove; val s = state.stage
        val q = g.queuedPattern.intValue
        when {
            !g.playing.value -> "stopped · PLAY starts it"
            s.toDrop() >= 0 -> "drop in ${waitWords(s.toDrop())}" + if (q >= 0) " · then ${g.patternName(q)}" else ""
            q >= 0 -> "${g.patternName(q)} in ${waitWords(s.toLaunch())}"
            s.mixWaiting.value && s.toMix() >= 0 -> "tracks in ${waitWords(s.toMix())}"
            else -> heldFx(state).joinToString(" · ").ifEmpty { "${g.patternName(g.patternIdx.intValue)} · hold SELECT for the buttons" }
        }
    } }
    return if (fresh.value) "${Info.title.value} · ${Info.body.value.orEmpty()}" else line
}

/** Every effect on the mix right now, by name. */
internal fun heldFx(state: AppState): List<String> {
    val m = state.groove.fxActiveMask() and (state.groove.fxHeld.intValue or state.groove.fxLatched.intValue)
    return (0 until NativeEngine.Fx.COUNT).filter { m and (1 shl it) != 0 }.map { FX_NAMES[it] }
}
