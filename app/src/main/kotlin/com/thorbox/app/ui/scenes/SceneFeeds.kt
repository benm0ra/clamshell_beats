// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui.scenes

import com.thorbox.app.AppState
import com.thorbox.model.DRUM_SLOTS
import com.thorbox.model.DrumBus
import com.thorbox.model.DrumVoice
import com.thorbox.model.PPQN
import com.thorbox.model.SynthPatch
import com.thorbox.model.TrackKind
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max

/** Tells a scene what is playing. [fill] runs in the draw phase, once per frame, and must not allocate. */
abstract class SceneFeed {
    /** The host has set dt and time (and hits to 0); set the rest. */
    abstract fun fill(input: SceneInput)
    /** Something sounds, plays or is being turned. False lets a settled scene stop drawing. */
    abstract fun busy(): Boolean
}

/** The four things a sound is doing, each 0…1. Pure, so the mapping can be tested. */
object SceneKnobs {
    private fun log01(v: Float, lo: Float, hi: Float) = (ln(max(v, lo) / lo) / ln(hi / lo)).coerceIn(0f, 1f)

    /** A synth sound: [0] brightness, [1] movement, [2] length (pluck … pad), [3] width / detune. */
    fun synth(p: SynthPatch, out: FloatArray) {
        val v = p.voice
        out[0] = when {
            p.keys.on -> p.keys.tone
            p.fm.on -> p.fm.tone
            else -> log01(p.cutoffHz, 80f, 12000f)
        }.coerceIn(0f, 1f)
        val lfo = p.lfo.depth * (0.45f + 0.55f * log01(p.lfo.rateHz, 0.1f, 10f))
        val trem = if (p.keys.on) p.keys.trem * (0.45f + 0.55f * log01(p.keys.tremHz, 0.3f, 9f)) else 0f
        out[1] = maxOf(lfo, trem, v.wow * 0.8f, max(v.chorus * 0.6f, v.flutter * 0.6f)).coerceIn(0f, 1f)
        // a note's whole life: the way in, the way down (as far as it falls) and the way out
        val e = p.ampEnv
        val body = when {
            p.keys.on -> 120f + p.keys.decay * 1600f
            else -> e.decayMs * (1f - e.sustain) + e.sustain * 700f
        }
        out[2] = log01(e.attackMs * 1.5f + body + e.releaseMs, 90f, 5000f)
        val detune = max(abs(p.osc2.detuneCents), abs(p.osc1.detuneCents)) / 40f * (0.4f + 0.6f * (1f - abs(p.oscMix - 0.5f) * 2f))
        val stack = if (v.unison > 1) 0.25f + 0.75f * v.spread else v.spread * 0.4f
        out[3] = maxOf(if (p.fm.on || p.keys.on) 0f else detune, stack, v.chorus * 0.7f).coerceIn(0f, 1f)
        // FM and KEYS have no detune: their second voice is the ratio / the bark
        if (p.fm.on) out[3] = max(out[3], ((p.fm.ratioB + p.fm.ratioA) / 22f).coerceIn(0f, 1f))
        if (p.keys.on) out[3] = max(out[3], p.keys.bark.coerceIn(0f, 1f))
    }

    /** A drum sound (the selected pad): [0] tune, [1] decay, [2] tone, [3] dirt. */
    fun drums(d: DrumVoice, b: DrumBus, out: FloatArray) {
        out[0] = (0.5f + d.tune / 48f).coerceIn(0f, 1f)
        out[1] = log01(d.decayMs, 20f, 2500f)
        out[2] = d.tone.coerceIn(0f, 1f)
        out[3] = maxOf(d.drive, b.crunch, b.tape).coerceIn(0f, 1f)
    }
}

/**
 * A pattern read as hits: which notes started between two song positions, and which are down. This is how a track that
 * isn't the one being edited moves its scene (the engine reports live notes for the edited one only).
 */
class ClipReader {
    private var last = -1.0

    fun read(notes: List<com.thorbox.model.NoteEvent>, length: Int, tick: Double, out: SceneInput) {
        val from = last; last = tick
        out.held = 0
        if (length <= 0) return
        val here = tick % length
        val span = tick - from
        val fresh = from >= 0 && span > 0 && span < PPQN            // a jump (stop, new pattern) isn't a burst of notes
        val start = if (fresh) from % length else here
        for (i in notes.indices) {
            val n = notes[i]
            var into = here - n.tick; if (into < 0) into += length.toDouble()
            if (into < n.lengthTicks) out.held++
            if (!fresh || out.hits >= out.hitNote.size) continue
            var after = n.tick - start; if (after < 0) after += length.toDouble()
            if (after < span) {
                out.hitNote[out.hits] = n.note; out.hitVel[out.hits] = n.velocity.coerceIn(0.05f, 1f); out.hits++
                out.lastNote = n.note
            }
        }
    }
    fun reset() { last = -1.0 }
}

