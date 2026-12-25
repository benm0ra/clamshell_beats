// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.groove

import com.thorbox.model.PPQN
import com.thorbox.model.SongStep
import kotlin.math.floor

/**
 * REC JAM's arrangement: what was heard, bar by bar, written down as song parts. It watches the pattern that's
 * sounding (never a queued press), where in it we are, and which of its tracks were silent (mutes, solos, DROP).
 * A bar is written as whatever filled most of it, so a change on NOW or BEAT rounds to its nearest bar line.
 */
internal class JamOrder {
    private class Bar(val pattern: Int, val offset: Int, val length: Int, val silent: Int)
    private val bars = mutableListOf<Bar>()

    // the bar being heard: how long each (pattern, silent tracks) has filled it
    private val votes = LinkedHashMap<Pair<Int, Int>, Double>()
    private val offsets = HashMap<Int, Pair<Int, Int>>()            // pattern → (its bar, its length in bars)
    private var bar = -1
    private var lastTick = -1.0
    private var heard = 0.0

    val count: Int get() = bars.size + if (heard >= HALF) 1 else 0

    /** [tick] counts from the sounding scene's beat 1; [silent] = tracks not heard (bitmask); [ticks] = a pattern's length. */
    fun observe(pattern: Int, tick: Double, playing: Boolean, silent: Int = 0, ticks: (Int) -> Int) {
        if (!playing) { close(); bar = -1; lastTick = -1.0; return }
        val now = floor(tick / BAR).toInt()
        val step = if (lastTick < 0.0 || tick < lastTick) 0.0 else tick - lastTick
        if (now != bar || tick < lastTick) { close(); bar = now }
        val len = ((ticks(pattern) + BAR - 1) / BAR).coerceAtLeast(1)
        offsets[pattern] = Math.floorMod(now, len) to len
        // the first look at a bar counts for the part of it that's gone by since the line
        val w = if (heard == 0.0) maxOf(1.0, minOf(step.takeIf { it > 0.0 } ?: 1.0, tick - now * BAR.toDouble())) else maxOf(step, 1e-3)
        votes.merge(pattern to silent, w) { a, b -> a + b }
        heard += w
        lastTick = tick
    }

    private fun close() {
        if (heard >= HALF && bars.size < MAX_BARS) {
            val (p, silent) = votes.maxByOrNull { it.value }!!.key
            val (off, len) = offsets.getValue(p)
            bars += Bar(p, off, len, silent)
        }
        votes.clear(); offsets.clear(); heard = 0.0
    }

    /** The parts so far (the bar being heard counts once half of it has gone by). */
    fun freeze(): List<SongStep> {
        val all = if (heard >= HALF) {
            val (p, silent) = votes.maxByOrNull { it.value }!!.key
            val (off, len) = offsets.getValue(p)
            bars + Bar(p, off, len, silent)
        } else bars
        val out = ArrayList<SongStep>()
        var i = 0
        while (i < all.size) {
            val a = all[i]
            var n = 1
            while (i + n < all.size && n < 64) {
                val b = all[i + n]; val before = all[i + n - 1]
                if (b.pattern != a.pattern || b.silent != a.silent || b.length != a.length || b.offset != (before.offset + 1) % a.length) break
                n++
            }
            // whole plays from its top read as repeats; anything else is a stretch of bars
            if (a.offset == 0 && n % a.length == 0) {
                var left = n / a.length
                while (left > 0) { val r = minOf(16, left); out += SongStep(a.pattern, r, mutes = a.silent); left -= r }
            } else out += SongStep(a.pattern, 1, bars = n, from = a.offset, mutes = a.silent)
            i += n
        }
        return out
    }

    companion object {
        private const val BAR = 4 * PPQN
        private const val HALF = BAR / 2.0
        private const val MAX_BARS = 1024
        /** Tracks silent in every part belong to the mixer, not the song: (parts without them, those tracks). */
        fun liftCommon(parts: List<SongStep>): Pair<List<SongStep>, Int> {
            if (parts.isEmpty()) return parts to 0
            val common = parts.fold(-1) { m, s -> m and s.mutes }
            return parts.map { it.copy(mutes = it.mutes and common.inv()) } to common
        }
    }
}
