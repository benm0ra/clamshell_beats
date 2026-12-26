// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.AppState
import com.thorbox.app.groove.GrooveController
import com.thorbox.app.input.navClickable
import com.thorbox.app.live.Face
import com.thorbox.app.live.PatternPad
import com.thorbox.app.live.QuantKey
import com.thorbox.app.live.liveFace
import com.thorbox.app.live.padSays
import com.thorbox.app.live.pressable
import com.thorbox.app.ui.dots.Dot
import com.thorbox.app.ui.dots.DotGlyph
import com.thorbox.app.ui.dots.DotIcon
import com.thorbox.app.ui.dots.DotKey
import com.thorbox.app.ui.dots.Hue
import com.thorbox.app.ui.dots.hueOf
import com.thorbox.model.PitchClass
import com.thorbox.model.PPQN
import com.thorbox.model.ScaleMode
import com.thorbox.model.SongStep
import com.thorbox.model.TrackKind

/**
 * SONG: patterns are your loops, the song is the order they play in, and LIVE is playing them by hand. One idea,
 * three places on one screen:
 *
 *   header   LIVE · PLAY SONG · what the PLAY key plays · when a pattern change lands · what the song's end does · EXPORT · REC JAM
 *   strip    the song: a key per part, as long as it plays, filling as it goes. The last key adds the pattern you're on.
 *   pads     the 16 patterns, the same pads LIVE launches. While it plays, a tap changes on the line in the header.
 *   beside   whatever you picked last: a part (its length, place, mutes) or the pattern you're on
 *
 * Every editor edits the current pattern, so a song is: make one, DUPLICATE it, change the copy, add them in order.
 */
@Composable
fun SongScreen(state: AppState) {
    BoxWithConstraints(Modifier.fillMaxSize()) { SongLayout(state, compact = maxWidth < 640.dp, short = maxHeight < 330.dp, tiny = maxWidth < 400.dp) }
}

@Composable
private fun SongLayout(state: AppState, compact: Boolean, short: Boolean, tiny: Boolean) {
    val g = state.groove
    g.bankVersion.intValue                                     // recompose when patterns change
    val steps = g.song.value
    val songMode = g.songMode.value
    val sel = state.songPart.intValue.let { if (it in steps.indices) it else -1 }
    Column(Modifier.fillMaxSize().padding(horizontal = 4.dp, vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(if (short) 6.dp else 10.dp)) {
        // ---- what plays, and how ----
        Row(Modifier.fillMaxWidth().height(46.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            LiveKey(state, Modifier.weight(1.15f).fillMaxHeight(), icon = !compact)
            val playing = songMode && g.playing.value
            Box(Modifier.weight(if (tiny) 0.95f else if (compact) 0.7f else 1.6f).fillMaxHeight().liveFace(state) { if (playing) Face(Dot.White, Dot.White.copy(alpha = 0.25f)) else Face(if (steps.isEmpty()) Dot.Off else Dot.Dim) }
                .navClickable(enabled = steps.isNotEmpty(), label = if (playing) "STOP THE SONG" else "PLAY SONG") { if (playing) g.togglePlay() else g.playSong(0) },
                contentAlignment = Alignment.Center) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DotIcon(if (playing) DotGlyph.STOP else DotGlyph.PLAY, if (steps.isEmpty()) Dot.Low else Dot.White, Modifier.size(20.dp))
                    if (!compact) Text(if (playing) "STOP" else "PLAY SONG", style = Dot.name(if (steps.isEmpty()) Dot.Low else Dot.White, 14.sp), maxLines = 1, softWrap = false)
                }
            }
            QuantKey(if (compact) "PLAYS" else "PLAY KEY", if (songMode) "SONG" else if (tiny) "PAT" else "PATTERN", "PLAY starts ${if (songMode) "the song" else "the pattern you are on"}") { g.setSongMode(!songMode) }
            QuantKey(if (compact) "AT" else "CHANGES", state.stage.patternQuant.value.label, "patterns change ${state.stage.patternQuant.value.says}") {
                val q = state.stage.patternQuant; q.value = q.value.next(); Info.toast("PATTERNS CHANGE", q.value.says) }
            QuantKey(if (compact) "THEN" else "SONG END", if (g.songLoop.value) "LOOP" else "STOP", "the song ${if (g.songLoop.value) "starts again" else "stops"} when it ends") { g.songLoop.value = !g.songLoop.value }
            DotKey("EXPORT", Modifier.weight(if (tiny) 1.4f else 1.1f).fillMaxHeight(), size = 13.sp, hPad = 2.dp) {
                state.exporter.result.value = null
                state.exporter.options.value = state.exporter.options.value.copy(
                    what = if (songMode && steps.isNotEmpty()) com.thorbox.app.export.Exporter.What.SONG else com.thorbox.app.export.Exporter.What.PATTERN)
                state.exporter.showSheet.value = true
            }
            if (!compact) JamKey(state, Modifier.weight(1.3f).fillMaxHeight())
        }
        Strip(state, sel, Modifier.fillMaxWidth().height(if (short) 48.dp else 60.dp))
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Pads(state, Modifier.weight(if (compact) 1.5f else 1.7f).fillMaxHeight())
            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (sel >= 0) PartPanel(state, sel, steps[sel], compact) else PatternPanel(state, compact)
            }
        }
    }
}