/** A track's instrument, as a scene hears it: live for the synth or kit being edited, from its pattern otherwise. */
class TrackFeed(private val state: AppState, private val track: Int) : SceneFeed() {
    private val clip = ClipReader()
    private val knobs = FloatArray(4)
    private var patchSeen: Any? = null
    private var busSeen: Any? = null
    private var turned = false
    private var level = 0f
    // the edited synth: the notes that were down last frame, and how old the newest one was
    private var was0 = 0L; private var was1 = 0L; private var stageAt = 0f; private var stageWas = 0
    // the edited kit: the last hit seen per slot
    private val seen = FloatArray(DRUM_SLOTS) { -100f }
    private var primed = false

    private fun meter(): Float {
        val m = state.groove.meters
        return max(m.getOrElse(track * 2) { 0f }, m.getOrElse(track * 2 + 1) { 0f }).coerceIn(0f, 1f)
    }
    private fun quietTrack(): Boolean = state.groove.channels.value.getOrNull(track)?.mute == true

    override fun busy(): Boolean = turned || meter() > 0.004f || (state.groove.playing.value && !quietTrack()) || when (state.trackKind(track)) {
        TrackKind.SYNTH -> state.synthPatchFor(track) !== patchSeen || (track == state.synthTrack.intValue && state.telemetry.activeVoices > 0)
        TrackKind.DRUMS -> state.drumsFor(track).let { it.kit.value.voices.getOrNull(it.selected.intValue) !== patchSeen || it.kit.value.bus !== busSeen }
        else -> false
    }

    override fun fill(input: SceneInput) {
        val g = state.groove
        input.playing = g.playing.value
        input.beats = g.loopTick / PPQN
        input.bpm = g.groove.value.bpm
        input.on = !quietTrack()
        var target = meter()
        when (state.trackKind(track)) {
            TrackKind.SYNTH -> {
                val p = state.synthPatchFor(track)
                turned = p !== patchSeen; patchSeen = p
                if (turned) SceneKnobs.synth(p, knobs)
                if (track == state.synthTrack.intValue) { live(input); if (input.held > 0) target = max(target, state.telemetry.ampLevel.coerceIn(0f, 1f)) }
                else pattern(input)
            }
            TrackKind.DRUMS -> {
                val dc = state.drumsFor(track)
                val k = dc.kit.value
                val d = k.voices.getOrNull(dc.selected.intValue)
                turned = d !== patchSeen || k.bus !== busSeen; patchSeen = d; busSeen = k.bus
                if (turned && d != null) SceneKnobs.drums(d, k.bus, knobs)
                if (track == state.drumTrack.intValue) hits(input) else pattern(input)
            }
            else -> Unit
        }
        for (i in 0 until 4) input.knob[i] = knobs[i]
        if (!input.on) { input.hits = 0; input.held = 0; target = 0f }
        // up at once, down gently: the meter's own steps don't show
        level = if (target > level) target else level + (target - level) * (1f - exp(-input.dt / 0.12f))
        if (level < 0.002f) level = 0f
        input.level = level
    }

    private fun pattern(input: SceneInput) {
        if (!input.playing) { clip.reset(); input.held = 0; return }
        val c = state.groove.clips.value.getOrNull(track) ?: return
        clip.read(c.notes, c.lengthTicks, state.groove.loopTick, input)
    }

    /** The edited synth, from the engine: a note that wasn't down is a hit, and so is the newest one starting over. */
    private fun live(input: SceneInput) {
        val t = state.telemetry
        val n0 = t.notes[0]; val n1 = t.notes[1]
        input.held = java.lang.Long.bitCount(n0) + java.lang.Long.bitCount(n1)
        val stage = t.ampStage; val age = t.ampStageTime
        val vel = if (t.activeVoices > 0) 0.8f else 0f
        if (primed) {
            strike(n0 and was0.inv(), 0, vel, input); strike(n1 and was1.inv(), 64, vel, input)
            val again = stage in 1..2 && (stageWas > 2 || stage == 1 && stageWas == 2 || stage == stageWas && age < stageAt - 0.02f)
            if (input.hits == 0 && again && t.newestNote >= 0) add(t.newestNote, 0.8f, input)
        }
        if (t.newestNote >= 0) input.lastNote = t.newestNote
        was0 = n0; was1 = n1; stageAt = age; stageWas = stage; primed = true
    }
    private fun strike(bits: Long, base: Int, vel: Float, input: SceneInput) {
        var b = bits
        while (b != 0L) { val i = java.lang.Long.numberOfTrailingZeros(b); add(base + i, if (vel > 0f) vel else 0.8f, input); b = b and (b - 1) }
    }
    private fun add(note: Int, vel: Float, input: SceneInput) {
        if (input.hits < input.hitNote.size) { input.hitNote[input.hits] = note; input.hitVel[input.hits] = vel; input.hits++ }
    }

    /** The edited kit: its own hit clock (pads, sequence and MIDI alike). */
    private fun hits(input: SceneInput) {
        val dc = state.drumsFor(track)
        for (s in 0 until DRUM_SLOTS) {
            val at = dc.hitTime[s]
            if (at != seen[s]) { if (primed) { add(s, dc.hitVel[s].coerceIn(0.05f, 1f), input); input.lastNote = s }; seen[s] = at }
        }
        input.held = 0; primed = true
    }
}
