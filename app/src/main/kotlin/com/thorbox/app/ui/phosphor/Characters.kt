// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui.phosphor

import com.thorbox.model.SynthCategory
import com.thorbox.model.TrackKind
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.sin

/**
 * The instrument characters (docs/PHOSPHOR.md, "Instrument characters"): every instrument is a character
 * on a 20 × 16 dot grid. The rat plays the SAMPLER, Cool Cat the SYNTH (Pollo Asada when it's FM, Velvet Capy on KEYS), Big
 * Dawg the DRUMS; THE GOAT holds the MASTER and BLIP empty tracks. Each moves with its own track on the beat, wears an accessory that names
 * the track's current sound, and shows the track's state (muted, soloed, clipping) with its eyes.
 *
 * Pure data and maths (no Android), so the poses are unit-tested on the JVM.
 */
enum class Character(val mask: Array<String>, val eyes: Array<IntArray>, val instrument: String) {
    // the rat: round ears (one torn), beady eyes, a pointed snout with buck teeth, whiskers.
    RAT(arrayOf(
        "..###...........##..", ".#:::#........##::#.", "#:+++:#......#:+++:#", "#:+++:########:+++:#",
        "#:++:#::::::::#:++:#", ".#::#::::::::::#::#.", "..##:.#.::::.#.:##..", "...#::::::::::::#...",
        "...#::::::::::::#...", "....#::::::::::#....", "##...#::::::::#...##", "..##..#:####:#..##..",
        "#.....##:##:##.....#", ".###....####....###.", ".........++.........", "....................",
    ), arrayOf(intArrayOf(6, 6), intArrayOf(13, 6)), "sampler"),
    CAT(arrayOf(
        "..#..............#..", "..##............##..", "..#:#..........#:#..", "..#::#........#::#..",
        "..#:::########:::#..", ".#................#.", ".#..####....####..#.", ".#.#++++####++++#.#.",
        ".#.#::::#..#::::#.#.", ".#..####....####..#.", ".#................#.", ".#.......##.......#.",
        "::#.....#..#.....#::", "...#............#...", "....##........##....", "......########......",
    ), arrayOf(intArrayOf(4, 7), intArrayOf(5, 7), intArrayOf(6, 7), intArrayOf(7, 7),
        intArrayOf(12, 7), intArrayOf(13, 7), intArrayOf(14, 7), intArrayOf(15, 7)), "analog synth"),
    // Big Dawg: a bulldog in a flat-brim cap, brows down, heavy jowls, an underbite with one gold fang
    // and a gold chain ('$' = full, in the accent colour).
    DOG(arrayOf(
        "....############....", "...#++++++++++++#...", "..#++++++++++++++#..", "####################",
        "#+#::::::::::::::#+#", ".##:###::::::###:##.", "..#::.##::::##.::#..", "..#::##.::::.##::#..",
        "..#:::.######.:::#..", "..#:..########..:#..", "..#.++.:####:.++.#..", "..#.++++....++++.#..",
        "..#.+#++++++++$+.#..", "...#.#+......+$.#...", ".....$:$:$$:$:$.....", "..#::::::::::::::#..",
    ), arrayOf(intArrayOf(5, 7), intArrayOf(6, 7), intArrayOf(13, 7), intArrayOf(14, 7)), "drums"),
    // Pollo Asada, the FM synth (a synth track in FM mode): a rooster facing right, plumed tail, comb, beak
    // and wattle, his wing in shading. The small form of his big stage drawing (PolloStage), in the same
    // dots as the others.
    ROOSTER(arrayOf(
        "..............#.#...", "...##........#+#+#..", "..#++#......######..", ".#+##+#....#::::::#.",
        ".#+#.#+#...#:#:::###", ".#+#..#+#..#::::::#.", "..#+#..#+#.#:::::#+.", "...#+#..#+##:::::#+.",
        "...#+#####:::::::#..", "....#::::::::::::#..", "....#::++++++::::#..", ".....#::++++++::#...",
        "......#::::::::#....", ".......########.....", ".........#...#......", "........##..##......",
    ), arrayOf(intArrayOf(13, 4)), "fm synth"),
    // THE GOAT holds the MASTER: horns swept out, ears to the sides, a long face with a goat's slit pupils, a
    // beard. Head-bangs on every beat; his eyes go red when the mix clips.
    GOAT(arrayOf(
        "##................##", "#+#..............#+#", ".#+#............#+#.", "..#+#..........#+#..",
        "...#+##########+#...", "####:#::::::::#:####", "#++#.#::::::::#.#++#", ".###.#:##::##:#.###.",
        ".....#::::::::#.....", ".....#::::::::#.....", "......#::::::#......", "......#:#::#:#......",
        ".......#::::#.......", "........####........", ".........++.........", ".........##.........",
    ), arrayOf(intArrayOf(7, 7), intArrayOf(8, 7), intArrayOf(11, 7), intArrayOf(12, 7)), "master"),
    // Velvet Capy, the KEYS synth (a synth track on the KEYS engine): a capybara in profile, loaf-shaped and
    // unbothered, a beret on his square head. Sways on the swung off-beat and nods on 2 and 4.
    CAPYBARA(arrayOf(
        "...........#####....", "..........#+++++##..", ".........##########.", ".......##::::::::#..",
        "......#+#::::##:::#.", "......##:::::##::::#", "...####:::::::::::+#", "..#:::::::::::::::+#",
        ".#:::::::::::::####.", ".#:::::::::#####....", "#::::::::::::#......", "#::::::::::::#......",
        "#::::::::::::#......", "#:::::::::::::#.....", ".#:#::::::#:::#.....", ".###.......###......",
    ), arrayOf(intArrayOf(13, 4), intArrayOf(14, 4), intArrayOf(13, 5), intArrayOf(14, 5)), "keys synth"),
    BLIP(arrayOf(
        "....#..........#....", ".....#........#.....", "......########......", "....##::::::::##....",
        "...#::::::::::::#...", "..#::::::::::::::#..", "..#:::##::::##:::#..", "..#:::##::::##:::#..",
        "..#::::::::::::::#..", "..#:::::####:::::#..", "..#::::::::::::::#..", "...#::::::::::::#...",
        "....##::::::::##....", "......########......", "....................", "....................",
    ), arrayOf(intArrayOf(6, 6), intArrayOf(7, 6), intArrayOf(6, 7), intArrayOf(7, 7),
        intArrayOf(12, 6), intArrayOf(13, 6), intArrayOf(12, 7), intArrayOf(13, 7)), "no instrument");

