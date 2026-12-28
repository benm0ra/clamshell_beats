// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.sampler

import com.thorbox.model.PlayMode
import java.util.Locale
import kotlin.math.roundToInt

/** Copy and swap on the 16 pads, and a pad's settings in a few words. No Android, so it's unit-tested. */
object PadOps {
    /** The slice pad [p] plays: its own ([p]) unless it was given another by COPY or SWAP. */
    fun sliceOf(pads: List<PadSlot>, p: Int, slices: Int): Int {
        val s = pads.getOrNull(p)?.slice ?: -1
        return if (s in 0 until slices) s else p
    }

    /** Pad [from]'s sound and settings on pad [to] too. A mute target pointing at itself is dropped. */
    fun copy(pads: List<PadSlot>, from: Int, to: Int, slices: Int): List<PadSlot> {
        if (from == to || from !in pads.indices || to !in pads.indices) return pads
        val src = own(pads[from].copy(slice = sliceOf(pads, from, slices)), to)
        return pads.mapIndexed { i, p -> if (i == to) src else p }
    }

    /** Pads [a] and [b] trade sounds and settings. */
    fun swap(pads: List<PadSlot>, a: Int, b: Int, slices: Int): List<PadSlot> {
        if (a == b || a !in pads.indices || b !in pads.indices) return pads
        val pa = own(pads[a].copy(slice = sliceOf(pads, a, slices)), b)
        val pb = own(pads[b].copy(slice = sliceOf(pads, b, slices)), a)
        return pads.mapIndexed { i, p -> when (i) { a -> pb; b -> pa; else -> p } }
    }

    /** [s] as pad [at] holds it: playing its own slice is stored as -1, and it can't cut itself. */
    private fun own(s: PadSlot, at: Int) = s.copy(slice = if (s.slice == at) -1 else s.slice,
        muteA = if (s.muteA == at) -1 else s.muteA, muteB = if (s.muteB == at) -1 else s.muteB)

    /** Pad [k] made a pad that [s] cuts, or not any more; with both places taken, the older one makes room. */
    fun toggleCut(s: PadSlot, k: Int): PadSlot = when {
        s.muteA == k -> s.copy(muteA = -1)
        s.muteB == k -> s.copy(muteB = -1)
        s.muteA < 0 -> s.copy(muteA = k)
        s.muteB < 0 -> s.copy(muteB = k)
        else -> s.copy(muteA = s.muteB, muteB = k)
    }

    fun modeName(m: PlayMode) = when (m) { PlayMode.ONE_SHOT -> "ONE SHOT"; PlayMode.GATE -> "NOTE ON"; PlayMode.LOOP -> "LOOP" }

    /** What's set on a pad, the most telling things first ("LOOP", "+3 st", "REVERSE" …), for the PAD card. */
    fun summary(s: PadSlot, seconds: Double?): List<String> = buildList {
        if (s.mute) add("MUTED")
        add(modeName(s.mode))
        if (s.pitch != 0) add(String.format(Locale.US, "%+d st", s.pitch))
        if (s.speed != 1f) add("SPEED ${(s.speed * 100).roundToInt()}%")
        if (seconds != null) add(String.format(Locale.US, if (seconds < 10) "%.2f s" else "%.0f s", seconds))
        if (s.latch) add("LATCH")
        if (s.reverse) add("REVERSE")
        if (s.warp) add("KEEP LENGTH")
        if (s.cutoff < 0.995f) add("FILTER")
        if (s.muteGroup > 0) add("G${s.muteGroup}")
    }

    /** As many of [words] as fit in [chars] characters, joined with dots; always at least the first. */
    fun fit(words: List<String>, chars: Int): String {
        val sb = StringBuilder(words.firstOrNull() ?: return "")
        for (w in words.drop(1)) { if (sb.length + 3 + w.length > chars) break; sb.append(" · ").append(w) }
        return sb.toString()
    }
}

/**
 * One editor's undo steps. Changes that come in quick succession under the same key (a knob being dragged, a marker
 * following your finger) make one step: the state from before the first of them. No clock of its own, so it's testable.
 */
class EditHistory<T>(private val limit: Int = 32, private val windowMs: Long = 700L) {
    private val steps = ArrayDeque<T>()
    private var lastKey: String? = null
    private var lastAt = 0L

    val size get() = steps.size
    fun isNotEmpty() = steps.isNotEmpty()

    /** Call before a change. True if it starts a new step ([before] is what undo goes back to). */
    fun note(key: String, now: Long, before: () -> T): Boolean {
        val same = key == lastKey && now - lastAt in 0..windowMs && steps.isNotEmpty()
        lastKey = key; lastAt = now
        if (same) return false
        steps.addLast(before())
        while (steps.size > limit) steps.removeFirst()
        return true
    }

    fun pop(): T? { lastKey = null; return steps.removeLastOrNull() }
    fun clear() { steps.clear(); lastKey = null }
}
