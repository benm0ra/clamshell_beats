// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.model

/**
 * A project from outside (IMPORT) made safe to open: sizes capped, positions inside their pattern, sample names that
 * are only names. What this app itself writes passes through unchanged.
 */
object ProjectClean {
    const val MAX_NOTES = 8192
    const val MAX_POINTS = 20_000
    const val MAX_LANES = 512
    const val MAX_TICKS = 64 * 4 * PPQN
    const val PATTERNS = 16

    private val NAME = Regex("[A-Za-z0-9 _.\\-]{1,120}")
    /** A sample's file name that can't point anywhere but its own folder. */
    fun safeFile(n: String?): Boolean = n != null && NAME.matches(n) && !n.startsWith(".") && n.isNotBlank()

    /** One line, no control characters, 40 at most. */
    fun name(raw: String): String = raw.filter { !it.isISOControl() }.replace(Regex("\\s+"), " ").trim().take(40).trim().ifEmpty { "Untitled" }

    fun clean(p: ProjectFile): ProjectFile {
        fun clip(c: Clip): Clip {
            val len = c.lengthTicks.coerceIn(PPQN / 4, MAX_TICKS)
            val ok = c.notes.filter { it.tick in 0 until len && it.note in 0..127 }.take(MAX_NOTES)
                .map { it.copy(lengthTicks = it.lengthTicks.coerceIn(1, MAX_TICKS), velocity = it.velocity.coerceIn(0f, 1f), probability = it.probability.coerceIn(0f, 1f),
                    ratchet = it.ratchet.coerceIn(1, 4), condEvery = it.condEvery.coerceIn(1, 64), condPhase = it.condPhase.coerceIn(0, 63), locks = it.locks.take(2)) }
            return c.copy(name = c.name.take(40), lengthTicks = len, notes = ok)
        }
        fun lanes(m: Map<String, List<AutoPointDto>>) = m.entries.take(MAX_LANES).filter { it.key.length <= 64 }
            .associate { (k, v) -> k to v.filter { it.tick in 0..MAX_TICKS }.take(MAX_POINTS) }
        fun <T> tracksOnly(m: Map<Int, T>) = m.filterKeys { it in 0 until TRACK_COUNT }
        return p.copy(
            name = name(p.name),
            tracks = p.tracks.take(TRACK_COUNT).map { it.copy(name = it.name.filter { c -> !c.isISOControl() }.take(24)) },
            clips = p.clips.take(TRACK_COUNT).map(::clip), channels = p.channels.take(TRACK_COUNT), feels = p.feels.take(TRACK_COUNT),
            automation = lanes(p.automation), synths = tracksOnly(p.synths),
            kits = tracksOnly(p.kits).mapValues { (_, k) -> k.copy(voices = k.voices.take(DRUM_SLOTS)) },
            samplers = tracksOnly(p.samplers).mapValues { (_, s) ->
                s.copy(file = s.file?.takeIf(::safeFile), sampleName = s.sampleName?.filter { !it.isISOControl() }?.take(200),
                    regions = s.regions.take(256), pads = s.pads.take(PADS_PER_BANK),
                    stems = s.stems?.let { x -> x.copy(original = x.original?.takeIf(::safeFile), name = x.name.take(200), base = x.base.take(200), part = x.part?.take(40),
                        names = x.names.take(8).map { it.take(24) }, uris = x.uris.take(8).map { it.take(500) }, gains = x.gains.take(8), muted = x.muted.take(8), solo = x.solo.take(8)) })
            },
            patterns = p.patterns.take(PATTERNS).map { it.copy(name = it.name.take(24), clips = it.clips.take(TRACK_COUNT).map(::clip), automation = lanes(it.automation)) },
            currentPattern = p.currentPattern.coerceIn(0, PATTERNS - 1),
            song = p.song.filter { it.pattern in 0 until PATTERNS }.take(64).map { it.copy(repeats = it.repeats.coerceIn(1, 16)) },
            fxTargets = p.fxTargets.take(64),
            fx = p.fx?.let { f -> f.copy(latched = f.latched.take(32), x = f.x.take(64), y = f.y.take(64)) },
        )
    }
}
