// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.model

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.encoding.CompositeDecoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * A saved session, as written to disk: everything needed to come back to exactly where you were.
 * Plain values only (enums by name, slices as frame pairs), so the format is easy to read and
 * survives app updates: missing fields take their defaults, and fields a newer app added are carried
 * along and written back (see [Carry]) rather than dropped.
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
    // ---- added with format 2 (all optional: a format-1 project opens with these as they are here) ----
    /** The oldest app format that can open this file without losing the music. Raise it only for a change older apps can't skip. */
    val minReader: Int = 1,
    /** The FX deck: which effects are latched, and where every XY pad was left. null = an older project: nothing latched. */
    val fx: FxDto? = null,
    /** The KEYS deck: octave and one-finger chords. null = an older project: as the app starts. */
    val keysDeck: KeysDeckDto? = null,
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

/** The FX deck as it was left: [latched] effect ids, and each effect's XY ([x] / [y], by effect id). */
@Serializable data class FxDto(val latched: List<Int> = emptyList(), val x: List<Float> = emptyList(), val y: List<Float> = emptyList(), val xyMode: Boolean = false)
@Serializable data class KeysDeckDto(val octave: Int = 0, val chordMode: Boolean = false)

/**
 * What the app knows about a sample (its key and tempo), kept so it isn't guessed again on every open. It matters for
 * stems: a split-off drum stem has no key of its own, it carries the key of the song it came from.
 */
@Serializable data class SampleInfoDto(
    val keyRoot: String? = null, val keyMode: String = "MINOR", val keyConfidence: Float = 0f,
    val bpm: Float? = null, val bpmConfidence: Float = 0f,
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
    /** How fast the slice plays, its pitch kept (0.25 … 4). */
    val speed: Float = 1f,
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
    /** Older projects: true = SYNC. Newer ones use [stretch] (OFF / SYNC / HALF / DOUBLE / FIT / FREE) + [fitBars]. */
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
    /** The sample's key and tempo. null = an older project: they're detected again when it opens. */
    val info: SampleInfoDto? = null,
    /** Where the sample came from: 0 a file, 1 the mic, 2 a resample. */
    val origin: Int = 0,
    /** KEY MATCH was switched on by KEY LOCK, so turning the lock off switches it off again. */
    val keyMatchByLock: Boolean = false,
    /** The track's STEMS split, or null when its sample hasn't been split. */
    val stems: StemsDto? = null,
    /** A key change of your own (semitones) and tuning (cents), length kept. */
    val shift: Int = 0, val detune: Int = 0,
    /** FREE's speed, and LINK: the pitch follows the tempo. */
    val speed: Float = 1f, val link: Boolean = false,
    /** RUN ON: pads play on past the next cut. */
    val runOn: Boolean = false,
) {
    /** Every sample file of the project's own that this track needs. */
    fun files(): List<String> = listOfNotNull(file, stems?.original)
}
/**
 * One STEMS split. The stems are WAVs in the device's Music folder ([uris]); the sample they were split from is kept in the
 * project ([original], a file name in samples/), so going back to it always works.
 */
@Serializable data class StemsDto(
    val original: String? = null, val name: String = "", val base: String = "", val frames: Long = 0, val rate: Int = 0,
    val names: List<String> = emptyList(), val uris: List<String> = emptyList(),
    /** The slice that was split (frames), or -1 for the whole sample; and how to say it. */
    val from: Long = -1, val to: Long = -1, val part: String? = null,
    /** The MIX. */
    val gains: List<Float> = emptyList(), val muted: List<Boolean> = emptyList(), val solo: List<Boolean> = emptyList(),
    /** What the track plays: -1 the original, a stem's index, or 100 the MIX. */
    val playing: Int = -1,
)
@Serializable data class FocusDto(val samplerTrack: Int = 0, val synthTrack: Int = 1, val drumTrack: Int = 2, val seqTrack: Int = 0)

