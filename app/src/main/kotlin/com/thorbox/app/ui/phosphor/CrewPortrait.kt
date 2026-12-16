// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui.phosphor

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color

/** The same signal ink on the 20 × 16 mixer faces and the 40 × 32 picker illustrations.
 * Keep slots 1 and 2 independent for the mixer's solo and clip indicators. */
internal fun DotField.crewPalette(ch: Character) {
    colors[0] = Color(0xFFFFF0D1)
    colors[4] = when (ch) {
        Character.DOG -> Color(0xFFFF9914)
        Character.CAT -> Color(0xFF2FE7F8)
        Character.ROOSTER -> Color(0xFFFF5047)
        Character.RAT -> Color(0xFF45ED98)
        Character.CAPYBARA -> Color(0xFFFFCB43)
        Character.BLIP -> Color(0xFFD784FF)
        Character.GOAT -> Color(0xFFEBBA72)
    }
    colors[5] = Color(0xFFFF87AE)
    colors[6] = Color(0xFFACB5BF)
}

/** A rigid grid. Only the head and shoulders move, so the deck stays planted. */
@Composable
fun CrewPortrait(state: com.thorbox.app.AppState, ch: Character, moving: Boolean, modifier: Modifier, k: Float = 1f, track: Int = -1) {
    val art = CrewArt.byCharacter[ch]
    if (art == null) {
        CharacterArt(state, ch, Accessory.NONE, null, moving, k, modifier)
        return
    }
    val field = remember(ch) { DotField(40, 32, tauMs = 38f).apply { crewPalette(ch) } }
    val paints = remember { DotPaints(0.76f) }
    val pose = remember { Pose() }
    val clock = remember { FloatArray(1) }
    Canvas(modifier) {
        state.telemetry.frame.longValue
        val now = state.telemetry.timeSec
        val groove = state.groove
        val beats = if (groove.playing.value) groove.loopTick / com.thorbox.model.PPQN
            else now * groove.groove.value.bpm / 60.0
        val meter = track * 2
        val level = if (track < 0) 1f else maxOf(
            groove.meters.getOrElse(meter) { 0f }, groove.meters.getOrElse(meter + 1) { 0f }
        ).coerceIn(0f, 1f)
        Moves.pose(pose, ch, beats, moving && level > 0.003f, now, ch.ordinal * 1.37f + track * 0.63f)
        field.clear()
        art.paint(field, pose, k * (0.8f + level * 0.2f))
        field.step(((now - clock[0]) * 1000f).coerceIn(0f, 100f))
        clock[0] = now
        val pitch = minOf(size.width / 42f, size.height / 34f)
        field.draw(this, Offset((size.width - 40 * pitch) / 2, (size.height - 32 * pitch) / 2), pitch, paints)
    }
}

/** Artwork is stored row by row. w = warm white, g = grey, a = accent, p = pink. */
internal class CrewArt(val ch: Character, val rows: List<String>) {
    fun paint(field: DotField, pose: Pose, intensity: Float) {
        for (r in rows.indices) {
            val row = rows[r]
            for (c in row.indices) {
                val slot = when (row[c]) {
                    'w' -> 0
                    'a' -> 4
                    'p' -> 5
                    'g' -> 6
                    else -> continue
                }
                var x = c
                var y = r
                if (r < 19) {
                    x += pose.dx.toInt()
                    y += pose.dy.toInt()
                }
                when (ch) {
                    Character.RAT -> if (pose.whisk && r in 9..17 && c >= 34) y--
                    Character.BLIP -> if (r <= 4) x += pose.antenna.toInt()
                    Character.DOG -> if (r in 12..19 && ((c < 8 && pose.stick == 1) || (c > 31 && pose.stick == 2))) y--
                    Character.CAT -> if (r in 11..14 && pose.glint >= 0 && c == 15 + pose.glint) {
                        field.lift(x, y, intensity, 0)
                        continue
                    }
                    else -> Unit
                }
                field.lift(x, y, intensity * pose.k, slot)
            }
        }
    }

