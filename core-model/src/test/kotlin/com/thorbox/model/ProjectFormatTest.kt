// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Format 2: checksum, newer files, fields this app doesn't know, and every field there is going out and back. */
class ProjectFormatTest {
    private fun ok(text: String) = assertIs<ProjectRead.Ok>(ProjectCodec.read(text))
    private val demo = DemoSong.project()

    /** Nothing left at its default: a field that isn't saved and restored fails here. */
    private fun full(): ProjectFile {
        val pad = PadDto(pitch = -5, fine = 12, mode = "LOOP", gainDb = -3f, warp = true, pan = 0.4f, attackMs = 12f, decayMs = 300f, releaseMs = 90f, cutoff = 0.7f,
            reso = 0.3f, reverse = true, muteGroup = 3, muteA = 1, muteB = 2, poly = true, velSens = 0.5f,
            loopStart = 0.2f, loopEnd = 0.8f, loopXfade = 0.5f, loopDir = "PINGPONG", latch = true, loopTail = true, formant = 3f, speed = 0.75f)
        val sampler = SamplerDto(file = "t1-break.wav", sampleName = "break", regions = listOf(0L, 900L), pads = List(16) { pad.copy(pitch = it) }, chopMode = "EQUAL",
            sensitivity = 0.3f, equalCount = 8, keyMatch = true, stretch = "FIT", fitBars = 4, chokeAll = false, transpose = 2, algo = "VOCAL", keysPad = 5,
            info = SampleInfoDto("Fs", "MAJOR", 0.9f, 92.5f, 0.8f), origin = 1, keyMatchByLock = true,
            shift = -3, detune = 12, speed = 1.25f, link = true, runOn = true)
        return demo.copy(name = "Everything", savedAt = 99, samplers = mapOf(0 to sampler), masterDb = -2f, lockedScale = true,
            fx = FxDto(listOf(2, 5), List(12) { it / 12f }, List(12) { 1f - it / 12f }, xyMode = true), keysDeck = KeysDeckDto(2, true), fxTargets = List(12) { it % 3 - 1 })
    }
    private fun ProjectFile.copy(name: String, savedAt: Long, samplers: Map<Int, SamplerDto>, masterDb: Float, lockedScale: Boolean, fx: FxDto, keysDeck: KeysDeckDto, fxTargets: List<Int>) =
        copy(name = name, savedAt = savedAt, samplers = samplers, masterDb = masterDb, scale = scale.copy(lockAll = lockedScale), fx = fx, keysDeck = keysDeck, fxTargets = fxTargets)

    @Test fun everythingComesBack() {
        val p = full()
        val r = ok(ProjectCodec.encodeFile(p))
        assertEquals(p.copy(version = ProjectCodec.FORMAT), r.project)
        assertTrue(r.sealed); assertNull(r.carry)
        // and an app from before the checksum still reads it
        assertEquals(p.copy(version = ProjectCodec.FORMAT), ProjectCodec.decode(ProjectCodec.encodeFile(p)))
    }

    @Test fun oneWrongLetterIsNoticed() {
        val t = ProjectCodec.encodeFile(full())
        assertTrue(ProjectCodec.intact(t))
        val harmed = t.replaceFirst("\"Everything\"", "\"Everythinh\"")
        assertFalse(ProjectCodec.intact(harmed))
        assertEquals("Everythinh", assertIs<ProjectRead.Damaged>(ProjectCodec.read(harmed)).project?.name)      // still readable, for want of better
    }

    @Test fun cutShortAnywhereIsDamagedNeverACrash() {
        val t = ProjectCodec.encodeFile(full())
        for (n in 0 until t.length step 997) assertIs<ProjectRead.Damaged>(ProjectCodec.read(t.substring(0, n)), "cut at $n")
        for (junk in listOf("", "null", "[]", "{", "\u0000\u0000\u0000", "PK\u0003\u0004")) assertIs<ProjectRead.Damaged>(ProjectCodec.read(junk))
    }

    @Test fun aNewerFileSaysSo() {
        assertEquals(9, assertIs<ProjectRead.Newer>(ProjectCodec.read("""{"version":9,"minReader":9,"name":"Future"}""")).format)
        // an instrument this app has never heard of
        assertIs<ProjectRead.Newer>(ProjectCodec.read("""{"version":9,"tracks":[{"kind":"THEREMIN","name":"T"}]}"""))
        assertIs<ProjectRead.Damaged>(ProjectCodec.read("""{"version":1,"tracks":[{"kind":"THEREMIN","name":"T"}]}"""))
        // newer, but nothing this app can't skip
        assertEquals("Soon", ok("""{"version":3,"name":"Soon"}""").project.name)
    }

