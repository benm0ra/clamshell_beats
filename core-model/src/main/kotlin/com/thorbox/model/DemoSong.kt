// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.model

/**
 * The demo: "Velvet Crates", a four-bar boom bap loop in C minor at 90 BPM on all eight tracks. It's what a
 * first launch opens, what SET → SYSTEM → DEMO puts back, and what LOAD TEST plays to measure this device:
 * a real song, so the number means "the demo uses N % of a core here", not a synthetic worst case.
 *
 *   1 BREAK    the built-in demo break, chopped, muffled under everything (the sampler)
 *   2 DRUMS    BOOM BAP kit: kick, backbeat snare, swung hats            (the DUCK key)
 *   3 PERC     SOUL CHOP kit: ghost shaker 16ths, a rim on the "a" of 4
 *   4 KEYS     DUSTY RHODES (KEYS engine): Cm9 · Abmaj9 · Fm9 · G7b9, rootless, pushed
 *   5 BASS     RUBBER: roots, a push on the and-of-2, an approach note into the turn   (ducked by the kick)
 *   6 ORGAN    JAZZ ORGAN: thirds and sevenths held high and quiet
 *   7 VIBES    VIBES (FM): a sparse answer in bars 2 and 4
 *   8 VOX      the VOX HYPE kit (the author's voice): "Check it!" into bar 3, "Run it back!" into the top
 *
 * Pure data: the app supplies the break's file ([BREAK_FILE]) and the VOX kit's ([VOX_FILE]) and its pad
 * regions when it opens this.
 */
object DemoSong {
    const val NAME = "Velvet Crates"
    const val BPM = 90f
    /** The sampler track's file name: the app writes the demo break under this name before opening the song. */
    const val BREAK_FILE = "demo-break-90bpm.wav"
    /** The VOX track's file: the app's VOX HYPE kit (its pads' regions come from the app's VoxKits). */
    const val VOX_FILE = "vox-hype.flac"
    // VOX HYPE pads (VoxKits order)
    private const val CHECK_IT = 4; private const val RUN_IT_BACK = 1

    private const val STEP = PPQN / 4            // a 16th
    private const val BAR = STEP * 16
    private const val BARS = 4

    private fun n(bar: Int, step: Int, len: Int, note: Int, vel: Float) = NoteEvent(bar * BAR + step * STEP, len * STEP - STEP / 8, note, vel)
    private fun clip(t: Int, name: String, notes: List<NoteEvent>) =
        Clip(ClipId("demo$t"), name, color = t, lengthTicks = BARS * BAR, notes = notes.sortedBy { it.tick })

    // drum pads (DefaultKit order)
    private const val KICK = 0; private const val SNARE = 1; private const val CHAT = 3; private const val OHAT = 4
    private const val RIM = 6; private const val SHAKER = 10

    private val chords = listOf(
        intArrayOf(51, 55, 58, 62),      // Cm9 (Eb G Bb D)
        intArrayOf(51, 55, 58, 60),      // Abmaj9 (Eb G Bb C)
        intArrayOf(51, 55, 56, 60),      // Fm9 (Eb G Ab C)
        intArrayOf(53, 56, 59, 62),      // G7b9 (F Ab B D)
    )
    private val roots = intArrayOf(36, 32, 29, 31)   // C2 Ab1 F1 G1

    private fun breakNotes() = (0 until BARS).flatMap { b ->
        // the break's quarters in order, the last bar answering itself (slices 8 and 12 again)
        listOf(0, 4, 8, 12).mapIndexed { q, s -> n(b, q * 4, 4, if (b == 3 && q >= 2) s - 4 else s, if (q == 0) 0.9f else 0.75f) }
    }

    private fun drumNotes() = (0 until BARS).flatMap { b ->
        val out = mutableListOf<NoteEvent>()
        for (s in intArrayOf(0, 7, 10)) out += n(b, s, 1, KICK, if (s == 0) 1f else 0.85f)
        if (b % 2 == 1) out += n(b, 15, 1, KICK, 0.6f)
        out += n(b, 4, 1, SNARE, 0.95f); out += n(b, 12, 1, SNARE, 1f)
        for (s in 0 until 16 step 2) if (!(b == 3 && s == 14)) out += n(b, s, 1, CHAT, if (s % 4 == 0) 0.8f else 0.55f)
        if (b == 3) out += n(b, 14, 2, OHAT, 0.7f)
        out
    }

    private fun percNotes() = (0 until BARS).flatMap { b ->
        (0 until 16).map { s -> n(b, s, 1, SHAKER, if (s % 2 == 0) 0.42f else 0.28f) } + n(b, 15, 1, RIM, 0.6f)
    }