    companion object {
        val byCharacter: Map<Character, CrewArt> = listOf(
            CrewArt(Character.DOG, listOf(
                "........................................",
                ".................aaaaaa.................",
                "...............aa......aa...............",
                ".............aa..........aa.............",
                ".............a....aaaa....a.............",
                "............a.....aaaa.....a............",
                "......aaaaaaa..............a............",
                "....aaaaaaaaaaaaaaaaaaaaaaaaaaaaa.......",
                "............w..............w............",
                "..........ww.wwww......wwww.ww..........",
                "..........w.ww...w....w...ww.w..........",
                ".........w..ww.ww.w..w.ww.w.w.w.........",
                "..a......w.w.w....wwww....w.w.w......a..",
                "...a......w..w..wwg..gww..w..w......a...",
                "....a.........w.w..gg...ww.........a....",
                ".....a........ww..wwww..ww........a.....",
                ".....a......aa.w.w....w.w.aa......a.....",
                "......aw...a..a.ww....ww.a..a...wa......",
                ".......ww.a....a..wwww..a....a.waw......",
                "......wwawa.....a......a.....awaww......",
                "..aaa...wa.......aaaaaa.......aw...aaa..",
                "aaagaaa..a....................a..aaagaaa",
                "...g.............wwwwww.............g...",
                "...g.wwwwwwwww..w......w..wwwwwwwww.g...",
                "...g.wa.a.a.aw.w..aaaa..w.wa.a.a.aw.g...",
                "...g.wa.a.a.aww..a....a..wwa.a.a.aw.g...",
                "...g.wa.a.a.aww.a......a.wwa.a.a.aw.g...",
                "...g.wa.a.a.aww.a..aa..a.wwa.a.a.aw.g...",
                "...g.wwwwwwwwww.a..aa..a.wwwwwwwwww.g...",
                "...g..........w.a......a.w..........g...",
                "..g.g.........w..a....a..w.........g.g..",
                ".g...g............aaaa............g...g.",
            )),
            CrewArt(Character.CAT, listOf(
                "........................................",
                "...........w................w...........",
                "...........ww..............ww...........",
                "...........w.w...aaaaaa...w.w...........",
                "...........w..w.a......a.w..w...........",
                "...........w...a........a...w...........",
                "...........w.aaawa.a.a.a.aa.w...........",
                "...........waa.a.a.a.a.a.a.aw...........",
                "..........aaaaaaaaaaaaaaaaaaaa..........",
                "..........aaaaaaaaaaaaaaaaaaaa..........",
                "........................................",
                "...........waaaaaaaaaaaaaaaaw...........",
                "...........w.a..a..aa..a..a.w...........",
                "............w.aa..a..a..aa..w...........",
                "......ww....w..aaaa..aaaa..w....ww......",
                "........www.w......ww......w.www........",
                ".............w.....ww.....w.............",
                "......wwwww...ww.ww..ww.ww...wwwww......",
                "..........aaaa..w......w..aaaa..........",
                "........aaww..aa.wwwwww.aa..wwaa........",
                "......aaww......a......a......wwaa......",
                ".....a........a..aa..aa..a........a.....",
                ".....a.aaaa...a....aa....a...aaaa..a....",
                "....aaa....aa.a..w....w..a.aa....aaa....",
                "....a..wwww..aa..w....w..aa..wwww..aa...",
                "...a...ww.ww..a..w....w..a..ww.w.w..a...",
                "....a.w.w.w.w..............w.w.w.w.a....",
                "...aw.ww.www.ww.ww.www.ww.www.ww.w.wa...",
                "..a.w.ww.www.ww.ww.www.ww.www.ww.w.w.a..",
                ".a..wwwwwwwwwwwwwwwwwwwwwwwwwwwwwwww..a.",
                ".aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa.",
                ".aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa.",
            )),
            CrewArt(Character.ROOSTER, listOf(
                "..................aa....................",
                "............aa....a.aa..a...............",
                ".............aaaa.a...a.aa..............",
                ".............a...a.aaaa.aa..............",
                "..........aa..a.aaaaaa.a..a.............",
                ".........a..aaa.aa.aaa.a..a.............",
                "........aa...aaaaaaaaaaaaa..............",
                "..........aaaaaaaaaaaaaaaa..............",
                "................wwwwwwww................",
                "...............w..ww....................",
                "..............w.....wwwwww..............",
                ".............w..w....ww....a............",
                "............w...w........aa.aa..........",
                "............w.ww......waa.....aa........",
                "...........wwww......w.aaaaaaaaaa.......",
                "..........ww.w..w...w..a.aa.............",
                ".............w.ww..w..aaa..aa...........",
                "............www.w..w.aaaaa..............",
                "..........aawa..w...w.aaa.aaaa..........",
                "........aa....aa.ww.w..aaa....aa........",
                "......aa........a..ww..a........aa......",
                ".....a........a..aa..aa..a........a.....",
                ".....a.aaaa...a....aa....a...aaaa..a....",
                "....aaa....aa.a..w....w..a.aa....aaa....",
                "....a..wwww..aa..w....w..aa..wwww..aa...",
                "...a...ww.ww..a..w....w..a..ww.w.w..a...",
                "...aaawawawawaaaaaaaaaaaaaawawawawaaa...",
                "...a................................a...",
                "..a.ww.aa.ww.aa.ww.aa.ww.aa.ww.aa.ww.a..",
                ".a....................................a.",
                ".aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa.",
                ".aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa.",
            )),
            CrewArt(Character.RAT, listOf(
                "........................................",
                "........................................",
                ".............ggg........................",
                "...........ggg.ggg....g.................",
                "..........gg..p..gg.ggpgg...............",
                "...ppp....g.ppppp.g.gpppg...............",
                "..p...p..gg.ppppp.ggggpppg..............",
                ".p.....p.g.ppppppggwwpggg...............",
                ".p.....p.gg.ppp...gggwwwgg..............",
                ".p..p..p..g.ppp...g..wg.wwgg..........w.",
                "..pp...p..gg..p..gg...w...w.g.......ww..",
                ".......p...ggg.ggg....wwww.wwg....ww....",
                "......p......ggggg...........wgpp.......",
                ".....p..........g.gg...........pp..wwwww",
                "....p..........g....gggggg...gg.........",
                "...p...........g......ggggggww....w.....",
                "..p.........aaaag....g......ww.....ww...",
                ".p..........a...agg.g................ww.",
                ".p........aaaa...aag..a...aaaa..........",
                ".p......aa....aa...a.a..aa....aa........",
                ".p....aa........a...a..a........aa......",
                ".p...a........a..aa..aa..a........a.....",
                "..p..a.aaaa...a....aa....a...aaaa..a....",
                "...paaa....aa.a..w....w..a.aa....aaa....",
                "....p..wwww..aa..w....w..aa..wwww..aa...",
                "...a...ww.ww..a..w....w..a..ww.w.w..a...",
                "......w.w.w.w....g..g..g...w.w.w.w......",
                ".................g..g..g................",
                "..ww....aaa....wwg..g..gw....aaa....ww..",
                ".a.wwwww...wwwww.w..w..wwwwww...wwwww.a.",
                ".aaaaaaawwwaaaaaagaagaagaaaaawwwaaaaaaa.",
                ".aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa.",
            )),
            CrewArt(Character.CAPYBARA, listOf(
                "........................................",
                "..............aaaaaaa...................",
                "............aa.......a..................",
                "..........aa..........aa................",
                "..........a.............a...............",
                ".........aaaaaaaaaaaaaaaa...............",
                ".........a.a.a.a.a.a.a.aaa..............",
                ".........a.a.a.a.a.a.a.a.a..............",
                "........................................",
                "...........www.wwwwwwwww................",
                "...........w..w.........ww..............",
                "..........w....w..........www...........",
                "...........w..w..w...w...g...ww.........",
                "............w.....www...g...wwww........",
                "............w..........g....www.w.......",
                "............w..........g.....w..w.......",
                "...........w...........g.....w..w.......",
                "...........w...........g..wwww..w.......",
                "..........aaww.....w....ggaaaa.w........",
                "........aa....ww....wwwwwwwwwwwa........",
                "......aa........a......a........aa......",
                ".....a........a..aa..aa..a........a.....",
                ".....a.aaaa...a....aa....a...aaaa..a....",
                "....aaa....aa.a..w....w..a.aa....aaa....",
                "....a..wwww..aa..w....w..aa..wwww..aa...",
                "...a...ww.ww..a..w....w..a..ww.w.w..a...",
                "....a.w.w.w.w..............w.w.w.w.a....",
                "...aw.ww.www.ww.ww.www.ww.www.ww.w.wa...",
                "..a.w.ww.www.ww.ww.www.ww.www.ww.w.w.a..",
                ".a..wwwwwwwwwwwwwwwwwwwwwwwwwwwwwwww..a.",
                ".aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa.",
                ".aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa.",
            )),
            CrewArt(Character.BLIP, listOf(
                ".........................aa.............",
                ".........................aa.............",
                "........................aa..............",
                "......................aa................",
                "..................aaaa..................",
                "...................a....................",
                "..........wwwwwwwwwwwwwwwwwwww..........",
                ".........w....................w.........",
                "........w....w............w....w........",
                "......a.w.....ww........ww.....w.a......",
                "....a.a.w......www....www......w.a.a....",
                "....a.a.w......................w.a.a....",
                "....a.a.w....wwwaaaaaaaawww....w.a.a....",
                "....a.a.w...w...w......w...w...w.a.a....",
                "....a.a.w...w...w.aaaa.w...w...w.a.a....",
                "......a.w...w...w......w...w...w.a......",
                "........w....wwwaaaaaaaawww....w........",
                ".........w....................w.........",
                "..........wwwwwwwwwwwwwwwwwwww..........",
                "........aa....aa........aa....aa........",
                "......aa........a......a........aa......",
                ".....a........a..aa..aa..a........a.....",
                ".....a.aaaa...a....aa....a...aaaa..a....",
                "....aaa....aa.a..w....w..a.aa....aaa....",
                "....a..wwww..aa..w....w..aa..wwww..aa...",
                "...a...ww.ww..a..w....w..a..ww.w.w..a...",
                "...aaawawawawaaaagaagaagaaawawawawaaa...",
                "...a.............g..g..g............a...",
                "..a.ww.aa.ww.aa.wg.ag.wg.aa.ww.aa.ww.a..",
                ".a...............w..w..w..............a.",
                ".aaaaaaaaaaaaaaaagaagaagaaaaaaaaaaaaaaa.",
                ".aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa.",
            )),
        ).associateBy { it.ch }
    }
}