/** The way onto the stage. */
@Composable
private fun LiveKey(state: AppState, modifier: Modifier, icon: Boolean) {
    Box(modifier.liveFace(state) { Face(Hue.NEON.live, Hue.NEON.live.copy(alpha = 0.3f)) }.navClickable(label = "LIVE") { state.stage.enter() }, contentAlignment = Alignment.Center) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (icon) DotIcon(DotGlyph.LIVE, Dot.White, Modifier.size(20.dp))
            Text("LIVE", style = Dot.name(Color.White, 15.sp), maxLines = 1, softWrap = false)
        }
    }
}

@Composable
private fun JamKey(state: AppState, modifier: Modifier) {
    val take = state.live
    val on = take.jam.value
    DotKey(if (on) take.keepLabel() else if (take.saving.value) "SAVING" else "REC JAM", modifier, record = on, size = 13.sp, hPad = 2.dp,
        navLabel = if (on) "KEEP JAM" else "REC JAM") { Info.show("REC JAM"); take.toggleJam() }
}

private fun songTime(g: GrooveController): String {
    val secs = g.song.value.sumOf { g.stepTicks(it).toLong() } / (g.groove.value.bpm * PPQN / 60.0)
    val t = secs.toInt(); return "%d:%02d".format(t / 60, t % 60)
}

/** How long a part plays, in as few words as it takes. */
private fun partLength(st: SongStep): String = if (st.bars > 0) "${st.bars} BAR" + (if (st.bars > 1) "S" else "") else "${st.repeats}X"

/**
 * The song. Each part is a key as wide as it plays (never too narrow to press; a long song scrolls), lit while it
 * plays and filling as it goes. A short tick marks each repeat. The key at the end adds the pattern you're on.
 */
