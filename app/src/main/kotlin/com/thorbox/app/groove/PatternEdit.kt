// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.groove

import com.thorbox.model.Clip
import com.thorbox.model.MusicalKey
import com.thorbox.model.NoteEvent
import kotlin.math.roundToInt
import kotlin.random.Random

/** A bar of 4/4, in ticks. */
const val BAR_TICKS = 16 * STEP_TICKS
/** On a sampler track, notes from here up are KEYS notes (60 = the pad's own pitch); below it they are pads. */
const val KEYS_FROM = 24

/**
 * Whole-pattern edits (STEPS → EDIT), as pure functions on a [Clip]. Each takes the notes it may touch as
 * [which], so the same edit works on a whole track, on one drum, or on a sampler's KEYS notes only.
 * The controller applies them to one track or to all of them, as one undo step.
 */
object PatternEdit {
    private val EVERY: (NoteEvent) -> Boolean = { true }

    fun bars(c: Clip) = (Steps.count(c.lengthTicks) + 15) / 16
    /** The bar [e] sounds in: a note nudged just ahead of a bar line belongs to the bar it leads into. */
    fun barOf(e: NoteEvent, lengthTicks: Int) = Steps.stepOf(e, lengthTicks) / 16

    /** Bar [bar]'s notes with ticks counted from its bar line (a nudged-early downbeat comes out negative). */
    fun copyBar(c: Clip, bar: Int): List<NoteEvent> = c.notes.filter { barOf(it, c.lengthTicks) == bar }.map {
        val rel = it.tick - bar * BAR_TICKS
        it.copy(tick = if (rel > BAR_TICKS) rel - c.lengthTicks else rel)       // the early downbeat of bar 1 sits at the pattern's end
    }

    /** Replace bar [bar] with [notes] from [copyBar]. A pattern that doesn't reach that bar is left alone. */
    fun pasteBar(c: Clip, bar: Int, notes: List<NoteEvent>): Clip {
        if (bar < 0 || bar * BAR_TICKS >= c.lengthTicks) return c
        val fresh = notes.map { it.copy(tick = it.tick + bar * BAR_TICKS) }.filter { it.tick < c.lengthTicks }
            .map { it.copy(tick = Math.floorMod(it.tick, c.lengthTicks)) }
        return c.copy(notes = (c.notes.filter { barOf(it, c.lengthTicks) != bar } + fresh).sortedBy { it.tick })
    }

    fun clearBar(c: Clip, bar: Int) = c.copy(notes = c.notes.filter { barOf(it, c.lengthTicks) != bar })

    /** Twice as long, with the pattern played out twice (the longest pattern stays as it is). */
    fun double(c: Clip, maxSteps: Int): Clip {
        if (Steps.count(c.lengthTicks) * 2 > maxSteps) return c
        return c.copy(lengthTicks = c.lengthTicks * 2, notes = c.notes + c.notes.map { it.copy(tick = it.tick + c.lengthTicks) })
    }

    fun resize(c: Clip, steps: Int): Clip {
        val len = steps.coerceAtLeast(1) * STEP_TICKS
        return if (len == c.lengthTicks) c else c.copy(lengthTicks = len, notes = Steps.resize(c.notes, len))
    }

    /** The next pattern length up or down: half a bar, then whole bars. */
    fun nextLength(steps: Int, dir: Int, maxSteps: Int): Int =
        (if (dir > 0) (if (steps < 8) 8 else if (steps < 16) 16 else (steps / 16 + 1) * 16)
        else if (steps <= 16) 8 else (steps - 1) / 16 * 16).coerceIn(1, maxSteps)

    /** Slide by [steps] (+ later), wrapping round the pattern. */
    fun shift(c: Clip, steps: Int, which: (NoteEvent) -> Boolean = EVERY) = c.copy(notes = c.notes.map {
        if (which(it)) it.copy(tick = Math.floorMod(it.tick + steps * STEP_TICKS, c.lengthTicks)) else it
    }.sortedBy { it.tick })

