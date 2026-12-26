// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import com.thorbox.app.ui.dots.dottedOutline
import androidx.compose.ui.draw.drawWithCache
import com.thorbox.app.input.navTarget
import android.view.MotionEvent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.AppState
import androidx.compose.runtime.getValue

/** From this width the KEYS header has room for a sampler pad's controls. */
private val WIDE_KEYS = 720.dp

private val NOTE_NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

// Show the triad actually played, including diminished chords at the edge of a scale.
private fun padName(notes: IntArray): String {
    val root = notes.first()
    val name = NOTE_NAMES[root % 12]
    if (notes.size != 3) return "$name${root / 12 - 1}"
    return name + when ((notes[1] - root) to (notes[2] - root)) {
        4 to 7 -> ""
        3 to 7 -> "m"
        3 to 6 -> "dim"
        4 to 8 -> "aug"
        2 to 7 -> "sus2"
        5 to 7 -> "sus4"
        else -> (root / 12 - 1).toString() // Non-triad voicing: show the root and octave.
    }
}

/**
 * Deck 2, the scale keyboard: a 4×4 grid laid out like MPC pads (bottom-left is lowest).
 * With LOCK on, every pad is in key (the loaded sample's detected key), so there are no wrong notes.
 * Pads light from the engine's real sounding-note mask, so release tails glow.
 *
 * Multi-touch: one pointer handler for the whole grid. Each finger remembers the notes it
 * started, so toggling chord/lock or the octave mid-press can never leave a stuck note.
 * Sliding a finger to another pad re-triggers there (glissando).
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun KeysDeck(state: AppState, modifier: Modifier = Modifier) {
    // KEYS for samples: the deck plays one pad of a sampler track, in its colour, with a row that says which
    val sampled = state.sampleKeys.on
    if (state.chords.layoutChords.value) {
        if (sampled) Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) { SampleKeysRow(state); ChordDeck(state, Modifier.weight(1f).fillMaxWidth()) }
        else ChordDeck(state, modifier)
        return
    }
    val sample by state.sample.collectAsState()
    val key = state.lockKey()
    val lock = state.keyLock.value
    val chord = state.chordMode.value
    val octave = state.keyOctave.intValue
    val tel = state.telemetry
    val gridSize = remember { IntArray(2) }
    val fingers = remember(state) { HashMap<Int, Pair<Int, IntArray>>() }   // pointerId → (cell, notes)

    // NAV holds must release the pitches from press time, even after a chord-mode change.
    val held = remember(state) { mutableMapOf<Int, IntArray>() }
    DisposableEffect(state) {
        onDispose {
            fingers.values.forEach { state.keyUp(it.second) }
            fingers.clear()
            held.values.forEach { state.keyUp(it) }
            held.clear()
        }
    }

    fun cellAt(x: Float, y: Float): Int {
        val w = gridSize[0].coerceAtLeast(1); val h = gridSize[1].coerceAtLeast(1)
        val col = (x / w * 4).toInt().coerceIn(0, 3)
        val rowFromTop = (y / h * 4).toInt().coerceIn(0, 3)
        return (3 - rowFromTop) * 4 + col                          // bottom row = 0..3
    }
    fun velocityAt(y: Float): Float {
        val h = gridSize[1].coerceAtLeast(1) / 4f
        val inCell = ((y % h) / h).coerceIn(0f, 1f)
        return 0.35f + 0.65f * (1f - inCell)
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // which pad: in the header where that has room (a phone's wide, short deck), else in a row of its own
        if (sampled) BoxWithConstraints(Modifier.fillMaxWidth()) { if (maxWidth < WIDE_KEYS) SampleKeysRow(state) }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val inHeader = sampled && maxWidth >= WIDE_KEYS
            val narrow = maxWidth < 492.dp
            val split = narrow && maxHeight >= if (LocalShortSplit.current) 280.dp else 300.dp
            val scroll = narrow && !split
            val tight = maxWidth < 270.dp                  // a small phone's SPLIT: slimmer, so OCT+ is whole
            val modeAndOctave: @Composable () -> Unit = {
                KeysLayoutSwitch(state, hPad = if (tight) 2.dp else 6.dp)
                HwButton("OCT−", minHeight = 44.dp, fontSize = 12, hPad = 4.dp, enabled = octave > -2) { state.shiftOctave(-1) }
                // octave readout: a fixed, centred slot, so the row doesn't shift as the number changes
                Column(Modifier.width(if (tight) 34.dp else 46.dp).fillMaxHeight(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("OCT", color = Tb.Muted, fontSize = 9.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp, lineHeight = 10.sp)
                    Text(String.format(java.util.Locale.US, "%+d", octave), color = Tb.Text, fontFamily = Tb.Mono,
                        fontWeight = FontWeight.Black, fontSize = 17.sp, lineHeight = 18.sp)
                }
                HwButton("OCT+", minHeight = 44.dp, fontSize = 12, hPad = 4.dp, enabled = octave < 3) { state.shiftOctave(+1) }
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (split) Row(Modifier.fillMaxWidth().height(44.dp).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    modeAndOctave()
                }
                Row(Modifier.fillMaxWidth().height(44.dp)
                    .then(if (scroll) Modifier.horizontalScroll(rememberScrollState()) else Modifier),
                    horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!split) modeAndOctave()
                    if (inHeader) androidx.compose.foundation.layout.Box(Modifier.weight(1f)) { SampleKeysRow(state) }
                    else if (!scroll) BoxWithConstraints(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        val hint = when {
                            sampled -> "0 is the pad as it is"
                            sample?.key == null && lock -> "No sample key · ${key.label()}"
                            chord -> "One chord per pad"
                            else -> "Top of pad plays louder"
                        }
                        if (maxWidth >= 130.dp) Text(hint, color = Tb.Muted, fontSize = 11.sp, maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                    HwButton("CHORD", active = chord, accent = Ice.green, minHeight = 44.dp, hPad = 6.dp, fontSize = 12) {
                        state.chordMode.value = !chord
                    }
                    HwButton(if (lock) key.label().uppercase() else "CHROM", active = lock, accent = Tb.Key,
                        minHeight = 44.dp, hPad = 6.dp, fontSize = 12) {
                        if (state.lockAll.value) Info.toast("KEY LOCK", "The project is locked to ${key.label()} (SONG page or tap the key)")
                        else { state.releaseAllKeys(); state.keyLock.value = !lock }
                    }
                }
            }
        }

        Box(
            Modifier.weight(1f).fillMaxWidth()
                .onSizeChanged { s: IntSize -> gridSize[0] = s.width; gridSize[1] = s.height }
                .pointerInteropFilter { ev ->
                    when (ev.actionMasked) {
                        MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                            val i = ev.actionIndex
                            val cell = cellAt(ev.getX(i), ev.getY(i))
                            val notes = state.notesForKey(cell)
                            fingers[ev.getPointerId(i)] = cell to notes
                            state.keyDown(notes, velocityAt(ev.getY(i))); com.thorbox.app.io.Haptics.pad()
                        }
                        MotionEvent.ACTION_MOVE -> for (i in 0 until ev.pointerCount) {
                            val id = ev.getPointerId(i)
                            val cur = fingers[id] ?: continue
                            val cell = cellAt(ev.getX(i), ev.getY(i))
                            if (cell != cur.first) {
                                state.keyUp(cur.second)
                                val notes = state.notesForKey(cell)
                                fingers[id] = cell to notes
                                state.keyDown(notes, velocityAt(ev.getY(i))); com.thorbox.app.io.Haptics.pad()
                            }
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                            fingers.remove(ev.getPointerId(ev.actionIndex))?.let { state.keyUp(it.second) }
                        }
                        MotionEvent.ACTION_CANCEL -> { fingers.values.forEach { state.keyUp(it.second) }; fingers.clear() }
                    }
                    true
                }
        ) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (rowFromTop in 0 until 4) {
                    Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (col in 0 until 4) {
                            val cell = (3 - rowFromTop) * 4 + col
                            val notes = state.notesForKey(cell)
                            val root = notes[0]
                            val label = padName(notes)
                            val isTonic = lock && ((root - key.root.ordinal) % 12 + 12) % 12 == 0
                            // on a sampler: how far the key is from the pad as it is, and dim where the pad can't go
                            val pitch = if (sampled) state.sampleKeys.noteFor(root) else null
                            val lit = { if (sampled) notes.all { state.sampleKeys.held(it) } else notes.all { tel.isNoteOn(it) } }
                            val base = if (isTonic) Ice.orange.copy(alpha = 0.35f) else Tb.Raised
                            Box(
                                Modifier.weight(1f).fillMaxHeight()
                                    .navTarget(label, corner = 10f,
                                        action = {
                                            if (cell !in held) {
                                                val played = state.notesForKey(cell)
                                                held[cell] = played
                                                state.keyDown(played, 0.85f)
                                            }
                                        },
                                        release = { held.remove(cell)?.let { state.keyUp(it) } })
                                    .graffFrame(10.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .then(if (com.thorbox.app.ui.phosphor.phosphorOn) Modifier.drawWithCache {
                                        // one look: a dot pad in ice: a dim field (brighter on the tonic), lit while it sounds
                                        val field = com.thorbox.app.ui.dots.dotGridPath(size, 6.dp.toPx(), 1.2.dp.toPx(), 10.dp.toPx(), 5.dp.toPx())
                                        val I = if (sampled) com.thorbox.app.ui.dots.Hue.AURORA else com.thorbox.app.ui.dots.Hue.ICE
                                        onDrawBehind {
                                            tel.frame.longValue
                                            val on = lit()
                                            drawRoundRect(androidx.compose.ui.graphics.Color.Black, cornerRadius = CornerRadius(10.dp.toPx()))
                                            drawPath(field, if (on) I.at(0.85f).copy(alpha = 0.75f) else I.at(0.5f).copy(alpha = if (isTonic) 0.3f else 0.12f))
                                            if (on) drawRoundRect(I.at(0.85f).copy(alpha = 0.18f), cornerRadius = CornerRadius(10.dp.toPx()))
                                            dottedOutline(if (on) I.at(0.9f) else if (isTonic) com.thorbox.app.ui.dots.Dot.Mid else com.thorbox.app.ui.dots.Dot.Dim, 10.dp)
                                        }
                                    } else Modifier)
                                    .drawBehind {
                                        tel.frame.longValue                // light from engine state, draw-only
                                        val on = notes.all { tel.isNoteOn(it) }
                                        if (com.thorbox.app.ui.phosphor.phosphorOn) return@drawBehind
                                        drawRoundRect(if (on) Ice.orange else base, cornerRadius = CornerRadius(10.dp.toPx()))
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (!sampled) Text(label, color = if (isTonic) Tb.Key else Tb.Text, fontWeight = FontWeight.Black,
                                    fontFamily = Tb.Mono, fontSize = if (label.length > 4) 14.sp else 18.sp,
                                    maxLines = 1, softWrap = false)
                                else BoxWithConstraints(contentAlignment = Alignment.Center) {
                                    val D = com.thorbox.app.ui.dots.Dot
                                    val far = if ((lock || chord) && pitch != null) com.thorbox.app.sampler.KeyNotes.label(pitch) else null
                                    // a short key says both side by side
                                    if (maxHeight < 52.dp && far != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(label, style = D.name(size = 16.sp), maxLines = 1, softWrap = false); Text(far, style = D.label(), maxLines = 1, softWrap = false)
                                    } else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(if (lock || chord) label else pitch?.let(com.thorbox.app.sampler.KeyNotes::label) ?: "—",
                                        style = D.name(if (pitch == null) D.Dim else D.White, if (label.length > 4) 14.sp else 18.sp), maxLines = 1, softWrap = false)
                                    if (far != null) Text(far, style = D.label(), maxLines = 1, softWrap = false)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Over the keys while they play a sampler pad: back to the PADS, which pad it is (‹ › for another), and KEEP LENGTH, so high
 * keys don't race and low ones don't drag.
 */
