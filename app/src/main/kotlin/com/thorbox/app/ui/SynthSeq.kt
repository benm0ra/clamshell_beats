// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import com.thorbox.app.input.navModal
import com.thorbox.app.input.navTarget

import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.AppState
import com.thorbox.app.groove.STEP_TICKS
import com.thorbox.app.groove.Steps
import com.thorbox.app.synth.SynthId
import com.thorbox.app.synth.SynthParams
import com.thorbox.engine.NativeEngine
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.runtime.getValue

private val NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
private fun noteName(n: Int) = "${NAMES[n % 12]}${n / 12 - 1}"
private val audition = Handler(Looper.getMainLooper())


/**
 * Synth NOTE GRID (piano roll). With scale LOCK on, rows fold to in-key notes only (two octaves),
 * so every cell sounds right. Gestures:
 *   tap empty = add a 1-step note (it plays) · tap a note = remove it
 *   drag a note sideways = change its length · drag it up/down = move its pitch
 * Chords: just stack notes on a step.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun NoteGrid(state: AppState, modifier: Modifier, header: Boolean = true, track: Int = state.groove.synthT) {
    val g = state.groove
    val whole = g.clips.value[track]
    val from = g.pitchedFrom(track)                       // a sampler's pads aren't pitches: only its KEYS notes show here
    val clip = remember(whole, from) { if (from == 0) whole else whole.copy(notes = whole.notes.filter { it.note >= from }) }
    val rows = g.gridRows()
    val steps = Steps.count(clip.lengthTicks)
    // the bar on screen (it follows the playhead): read while drawing / handling a touch, not in composition
    fun first() = g.pageStart(track, 16)
    fun visible() = minOf(16, steps - first())
    val key = state.lockKey()
    val dims = remember { IntArray(2) }
    val gesture = remember { FloatArray(6) }     // downX, downY, mode (0 none, 1 resize, 2 move), tick, note, moved
    val slop = LocalViewConfiguration.current.touchSlop
    val tm = rememberTextMeasurer(cacheSize = 64)
    val label = remember(Tb.palette) { com.thorbox.app.ui.dots.Dot.label().copy(letterSpacing = 0.sp) }
    // hold a note: its step's details (ratchet, condition, locks) open
    val holding = remember { arrayOfNulls<Runnable>(1) }
    fun dropHold() { holding[0]?.let { audition.removeCallbacks(it) }; holding[0] = null }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { dropHold() } }
    val tel = state.telemetry
    val nameCol = with(androidx.compose.ui.platform.LocalDensity.current) { 34.dp.toPx() }   // note-name column
    val rowOf = remember(rows.contentHashCode()) { HashMap<Int, Int>(rows.size * 2).apply { rows.forEachIndexed { i, n -> put(n, i) } } }
    // NAV: A enters the roll, the D-pad walks steps (◀▶) and notes (▲▼), A adds / removes a note, X makes it a step longer
    val navCell = remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val rollGrid = com.thorbox.app.input.NavGrid(16, rows.size,
        get = { navCell.intValue.coerceIn(0, rows.size * 16 - 1) }, set = { navCell.intValue = it },
        down = { c ->
            val step = first() + c % 16; val note = rows[(c / 16).coerceIn(0, rows.size - 1)]
            if (c % 16 < visible()) {
                val adding = clip.notes.none { it.note == note && it.tick == step * STEP_TICKS }
                g.newStroke(); g.gridToggle(step, note, track); if (adding) g.hear(track, note)
            }
        },
        alt = { c ->
            val t = (first() + c % 16) * STEP_TICKS; val note = rows[(c / 16).coerceIn(0, rows.size - 1)]
            clip.notes.firstOrNull { it.note == note && t >= it.tick && t < it.tick + maxOf(it.lengthTicks, STEP_TICKS / 2) }
                ?.let { g.newStroke(); g.gridResize(it.tick, it.note, it.lengthTicks + STEP_TICKS, track) }
        },
        describe = { c -> "${noteName(rows[(c / 16).coerceIn(0, rows.size - 1)])} · step ${first() + c % 16 + 1}" },
        verb = "note on/off", altVerb = "longer", tag = "pianoroll",
        says = { c ->
            val step = first() + c % 16; val note = rows[(c / 16).coerceIn(0, rows.size - 1)]; val t = step * STEP_TICKS
            val here = clip.notes.firstOrNull { it.note == note && t >= it.tick && t < it.tick + maxOf(it.lengthTicks, STEP_TICKS / 2) }
            "${noteName(note)}, step ${step + 1}, " + if (here == null) "empty" else if (here.tick == t) "note starts" else "note goes on"
        })

    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        // (STEPS draws this row itself, in its length row: header = false)
        if (header) Row(Modifier.fillMaxWidth().height(36.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            HwButton("OCT−", Modifier.fillMaxHeight(), minHeight = 36.dp, fontSize = 11) { g.gridOctave.intValue = (g.gridOctave.intValue - 1).coerceIn(-3, 3) }
            HwButton("OCT+", Modifier.fillMaxHeight(), minHeight = 36.dp, fontSize = 11) { g.gridOctave.intValue = (g.gridOctave.intValue + 1).coerceIn(-3, 3) }
            Box(Modifier.width(6.dp))
            BarNav(state, track, 16, Modifier.weight(1f).fillMaxHeight(), height = 36.dp)
            Box(Modifier.width(6.dp))
            Text(if (state.keyLock.value) "${key.label().uppercase()} · in key only" else "chromatic", color = Tb.Muted, fontSize = 11.sp,
                modifier = Modifier.align(Alignment.CenterVertically))
        }
        Canvas(
            Modifier.weight(1f).fillMaxWidth().bezel()
                .onSizeChanged { dims[0] = it.width; dims[1] = it.height }
                .navTarget("PIANO ROLL", grid = rollGrid, corner = 14f)
                .pointerInteropFilter { ev ->
                    val cw = (dims[0] - nameCol) / 16f
                    val rh = dims[1].coerceAtLeast(1) / rows.size.toFloat()
                    fun stepAt(x: Float) = (first() + ((x - nameCol) / cw).toInt().coerceIn(0, visible() - 1))
                    fun rowAt(y: Float) = (y / rh).toInt().coerceIn(0, rows.size - 1)
                    if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) dropHold()
                    when (ev.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            gesture[0] = ev.x; gesture[1] = ev.y; gesture[2] = 0f; gesture[5] = 0f
                            val step = stepAt(ev.x); val note = rows[rowAt(ev.y)]
                            val t = step * STEP_TICKS
                            val hit = clip.notes.firstOrNull { it.note == note && t >= it.tick && t < it.tick + maxOf(it.lengthTicks, STEP_TICKS / 2) }
                            g.newStroke(); dropHold()
                            if (hit != null) {
                                val run = Runnable { gesture[5] = 1f; gesture[2] = 3f; com.thorbox.app.io.Haptics.detent(); g.pinStep(Steps.stepOf(hit, clip.lengthTicks)) }
                                holding[0] = run; audition.postDelayed(run, STEP_HOLD_MS)
                            }
                            if (hit != null) { gesture[3] = hit.tick.toFloat(); gesture[4] = hit.note.toFloat(); gesture[2] = -1f }   // armed: decide on move
                        }
                        MotionEvent.ACTION_MOVE -> {
                            val dx = ev.x - gesture[0]; val dy = ev.y - gesture[1]
                            if (abs(dx) > slop || abs(dy) > slop) dropHold()
                            if (gesture[2] == -1f && (abs(dx) > slop || abs(dy) > slop)) gesture[2] = if (abs(dx) >= abs(dy)) 1f else 2f
                            if (gesture[2] == 1f) {
                                val endStep = ((ev.x - nameCol) / cw).let { first() + it }
                                val len = ((endStep * STEP_TICKS) - gesture[3]).roundToInt()
                                g.gridResize(gesture[3].toInt(), gesture[4].toInt(), (len / (STEP_TICKS / 4)) * (STEP_TICKS / 4), track)
                                gesture[5] = 1f
                            } else if (gesture[2] == 2f) {
                                val newNote = rows[rowAt(ev.y)]
                                if (newNote != gesture[4].toInt()) { g.gridMove(gesture[3].toInt(), gesture[4].toInt(), newNote, track); gesture[4] = newNote.toFloat(); g.hear(track, newNote) }
                                gesture[5] = 1f
                            }
                        }
                        MotionEvent.ACTION_UP -> if (gesture[5] == 0f && ev.x > nameCol) {
                            val step = stepAt(ev.x); val note = rows[rowAt(ev.y)]
                            val adding = gesture[2] == 0f
                            g.gridToggle(step, note, track)
                            if (adding) g.hear(track, note)
                        }
                    }
                    true
                }
        ) {
            tel.frame.longValue
            val f0 = first()
            // short rows: only the root is named, so the names never pile up
            fun named(n: Int) = Math.floorMod(n - (if (state.keyLock.value) key.root.ordinal else 0), 12) == 0
            val cw = (size.width - nameCol) / 16f
            val rh = size.height / rows.size
            if (com.thorbox.app.ui.phosphor.phosphorOn) {
                // PHOSPHOR: a dot per step per row; notes are runs of lit dots; what's sounding glows orange
                val P = com.thorbox.app.ui.phosphor.Ph
                val rad = minOf(cw, rh) * 0.26f
                val pos = g.stepPosition(track)
                rows.forEachIndexed { r, n ->
                    val tonic = state.keyLock.value && Math.floorMod(n - key.root.ordinal, 12) == 0
                    if (rh > 14.dp.toPx() || named(n)) drawTextSafe(tm, noteName(n), Offset(5.dp.toPx(), (r * rh + rh / 2 - 7.dp.toPx()).coerceIn(1f, maxOf(1f, size.height - 15.dp.toPx()))), if (tonic) label.copy(color = P.Accent) else label)
                    for (s in 0 until 16) drawCircle(if (tonic) P.TextLow else if (s % 4 == 0) P.Hairline else P.DotOff, rad * 0.75f, Offset(nameCol + s * cw + cw / 2, r * rh + rh / 2))
                }
                for (e in clip.notes) {
                    val s0 = e.tick / STEP_TICKS - f0
                    val r = rowOf[e.note]
                    if (r == null) {
                        // out of sight: above or below the octaves shown, a mark on that edge; between two rows (not in the key), a ring there
                        val at = com.thorbox.app.groove.RollRows.at(rows, e.note)
                        val x = nameCol + s0 * cw + cw / 2
                        if (s0 !in 0..15) continue
                        if (at < 0f || at >= rows.size) drawRect(com.thorbox.app.ui.dots.Hue.ICE.at(0.8f), Offset(x - cw * 0.3f, if (at < 0f) 0f else size.height - 3.dp.toPx()), Size(cw * 0.6f, 3.dp.toPx()))
                        else drawCircle(com.thorbox.app.ui.dots.Hue.ICE.at(0.8f), rad, Offset(x, (at + 0.5f) * rh), style = Stroke(1.5f.dp.toPx()))
                        continue
                    }
                    val s1 = ((e.tick + e.lengthTicks - 1) / STEP_TICKS) - f0
                    for (s in maxOf(0, s0)..minOf(15, s1)) {
                        val ctr = Offset(nameCol + s * cw + cw / 2, r * rh + rh / 2)
                        val on = pos == s + f0
                        if (on) { drawCircle(P.Accent.copy(alpha = 0.3f), rad * 1.8f, ctr); drawCircle(P.Accent, rad, ctr) }
                        else drawCircle(P.DotOn.copy(alpha = if (s == s0) 0.45f + 0.55f * e.velocity else 0.3f + 0.4f * e.velocity), rad, ctr)
                    }
                    if (e.ratchet > 1 || e.condEvery > 1 || e.locks.isNotEmpty())
                        drawCircle(P.Accent, rad * 0.35f, Offset(nameCol + maxOf(0, s0) * cw + cw / 2, r * rh + rh / 2 - rad * 1.5f))
                }
                if (com.thorbox.app.input.Nav.enteredTag() == "pianoroll") {
                    val c = navCell.intValue
                    drawCircle(P.TextMid, rad * 1.6f, Offset(nameCol + (c % 16) * cw + cw / 2, (c / 16) * rh + rh / 2), style = Stroke(1.5f.dp.toPx()))
                }
                return@Canvas
            }
            // rows: tonic rows tinted, beats marked
            rows.forEachIndexed { r, n ->
                val tonic = state.keyLock.value && Math.floorMod(n - key.root.ordinal, 12) == 0
                drawRect(if (tonic) Ice.orange.copy(alpha = 0.12f) else if (r % 2 == 0) Tb.Panel.copy(alpha = 0.6f) else Tb.Black.copy(alpha = 0f),
                    Offset(nameCol, r * rh), Size(size.width - nameCol, rh))
                // 7 dp in: clear of the frame's rounded corners (the top and bottom names were clipped)
                if (rh > 14.dp.toPx() || named(n)) drawTextSafe(tm, noteName(n), Offset(5.dp.toPx(), (r * rh + rh / 2 - 7.dp.toPx()).coerceIn(1f, maxOf(1f, size.height - 15.dp.toPx()))), if (tonic) label.copy(color = Ice.orange) else label)
            }
            for (s in 0..16) {
                val x = nameCol + s * cw
                drawLine(if (s % 4 == 0) Tb.Line else Tb.Raised, Offset(x, 0f), Offset(x, size.height), if (s % 4 == 0) 1.5f else 1f)
            }
            // notes
            for (e in clip.notes) {
                val r = rowOf[e.note] ?: continue
                val s0 = e.tick.toFloat() / STEP_TICKS - f0
                val s1 = s0 + e.lengthTicks.toFloat() / STEP_TICKS
                if (s1 <= 0f || s0 >= 16f) continue
                val x0 = nameCol + maxOf(0f, s0) * cw + 1.5f; val x1 = nameCol + minOf(16f, s1) * cw - 1.5f
                val a = 0.45f + 0.55f * e.velocity
                drawRoundRect(Ice.orange.copy(alpha = a), Offset(x0, r * rh + 1.5f), Size(maxOf(4f, x1 - x0), rh - 3f), CornerRadius(4.dp.toPx()))
                if (e.ratchet > 1 || e.condEvery > 1 || e.locks.isNotEmpty())
                    drawCircle(Tb.Text, 2.5f.dp.toPx(), Offset(x0 + 6.dp.toPx(), r * rh + rh / 2))     // has step components
            }
            if (com.thorbox.app.input.Nav.enteredTag() == "pianoroll") {      // NAV cell cursor
                val c = navCell.intValue
                drawRect(Tb.Text, Offset(nameCol + (c % 16) * cw, (c / 16) * rh), Size(cw, rh), style = Stroke(2.dp.toPx()))
            }
            // playhead
            val pos = g.stepPosition(track)
            if (pos in f0 until f0 + 16) {
                val x = nameCol + (pos - f0) * cw
                drawRect(Tb.Text.copy(alpha = 0.10f), Offset(x, 0f), Size(cw, size.height))
            }
        }
    }
}


/**
 * Deck 3: STEP, for the track STEPS shows. Top: 16 in-key notes, or on a drum or sampler track its 16 sounds
 * (press one: you hear it and the steps are now its own). Bottom: 16 steps of the bar on screen. With STEPS on the
 * top screen the pattern, its bars and the dice are up there, so this deck is only for playing notes into steps.
 *   play a key, tap an empty step = that note goes in (the last thing you played: a chord too)
 *   hold keys, press a step = those notes go in · hold a step, press keys = each adds / removes its note
 *   hold a step, press a later step = the note lasts to there (again: it ties over into the next)
 *   tap a lit step = clear it · hold a lit step = its notes light on the keys, its components open on
 *   the top screen (ratchet, condition, nudge, velocity, p-locks); let go = copied, tap an empty step to paste
 *   STEP REC = play keys and they fill the steps one after another (‹ › to move)
 * Keys with no step held play live (and record while REC is on).
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun StepDeck(state: AppState, modifier: Modifier) {
    val g = state.groove
    val track = g.stepT
    val clip = g.clips.value[track]
    val roll = g.rollOn(track)
    val onKeys = track == g.synthT                                 // the synth's keys (they record, repeat and hold like the KEYS deck)
    val paired = state.topView.value == com.thorbox.app.TopView.SEQ
    val hue = com.thorbox.app.ui.dots.hueOf(state.trackKind(track))
    val pad = if (roll) -1 else g.selectedPad(track)
    val steps = Steps.count(clip.lengthTicks)
    fun first() = g.pageStart(track, 16)          // the bar on screen (follows the playhead)
    val tel = state.telemetry
    val tm = rememberTextMeasurer(cacheSize = 64)
    val small = remember(Tb.palette) { com.thorbox.app.ui.dots.Dot.label(com.thorbox.app.ui.dots.Dot.White).copy(letterSpacing = 0.sp) }
    val smallLit = remember(small) { small.copy(color = com.thorbox.app.ui.dots.Dot.Black) }          // on a lit key white disappeared
    val padStyle = remember { com.thorbox.app.ui.dots.Dot.label(com.thorbox.app.ui.dots.Dot.White).copy(letterSpacing = 0.sp, lineHeight = 14.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
    val sideways = LocalShortSplit.current         // a phone's SPLIT: the names run up the keys, like the mixer's narrow strips, so none breaks mid-word
    val padLabels = if (roll) emptyList() else List(16) { padRowName(state, track, it) }
    val keyDims = remember { IntArray(2) }
    val stepDims = remember { IntArray(2) }
    val keyFingers = remember { HashMap<Int, IntArray>() }
    val what = if (roll) state.tracks.value[track].name else padRowName(state, track, pad)
    val byStep = remember(clip, pad, roll) { Steps.byStep(g.visibleNotes(track), clip.lengthTicks) }      // once per edit, not per frame
    // on a pad track: steps where another sound plays
    val others = remember(clip, pad, roll) { BooleanArray(steps).also { a -> if (!roll) for (e in clip.notes) if (e.note != pad) a[Steps.stepOf(e, clip.lengthTicks)] = true } }
    // steps a longer note is still sounding over (drawn as its tail)
    val tied = remember(clip, pad, roll) {
        val t = BooleanArray(steps)
        if (roll) for (e in g.visibleNotes(track)) {
            val s0 = Steps.stepOf(e, clip.lengthTicks)
            val last = (e.tick + e.lengthTicks - 1) / STEP_TICKS
            for (k in s0 + 1..minOf(last, steps - 1)) t[k] = true
        }
        t
    }
    val keyNotes = remember(roll, state.keyOctave.intValue, state.keyLock.value, state.chordMode.value, state.lockKey()) { IntArray(16) { if (roll) state.notesForKey(it)[0] else it } }
    val voices = if (roll) 16 else padRowCount(state, track)
    /** Press key [k]: into the held step if there is one, else play it. Returns what to let go of. */
    fun press(k: Int): IntArray {
        val notes = if (roll) state.notesForKey(k) else intArrayOf(k)
        if (!roll && k >= voices) return IntArray(0)
        if (g.heldStep.intValue >= 0) { notes.forEach { if (g.keyIntoHeldStep(it, 0.85f)) g.hear(track, it) }; return IntArray(0) }
        when {
            onKeys -> state.keyDown(notes, 0.85f)
            roll -> notes.forEach { NativeEngine.samplerKeyOn(track, it, 0.85f) }
            state.trackKind(track) == com.thorbox.model.TrackKind.DRUMS -> state.drumsFor(track).hit(k, 0.85f)
            else -> state.samplerFor(track).padDown(k, 0.85f)
        }
        return notes
    }
    fun lift(notes: IntArray) {
        if (notes.isEmpty()) return
        when {
            onKeys -> state.keyUp(notes)
            roll -> notes.forEach { NativeEngine.samplerKeyOff(track, it) }
            state.trackKind(track) == com.thorbox.model.TrackKind.DRUMS -> state.drumsFor(track).release(notes[0])
            else -> state.samplerFor(track).padUp(notes[0])
        }
    }
    androidx.compose.runtime.DisposableEffect(track, roll) { onDispose { keyFingers.values.forEach(::lift); keyFingers.clear(); if (g.stepRec.value) g.toggleStepRec() } }
    val stepFingers = remember { HashMap<Int, Pair<Int, Long>>() }
    // NAV grids: the keys (2 × 8, low row at the bottom) and the steps (2 × 8 for this bar)
    val keyCur = remember { androidx.compose.runtime.mutableIntStateOf(8) }
    val navHeld = remember { IntArray(16) }
    val stepDownAt = remember { LongArray(1) }
    fun keyOf(c: Int) = (1 - c / 8) * 8 + c % 8
    val keysGrid = com.thorbox.app.input.NavGrid(8, 2,
        get = { keyCur.intValue }, set = { keyCur.intValue = it },
        down = { c -> val notes = press(keyOf(c)); notes.copyInto(navHeld, 0, 0, minOf(notes.size, 15)); navHeld[15] = minOf(notes.size, 15) },
        up = { _ -> if (navHeld[15] > 0) { lift(navHeld.copyOf(navHeld[15])); navHeld[15] = 0 } },
        describe = { c -> if (roll) noteName(keyNotes[keyOf(c)]) else padRowName(state, track, keyOf(c)) }, tag = "stepkeys")
    val stepsGrid = com.thorbox.app.input.NavGrid(8, 2,
        get = { (g.cursor.intValue - first()).coerceIn(0, 15) },
        set = { c -> g.cursor.intValue = first() + c },
        down = { c -> val st = first() + c; if (st < steps) { stepDownAt[0] = android.os.SystemClock.uptimeMillis(); g.holdStep(st) } },
        up = { c -> val st = first() + c; if (st < steps) g.releaseStep(st, tapped = android.os.SystemClock.uptimeMillis() - stepDownAt[0] < 350) },
        describe = { c -> "step ${first() + c + 1}" }, verb = "toggle · hold edit", tag = "stepdeck", slide = false,
        says = { c -> stepWords(first() + c, byStep.getOrNull(first() + c)?.velocity) })

    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().height(44.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            val rec = g.stepRec.value && onKeys
            if (roll) {
                // recording steps adds ‹ › to the row: narrower keys, so the second isn't squeezed off the end
                HwButton("OCT−", Modifier.width(if (rec) 46.dp else 60.dp).fillMaxHeight(), minHeight = 44.dp, fontSize = 12, hPad = 4.dp) { state.shiftOctave(-1) }
                HwButton("OCT+", Modifier.width(if (rec) 46.dp else 60.dp).fillMaxHeight(), minHeight = 44.dp, fontSize = 12, hPad = 4.dp) { state.shiftOctave(+1) }
                if (!rec) Box(Modifier.width(6.dp))
            }
            // STEP REC swaps the dice and the bar strip for the record position (the page follows it)
            if (!rec) { if (!paired) { PatternDice(state, track, height = 44.dp, fontSize = 12); Box(Modifier.width(4.dp)) } }
            if (onKeys) HwButton("STEP REC", Modifier.fillMaxHeight(), minHeight = 44.dp, fontSize = 12, hPad = if (rec) 4.dp else 8.dp, active = rec, accent = Tb.Warn) { g.toggleStepRec() }
            if (rec) {
                HwButton("‹", Modifier.width(44.dp).fillMaxHeight(), minHeight = 44.dp, fontSize = 18, hPad = 4.dp) { g.stepRecMove(-1) }
                HwButton("›", Modifier.width(44.dp).fillMaxHeight(), minHeight = 44.dp, fontSize = 18, hPad = 4.dp) { g.stepRecMove(+1) }
            }
            if (g.stepCopy.value != null) HwButton("DROP COPY", Modifier.fillMaxHeight(), minHeight = 44.dp, fontSize = 12, hPad = 8.dp, active = true) { g.stepCopy.value = null }
            if (!rec) Box(Modifier.width(4.dp))
            // where it writes next (the red step below says it too, so it goes when there's no room)
            if (rec) FirstFit(listOf("STEP ${g.stepRecPos.intValue + 1} / $steps", "${g.stepRecPos.intValue + 1}/$steps"),
                com.thorbox.app.ui.dots.Dot.label().copy(letterSpacing = 0.sp), Modifier.weight(1f).align(Alignment.CenterVertically))
            else if (!paired) BarNav(state, track, 16, Modifier.weight(1f).fillMaxHeight(), height = 44.dp, lengthControls = false)
            // paired: what the steps below are writing, and the bar they are on
            else {
                val bar by remember(track, steps) { androidx.compose.runtime.derivedStateOf { tel.frame.longValue; g.pageStart(track, 16) / 16 + 1 } }
                FirstFit(listOf(what + " · BAR $bar / ${(steps + 15) / 16}", what + " · $bar/${(steps + 15) / 16}", what), com.thorbox.app.ui.dots.Dot.label(), Modifier.weight(1f).align(Alignment.CenterVertically))
            }
        }
        // ---- keys: 2 × 8 in-key notes ----
        Canvas(
            Modifier.weight(1f).fillMaxWidth()
                .onSizeChanged { keyDims[0] = it.width; keyDims[1] = it.height }
                .navTarget("KEYS", grid = keysGrid, corner = 8f)
                .pointerInteropFilter { ev ->
                    fun keyAt(x: Float, y: Float): Int {
                        val c = (x / keyDims[0].coerceAtLeast(1) * 8).toInt().coerceIn(0, 7)
                        val r = (y / keyDims[1].coerceAtLeast(1) * 2).toInt().coerceIn(0, 1)
                        return (1 - r) * 8 + c
                    }
                    val i = ev.actionIndex
                    when (ev.actionMasked) {
                        MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                            keyFingers[ev.getPointerId(i)] = press(keyAt(ev.getX(i), ev.getY(i))); com.thorbox.app.io.Haptics.key()
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> keyFingers.remove(ev.getPointerId(i))?.let(::lift)
                        MotionEvent.ACTION_CANCEL -> { keyFingers.values.forEach(::lift); keyFingers.clear() }
                    }
                    true
                }
        ) {
            tel.frame.longValue
            val cw = size.width / 8; val ch = size.height / 2; val gap = 3.dp.toPx(); val r = CornerRadius(8.dp.toPx())
            val key = state.lockKey()
            val hs = g.heldStep.intValue                       // holding a step: its notes light up
            val inStep = if (hs < 0) null else clip.notes.filter { Steps.stepOf(it, clip.lengthTicks) == hs }
            if (!roll) {
                // a drum or sampler track: its sounds, the selected one outlined, lit while the held step has them
                for (k in 0 until voices) {
                    val o = Offset((k % 8) * cw + gap, (1 - k / 8) * ch + gap); val s = Size(cw - 2 * gap, ch - 2 * gap)
                    val inIt = hs >= 0 && clip.notes.any { it.note == k && Steps.stepOf(it, clip.lengthTicks) == hs }
                    drawRoundRect(if (inIt) hue.at(0.35f) else com.thorbox.app.ui.phosphor.Ph.S2, o, s, r)
                    if (k == pad) drawRoundRect(com.thorbox.app.ui.dots.Dot.White, o, s, r, style = Stroke(2.dp.toPx()))
                    if (sideways) {
                        val label = com.thorbox.app.groove.fitWords(padLabels[k]) { tm.measure(it, padStyle, maxLines = 1, softWrap = false).size.width <= s.height - 16.dp.toPx() }
                        val t = tm.measure(label, padStyle, maxLines = 1, softWrap = false)
                        val foot = o + Offset((s.width - t.size.height) / 2f, s.height - 8.dp.toPx())
                        withTransform({ translate(foot.x, foot.y); rotate(-90f, Offset.Zero) }) { drawText(t) }
                        continue
                    }
                    val t = tm.measure(padLabels[k], padStyle, maxLines = 3, constraints = androidx.compose.ui.unit.Constraints(maxWidth = (s.width - 4.dp.toPx()).toInt().coerceAtLeast(1)))
                    drawText(t, topLeft = o + Offset((s.width - t.size.width) / 2f, (s.height - t.size.height) / 2f))
                }
                if (com.thorbox.app.input.Nav.enteredTag() == "stepkeys") {
                    val c = keyCur.intValue
                    drawRoundRect(Tb.Text, Offset((c % 8) * cw + 1f, (c / 8) * ch + 1f), Size(cw - 2f, ch - 2f), r, style = Stroke(2.5f.dp.toPx()))
                }
                return@Canvas
            }
            for (k in 0 until 16) {
                val n = keyNotes[k]
                val o = Offset((k % 8) * cw + gap, (1 - k / 8) * ch + gap); val s = Size(cw - 2 * gap, ch - 2 * gap)
                val tonic = state.keyLock.value && Math.floorMod(n - key.root.ordinal, 12) == 0
                val lit = inStep != null && inStep.any { it.note == n }
                chromeCell(if (lit) Ice.green else if (tel.isNoteOn(n)) Ice.orange else if (tonic) Ice.orange.copy(alpha = 0.35f) else Tb.Raised, o, s, r, active = lit || tel.isNoteOn(n))
                drawTextSafe(tm, noteName(n), o + Offset(4.dp.toPx(), s.height - 17.dp.toPx()), if (lit || tel.isNoteOn(n)) smallLit else small)
            }
            if (com.thorbox.app.input.Nav.enteredTag() == "stepkeys") {      // NAV cell cursor
                val c = keyCur.intValue
                drawRoundRect(Tb.Text, Offset((c % 8) * cw + gap, (c / 8) * ch + gap), Size(cw - 2 * gap, ch - 2 * gap), r, style = Stroke(2.5f.dp.toPx()))
            }
        }
        // ---- steps: 2 × 8 for the current bar ----
        Canvas(
            Modifier.height(96.dp).fillMaxWidth()
                .onSizeChanged { stepDims[0] = it.width; stepDims[1] = it.height }
                .navTarget("STEPS", grid = stepsGrid, corner = 6f)
                .pointerInteropFilter { ev ->
                    fun stepAt(x: Float, y: Float): Int {
                        val c = (x / stepDims[0].coerceAtLeast(1) * 8).toInt().coerceIn(0, 7)
                        val r = (y / stepDims[1].coerceAtLeast(1) * 2).toInt().coerceIn(0, 1)
                        return first() + r * 8 + c
                    }
                    val i = ev.actionIndex
                    when (ev.actionMasked) {
                        MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                            val s = stepAt(ev.getX(i), ev.getY(i))
                            if (s < steps) { stepFingers[ev.getPointerId(i)] = s to ev.eventTime; g.holdStep(s) }
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> stepFingers.remove(ev.getPointerId(i))?.let { (s, t0) ->
                            g.releaseStep(s, tapped = ev.eventTime - t0 < 350)
                        }
                        MotionEvent.ACTION_CANCEL -> { stepFingers.values.forEach { (s, _) -> g.releaseStep(s, false, cancelled = true) }; stepFingers.clear() }
                    }
                    true
                }
        ) {
            tel.frame.longValue
            val cw = size.width / 8; val ch = size.height / 2; val gap = 3.dp.toPx(); val r = CornerRadius(6.dp.toPx())
            val play = g.stepPosition(track)
            val f0 = first()
            for (k in 0 until 16) {
                val s = f0 + k
                val o = Offset((k % 8) * cw + gap, (k / 8) * ch + gap); val sz = Size(cw - 2 * gap, ch - 2 * gap)
                val has = s < steps && byStep.getOrNull(s) != null
                val col = when { s >= steps -> Tb.Panel; has -> hue.at(0.5f); k % 4 == 0 -> Tb.Raised; else -> Tb.Panel }
                chromeCell(col, o, sz, r, active = has)
                if (!has && s < steps && tied[s])                     // a longer note still sounding here: its tail
                    drawRoundRect(Ice.green.copy(alpha = 0.45f), o + Offset(-2 * gap, sz.height * 0.35f), Size(sz.width + 2 * gap, sz.height * 0.3f), CornerRadius(3.dp.toPx()))
                if (!has && s < steps && others[s]) drawCircle(hue.at(0.2f), 3.dp.toPx(), o + Offset(sz.width / 2f, sz.height / 2f))      // another sound plays here
                if (g.stepRec.value && s == g.stepRecPos.intValue) drawRoundRect(Tb.Warn, o, sz, r, style = Stroke(3.dp.toPx()))
                if (s == play) drawRoundRect(Tb.Text, o, sz, r, style = Stroke(2.5f.dp.toPx()))
                if (s == g.heldStep.intValue) drawRoundRect(Ice.orange, o, sz, r, style = Stroke(3.dp.toPx()))
                val e = byStep.getOrNull(s)
                if (e != null && (e.ratchet > 1 || e.condEvery > 1 || e.locks.isNotEmpty())) drawCircle(Tb.Black, 3.dp.toPx(), o + Offset(sz.width - 7.dp.toPx(), 7.dp.toPx()))
            }
            if (com.thorbox.app.input.Nav.enteredTag() == "stepdeck") {      // NAV cell cursor
                val k = (g.cursor.intValue - f0).coerceIn(0, 15)
                drawRoundRect(Tb.Text, Offset((k % 8) * cw + 1f, (k / 8) * ch + 1f), Size(cw - 2f, ch - 2f), r, style = Stroke(2.dp.toPx()))
            }
        }
    }
}

