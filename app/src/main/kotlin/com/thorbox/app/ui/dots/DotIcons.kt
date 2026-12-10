// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui.dots

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color

/**
 * The 11 × 11 dot icons (DESIGN.md, "Icons"): one per screen plus the chrome's own. '#' is lit, '+' half
 * lit, '.' an unlit dot. The eight screen icons are the locked set from the DOTTED OUT mockups; SET, FX,
 * HELP, PLAY and STOP were drawn with the shared controls (locked on the same canvas).
 */
enum class DotGlyph(vararg rows: String) {
    SAMPLE("...........", "....#......", "....#...#..", "..#.#.#.#..", "..#.#.#.#.#", "#.#.#.#.#.#", "..#.#.#.#.#", "..#.#.#.#..", "....#...#..", "....#......", "..........."),
    SYNTH("...........", "...........", "..###......", ".#...#.....", "#.....#....", "#.....#...#", ".......#..#", "........##.", "...........", "...........", "..........."),
    DRUMS("...........", "..#######..", ".#.......#.", "#..#####..#", "#.#.....#.#", "#.#..#..#.#", "#.#.....#.#", "#..#####..#", ".#.......#.", "..#######..", "..........."),
    STEPS("...........", "##.##.##.##", "##.##.##.##", "...........", "##.++.##.++", "##.++.##.++", "...........", "++.##.++.##", "++.##.++.##", "...........", "..........."),
    SONG("...........", "####.###...", "####.###...", "...........", "..######.##", "..######.##", "...........", "##..####...", "##..####...", "...........", "..........."),
    MIXER("..#....#...", "..#....#..#", "..#...###.#", "..#....#..#", ".###...#..#", "..#....#.##", "..#....#..#", "..#....#..#", "..#....#..#", "..#....#..#", "..........."),
    DUCK("...........", "#.........#", "#........#.", "#.......#..", ".#.....#...", "..#...#....", "...#.#.....", "....#......", "...........", "...........", "..........."),
    VISUAL("...........", "...........", "...........", "....###....", "..##...##..", "##.......##", "...........", "#.#.#.#.#.#", ".#.#.#.#.#.", "#.#.#.#.#.#", "..........."),
    SET("...........", "...#.#.#...", "..#######..", ".##.....##.", "..#.....#..", ".##..#..##.", "..#.....#..", ".##.....##.", "..#######..", "...#.#.#...", "..........."),
    FX(".....#.....", ".....#.....", ".#...#...#.", "..#.###.#..", "...#####...", "#####.#####", "...#####...", "..#.###.#..", ".#...#...#.", ".....#.....", ".....#....."),
    HELP("...........", "...#####...", "..##...##..", ".......##..", "......##...", ".....##....", ".....#.....", "...........", ".....#.....", "...........", "..........."),
    PLAY("...........", "..#........", "..###......", "..#####....", "..#######..", "..########.", "..#######..", "..#####....", "..###......", "..#........", "..........."),
    STOP("...........", "...........", "..#######..", "..#######..", "..#######..", "..#######..", "..#######..", "..#######..", "..#######..", "...........", "...........");

    /** 0 unlit, 0.45 half, 1 lit, row by row. */
    val cells: FloatArray = FloatArray(121).also { a ->
        for (r in 0 until 11) for (c in 0 until 11) a[r * 11 + c] = when (rows[r][c]) { '#' -> 1f; '+' -> 0.45f; else -> 0f }
    }
}

/** An icon drawn in [color]; its unlit dots show the grid faintly, so it reads as part of the dot field. */
@Composable
fun DotIcon(glyph: DotGlyph, color: Color, modifier: Modifier, glow: Boolean = false) {
    Canvas(modifier) {
        val pitch = minOf(size.width, size.height) / 11f
        val ox = (size.width - pitch * 11f) / 2f; val oy = (size.height - pitch * 11f) / 2f
        val r = pitch * 0.31f
        for (i in 0 until 121) {
            val v = glyph.cells[i]
            val ctr = Offset(ox + (i % 11 + 0.5f) * pitch, oy + (i / 11 + 0.5f) * pitch)
            if (v <= 0f) { drawCircle(Dot.Off, r * 0.8f, ctr); continue }
            if (glow) drawCircle(color.copy(alpha = 0.25f * v), r * 2.2f, ctr)
            drawCircle(color.copy(alpha = v), r, ctr)
        }
    }
}