/** Small listing entry for the project browser (read without parsing whole projects). */
@Serializable data class ProjectMeta(
    val id: String, val name: String, val savedAt: Long, val tracks: Int, val bpm: Float,
    // format 2: what a project's card shows. [v] 0 = written by an older app: the card is worked out from the project once.
    val v: Int = 0,
    /** "C minor". */
    val key: String = "",
    /** The 8 tracks' kinds (TrackKind names), for their identity dots. */
    val kinds: List<String> = emptyList(),
    /** How long it plays once: the song, or the pattern when there's no song. */
    val bars: Int = 0, val seconds: Float = 0f,
    /** The beat, one row per track that has notes. */
    val beat: List<BeatRow> = emptyList(),
)
/** One track of the beat picture: [cells] has [ProjectDigest.COLS] digits, 0 (nothing) to 9 (a full-velocity hit). */
@Serializable data class BeatRow(val kind: String, val cells: String)

/** What reading a project file gave: the project, or why not. */
sealed interface ProjectRead {
    /** [carry]: fields this app doesn't know (a newer app wrote them), to be put back when it saves. [sealed]: the checksum was there and right. */
    class Ok(val project: ProjectFile, val carry: Carry?, val sealed: Boolean) : ProjectRead
    /** Made by a newer app in a way this one can't read. The file is fine: update the app to open it. */
    class Newer(val format: Int) : ProjectRead
    /** [project]: what could still be read when only the checksum is wrong. null = not readable at all (cut short, not a project). */
    class Damaged(val project: ProjectFile? = null) : ProjectRead
}

/** The parts of a project file this app doesn't understand, kept as they were. */
class Carry internal constructor(internal val raw: JsonObject)

object ProjectCodec {
    /** The format this app writes. 1: up to 0.9. 2: checksum, FX latches, sample info. */
    const val FORMAT = 2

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

    // ---------------------------------------------------------------- files: checksum, newer formats, unknown fields

    /**
     * The text to put on disk: [p] in this app's format, the unknown fields in [carry] put back where they were, and a
     * checksum of everything else as the first field (older apps skip it like any field they don't know).
     */
    fun encodeFile(p: ProjectFile, carry: Carry? = null): String {
        val mine = p.copy(version = maxOf(FORMAT, p.version))
        val body = if (carry == null) encode(mine)
            else json.encodeToString(JsonElement.serializer(), putBack(ProjectFile.serializer().descriptor, json.encodeToJsonElement(ProjectFile.serializer(), mine), carry.raw))
        return "{\"$SUM\":\"${crc(body)}\"," + body.substring(1)
    }

    /** Reads a project file and says what it is (see [ProjectRead]). Never throws. */
    fun read(text: String): ProjectRead {
        val m = SEAL.find(text)
        val sound = m?.let { it.groupValues[1] == crc("{" + text.substring(it.range.last + 1)) }
        val tree = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return ProjectRead.Damaged()
        fun int(k: String) = ((tree[k] as? JsonPrimitive)?.content?.toIntOrNull()) ?: 1
        val format = int("version")
        if (sound != false && int("minReader") > FORMAT) return ProjectRead.Newer(format)
        val p = runCatching { json.decodeFromJsonElement(ProjectFile.serializer(), finiteOnly(tree)) }.getOrNull()
        return when {
            sound == false -> ProjectRead.Damaged(p)
            // an instrument or a value this app has never heard of: a newer app's file, not a broken one
            p == null -> if (format > FORMAT) ProjectRead.Newer(format) else ProjectRead.Damaged()
            else -> {
                val known = JsonObject(tree - SUM)
                ProjectRead.Ok(p, if (hasUnknown(ProjectFile.serializer().descriptor, known)) Carry(known) else null, sound == true)
            }
        }
    }

    /** True when [text] is a whole, unharmed project file: by its checksum, or (older files) because it reads. */
    fun intact(text: String): Boolean {
        val m = SEAL.find(text) ?: return decode(text) != null
        return m.groupValues[1] == crc("{" + text.substring(m.range.last + 1))
    }

