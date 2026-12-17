// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class DemoSongTest {
    private val p = DemoSong.project()

    @Test fun eightTracksEachPlaying() {
        assertEquals(TRACK_COUNT, p.tracks.size)
        assertTrue(p.tracks.none { it.kind == TrackKind.EMPTY }, "every slot is used")
        assertEquals(TRACK_COUNT, p.clips.size)
        p.clips.forEachIndexed { t, c -> assertTrue(c.notes.isNotEmpty(), "track ${t + 1} has notes") }
    }

    @Test fun notesFitTheirClips() {
        for (c in p.clips) for (e in c.notes) {
            assertTrue(e.tick >= 0 && e.tick + e.lengthTicks <= c.lengthTicks, "${c.name}: note at ${e.tick} runs past the loop")
            assertTrue(e.velocity in 0f..1f && e.note in 0..127)
        }
        for (t in p.tracks.indices) if (p.tracks[t].kind != TrackKind.SYNTH) assertTrue(p.clips[t].notes.all { it.note in 0..15 }, "pads 0..15 on ${p.tracks[t].name}")
    }

    @Test fun everySoundIsAFactoryPreset() {
        for (t in p.tracks.indices) when (p.tracks[t].kind) {
            TrackKind.SYNTH -> assertNotNull(p.synths[t], "synth patch on ${p.tracks[t].name}")
            TrackKind.DRUMS -> assertNotNull(p.kits[t], "kit on ${p.tracks[t].name}")
            TrackKind.SAMPLER -> assertTrue(p.samplers[t]?.file in setOf(DemoSong.BREAK_FILE, DemoSong.VOX_FILE), "sample on ${p.tracks[t].name}")
            TrackKind.EMPTY -> Unit
        }
        assertTrue(p.synths[3]!!.keys.on, "KEYS plays on the KEYS engine")
        assertEquals(DemoSong.VOX_FILE, p.samplers[p.tracks.indexOfFirst { it.name == "VOX" }]?.file, "the VOX track plays the VOX HYPE kit")
        assertTrue(p.duck!!.targets and (1 shl 4) != 0 && p.duck!!.source == 1, "the kick ducks the bass")
    }

    @Test fun survivesTheProjectFile() {
        val again = ProjectCodec.decode(ProjectCodec.encode(p))!!
        assertEquals(p.clips, again.clips); assertEquals(p.tracks, again.tracks)
    }
}
