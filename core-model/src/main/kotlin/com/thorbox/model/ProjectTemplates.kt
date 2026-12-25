// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.model

/**
 * NEW → a starting point: tempo, swing, a kit and sounds that belong together, the kick already ducking the bass. No
 * notes, so the first bar is yours. Built from the factory presets by name.
 */
object ProjectTemplates {
    class Template(val name: String, val blurb: String, val bpm: Float, val swing: Float, val kit: String, val synths: List<Pair<String, String>>)

    val all = listOf(
        Template("BOOM BAP", "90 BPM, swung", 90f, 0.58f, "BOOM BAP", listOf("BASS" to "ROUND BASS", "KEYS" to "DUSTY RHODES")),
        Template("LO-FI", "78 BPM, lazy", 78f, 0.6f, "LO-FI DUST", listOf("BASS" to "TAPE BASS", "KEYS" to "TAPE TINES")),
        Template("TRAP", "140 BPM, straight", 140f, 0.5f, "TRAP", listOf("808" to "808 CLASSIC", "BELL" to "TRAP BELL")),
        Template("HOUSE", "124 BPM, pumping", 124f, 0.52f, "HOUSE", listOf("BASS" to "BIG SUB", "CHORDS" to "WARM PAD")),
    )

    fun project(t: Template, name: String): ProjectFile {
        val kit = FactoryPresets.kits.first { it.name == t.kit }
        val tracks = listOf(TrackInfo(TrackKind.SAMPLER, "SAMPLER"), TrackInfo(TrackKind.SYNTH, t.synths[0].first), TrackInfo(TrackKind.DRUMS, "DRUMS")) +
            t.synths.drop(1).map { TrackInfo(TrackKind.SYNTH, it.first) }
        val patches = t.synths.mapIndexed { i, (_, sound) ->
            val p = FactoryPresets.synth.firstOrNull { it.name == sound }
            (if (i == 0) 1 else 2 + i) to (p?.patch?.copy(name = p.name) ?: SynthPatch())
        }.toMap()
        return ProjectFile(name = name, tracks = tracks, transport = TransportDto(bpm = t.bpm, swing = t.swing), synths = patches,
            kits = mapOf(2 to DrumKit(name = kit.name, voices = kit.kit.voices, bus = kit.kit.bus).full()),
            channels = tracks.map { ChannelDto(it.name) },
            // the kick (pad 1) ducks the bass
            duck = DuckSettings(source = 2, sourceSlot = 0, targets = 1 shl 1))
    }
}