    /**
     * Move the notes of [which] by [by]: scale steps when [key] is given (so they stay in key), else semitones.
     * If any would leave [range] nothing moves, so a chord is never squashed against the end of the keyboard.
     */
    fun transpose(c: Clip, by: Int, key: MusicalKey?, range: IntRange = 0..127, which: (NoteEvent) -> Boolean = EVERY): Clip {
        fun moved(n: Int): Int {
            if (key == null || by % 12 == 0) return n + by
            val size = Scales.steps(key.mode).size
            val base = 60 + key.root.ordinal
            val d = Scales.degreeOf(n, key, base) + by
            return base + 12 * Math.floorDiv(d, size) + Scales.steps(key.mode)[Math.floorMod(d, size)]
        }
        if (c.notes.any { which(it) && moved(it.note) !in range }) return c
        return c.copy(notes = c.notes.map { if (which(it)) it.copy(note = moved(it.note)) else it })
    }

    /** Pull notes towards the [grid] by [strength] (1 = right on it); two of the same note landing together become one. */
    fun quantize(c: Clip, grid: Int, strength: Float, which: (NoteEvent) -> Boolean = EVERY): Clip {
        val moved = c.notes.map { if (which(it)) it.copy(tick = Quantize.apply(it.tick.toDouble(), grid, strength, c.lengthTicks)) else it }
        return c.copy(notes = moved.sortedWith(compareBy({ it.tick }, { -it.velocity })).distinctBy { it.tick to it.note })
    }

    /**
     * Loosen the timing and the velocity, as if played by hand: up to a fifth of a step either way, and
     * ±15 % velocity, at [amount] 1. A note stays on its own step and never crosses the pattern's start.
     */
    fun humanize(c: Clip, amount: Float, rnd: Random, which: (NoteEvent) -> Boolean = EVERY): Clip {
        val a = amount.coerceIn(0f, 1f)
        return c.copy(notes = c.notes.map { e ->
            if (!which(e)) return@map e
            val step = ((e.tick + STEP_TICKS / 2) / STEP_TICKS) * STEP_TICKS
            val t = e.tick + ((rnd.nextFloat() * 2f - 1f) * a * STEP_TICKS / 5f).roundToInt()
            val v = e.velocity * (1f + (rnd.nextFloat() * 2f - 1f) * 0.15f * a)
            e.copy(tick = t.coerceIn(step - STEP_TICKS * 2 / 5, step + STEP_TICKS * 2 / 5).coerceIn(0, c.lengthTicks - 1), velocity = v.coerceIn(0.05f, 1f))
        }.sortedBy { it.tick })
    }

    /** ERASE while it plays: drop the notes of [which] from [from] to [to] ticks (song time: it wraps with the pattern). */
    fun erase(c: Clip, from: Double, to: Double, which: (NoteEvent) -> Boolean = EVERY): Clip {
        if (to <= from) return c
        if (to - from >= c.lengthTicks) return c.copy(notes = c.notes.filterNot(which))
        val a = ((from % c.lengthTicks) + c.lengthTicks) % c.lengthTicks
        val span = to - from
        val left = c.notes.filterNot { which(it) && ((it.tick - a) % c.lengthTicks + c.lengthTicks) % c.lengthTicks < span }
        return if (left.size == c.notes.size) c else c.copy(notes = left)
    }
}

/** What was copied in STEPS: a bar ([barOnly]) or a whole pattern, per track. */
class PatternCopy(val barOnly: Boolean, val label: String, val clips: Map<Int, Clip>)

