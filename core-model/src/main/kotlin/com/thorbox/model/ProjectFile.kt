// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * A saved session, as written to disk: everything needed to come back to exactly where you were.
 * Plain values only (enums by name, slices as frame pairs), so the format is easy to read and
 * survives app updates: unknown fields are ignored, missing ones take their defaults.
 *
 * Samples are NOT inlined: each sampler track names an audio file kept next to project.json, in
 * the project's own folder, so a project still opens after the original file is moved or deleted.
 */
@Serializable
data class ProjectFile(
    val version: Int = 1,
    val name: String = "Untitled",
    val savedAt: Long = 0L,
    val transport: TransportDto = TransportDto(),
    val scale: ScaleDto = ScaleDto(),
    val masterDb: Float = 0f,
    /** The master bus (EQ, GLUE, LIMIT). Added later: older projects open with just the limiter on. */
    val masterBus: MasterBusDto = MasterBusDto(),
    val tracks: List<TrackInfo> = emptyList(),
    val clips: List<Clip> = emptyList(),
    val channels: List<ChannelDto> = emptyList(),
    val feels: List<FeelDto> = emptyList(),
    val automation: Map<String, List<AutoPointDto>> = emptyMap(),
    /** Per track index, for SYNTH tracks. */
    val synths: Map<Int, SynthPatch> = emptyMap(),
    /** Per track index, for DRUMS tracks. */
    val kits: Map<Int, DrumKit> = emptyMap(),
    /** Per track index, for SAMPLER tracks. */
    val samplers: Map<Int, SamplerDto> = emptyMap(),
    val focus: FocusDto = FocusDto(),
    /** DUCK (the sidechain page). null = an older project: its mixer PUMP settings are carried over. */
    val duck: DuckSettings? = null,
    /** PATTERNS: 16 slots, each a whole set of track patterns ([clips] above is the current one, also kept here).
     *  Empty = an older project (its [clips] become pattern 1). */
    val patterns: List<PatternSlot> = emptyList(),
    val currentPattern: Int = 0,
    /** SONG: the patterns in order, each played [SongStep.repeats] times. */
    val song: List<SongStep> = emptyList(),
    val songMode: Boolean = false,
    val songLoop: Boolean = true,
    /** FX → TO: per effect, the track it plays on (-1 = the whole mix). Empty = an older project: everything on the mix. */
    val fxTargets: List<Int> = emptyList(),
    /** SCRATCH: how the deck was set up (fader, cue, AUTO, what's on the record). */
    val scratch: ScratchDto = ScratchDto(),
    /** The KEYS deck's CHORDS setup. null = an older project: the chord player keeps its defaults. */
    val chords: ChordsDto? = null,
    /** LIVE: when launches and mutes land, what plays through DROP, how BUILD goes, the four stored mixes. */
    val live: LiveDto = LiveDto(),
)

/** LIVE's setup. Quantise by name (NOW, BEAT, BAR, END); [keep] = tracks that play through DROP (bitmask). */
@Serializable data class LiveDto(
    val patterns: String = "END", val tracks: String = "BAR", val keep: Int = 0,
    val buildBars: Int = 4, val buildParts: Int = 15, val mixBars: Int = 0, val mixes: List<LiveMixDto> = emptyList(),
)
/** A stored mix: every track's level, pan, mute and solo, and the latched effects with their X / Y. */
@Serializable data class LiveMixDto(
    val set: Boolean = false, val volDb: List<Float> = emptyList(), val pan: List<Float> = emptyList(),
    val mutes: Int = 0, val solos: Int = 0, val fx: Int = 0, val fxX: List<Float> = emptyList(), val fxY: List<Float> = emptyList(),
)

/** The SCRATCH deck's setup, saved with the project (HOLD and what you were scratching aren't: they're moments). */
@Serializable data class ScratchDto(
    val track: Int = -1, val source: Int = 0, val sharp: Boolean = true, val reverse: Boolean = false,
    val faderPos: Float = 0f, val cueNow: Boolean = false, val auto: Int = 0,
    /** The fader curve 0 SMOOTH, 1 DIP, 2 SHARP, 3 HAIR (-1: older projects, from [sharp]); the motor's torque 0 HI, 1 MID, 2 LO. */
    val curve: Int = -1, val torque: Int = 1,
)

