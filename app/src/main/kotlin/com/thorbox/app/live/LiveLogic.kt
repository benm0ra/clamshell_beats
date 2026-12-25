// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.live

import com.thorbox.model.LiveMixDto
import com.thorbox.model.PPQN
import com.thorbox.model.TRACK_COUNT
import kotlin.math.ceil
import kotlin.math.log10
import kotlin.math.pow

/** When a launch or a mute lands. The engine works out the exact sample; this only says which line. */
enum class Quant(val label: String, val says: String) {
    NOW("NOW", "at once"), BEAT("BEAT", "on the next beat"), BAR("BAR", "on the next bar"), END("END", "at the end of the pattern");

    /** The engine's line, in ticks ([patternTicks] = the playing pattern's length). */
    fun line(patternTicks: Int): Int = when (this) { NOW -> 0; BEAT -> PPQN; BAR -> 4 * PPQN; END -> patternTicks.coerceAtLeast(4 * PPQN) }
    fun next(): Quant = entries[(ordinal + 1) % entries.size]

    companion object {
        /** What the TRACKS row steps through: a mute has no pattern end of its own. */
        val forTracks = listOf(NOW, BEAT, BAR)
        fun parse(s: String, default: Quant): Quant = entries.firstOrNull { it.name == s } ?: default
    }
}

/**
 * The one rule for every pad and track key in LIVE. A tap changes it and it stays. Held down until after the
 * change has landed, it's only for as long as you hold it: letting go puts it back. Let go before it lands,
 * however slow your finger was, and it's a tap: nothing you asked for is ever lost.
 */
object HoldRule {
    const val MS = 350L
    fun putsBack(heldMs: Long, landed: Boolean): Boolean = landed && heldMs >= MS
}

/**
 * SELECT tapped in LIVE. The first tap starts REC JAM; while it records, a tap asks and only a second one soon after
 * keeps the set, so a stray tap can't end it.
 */
class JamTap {
    enum class Does { START, ASK, KEEP, WAIT }
    private var askedAt = NEVER
    fun tap(now: Long, recording: Boolean, saving: Boolean): Does {
        val asked = askedAt != NEVER && now - askedAt <= ASK_MS
        askedAt = NEVER
        return when {
            recording && asked -> Does.KEEP
            recording -> { askedAt = now; Does.ASK }
            saving -> Does.WAIT
            else -> Does.START
        }
    }
    companion object { const val ASK_MS = 2500L; private const val NEVER = -1L }
}

/** Beats left as a performer counts them: 4 · 3 · 2 · 1, each shown for its whole beat. */
fun beatsLeft(ticks: Double): Int = ceil((ticks - 1e-6) / PPQN).toInt().coerceAtLeast(0)

/** The wait in words: "3 BARS" from afar, then the beats. */
fun waitWords(ticks: Double): String {
    val b = beatsLeft(ticks)
    return when { b <= 0 -> "NOW"; b > 8 -> "${(b + 3) / 4} BARS"; b == 1 -> "1 BEAT"; else -> "$b BEATS" }
}

/** The mutes and solos you've asked for (bitmasks), which may still be waiting for their line. */
data class MixWant(val mutes: Int, val solos: Int) {
    fun toggleMute(t: Int) = copy(mutes = mutes xor (1 shl t))
    fun toggleSolo(t: Int) = copy(solos = solos xor (1 shl t))
    fun audible(t: Int): Boolean = mutes and (1 shl t) == 0 && (solos == 0 || solos and (1 shl t) != 0)
}

/** DROP's cut: every track except the ones that play through it. */
fun dropCut(keep: Int): Int = keep.inv() and ((1 shl TRACK_COUNT) - 1)

/** ROLL from the trigger: the further you pull, the shorter it repeats (0 = off). */
fun rollFromTrigger(v: Float): Int = when { v < 0.08f -> 0; v < 0.35f -> PPQN; v < 0.65f -> PPQN / 2; v < 0.9f -> PPQN / 4; else -> PPQN / 8 }
fun rollLabel(ticks: Int): String = when (ticks) { PPQN -> "1/4"; PPQN / 2 -> "1/8"; PPQN / 4 -> "1/16"; PPQN / 8 -> "1/32"; else -> "" }

/**
 * Going from one stored mix to another over time. Levels move in loudness, not in dB, so a track that comes in
 * is heard from the start and one that leaves is really gone at the end; a silent track counts as level zero.
 */
class Morph(private val from: LiveMixDto, val to: LiveMixDto, val start: Double, val end: Double) {
    private fun amp(m: LiveMixDto, t: Int): Double {
        if (!MixWant(m.mutes, m.solos).audible(t)) return 0.0
        val db = m.volDb.getOrElse(t) { 0f }
        return if (db <= -60f) 0.0 else 10.0.pow(db / 20.0)
    }
    fun progress(tick: Double): Float = if (end <= start) 1f else ((tick - start) / (end - start)).toFloat().coerceIn(0f, 1f)
    /** Heard at any point on the way: these have to be open for the move. */
    val open: Int get() { var m = 0; for (t in 0 until TRACK_COUNT) if (amp(from, t) > 0.0 || amp(to, t) > 0.0) m = m or (1 shl t); return m }
    fun volDb(t: Int, p: Float): Float {
        val a = amp(from, t) + (amp(to, t) - amp(from, t)) * p
        return if (a <= 0.001) -60f else (20.0 * log10(a)).toFloat().coerceIn(-60f, 6f)
    }
    fun pan(t: Int, p: Float): Float { val a = from.pan.getOrElse(t) { 0f }; return a + (to.pan.getOrElse(t) { 0f } - a) * p }
    fun fx(list: (LiveMixDto) -> List<Float>, id: Int, p: Float): Float { val a = list(from).getOrElse(id) { 0.5f }; return a + (list(to).getOrElse(id) { 0.5f } - a) * p }
}

/** The pads and tracks as one field of 4 × 6 cells: patterns 0–15 on top, tracks 16–23 under them. */
object LiveCursor {
    const val CELLS = 24
    fun move(c: Int, dx: Int, dy: Int): Int {
        val col = (c % 4 + dx + 4) % 4
        val row = (c / 4 + dy + 6) % 6
        return row * 4 + col
    }
    /** L1: from the patterns to the tracks and back, staying in the column. */
    fun hop(c: Int): Int = if (c < 16) 16 + c % 4 else c % 4
}