@Composable
private fun SampleKeysRow(state: AppState) {
    val sm = state.sampler
    val p = sm.keysPad.intValue.coerceAtLeast(0)
    val warp = sm.pads.value[p].warp
    val key = com.thorbox.app.ui.dots.Dot
    BoxWithConstraints(Modifier.fillMaxWidth().height(48.dp)) {
        val tight = maxWidth < 400.dp
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            com.thorbox.app.ui.dots.DotKey("PADS", Modifier.fillMaxHeight(), size = 12.sp, hPad = 8.dp, navLabel = "BACK TO THE PADS") { state.selectDeck(com.thorbox.model.Deck.PADS) }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                com.thorbox.app.ui.dots.DotKey("<", Modifier.fillMaxHeight(), size = 16.sp, hPad = 4.dp, navLabel = "PREVIOUS PAD") { state.sampleKeys.stepPad(-1) }
                Text("PAD ${p + 1}", style = key.name(sampleTint(sm.sliceOf(p)), if (tight) 16.sp else 20.sp), maxLines = 1, softWrap = false,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.width(if (tight) 72.dp else 96.dp))
                com.thorbox.app.ui.dots.DotKey(">", Modifier.fillMaxHeight(), size = 16.sp, hPad = 4.dp, navLabel = "NEXT PAD") { state.sampleKeys.stepPad(+1) }
            }
            com.thorbox.app.ui.dots.DotKey(if (tight) "KEEP LEN" else "KEEP LENGTH", Modifier.fillMaxHeight(), selected = warp, size = 12.sp, hPad = 6.dp, navLabel = "KEEP LENGTH") {
                Info.show("KEEP LENGTH"); sm.toggleWarp(p)
            }
        }
    }
}