/** One pattern (an MPC-style "sequence"): a pattern for every track, and a name. */
/** One of the 16 patterns: its notes and (since EXPORT) its own automation lanes. */
@Serializable data class PatternSlot(val name: String = "", val clips: List<Clip> = emptyList(), val automation: Map<String, List<AutoPointDto>> = emptyMap())
/** One step of the song: play [pattern] (0…15) [repeats] times. */
/** CHORDS: which layout the KEYS deck shows and how chords are played. Enums by name. */
@Serializable data class ChordsDto(
    val layout: Boolean = false, val keyMode: Boolean = true, val style: String = "CHORD", val arpRate: String = "SIXTEENTH",
    val bass: Boolean = true, val voicing: Int = 0, val octave: Int = 0, val exts: List<String> = emptyList(),
)

/** … or, from a LIVE take, only a stretch of it: [bars] > 0 plays that many bars from bar [from] ([repeats] is then 1).
 *  [mutes] = tracks this part leaves out (bitmask). */
@Serializable data class SongStep(val pattern: Int, val repeats: Int = 1, val bars: Int = 0, val from: Int = 0, val mutes: Int = 0)

@Serializable data class TransportDto(
    val bpm: Float = 90f, val swing: Float = 0.5f, val swing16: Boolean = true, val quantize: Float = 1f,
    val repeatRate: String = "SIXTEENTH", val metronome: Boolean = false,
)
@Serializable data class ScaleDto(val root: String = "C", val mode: String = "MINOR", val followSample: Boolean = true, val keyLock: Boolean = true,
    /** KEY LOCK: every track held in this key (samples key-matched to it, synth notes snapped into it). */
    val lockAll: Boolean = false)
@Serializable data class ChannelDto(
    val name: String, val volumeDb: Float = 0f, val pan: Float = 0f, val mute: Boolean = false, val solo: Boolean = false,
    val scSource: Int = -1, val scAmount: Float = 0f,
    /** The strip's EQ (added later: the defaults are flat, so older projects open unchanged). */
    val eq: EqDto = EqDto(),
)
@Serializable data class EqDto(
    val on: Boolean = true,
    // the five-handle EQ from before the band EQ (read from old projects, converted to bands; no longer written)
    val hpHz: Float = 20f, val hp24: Boolean = false, val lpHz: Float = 20000f, val lp24: Boolean = false,
    val lowDb: Float = 0f, val lowHz: Float = 100f, val midDb: Float = 0f, val midHz: Float = 1000f, val midQ: Float = 0.7f,
    val highDb: Float = 0f, val highHz: Float = 8000f,
    // the band EQ: null = an old project (use the fields above)
    val outDb: Float = 0f,
    val bands: List<EqBandDto>? = null,
)
/** One used band of the EQ: [slot] 0..7, [shape] an EqShape name (BELL, LOW_SHELF, …). */
@Serializable data class EqBandDto(
    val slot: Int, val on: Boolean = true, val shape: String = "BELL", val hz: Float = 1000f, val db: Float = 0f,
    val q: Float = 0.70710678f, val slope: Int = 12, val dynDb: Float = 0f, val threshDb: Float = -24f,
)
@Serializable data class GlueDto(
    val on: Boolean = false, val thresholdDb: Float = -18f, val ratio: Float = 2f, val attackMs: Float = 10f,
    val releaseMs: Float = 0f, val makeupDb: Float = 0f, val mix: Float = 1f, val scHpHz: Float = 0f,
)
@Serializable data class LimitDto(val on: Boolean = true, val inputDb: Float = 0f, val ceilingDb: Float = -0.3f, val releaseMs: Float = 80f)
@Serializable data class MasterBusDto(val eq: EqDto = EqDto(), val glue: GlueDto = GlueDto(), val limit: LimitDto = LimitDto(), val targetLufs: Float = -14f)
@Serializable data class FeelDto(val template: String = "STRAIGHT", val amount: Float = 1f)
@Serializable data class AutoPointDto(val tick: Int, val value: Float)
@Serializable data class PadDto(
    val pitch: Int = 0, val fine: Int = 0, val mode: String = "ONE_SHOT", val gainDb: Float = 0f, val warp: Boolean = false,
    // PAD EDIT (added later: defaults = how pads always sounded, so older projects open unchanged)
    val pan: Float = 0f, val attackMs: Float = 0f, val decayMs: Float = 0f, val releaseMs: Float = 15f,
    val cutoff: Float = 1f, val reso: Float = 0f, val reverse: Boolean = false,
    val muteGroup: Int = 0, val muteA: Int = -1, val muteB: Int = -1, val poly: Boolean = false, val velSens: Float = 1f,
    // LOOP points and the pitch engine (added later: the defaults loop the whole slice with a hard wrap, as before)
    val loopStart: Float = 0f, val loopEnd: Float = 1f, val loopXfade: Float = 0f, val loopDir: String = "FORWARD",
    val latch: Boolean = false, val loopTail: Boolean = false, val formant: Float = 0f,
    /** MUTE on this one pad, and the slice it plays when COPY / SWAP gave it another pad's (-1 = its own). */
    val mute: Boolean = false, val slice: Int = -1,
)
@Serializable data class SamplerDto(
    /** File name inside the project folder (samples/…), or null when the track has no sample. */
    val file: String? = null,
    val sampleName: String? = null,
    /** Slices in ORIGINAL-sample frames: [start0, end0, start1, end1, …]. */
    val regions: List<Long> = emptyList(),
    val pads: List<PadDto> = emptyList(),
    val chopMode: String = "AUTO",
    val sensitivity: Float = 0.6f,
    val equalCount: Int = 16,
    val keyMatch: Boolean = false,
    /** Older projects: true = SYNC. Newer ones use [stretch] (OFF / SYNC / HALF / DOUBLE / FIT) + [fitBars]. */
    val bpmSync: Boolean = false,
    val stretch: String = "",
    val fitBars: Int = 2,
    /** ONE AT A TIME: a pad cuts whatever else this track is playing (true, the default) or pads layer (false). */
    val chokeAll: Boolean = true,
    /** TRANSPOSE: semitones on every pad, on top of each pad's own pitch. */
    val transpose: Int = 0,
    /** The stretch / pitch algorithm (a StretchAlgo name). Older projects have none: CLASSIC, so they sound the same. */
    val algo: String = "CLASSIC",
    /** KEYS: the pad the track plays chromatically (notes 24 and up; 60 = its own pitch), or -1. */
    val keysPad: Int = -1,
)
@Serializable data class FocusDto(val samplerTrack: Int = 0, val synthTrack: Int = 1, val drumTrack: Int = 2, val seqTrack: Int = 0)