@Composable
private fun Strip(state: AppState, sel: Int, modifier: Modifier) {
    val g = state.groove
    val steps = g.song.value
    val cur = g.patternIdx.intValue
    val parts = state.live.order.value.size
    val at = if (sel >= 0) sel + 1 else steps.size
    BoxWithConstraints(modifier) {
        val gap = 4.dp
        val addW = if (parts > 0) 192.dp else 96.dp
        val room = maxWidth - addW - gap * (steps.size + 1)
        val bars = steps.map { (g.stepTicks(it) / GrooveController.BAR).coerceAtLeast(1) }
        val perBar: Dp = if (bars.isEmpty()) 0.dp else room / bars.sum()
        Row(Modifier.fillMaxSize().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(gap)) {
            if (steps.isEmpty()) Box(Modifier.width(room).fillMaxHeight().padding(horizontal = 4.dp), contentAlignment = Alignment.CenterStart) {
                Text("Your song goes here, part by part. Pick a pattern below, then add it.", style = Dot.label())
            }
            steps.forEachIndexed { i, st ->
                val w = maxOf(56.dp, perBar * bars[i])
                val name = g.patternName(st.pattern).uppercase()
                Box(Modifier.width(w).fillMaxHeight().liveFace(state) {
                    val now = g.songMode.value && g.playing.value && g.songPos.intValue == i
                    val live = Hue.NEON.live
                    when {
                        now -> { val f = ((g.loopTick - st.from * GrooveController.BAR) / g.stepTicks(st)).toFloat(); Face(if (i == sel) Dot.White else live, live.copy(alpha = 0.6f), f, live.copy(alpha = 0.22f)) }
                        i == sel -> Face(Dot.White, Dot.White.copy(alpha = 0.18f))
                        else -> Face(Dot.Dim)
                    }
                }.navClickable(label = "PART ${i + 1}, $name, ${partLength(st)}") { state.songPart.intValue = if (i == sel) -1 else i }.padding(horizontal = 3.dp),
                    contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        FitText(name, Dot.name(Color.White, 15.sp), minSize = 12f)
                        if (st.repeats > 1 || st.bars > 0) Text(partLength(st), style = Dot.label(), maxLines = 1, softWrap = false)
                    }
                    // the tracks this part leaves out, as hollow dots
                    if (st.mutes != 0) Canvas(Modifier.align(Alignment.BottomStart).padding(bottom = 4.dp).fillMaxWidth().height(5.dp)) {
                        var x = 0f; val r = size.height / 2f
                        for ((t, info) in state.tracks.value.withIndex()) if (st.mutes and (1 shl t) != 0) {
                            drawCircle(hueOf(info.kind).at(0.6f), r * 0.8f, Offset(x + r, r), style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx())); x += r * 2.8f }
                    }
                }
            }
            if (parts > 0) DotKey("ADD JAM $parts", Modifier.width(92.dp).fillMaxHeight(), size = 13.sp, hPad = 2.dp, live = true, hue = Hue.NEON,
                navLabel = "ADD THE JAM TO THE SONG", enabled = !g.playing.value || !g.songMode.value) { state.live.appendJam() }
            DotKey("+ ${g.patternName(cur).uppercase()}", Modifier.width(92.dp).fillMaxHeight(), enabled = steps.size < 64, size = 14.sp, hPad = 2.dp,
                navLabel = "ADD ${g.patternName(cur)} TO THE SONG") {
                g.insertSongStep(at, cur)
                state.songPart.intValue = at
                Info.toast("ADDED", "${g.patternName(cur)} is part ${at + 1} of the song")
            }
        }
    }
}

/** The 16 patterns. The same pads as LIVE, and they launch the same way; here an empty one can be picked to fill. */
@Composable
private fun Pads(state: AppState, modifier: Modifier) {
    val used = state.groove.song.value.map { it.pattern }.toSet()
    val buttons = !state.input.navMode.value
    Column(modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        for (r in 0 until 4) Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            for (c in 0 until 4) {
                val p = r * 4 + c
                PatternPad(state, p, Modifier.weight(1f).fillMaxHeight().pressable("PATTERN ${p + 1}", padSays(state, p)) { if (it) state.stage.pick(p) else state.stage.padUp(p) },
                    picked = buttons && state.songCursor.intValue == p, inSong = p in used, size = 18.sp)
            }
        }
    }
}

/** DUPLICATE (and L3): a copy of the pattern you're on, and you're on the copy. A song that's playing isn't left for it. */
internal fun duplicatePattern(state: AppState) {
    val g = state.groove
    val from = g.patternIdx.intValue
    val to = g.firstEmptyPattern()
    if (to < 0) { Info.toast("NO FREE PATTERN", "Use an empty, unnamed pattern outside the song."); return }
    g.copyPattern(from, to)
    val a = g.patternName(from); val b = g.patternName(to)
    if (g.playing.value && g.songMode.value) { Info.toast("DUPLICATED", "$a copied to $b. The song plays on: tap $b to change the copy"); return }
    state.songPart.intValue = -1
    g.selectPattern(to)
    Info.toast("DUPLICATED", if (g.playing.value) "$b is a copy of $a. It takes over when $a ends" else "$b is a copy of $a, and you're on it")
}

