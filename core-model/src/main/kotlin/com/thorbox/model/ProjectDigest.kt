// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.model

import kotlin.math.roundToInt

/** What a project's card shows, worked out from the project: key, tracks, length and a small picture of its beat. */
object ProjectDigest {
    const val VERSION = 2
    /** The picture is this many steps wide. */
    const val COLS = 32
    private const val BAR = PPQN * 4

    fun meta(id: String, p: ProjectFile): ProjectMeta {
        val bars = bars(p)
        val bpm = p.transport.bpm.coerceIn(20f, 400f)
        return ProjectMeta(id, p.name, p.savedAt, p.tracks.count { it.kind != TrackKind.EMPTY }, p.transport.bpm,
            v = VERSION, key = key(p), kinds = List(TRACK_COUNT) { (p.tracks.getOrNull(it)?.kind ?: TrackKind.EMPTY).name },
            bars = bars, seconds = bars * 4 * 60f / bpm, beat = beat(p))
    }

    private fun key(p: ProjectFile): String {
        val root = runCatching { PitchClass.valueOf(p.scale.root) }.getOrNull() ?: return ""
        val mode = runCatching { ScaleMode.valueOf(p.scale.mode) }.getOrNull() ?: return ""
        // following the sample: its key is the project's
        val s = p.samplers[p.focus.samplerTrack]?.info
        val sampleKey = if (p.scale.followSample) s?.keyRoot?.let { r -> runCatching { MusicalKey(PitchClass.valueOf(r), ScaleMode.valueOf(s.keyMode)) }.getOrNull() } else null
        return (sampleKey ?: MusicalKey(root, mode)).label().replace('_', ' ')
    }

    private fun clips(p: ProjectFile, i: Int): List<Clip> = if (i == p.currentPattern && p.clips.isNotEmpty()) p.clips else p.patterns.getOrNull(i)?.clips ?: emptyList()
    private fun barsOf(c: List<Clip>): Int = (((c.maxOfOrNull { it.lengthTicks } ?: BAR) + BAR - 1) / BAR).coerceAtLeast(1)

    /** Bars it plays once: the whole song, or the pattern in front of you. */
    fun bars(p: ProjectFile): Int =
        if (p.song.isNotEmpty()) p.song.sumOf { barsOf(clips(p, it.pattern)) * it.repeats.coerceIn(1, 16) } else barsOf(clips(p, p.currentPattern))

    /** A row per track with notes, [COLS] steps wide, of the pattern in front of you (or the first one with notes). */
    fun beat(p: ProjectFile): List<BeatRow> {
        val c = (listOf(p.currentPattern) + p.patterns.indices).map { clips(p, it) }.firstOrNull { cs -> cs.any { it.notes.isNotEmpty() } } ?: return emptyList()
        val span = (barsOf(c) * BAR).coerceAtMost(MAX_BARS * BAR)
        return c.take(TRACK_COUNT).mapIndexedNotNull { t, clip ->
            val kind = p.tracks.getOrNull(t)?.kind ?: TrackKind.EMPTY
            if (clip.notes.isEmpty() || kind == TrackKind.EMPTY) return@mapIndexedNotNull null
            val cells = IntArray(COLS)
            val len = clip.lengthTicks.coerceIn(PPQN / 4, span)
            for (n in clip.notes) {
                var at = n.tick
                while (at in 0 until span) {                              // a short pattern goes round again under a longer one
                    val col = (at.toLong() * COLS / span).toInt().coerceIn(0, COLS - 1)
                    cells[col] = maxOf(cells[col], (n.velocity * 9f).roundToInt().coerceIn(1, 9))
                    at += len
                }
            }
            BeatRow(kind.name, cells.joinToString(""))
        }
    }
    private const val MAX_BARS = 64
}