    val displayName get() = when (this) { RAT -> "the rat"; CAT -> "cool cat"; DOG -> "big dawg"; ROOSTER -> "pollo asada"; GOAT -> "the goat"; CAPYBARA -> "velvet capy"; BLIP -> "blip" }

    companion object {
        const val W = 20
        const val H = 16
        fun of(kind: TrackKind) = when (kind) {
            TrackKind.SAMPLER -> RAT; TrackKind.SYNTH -> CAT; TrackKind.DRUMS -> DOG; TrackKind.EMPTY -> BLIP
        }
        /** Outline full, shading half, fill faint: at 8 px a dot, fills brighter than this turn a face to mush. */
        fun level(c: Char) = when (c) { '#', '$' -> 1f; '+' -> 0.5f; ':' -> 0.16f; else -> 0f }
        /** The colour slot a mask cell lights in: '$' (gold) the accent, the rest phosphor. */
        fun slot(c: Char) = if (c == '$') 1 else 0
    }
}

private fun cells(vararg xy: Int): Array<IntArray> = Array(xy.size / 2) { intArrayOf(xy[2 * it], xy[2 * it + 1]) }

/** What a character wears: the track's current sound. [KIT] carries a per-kit badge on Big Dawg's cap. */
enum class Accessory(val cells: Array<IntArray>) {
    NONE(arrayOf()),
    BASS(cells(0, 6, 0, 7, 0, 8, 0, 9, 19, 6, 19, 7, 19, 8, 19, 9, 1, 5, 18, 5)),
    PAD(cells(0, 1, 1, 0, 19, 1, 18, 0, 9, 0, 10, 0)),
    LEAD(cells(5, 7, 17, 5, 18, 4, 19, 3)),
    PLUCK(cells(0, 12, 1, 12, 18, 12, 19, 12, 0, 11, 19, 11)),
    SUB808(cells(8, 13, 9, 13, 10, 13, 11, 13, 9, 14, 10, 14)),
    WEIRD(cells(9, 5, 10, 5, 9, 4, 10, 4)),
    MIC(cells(17, 10, 18, 10, 17, 11, 18, 11, 17, 12, 17, 13)),
    LOOP(cells(0, 5, 1, 5, 18, 5, 19, 5, 0, 8, 19, 8)),
    CRATE(cells(0, 14, 1, 14, 2, 14, 17, 14, 18, 14, 19, 14, 0, 15, 19, 15)),
    KIT(arrayOf());