/**
 * Shown on the top screen while a step is held ("hold step, turn knob").
 * Row 1: step components. Row 2: parameter locks: turn to lock that sound to this step only,
 * double-tap to clear. Locks hold until the next step without them.
 */
@Composable
fun StepDetail(state: AppState, modifier: Modifier = Modifier) {
    val g = state.groove
    val step = g.heldStep.intValue
    if (step < 0) return
    val evs = g.stepEvents(step)
    val e = evs.firstOrNull()
    val t = g.stepT
    val steps = Steps.count(g.clips.value[t].lengthTicks)
    val synth = state.trackKind(t) == com.thorbox.model.TrackKind.SYNTH
    Column(modifier.navModal { g.closeStep() }.glass(state, 16.dp).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("STEP ${step + 1}", style = com.thorbox.app.ui.dots.Dot.name(size = 18.sp), maxLines = 1)
            FitLines(when { !g.rollOn(t) -> padRowName(state, t, g.selectedPad(t)) + if (e == null) ": no hit here" else ""
                evs.isEmpty() -> "empty: play keys to write notes"; else -> evs.joinToString(" + ") { noteName(it.note) } },
                com.thorbox.app.ui.dots.Dot.name(com.thorbox.app.ui.dots.Dot.Mid, 14.sp), Modifier.weight(1f), align = androidx.compose.ui.text.style.TextAlign.Start)
            if (g.stepPinned.value) {       // opened by holding a step on this screen: it stays, so it needs a way on and a way out
                com.thorbox.app.ui.dots.DotKey("<", navLabel = "PREVIOUS STEP") { g.pinStep(Math.floorMod(step - 1, steps)) }
                com.thorbox.app.ui.dots.DotKey(">", navLabel = "NEXT STEP") { g.pinStep(Math.floorMod(step + 1, steps)) }
                com.thorbox.app.ui.dots.DotKey("DONE", navLabel = "CLOSE STEP") { g.closeStep() }
            }
        }
        if (e == null) return@Column
        Row(Modifier.fillMaxWidth().height(104.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StepKnob("RATCHET", "×${e.ratchet}", (e.ratchet - 1) / 3f, Ice.blue, Modifier.weight(1f)) { v -> g.editHeld { it.copy(ratchet = 1 + (v * 3).roundToInt()) } }
            val ci = g.conditions.indexOf(e.condEvery to e.condPhase).coerceAtLeast(0)
            StepKnob("CONDITION", g.conditionLabel(e.condEvery, e.condPhase), ci / (g.conditions.size - 1f), Ice.green, Modifier.weight(1f)) { v ->
                val (ev, ph) = g.conditions[(v * (g.conditions.size - 1)).roundToInt()]
                g.editHeld { it.copy(condEvery = ev, condPhase = ph) }
            }
            val nudge = e.tick - step * STEP_TICKS
            StepKnob("NUDGE", String.format(Locale.US, "%+d%%", (nudge * 100f / STEP_TICKS).roundToInt()), (nudge + 110) / 220f, Ice.white, Modifier.weight(1f)) { v ->
                val n = (v * 220 - 110).roundToInt()
                g.editHeld { it.copy(tick = (step * STEP_TICKS + n).coerceAtLeast(0)) }
            }
            StepKnob("CHANCE", "${(e.probability * 100).roundToInt()}%", e.probability, Ice.green, Modifier.weight(1f)) { v -> g.editHeld { it.copy(probability = (v * 8f).roundToInt().coerceIn(1, 8) / 8f) } }
            StepKnob("VELOCITY", "${(e.velocity * 100).roundToInt()}", e.velocity, Ice.orange, Modifier.weight(1f)) { v -> g.editHeld { it.copy(velocity = v.coerceIn(0.05f, 1f)) } }
        }
        // parameter locks are the synth's: a pad or a drum has none
        if (synth) Row(Modifier.fillMaxWidth().height(104.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LockKnob(state, e, "CUTOFF", SynthId.CUTOFF, Ice.blue, { SynthParams.nFromHz(it) }, { SynthParams.hzFromN(it) }, { SynthParams.fmtHz(it) }, Modifier.weight(1f))
            LockKnob(state, e, "RESO", SynthId.RESO, Ice.green, { it }, { it }, { "${(it * 100).roundToInt()}%" }, Modifier.weight(1f))
            LockKnob(state, e, "ENV AMT", SynthId.FENV_AMT, Ice.white, { (it + 1f) / 2f }, { it * 2f - 1f }, { String.format(Locale.US, "%+d%%", (it * 100).roundToInt()) }, Modifier.weight(1f))
            LockKnob(state, e, "DECAY", SynthId.AMP_D, Ice.orange, { SynthParams.nFromMs(it) }, { SynthParams.msFromN(it) }, { SynthParams.fmtMs(it) }, Modifier.weight(1f))
        }
    }
}

@Composable
private fun StepKnob(label: String, display: String, value: Float, color: androidx.compose.ui.graphics.Color, modifier: Modifier, onValue: (Float) -> Unit) {
    val acc = remember { FloatArray(1) }
    Encoder(label = label, display = display, value = value.coerceIn(0f, 1f), color = color, active = false,
        onDragStart = { acc[0] = value }, onDelta = { d -> acc[0] = (acc[0] + d).coerceIn(0f, 1f); onValue(acc[0]) },
        onDragEnd = {}, onReset = { onValue(0f) }, modifier = modifier)
}

@Composable
private fun LockKnob(
    state: AppState, e: com.thorbox.model.NoteEvent, label: String, param: Int, color: androidx.compose.ui.graphics.Color,
    toN: (Float) -> Float, fromN: (Float) -> Float, fmt: (Float) -> String, modifier: Modifier,
) {
    val g = state.groove
    val lock = e.locks.firstOrNull { it.param == param }
    // Unlocked knobs start from the patch's current value, so the first turn is a small change.
    val patch by state.patch.collectAsState()
    val base = remember(patch) { FloatArray(SynthId.COUNT).also { SynthParams.toEngine(patch, it) } }[param]
    val v = lock?.value ?: base
    val acc = remember { FloatArray(1) }
    Encoder(label = if (lock != null) "$label ●" else label, display = if (lock != null) fmt(v) else "—", value = toN(v).coerceIn(0f, 1f),
        color = if (lock != null) color else Tb.Dim, active = lock != null,
        onDragStart = { acc[0] = toN(v) }, onDelta = { d -> acc[0] = (acc[0] + d).coerceIn(0f, 1f); g.setLock(param, fromN(acc[0])) },
        onDragEnd = {}, onReset = { g.clearLock(param) }, modifier = modifier)
}