/** Small listing entry for the project browser (read without parsing whole projects). */
@Serializable data class ProjectMeta(val id: String, val name: String, val savedAt: Long, val tracks: Int, val bpm: Float)

object ProjectCodec {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true; coerceInputValues = true; allowSpecialFloatingPointValues = true }
    fun encode(p: ProjectFile): String = json.encodeToString(ProjectFile.serializer(), p)
    /**
     * Null when the text isn't a project (corrupt or truncated): callers say so instead of crashing.
     * NaN / Infinity anywhere (a value that went bad before it was saved) is dropped first, so that
     * field takes its default instead of reaching a knob or a layout as NaN.
     */
    fun decode(text: String): ProjectFile? = runCatching {
        json.decodeFromJsonElement(ProjectFile.serializer(), finiteOnly(json.parseToJsonElement(text)))
    }.getOrNull()

    private fun bad(e: kotlinx.serialization.json.JsonElement) =
        e is kotlinx.serialization.json.JsonPrimitive && !e.isString && e.content.toDoubleOrNull()?.isFinite() == false

    /** The tree without non-finite numbers: dropped from objects (→ the default), 0 in arrays (keeps pairs lined up). */
    internal fun finiteOnly(e: kotlinx.serialization.json.JsonElement): kotlinx.serialization.json.JsonElement = when (e) {
        is kotlinx.serialization.json.JsonObject -> kotlinx.serialization.json.JsonObject(e.filterValues { !bad(it) }.mapValues { (_, v) -> finiteOnly(v) })
        is kotlinx.serialization.json.JsonArray -> kotlinx.serialization.json.JsonArray(e.map { if (bad(it)) kotlinx.serialization.json.JsonPrimitive(0) else finiteOnly(it) })
        else -> e
    }
    fun encodeMeta(m: ProjectMeta): String = json.encodeToString(ProjectMeta.serializer(), m)
    fun decodeMeta(text: String): ProjectMeta? = runCatching { json.decodeFromString(ProjectMeta.serializer(), text) }.getOrNull()
}
