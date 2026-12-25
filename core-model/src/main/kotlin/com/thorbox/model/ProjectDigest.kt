// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.model

import kotlin.math.roundToInt

/** What a project's card shows, worked out from the project: key, tracks, length and a small picture of its beat. */
object ProjectDigest {
    const val VERSION = 2
    /** The picture is this many 16ths wide: two bars. */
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

    /**
     * The first two bars, a 16th per step, of the pattern in front of you (or the first one with notes). A row per track
     * that plays in them; the first drum track gets three (kicks, snares and claps, the rest), or its hats would hide its beat.
     */
    fun beat(p: ProjectFile): List<BeatRow> {
        val c = (listOf(p.currentPattern) + p.patterns.indices).map { clips(p, it) }.firstOrNull { cs -> cs.any { it.notes.isNotEmpty() } } ?: return emptyList()
        val drums = p.tracks.indexOfFirst { it.kind == TrackKind.DRUMS }
        return c.take(TRACK_COUNT).flatMapIndexed { t, clip ->
            val kind = p.tracks.getOrNull(t)?.kind ?: TrackKind.EMPTY
            when {
                kind == TrackKind.EMPTY -> emptyList()
                t == drums -> listOf(clip.notes.filter { it.note in KICKS }, clip.notes.filter { it.note in SNARES }, clip.notes.filter { it.note !in KICKS && it.note !in SNARES })
                else -> listOf(clip.notes)
            }.mapNotNull { row(kind, it, clip.lengthTicks) }
        }
    }

    private fun row(kind: TrackKind, notes: List<NoteEvent>, length: Int): BeatRow? {
        val cells = IntArray(COLS)
        val len = length.coerceAtLeast(PPQN / 4)
        for (n in notes) {
            var at = n.tick
            while (at in 0 until COLS * STEP) {                               // a one-bar pattern goes round again
                cells[at / STEP] = maxOf(cells[at / STEP], (n.velocity * 9f).roundToInt().coerceIn(1, 9))
                at += len
            }
        }
        return if (cells.all { it == 0 }) null else BeatRow(kind.name, cells.joinToString(""))
    }
    private const val STEP = PPQN / 4
    // the 16-pad kit layout (DefaultKit): KICK, KICK 2; SNARE, CLAP, RIM, SNARE 2
    private val KICKS = setOf(0, 8)
    private val SNARES = setOf(1, 2, 6, 9)
}