    companion object {
        fun of(c: SynthCategory?) = when (c) {
            SynthCategory.BASS -> BASS; SynthCategory.PAD -> PAD; SynthCategory.LEAD -> LEAD; SynthCategory.PLUCK -> PLUCK
            SynthCategory.SUB808 -> SUB808; SynthCategory.WEIRD -> WEIRD; SynthCategory.KEYS, SynthCategory.FM, SynthCategory.ELECTRIC, null -> NONE
        }
        /** A 4 × 2 badge on the cap front, different for each kit index; -1 (an edited kit) = an outline. */
        fun kitBadge(index: Int): Array<IntArray> =
            if (index < 0) arrayOf(intArrayOf(8, 1), intArrayOf(11, 1), intArrayOf(8, 2), intArrayOf(11, 2))
            else (0 until 8).filter { b -> (((index + 1) * 37) shr b) and 1 == 1 }.map { b -> intArrayOf(8 + b % 4, 1 + b / 4) }.toTypedArray()
    }
}

/** How the eyes read: the track's state. */
enum class Eyes { NORMAL, CLOSED, ACCENT, RECORD, DIM }

/** One frame of a character's motion: a whole-sprite offset in dots (fractional = anti-aliased) + small part changes. */
class Pose {
    var dx = 0f; var dy = 0f; var k = 1f
    var blink = false; var whisk = false; var glint = -1; var stick = 0; var antenna = 0f
    fun reset() { dx = 0f; dy = 0f; k = 1f; blink = false; whisk = false; glint = -1; stick = 0; antenna = 0f }
}

object Moves {
    /** Quick down, slow back up. */
    fun nod(b: Float) = if (b < 0.12f) b / 0.12f else (1f - (b - 0.12f) / 0.5f).coerceAtLeast(0f).let { it * it }
    /**
     * Whole-dot moves: a sprite this small smears when split between dots, so a move is a jump of one
     * dot and the phosphor decay of the dots it left is what makes it read as motion.
     */
    fun step(v: Float, at: Float = 0.3f) = if (v > at) 1f else 0f
    /** A kick's hit and decay. */
    fun thump(b: Float) = exp(-b * 7f)

    /**
     * The character's pose at [beats] (transport position in beats). [live]: the track is playing and
     * sounding; otherwise it idles (breathes, blinks now and then, on its own [seed] so a row of them
     * never blinks together).
     */
    fun pose(out: Pose, ch: Character, beats: Double, live: Boolean, timeSec: Float, seed: Float) {
        out.reset()
        if (!live) {
            out.k = 0.86f + 0.14f * sin(timeSec * PI.toFloat() * 0.5f + seed)
            out.blink = ((timeSec + seed * 1.7f) % 5.3f) < 0.13f
            if (ch == Character.BLIP) out.antenna = 0f
            return
        }
        val n = floor(beats).toInt()
        val b = (beats - n).toFloat()
        val bar = ((n % 4) + 4) % 4
        when (ch) {
            Character.RAT -> { out.dy = step(nod(b)); out.whisk = b > 0.5f && b < 0.68f }        // nods; whiskers twitch off-beat
            Character.CAT -> {                                                                  // sways over two beats, glint travels the bar
                out.dx = Math.round(sin(PI.toFloat() * ((((n % 2) + 2) % 2) + b)) * 1.2f).toFloat().coerceIn(-1f, 1f)
                out.glint = (((bar + b) / 4f) * 10f).toInt().coerceIn(0, 9)
            }
            Character.DOG -> {                                                                  // drops on the kick, flicks a stick on the snare
                out.dy = if (bar % 2 == 0) step(thump(b), 0.4f) else 0f
                out.stick = if (bar % 2 == 1 && b < 0.22f) (if (bar == 1) 1 else 2) else 0
            }
            Character.ROOSTER -> {                                                              // bobs on the beat, pecks forward on the off-beat
                out.dy = step(nod(b))
                out.dx = if (b > 0.5f && b < 0.68f) 1f else 0f
            }
            Character.GOAT -> out.dy = step(thump(b), 0.4f)                                      // head-bangs on every beat
            Character.CAPYBARA -> {                                                             // leans into the swung "and", nods on the backbeat
                out.dx = if (b >= 0.66f && b < 0.92f) 1f else 0f
                out.dy = if (bar % 2 == 1) step(nod(b)) else 0f
            }
            Character.BLIP -> { out.antenna = step(nod(b)); out.k = 0.9f + 0.1f * sin(timeSec * 2f) }
        }
    }