    private const val SUM = "crc32"
    private val SEAL = Regex("""^\s*\{\s*"$SUM"\s*:\s*"([0-9a-f]{8})"\s*,""")
    private fun crc(s: String): String = java.util.zip.CRC32().run { update(s.toByteArray()); value.toString(16).padStart(8, '0') }

    /** Fields older versions wrote and this one dropped on purpose (a sound's sung voice, up to 0.9): not a newer app's, so not carried along. */
    @OptIn(ExperimentalSerializationApi::class)
    private fun retired(d: SerialDescriptor, key: String) = key == "vox" && d.serialName == SynthPatch.serializer().descriptor.serialName

    /** Does [e] hold a field that [d] (the class it's read into) doesn't have? */
    @OptIn(ExperimentalSerializationApi::class)
    private fun hasUnknown(d: SerialDescriptor, e: JsonElement): Boolean = when {
        d.kind == StructureKind.CLASS && e is JsonObject -> e.any { (k, v) ->
            val i = d.getElementIndex(k); if (i == CompositeDecoder.UNKNOWN_NAME) !retired(d, k) else hasUnknown(d.getElementDescriptor(i), v) }
        d.kind == StructureKind.MAP && e is JsonObject -> e.values.any { hasUnknown(d.getElementDescriptor(1), it) }
        d.kind == StructureKind.LIST && e is JsonArray -> e.any { hasUnknown(d.getElementDescriptor(0), it) }
        else -> false
    }

    /** [new] with the fields of [old] that [d] doesn't know added back. Things that were deleted since stay deleted. */
    @OptIn(ExperimentalSerializationApi::class)
    private fun putBack(d: SerialDescriptor, new: JsonElement, old: JsonElement): JsonElement = when {
        d.kind == StructureKind.CLASS && new is JsonObject && old is JsonObject -> JsonObject(
            new.mapValues { (k, v) -> old[k]?.let { o -> putBack(d.getElementDescriptor(d.getElementIndex(k)), v, o) } ?: v } +
                old.filterKeys { d.getElementIndex(it) == CompositeDecoder.UNKNOWN_NAME && !retired(d, it) })
        d.kind == StructureKind.MAP && new is JsonObject && old is JsonObject ->
            JsonObject(new.mapValues { (k, v) -> old[k]?.let { putBack(d.getElementDescriptor(1), v, it) } ?: v })
        // tracks, pads and patterns are places, so index n is still index n. Notes and points move: only one that hasn't gets its extras back.
        d.kind == StructureKind.LIST && new is JsonArray && old is JsonArray && new.size == old.size -> JsonArray(new.mapIndexed { i, v ->
            val o = old[i]
            val moved = v is JsonObject && o is JsonObject && "tick" in v && (v["tick"] != o["tick"] || v["note"] != o["note"])
            if (moved) v else putBack(d.getElementDescriptor(0), v, o)
        })
        else -> new
    }

    private fun bad(e: JsonElement) = e is JsonPrimitive && !e.isString && e.content.toDoubleOrNull()?.isFinite() == false

    /** The tree without non-finite numbers: dropped from objects (→ the default), 0 in arrays (keeps pairs lined up). */
    internal fun finiteOnly(e: JsonElement): JsonElement = when (e) {
        is JsonObject -> JsonObject(e.filterValues { !bad(it) }.mapValues { (_, v) -> finiteOnly(v) })
        is JsonArray -> JsonArray(e.map { if (bad(it)) JsonPrimitive(0) else finiteOnly(it) })
        else -> e
    }
    fun encodeMeta(m: ProjectMeta): String = json.encodeToString(ProjectMeta.serializer(), m)
    fun decodeMeta(text: String): ProjectMeta? = runCatching { json.decodeFromString(ProjectMeta.serializer(), text) }.getOrNull()
}