/** X: pattern [p] (the one the buttons' cursor is on) becomes the last part of the song. */
internal fun addToSong(state: AppState, p: Int) {
    val g = state.groove
    if (g.song.value.size >= 64) { Info.toast("SONG FULL", "A song holds 64 parts. Remove one first"); return }
    g.addSongStep(p)
    Info.toast("ADDED", "${g.patternName(p)} is part ${g.song.value.size} of the song")
}

/** The pattern you're on: what's in it, and what to do with it. */
@Composable
private fun PatternPanel(state: AppState, compact: Boolean) {
    val g = state.groove
    val cur = g.patternIdx.intValue
    val bars = g.patternTicks(cur) / GrooveController.BAR
    val tracks = g.tracksIn(cur)
    Text(g.patternName(cur).uppercase(), style = Dot.value())
    Text("$bars BAR" + (if (bars > 1) "S" else "") + if (tracks == 0) ", EMPTY" else "", style = Dot.label())
    if (tracks != 0 && !compact) Text(state.tracks.value.withIndex().filter { tracks and (1 shl it.index) != 0 && it.value.kind != TrackKind.EMPTY }.joinToString(", ") { it.value.name.uppercase() }, style = Dot.label())
    DotKey("DUPLICATE", Modifier.fillMaxWidth().height(46.dp), size = 14.sp) {
        duplicatePattern(state)
    }
    DotKey("CLEAR", Modifier.fillMaxWidth().height(46.dp), size = 14.sp, enabled = tracks != 0) {
        g.clearPattern(cur); Info.toast("CLEARED", "${g.patternName(cur)} emptied (UNDO on each track brings it back)")
    }
    if (compact) JamKey(state, Modifier.fillMaxWidth().height(46.dp))
    val steps = g.song.value
    Text(if (steps.isEmpty()) "Make a loop, duplicate it, change the copy. Add them to the song in the order you want."
        else "SONG ${steps.size} PART${if (steps.size > 1) "S" else ""}, ${g.songBars()} BARS, ${songTime(g)}. Tap a part to change it.", style = Dot.label(Dot.Low))
}

/** The part you picked. */
@Composable
private fun PartPanel(state: AppState, i: Int, st: SongStep, compact: Boolean) {
    val g = state.groove
    val steps = g.song.value
    val name = g.patternName(st.pattern).uppercase()
    Text("PART ${i + 1}", style = Dot.value())
    Text(if (st.bars > 0) "$name, BAR ${st.from % (g.patternTicks(st.pattern) / GrooveController.BAR) + 1} ON" else name, style = Dot.label())
    val h = Modifier.height(46.dp)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        val n = if (st.bars > 0) st.bars else st.repeats
        DotKey("-", h.width(48.dp), enabled = n > 1, size = 18.sp, hPad = 0.dp, navLabel = "SHORTER") { g.setRepeats(i, n - 1) }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { FitText(partLength(st), Dot.name(), minSize = 12f) }
        DotKey("+", h.width(48.dp), enabled = n < if (st.bars > 0) 64 else 16, size = 18.sp, hPad = 0.dp, navLabel = "LONGER") { g.setRepeats(i, n + 1) }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        DotKey("EARLIER", h.weight(1f), enabled = i > 0, size = 13.sp, hPad = 2.dp) { g.moveSongStep(i, -1); state.songPart.intValue = i - 1 }
        DotKey("LATER", h.weight(1f), enabled = i < steps.size - 1, size = 13.sp, hPad = 2.dp) { g.moveSongStep(i, 1); state.songPart.intValue = i + 1 }
    }
    if (st.mutes != 0) {
        Text("WITHOUT " + state.tracks.value.withIndex().filter { st.mutes and (1 shl it.index) != 0 }.joinToString(", ") { it.value.name.uppercase() }, style = Dot.label())
        DotKey("ALL IN", h.fillMaxWidth(), size = 13.sp, navLabel = "EVERY TRACK PLAYS IN THIS PART") { g.setPartMutes(i, 0) }
    }
    DotKey(if (compact) "FROM HERE" else "PLAY FROM HERE", h.fillMaxWidth(), size = 13.sp, hPad = 2.dp) { g.playSong(i) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        DotKey("EDIT", h.weight(1f), size = 13.sp, hPad = 2.dp, navLabel = "EDIT $name") {
            state.songPart.intValue = -1
            g.selectPattern(st.pattern); Info.toast(g.patternName(st.pattern), "SYNTH, DRUMS and STEPS edit it now. Every part using it changes")
        }
        DotKey("REMOVE", h.weight(1f), size = 13.sp, hPad = 2.dp) { g.removeSongStep(i); state.songPart.intValue = -1 }
    }
}