    // the twitch: a second pair of whiskers flicks up
    private val ratWhiskers = arrayOf(intArrayOf(0, 8), intArrayOf(1, 8), intArrayOf(2, 9), intArrayOf(3, 9),
        intArrayOf(19, 8), intArrayOf(18, 8), intArrayOf(17, 9), intArrayOf(16, 9))
    private val catGlint = arrayOf(intArrayOf(4, 7), intArrayOf(5, 7), intArrayOf(6, 7), intArrayOf(7, 7), intArrayOf(8, 7),
        intArrayOf(11, 7), intArrayOf(12, 7), intArrayOf(13, 7), intArrayOf(14, 7), intArrayOf(15, 7))
    private val dogSticks = arrayOf(arrayOf(intArrayOf(0, 13), intArrayOf(1, 14), intArrayOf(2, 15)), arrayOf(intArrayOf(19, 13), intArrayOf(18, 14), intArrayOf(17, 15)))

    /**
     * Write the character into [f] (20 × 16 cells) in [pose], scaled by [k]. [badge]: Big Dawg's kit
     * badge cells. Positions between dots are split between neighbours, so a half-dot nod glides.
     */
    fun paint(f: DotField, ch: Character, acc: Accessory, badge: Array<IntArray>?, pose: Pose, eyes: Eyes, k: Float) {
        val kk = k * pose.k
        val sticks = if (ch == Character.DOG && pose.stick > 0) dogSticks[pose.stick - 1] else null
        fun place(x: Int, y: Int, v: Float, slot: Int = 0) {
            val yy = y + if (ch == Character.BLIP && y <= 1) pose.antenna else 0f
            if (pose.dx == 0f && pose.dy == 0f && yy == y.toFloat()) f.lift(x, y, v, slot)
            else f.splat(x + pose.dx, yy + pose.dy, v, slot)
        }
        val eyeCells = ch.eyes
        fun isEye(x: Int, y: Int) = eyeCells.any { it[0] == x && it[1] == y }
        fun isStick(x: Int, y: Int) = sticks?.any { it[0] == x && it[1] == y } == true
        for (y in 0 until Character.H) {
            val row = ch.mask[y]
            for (x in 0 until Character.W) {
                val a = Character.level(row[x]); if (a == 0f) continue
                if (isStick(x, y)) continue
                if (isEye(x, y) && eyes != Eyes.NORMAL) continue
                place(x, y, a * kk, Character.slot(row[x]))
            }
        }
        for (c in acc.cells) place(c[0], c[1], maxOf(kk, 0.5f))
        badge?.forEach { place(it[0], it[1], maxOf(kk, 0.5f)) }
        if (pose.whisk) for (c in ratWhiskers) place(c[0], c[1], 0.8f * kk)
        if (pose.glint in catGlint.indices) { val c = catGlint[pose.glint]; place(c[0], c[1], 1f) }
        sticks?.forEach { place(it[0], it[1] - 2, kk) }
        val eyeSlot = when (eyes) { Eyes.ACCENT -> 1; Eyes.RECORD -> 2; else -> 0 }
        if (!pose.blink) when (eyes) {
            Eyes.CLOSED -> Unit
            Eyes.DIM -> for (c in eyeCells) place(c[0], c[1], 0.45f)
            Eyes.NORMAL -> Unit                                                       // drawn with the mask
            else -> for (c in eyeCells) place(c[0], c[1], 1f, eyeSlot)
        } else if (eyes == Eyes.NORMAL) for (c in eyeCells) f.target[(c[1].coerceIn(0, Character.H - 1)) * f.cols + c[0]] = 0f
    }
}