    @Test fun fieldsFromANewerAppSurviveASave() {
        val note = """{"tick":0,"lengthTicks":10,"note":1,"velocity":0.5,"bow":0.7}"""
        val r = ok("""{"version":3,"name":"Soon","lights":{"on":true},"transport":{"bpm":99,"groove2":"x"},
            "tracks":[{"kind":"SYNTH","name":"A","colour":7},{"kind":"DRUMS","name":"B"}],
            "synths":{"0":{"name":"P","warp9":1},"4":{"name":"Gone","warp9":2}},
            "clips":[{"id":"t0","name":"T","color":0,"notes":[$note]}]}""")
        val p = r.project.copy(name = "Edited", transport = r.project.transport.copy(bpm = 80f), synths = r.project.synths - 4)
        val t = ProjectCodec.encodeFile(p, assertNotNull(r.carry))
        assertTrue(ProjectCodec.intact(t))
        for (kept in listOf("\"lights\"", "\"groove2\"", "\"colour\"", "\"warp9\": 1", "\"bow\"")) assertTrue(kept in t, "$kept was dropped")
        assertFalse("\"warp9\": 2" in t)                                     // that synth was deleted
        val back = ok(t)
        assertEquals("Edited" to 80f, back.project.name to back.project.transport.bpm)
        assertEquals(3, back.project.version)                               // it stays the newer app's file
        assertNotNull(back.carry)
        // a note that moved doesn't take another's extras
        val moved = p.copy(clips = p.clips.map { c -> c.copy(notes = c.notes.map { it.copy(tick = 5) }) })
        assertFalse("\"bow\"" in ProjectCodec.encodeFile(moved, r.carry))
    }

    @Test fun theRetiredVoiceIsLeftBehind() {
        val vox = """"vox":{"level":1.0,"vowel":0.5}"""
        val old = ok("""{"version":2,"name":"Choir","synths":{"0":{"name":"P","cutoffHz":900.0,$vox}}}""")
        assertNull(old.carry, "an older app's field, not a newer one's"); assertEquals(900f, old.project.synths[0]?.cutoffHz)
        // with something that is a newer app's beside it, only that is written back
        val both = ok("""{"version":3,"synths":{"0":{"name":"P","warp9":1,$vox}}}""")
        val t = ProjectCodec.encodeFile(both.project, assertNotNull(both.carry))
        assertTrue("\"warp9\"" in t); assertFalse("\"vox\"" in t)
    }

    @Test fun theCardSaysWhatsInside() {
        val m = ProjectDigest.meta("id", demo)
        assertEquals(DemoSong.NAME, m.name); assertEquals(8, m.kinds.size); assertEquals(4, m.bars)
        assertEquals(4 * 4 * 60f / 90f, m.seconds, 0.01f)
        assertEquals("C minor", m.key)
        assertTrue(m.beat.isNotEmpty() && m.beat.all { it.cells.length == ProjectDigest.COLS && it.cells.all(Char::isDigit) && it.cells.any { c -> c != '0' } })
        assertEquals(m, ProjectCodec.decodeMeta(ProjectCodec.encodeMeta(m)))
        // a song counts its repeats
        val song = demo.copy(patterns = listOf(PatternSlot(clips = demo.clips)), song = listOf(SongStep(0, 3)))
        assertEquals(12, ProjectDigest.bars(song))
        assertEquals(0, ProjectDigest.beat(ProjectFile()).size)
    }

    @Test fun cleaningLeavesOurOwnProjectsAlone() {
        assertEquals(demo, ProjectClean.clean(demo))
        assertEquals(full(), ProjectClean.clean(full()))
    }

    @Test fun cleaningTamesAHostileProject() {
        val clip = Clip(ClipId("t0"), "T", 0, lengthTicks = Int.MAX_VALUE, notes = listOf(NoteEvent(-5, 1, 1, 1f), NoteEvent(0, 1, 999, 1f), NoteEvent(0, -4, 1, 50f, ratchet = 1_000_000)))
        val c = ProjectClean.clean(ProjectFile(name = "a\nb\u0007" + "x".repeat(500), clips = List(99) { clip }, song = listOf(SongStep(77), SongStep(1, 9999)), currentPattern = 400,
            samplers = mapOf(0 to SamplerDto(file = "../../shared_prefs/ui.xml"), 55 to SamplerDto(file = "a.wav"))))
        assertEquals(TRACK_COUNT, c.clips.size); assertTrue(c.name.length <= 40 && c.name.none { it.isISOControl() })
        assertEquals(1, c.clips[0].notes.size); assertEquals(4, c.clips[0].notes[0].ratchet); assertEquals(1f, c.clips[0].notes[0].velocity)
        assertEquals(listOf(SongStep(1, 16)), c.song); assertEquals(15, c.currentPattern)
        assertEquals(setOf(0), c.samplers.keys); assertNull(c.samplers[0]?.file)
    }

    @Test fun templatesUseSoundsThatExist() {
        for (t in ProjectTemplates.all) {
            val p = ProjectTemplates.project(t, "x")
            assertEquals(t.synths.map { it.second }, p.synths.toSortedMap().values.map { it.name })
            assertTrue(p.synths.keys.all { p.tracks[it].kind == TrackKind.SYNTH }); assertEquals(DRUM_SLOTS, p.kits[2]?.voices?.size)
            assertTrue(TrackKind.SAMPLER in p.tracks.map { it.kind })
        }
    }
}