/** One track of the ALL view: its pattern folded to what a row can show, built once per edit. */
class RowView(
    val steps: Int,
    /** Hits per step (pads and drums), and the loudest one's velocity. */
    val hits: IntArray, val vel: FloatArray,
    /** Steps where the sound being edited has a hit. */
    val sel: BooleanArray,
    /** Pitched notes, for the mini piano roll. */
    val runs: List<Run>, val lo: Int, val hi: Int,
) {
    class Run(val from: Int, val to: Int, val note: Int, val vel: Float)
    val padHits = hits.any { it > 0 }

    companion object {
        /** [pitchedFrom]: notes from here up are pitched (0 on a synth, [KEYS_FROM] on a sampler, 128 on drums). */
        fun of(c: Clip, pitchedFrom: Int, selected: Int): RowView {
            val n = Steps.count(c.lengthTicks)
            val hits = IntArray(n); val vel = FloatArray(n); val sel = BooleanArray(n)
            val runs = ArrayList<Run>()
            var lo = 127; var hi = 0
            for (e in c.notes) {
                val s = Steps.stepOf(e, c.lengthTicks)
                if (e.note >= pitchedFrom) {
                    val last = maxOf(s, minOf(n - 1, s + (e.lengthTicks - 1).coerceAtLeast(0) / STEP_TICKS))
                    runs += Run(s, last, e.note, e.velocity)
                    lo = minOf(lo, e.note); hi = maxOf(hi, e.note)
                } else {
                    hits[s]++; vel[s] = maxOf(vel[s], e.velocity)
                    if (e.note == selected) sel[s] = true
                }
            }
            return RowView(n, hits, vel, sel, runs, lo, hi)
        }

        /**
         * The column a track's playhead sits in, on a page starting at step [first] with [per] columns; -1 when it's
         * off the page. [master] is the step the longest track is on, [own] the step this track is on. A shorter
         * track repeats along the page, so its playhead belongs in the repeat nearest the master's: they line up
         * when the lengths divide, and drift apart honestly when they don't (3 against 4).
         */
        fun playColumn(first: Int, per: Int, steps: Int, own: Int, master: Int): Int {
            if (own < 0 || master < 0 || steps <= 0) return -1
            var d = Math.floorMod(own - master, steps)
            if (d > steps / 2) d -= steps
            val c = master - first + d
            return if (c in 0 until per) c else -1
        }
    }
}

/** Where [note] sits among a piano roll's [rows] (top to bottom, falling pitch). */
object RollRows {
    /** The row's index; between two rows for a note the folded scale leaves out; -1 above the top, rows.size below the bottom. */
    fun at(rows: IntArray, note: Int): Float {
        if (rows.isEmpty()) return -1f
        if (note > rows[0]) return -1f
        if (note < rows.last()) return rows.size.toFloat()
        for (i in rows.indices) {
            if (rows[i] == note) return i.toFloat()
            if (rows[i] < note) return i - 0.5f
        }
        return rows.size.toFloat()
    }

    /** The octave shift (−3..3) that shows most of [notes] in a two-octave window up from [base]; the smallest shift wins a tie. */
    fun bestOctave(base: Int, notes: List<Int>): Int {
        if (notes.isEmpty()) return 0
        return (-3..3).sortedBy { kotlin.math.abs(it) }.maxBy { o -> val b = base + 12 * o; notes.count { it in b..b + 24 } }
    }
}

/** Several keys in one swipe (mutes, solos): which of [rects] (left, top, right, bottom) the line from ([x0], [y0]) to ([x1], [y1]) crosses. */
fun crossed(rects: List<FloatArray>, x0: Float, y0: Float, x1: Float, y1: Float): List<Int> = rects.indices.filter { i ->
    val r = rects[i]
    var a = 0f; var b = 1f
    val dx = x1 - x0; val dy = y1 - y0
    fun clip(p: Float, q: Float): Boolean {
        if (p == 0f) return q >= 0f
        val t = q / p
        if (p < 0f) { if (t > b) return false; if (t > a) a = t } else { if (t < a) return false; if (t < b) b = t }
        return true
    }
    clip(-dx, x0 - r[0]) && clip(dx, r[2] - x0) && clip(-dy, y0 - r[1]) && clip(dy, r[3] - y0)
}

/**
 * The longest version of [text] that [fits]: as it is, then without what's in brackets, then a word shorter each
 * time, then a letter shorter. Nothing on a strip is cut mid-word by the layout or ends in dots.
 */
fun fitWords(text: String, fits: (String) -> Boolean): String {
    val t = text.trim()
    if (t.isEmpty() || fits(t)) return t
    var s = t.replace(Regex("\\s*[(\\[][^)\\]]*[)\\]]?"), "").trim().ifEmpty { t }
    while (!fits(s) && ' ' in s) s = s.substringBeforeLast(' ').trimEnd(' ', '-', '·', '_', ',')
    while (s.length > 1 && !fits(s)) s = s.dropLast(1)
    return s
}
