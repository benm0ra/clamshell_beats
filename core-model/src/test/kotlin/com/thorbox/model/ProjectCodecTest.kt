// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProjectCodecTest {
    private fun sample() = ProjectFile(
        name = "Night Drive", savedAt = 1_795_000_000_000,
        transport = TransportDto(bpm = 87.5f, swing = 0.58f, swing16 = false, metronome = true),
        scale = ScaleDto("F_SHARP", "MAJOR", followSample = false, keyLock = false),
        masterDb = -2.5f,
        masterBus = MasterBusDto(eq = EqDto(hpHz = 28f), glue = GlueDto(on = true, ratio = 4f, scHpHz = 90f), limit = LimitDto(inputDb = 3f, ceilingDb = -1f), targetLufs = -9f),
        tracks = listOf(TrackInfo(TrackKind.SAMPLER, "CHOPS"), TrackInfo(TrackKind.SYNTH, "808"), TrackInfo(TrackKind.DRUMS, "KIT")),
        clips = listOf(Clip(ClipId("t0"), "T1", color = 0, lengthTicks = 3840, notes = listOf(NoteEvent(tick = 240, lengthTicks = 120, note = 3, velocity = 0.8f)))),
        channels = listOf(ChannelDto("CHOPS", volumeDb = -3f, pan = 0.25f, scSource = 2, scAmount = 0.6f,
            eq = EqDto(hpHz = 120f, hp24 = true, midDb = -4.5f, midHz = 420f, midQ = 1.8f, lpHz = 9000f))),
        feels = listOf(FeelDto("DRUNK", 0.7f)),
        automation = mapOf("t1:vol" to listOf(AutoPointDto(0, -6f), AutoPointDto(960, 0f))),
        synths = mapOf(1 to SynthPatch(name = "SUB 808")),
        kits = mapOf(2 to DrumKit(name = "SP KIT", bus = DrumBus(crunch = 0.5f, muffle = 0.3f, tape = 0.2f, dust = 0.4f))),
        samplers = mapOf(0 to SamplerDto(file = "t1-break.wav", sampleName = "break", regions = listOf(0L, 1000L, 1000L, 5000L),
            pads = listOf(PadDto(pitch = -2, mode = "LOOP")), chopMode = "EQUAL", equalCount = 8, keyMatch = true)),
        focus = FocusDto(samplerTrack = 0, synthTrack = 1, drumTrack = 2, seqTrack = 1),
        chords = ChordsDto(layout = true, keyMode = false, style = "ARP", arpRate = "EIGHTH", bass = false, voicing = 2, octave = -1, exts = listOf("MIN7", "NINE")),
    )

    @Test fun roundTripKeepsEverything() {
        val p = sample()
        val back = ProjectCodec.decode(ProjectCodec.encode(p))
        assertEquals(p, back)
    }

    @Test fun projectFromBeforeTheMasterBusGetsJustTheLimiter() {
        val p = ProjectCodec.decode("""{"name":"Old mix","masterDb":-1.0}""")
        assertNotNull(p)
        assertEquals(MasterBusDto(), p.masterBus)
        assertEquals(true, p.masterBus.limit.on)
        assertEquals(false, p.masterBus.glue.on)
    }

    @Test fun channelWithoutEqOpensFlat() {
        val p = ProjectCodec.decode("""{"name":"Before EQ","channels":[{"name":"CHOPS","volumeDb":-3.0}]}""")
        assertNotNull(p)
        assertEquals(EqDto(), p.channels.single().eq)
        assertEquals(-3f, p.channels.single().volumeDb)
    }

    @Test fun unknownAndMissingFieldsAreTolerated() {
        val p = ProjectCodec.decode("""{"name":"Old","fromTheFuture":42,"transport":{"bpm":100}}""")
        assertNotNull(p)
        assertEquals("Old", p.name)
        assertEquals(100f, p.transport.bpm)
        assertEquals(0.5f, p.transport.swing)
        assertEquals(emptyList(), p.tracks)
    }

    @Test fun fxRoutingAndScratchSetupRoundTrip() {
        val p = ProjectFile(name = "Routed", fxTargets = listOf(-1, 2, -1, 0), scratch = ScratchDto(track = 2, source = 1, sharp = false, reverse = true, faderPos = 0.3f, cueNow = true, auto = 16, curve = 3, torque = 0))
        val back = ProjectCodec.decode(ProjectCodec.encode(p))!!
        assertEquals(p.fxTargets, back.fxTargets)
        assertEquals(p.scratch, back.scratch)
    }

    @Test fun projectFromBeforeRoutingPlaysEverythingOnTheMix() {
        val p = ProjectCodec.decode("""{"name":"Before TO"}""")!!
        assertTrue(p.fxTargets.isEmpty())
        assertEquals(ScratchDto(), p.scratch)
    }

    @Test fun garbageIsNullNotACrash() {
        assertNull(ProjectCodec.decode("not json"))
        assertNull(ProjectCodec.decode("""{"name": """))
    }

    @Test fun projectFromBeforeChordsKeepsTheDefaults() {
        val p = ProjectCodec.decode("""{"name":"Old song"}""")
        assertNotNull(p)
        assertNull(p.chords)
    }

    @Test fun nonFiniteNumbersTakeTheirDefaults() {
        val bad = sample().copy(
            transport = TransportDto(bpm = Float.NaN, swing = Float.POSITIVE_INFINITY),
            synths = mapOf(1 to SynthPatch(name = "BROKEN", cutoffHz = Float.NaN, resonance = Float.NEGATIVE_INFINITY)),
            samplers = mapOf(0 to SamplerDto(file = "a.wav", sensitivity = Float.NaN)),
        )
        val p = ProjectCodec.decode(ProjectCodec.encode(bad))
        assertNotNull(p)
        assertEquals(TransportDto().bpm, p.transport.bpm)
        assertEquals(TransportDto().swing, p.transport.swing)
        val patch = p.synths[1]
        assertNotNull(patch)
        assertEquals("BROKEN", patch.name)
        assertEquals(SynthPatch().cutoffHz, patch.cutoffHz)
        assertEquals(SynthPatch().resonance, patch.resonance)
        assertEquals(SamplerDto().sensitivity, p.samplers[0]?.sensitivity)
        assertEquals(sample().clips, p.clips)                       // the rest is untouched
    }

    @Test fun garbageIsNotAProject() {
        for (text in listOf("", "{", "[]", "null", "{\"tracks\": 5}", "\u0000\u0001", "{\"name\": {\"a\": 1}}"))
            assertNull(ProjectCodec.decode(text), "decoded: $text")
    }

    @Test fun truncatedFilesNeverThrow() {
        val text = ProjectCodec.encode(sample())
        for (cut in text.indices step 7) ProjectCodec.decode(text.substring(0, cut))      // null or a project, never an exception
    }

    @Test fun metaRoundTrip() {
        val m = ProjectMeta("abc123", "Night Drive", 1L, 3, 87.5f)
        assertEquals(m, ProjectCodec.decodeMeta(ProjectCodec.encodeMeta(m)))
    }
}