/** The project key, with the KEY LOCK state: tap for the key sheet. */
@Composable
fun KeyChip(state: AppState, modifier: Modifier = Modifier) {
    val k = state.lockKey()
    val locked = state.lockAll.value
    HwButton((if (locked) "🔒 " else "KEY ") + k.label().uppercase(), modifier, active = locked, accent = Tb.Warn, minHeight = 30.dp, fontSize = 11, hPad = 8.dp) {
        state.showKeySheet.value = true
    }
}

/**
 * The key sheet: pick the project's root and scale, and KEY LOCK (hold every track in it). Locked: the
 * samples are key-matched to it, synth notes snap into it as they play, the keys stay in scale, and the
 * key stops following whatever sample you load.
 */
@Composable
fun KeySheet(state: AppState, modifier: Modifier = Modifier) {
    val g = state.groove
    val s = g.scale.value
    val k = state.lockKey()
    val locked = state.lockAll.value
    Column(modifier.sheet(onClose = { state.showKeySheet.value = false }).width(560.dp).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("KEY", style = Type.title)
            Text(k.label().uppercase() + if (s.followSample && !locked) " · follows the sample" else "", style = Type.value, modifier = Modifier.weight(1f))
            HwButton("✕", Modifier.width(44.dp), minHeight = 34.dp, fontSize = 14) { state.showKeySheet.value = false }
        }
        // roots
        for (row in 0 until 2) Row(Modifier.fillMaxWidth().height(40.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (i in row * 6 until row * 6 + 6) {
                val pc = PitchClass.entries[i]
                HwButton(NOTE_LABELS[i], Modifier.weight(1f).fillMaxHeight(), active = k.root == pc, accent = Tb.Key, minHeight = 34.dp, fontSize = 13, hPad = 2.dp) {
                    state.setProjectKey(pc, k.mode)
                }
            }
        }
        // scales
        Row(Modifier.fillMaxWidth().height(40.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for ((m, name) in listOf(ScaleMode.MAJOR to "MAJOR", ScaleMode.MINOR to "MINOR", ScaleMode.DORIAN to "DORIAN",
                    ScaleMode.MIXOLYDIAN to "MIXO", ScaleMode.PENTATONIC_MINOR to "PENTA")) {
                HwButton(name, Modifier.weight(1f).fillMaxHeight(), active = k.mode == m, accent = Tb.Key, minHeight = 34.dp, fontSize = 11, hPad = 2.dp) {
                    state.setProjectKey(k.root, m)
                }
            }
        }
        Row(Modifier.fillMaxWidth().height(48.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HwButton(if (locked) "🔒 KEY LOCK ON" else "KEY LOCK OFF", Modifier.weight(1.4f).fillMaxHeight(), active = locked, accent = Tb.Warn, minHeight = 40.dp, fontSize = 13) {
                state.setLockAll(!locked)
            }
            HwButton("FOLLOW SAMPLE", Modifier.weight(1f).fillMaxHeight(), active = s.followSample && !locked, enabled = !locked, minHeight = 40.dp, fontSize = 11) {
                g.setScale(s.copy(followSample = !s.followSample, root = k.root, mode = k.mode))
            }
        }
        Text(if (locked) "Every track is held in ${k.label()}: samples are key-matched to it (new ones too), synth patterns snap into it as they play (your notes are kept), the keys stay in scale. Change the key above and everything moves with it."
             else "KEY LOCK holds every track in one key: samples key-matched, synth notes snapped into the scale, the keys in scale.",
            color = Tb.Muted, fontSize = 12.sp, lineHeight = 15.sp)
    }
}

private val NOTE_LABELS = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