    private fun keysNotes() = (0 until BARS).flatMap { b ->
        val c = chords[b]
        // on the one, pushed into beat 3 (the and-of-2's last 16th), and a short stab on the and-of-3
        listOf(0 to 5, 7 to 2, 10 to 4).flatMap { (s, len) -> c.map { n(b, s, len, it, if (s == 0) 0.78f else 0.62f) } }
    }

    private fun bassNotes() = (0 until BARS).flatMap { b ->
        val r = roots[b]
        val next = roots[(b + 1) % BARS]
        listOf(n(b, 0, 3, r, 0.95f), n(b, 6, 1, r, 0.7f), n(b, 7, 3, r, 0.85f), n(b, 10, 3, r + 12, 0.6f),
            n(b, 14, 2, if (next > r) next - 1 else next + 1, 0.7f))      // a half-step into the next root
    }

    private fun organNotes() = (0 until BARS).flatMap { b ->
        val shell = when (b) { 0 -> intArrayOf(63, 70); 1 -> intArrayOf(63, 67); 2 -> intArrayOf(63, 68); else -> intArrayOf(65, 71) }
        shell.map { n(b, 0, 15, it, 0.5f) }
    }

    private fun vibesNotes() = listOf(
        n(1, 8, 2, 67, 0.62f), n(1, 10, 2, 70, 0.58f), n(1, 12, 4, 72, 0.66f),
        n(3, 6, 2, 74, 0.64f), n(3, 8, 2, 72, 0.58f), n(3, 10, 6, 71, 0.6f),
    )

    private fun voxNotes() = listOf(
        n(1, 12, 3, CHECK_IT, 0.9f),            // "Check it!" on beat 4 of bar 2
        n(3, 11, 5, RUN_IT_BACK, 0.95f),        // "Run it back!" lands just before the top
    )

    private fun synth(name: String): SynthPatch? = FactoryPresets.synth.firstOrNull { it.name == name }?.patch
    private fun kit(name: String): DrumKit? = FactoryPresets.kits.firstOrNull { it.name == name }?.kit

    fun project(): ProjectFile {
        val tracks = listOf(
            TrackInfo(TrackKind.SAMPLER, "BREAK"), TrackInfo(TrackKind.DRUMS, "DRUMS"), TrackInfo(TrackKind.DRUMS, "PERC"),
            TrackInfo(TrackKind.SYNTH, "KEYS"), TrackInfo(TrackKind.SYNTH, "BASS"), TrackInfo(TrackKind.SYNTH, "ORGAN"),
            TrackInfo(TrackKind.SYNTH, "VIBES"), TrackInfo(TrackKind.SAMPLER, "VOX"),
        )
        val clips = listOf(
            clip(0, "BREAK", breakNotes()), clip(1, "DRUMS", drumNotes()), clip(2, "PERC", percNotes()), clip(3, "KEYS", keysNotes()),
            clip(4, "BASS", bassNotes()), clip(5, "ORGAN", organNotes()), clip(6, "VIBES", vibesNotes()), clip(7, "VOX", voxNotes()),
        )
        val levels = floatArrayOf(-10f, -2f, -11f, -4f, -3f, -13f, -9f, -6f)
        val pans = floatArrayOf(0f, 0f, 0.25f, -0.1f, 0f, 0.2f, -0.3f, 0.1f)
        val channels = tracks.mapIndexed { t, info -> ChannelDto(info.name, volumeDb = levels[t], pan = pans[t]) }
        val synths = buildMap {
            synth("DUSTY RHODES")?.let { put(3, it) }
            synth("RUBBER")?.let { put(4, it) }
            synth("JAZZ ORGAN")?.let { put(5, it) }
            synth("VIBES")?.let { put(6, it) }
        }
        val kits = buildMap { kit("BOOM BAP")?.let { put(1, it) }; kit("SOUL CHOP")?.let { put(2, it) } }
        return ProjectFile(
            name = NAME,
            transport = TransportDto(bpm = BPM, swing = 0.56f, swing16 = true),
            scale = ScaleDto(root = "C", mode = "MINOR", followSample = false),
            masterBus = MasterBusDto(glue = GlueDto(on = true, thresholdDb = -16f, ratio = 2f, attackMs = 10f, makeupDb = 1.5f)),
            tracks = tracks, clips = clips, channels = channels,
            feels = List(TRACK_COUNT) { t -> if (t == 1 || t == 2) FeelDto("BOOMBAP", 0.8f) else FeelDto() },
            synths = synths, kits = kits,
            samplers = mapOf(7 to SamplerDto(file = VOX_FILE, sampleName = "VOX HYPE"), 0 to SamplerDto(file = BREAK_FILE, sampleName = "Demo break (90 BPM)",
                pads = List(16) { PadDto(cutoff = 0.5f) })),
            focus = FocusDto(samplerTrack = 0, synthTrack = 3, drumTrack = 1, seqTrack = 1),
            duck = DuckSettings(source = 1, sourceSlot = KICK).withTarget(4, true),
        )
    }
}
