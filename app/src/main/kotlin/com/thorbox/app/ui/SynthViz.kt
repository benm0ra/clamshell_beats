// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.SynthTelemetry
import com.thorbox.app.synth.FILTER_TYPES
import com.thorbox.app.synth.SynthParams
import com.thorbox.app.synth.WaveMath
import com.thorbox.app.synth.vowelLabel
import com.thorbox.app.ui.dots.Dot
import com.thorbox.app.ui.phosphor.DotField
import com.thorbox.app.ui.phosphor.DotPaints
import com.thorbox.app.ui.phosphor.DotSink
import com.thorbox.model.LfoTarget
import com.thorbox.model.SynthPatch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/*
 * One picture per synth page. Each says one thing, in thick dots, and says it with the engine's own maths (WaveMath);
 * the pictures themselves are in VizPaint.kt. The words on top are what the knobs don't tell you: where the envelope
 * throws the cutoff, how wide a stack really is, how many turns an LFO makes in a bar.
 *
 * They redraw while a note sounds or just after a change, never otherwise.
 */

/** A few words over a picture: [what] quiet, [value] loud. */
private class Tag(val what: String, val value: String)
/** A word under a picture, centred at [x] (0..1). */
private class Mark(val text: String, val x: Float)

@Composable
private fun DotPicture(tel: SynthTelemetry, title: String, tags: List<Tag>, marks: List<Mark>, modifier: Modifier, paint: DotSink.(t: Float) -> Unit) {
    val wave = tel.wave
    val calm = motionOff()
    DisposableEffect(wave) { wave.open(); onDispose { wave.close() } }
    SideEffect { wave.nudge() }                                  // recomposed: something changed, so draw it and let it settle
    val tm = rememberTextMeasurer(cacheSize = 32)
    val art = remember { PictureArt() }
    val words = remember(title, tags) { title + tags.joinToString("") { ", ${it.what} ${it.value}" } }
    BoxWithConstraints(modifier.semantics { contentDescription = words }) {
        val dens = LocalDensity.current
        val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat()
        // words are laid out when they change, not per frame; when they don't all fit, the quiet halves go first, then the middle ones
        val head = remember(tags, w, h, dens) {
            val size = if (h > with(dens) { 150.dp.toPx() }) 16.sp else 13.sp
            val gap = with(dens) { 6.dp.toPx() }; val apart = with(dens) { 14.dp.toPx() }
            fun lay(l: List<Tag>, quiet: Boolean) = l.map { t -> (if (quiet && t.what.isNotEmpty()) tm.measure(t.what, Dot.label(), softWrap = false, maxLines = 1) else null) to tm.measure(t.value, Dot.name(size = size), softWrap = false, maxLines = 1) }
            fun wide(l: List<Pair<TextLayoutResult?, TextLayoutResult>>) = l.sumOf { (a, b) -> ((a?.size?.width?.plus(gap) ?: 0f) + b.size.width).toDouble() }.toFloat() + apart * max(0, l.size - 1)
            var out = lay(tags, true)
            if (wide(out) > w) out = lay(tags, false)
            if (wide(out) > w && tags.size > 2) out = lay(listOf(tags.first(), tags.last()), false)
            if (wide(out) > w) out = lay(tags.take(1), false)
            out
        }
        val foot = remember(marks, h, dens) { if (h > with(dens) { 96.dp.toPx() }) marks.map { tm.measure(it.text, Dot.label(), softWrap = false, maxLines = 1) } else emptyList() }
        Canvas(Modifier.fillMaxSize()) {
            wave.tick.longValue
            val gap = 6.dp.toPx()
            val top = if (head.isEmpty()) 0f else head.maxOf { it.second.size.height } + 2.dp.toPx()
            val low = if (foot.isEmpty()) 0f else foot.maxOf { it.size.height } + 1.dp.toPx()
            // the space left over is shared between them (placing each at its own fraction ran the second into a wide third)
            val spare = if (head.size < 2) 0f else (size.width - head.sumOf { (a, b) -> ((a?.size?.width?.plus(gap) ?: 0f) + b.size.width).toDouble() }.toFloat()) / (head.size - 1)
            var x = 0f
            for (i in head.indices) {
                val (a, b) = head[i]
                val wide = (a?.size?.width?.plus(gap) ?: 0f) + b.size.width
                if (a != null) drawText(a, topLeft = Offset(x, (b.size.height - a.size.height) / 2f))
                drawText(b, topLeft = Offset(x + wide - b.size.width, 0f))
                x += wide + spare
            }
            for (i in foot.indices) drawText(foot[i], topLeft = Offset((marks[i].x * size.width - foot[i].size.width / 2f).coerceIn(0f, max(0f, size.width - foot[i].size.width)), size.height - foot[i].size.height))
            val room = size.height - top - low
            if (room < 12f || size.width < 12f) return@Canvas
            val pitch = max(2.4f.dp.toPx(), room / 52f)
            val cols = (size.width / pitch).toInt().coerceIn(8, 320); val rows = (room / pitch).toInt().coerceIn(4, 60)
            val f = art.sized(cols, rows)
            f.clear()
            f.paint(if (calm) 0f else tel.timeSec)
            f.bloom[IceSlot.HOT] = tel.activeVoices > 0
            f.tauMs = if (calm) 0f else 70f
            f.step(art.elapsedMs())
            f.draw(this, Offset((size.width - cols * pitch) / 2f, top + (room - rows * pitch) / 2f), pitch, art.paints)
        }
    }
}

private class PictureArt {
    val paints = DotPaints(0.8f)
    private var field: DotField? = null
    private var last = 0L
    fun sized(cols: Int, rows: Int): DotField {
        val f = field
        if (f != null && f.cols == cols && f.rows == rows) return f
        return DotField(cols, rows).also { it.iceColors(); field = it }
    }
    fun elapsedMs(): Float { val now = System.nanoTime(); val ms = if (last == 0L) 0f else min(100f, (now - last) / 1e6f); last = now; return ms }
}

/** Seconds since the newest note started, for pictures that follow a note (its number and stage tell when it did). */
private class NoteClock {
    private var note = -1; private var stage = 0; private var held = 0f; private var at = 0f
    fun ms(tel: SynthTelemetry): Float {
        val fresh = tel.newestNote != note || (tel.ampStage == 1 && (stage != 1 || tel.ampStageTime < held))
        note = tel.newestNote; stage = tel.ampStage; held = tel.ampStageTime
        if (fresh) at = tel.timeSec
        return if (tel.activeVoices > 0) (tel.timeSec - at) * 1000f else -1f
    }
}

private fun signed(v: Float, unit: String) = String.format(Locale.US, "%+d %s", v.roundToInt(), unit)
private fun secs(ms: Float) = if (ms >= 1000f) String.format(Locale.US, "%.1f s", ms / 1000f) else "${ms.roundToInt()} ms"
private fun onLevel(tel: SynthTelemetry) = if (tel.activeVoices > 0) tel.ampLevel.coerceIn(0f, 1f) else 0f
private val NONE = emptyList<Mark>()
private val DECADES = listOf(Mark("100", WaveMath.freqX(100f)), Mark("1K", WaveMath.freqX(1000f)), Mark("10K", WaveMath.freqX(10000f)))

/** OSC: the two waves, as loud as MIX makes them. FM: who bends whom. KEYS: the drawbars, or how the note rings. */
@Composable
fun OscViz(patch: SynthPatch, tel: SynthTelemetry, modifier: Modifier) {
    if (patch.keys.on) { KeysViz(patch, tel, modifier); return }
    if (patch.fm.on) {
        val tags = remember(patch.fm) {
            val k = SynthParams.knobs(com.thorbox.app.synth.SynthPage.OSC, patch)
            val a = Tag("A", k[1].format(patch)); val b = Tag("B", k[2].format(patch)); val out = Tag("", "OUT")
            if (patch.fm.algo == 0) listOf(b, a, out) else listOf(a, b, out)
        }
        DotPicture(tel, "FM operators", tags, NONE, modifier) { t -> paintFm(patch, t) }
        return
    }
    val tags = remember(patch.osc1, patch.osc2) {
        val beat = 130.8f * 2f.pow(patch.osc2.octave.toFloat()) * abs(2f.pow(patch.osc2.detuneCents / 1200f) - 1f)
        listOf(Tag("1", SynthParams.shapeName(patch.osc1.shape)), Tag("2", SynthParams.shapeName(patch.osc2.shape))) +
            (if (beat > 0.05f) listOf(Tag("BEATS", String.format(Locale.US, "%.1f /s", beat))) else emptyList())
    }
    DotPicture(tel, "Oscillators", tags, NONE, modifier) { t -> paintOsc(patch, t * patch.osc2.detuneCents / 100f * 0.6f) }
}

@Composable
private fun KeysViz(patch: SynthPatch, tel: SynthTelemetry, modifier: Modifier) {
    val k = patch.keys; val clock = remember { NoteClock() }
    if (k.model == 2) {
        val tags = remember(k) { listOf(Tag("DRAWBARS", com.thorbox.app.synth.drawbarLabel(k.tone))) }
        val marks = remember { listOf("16", "", "8", "4", "", "2", "", "", "1").mapIndexedNotNull { i, s -> if (s.isEmpty()) null else Mark(s, (i + 0.5f) / 9f) } }
        DotPicture(tel, "Organ", tags, marks, modifier) { paintDrawbars(k.tone, onLevel(tel)) }
        return
    }
    val ring = if (k.model == 0) 0.4f + 6f * k.decay else 0.3f + 3f * k.decay; val bell = 0.05f + 0.25f * k.tone
    val tags = remember(k) { listOf(Tag("RINGS", secs(ring * 1000f)), Tag("BELL", secs(bell * 1000f))) }
    DotPicture(tel, "Ring", tags, NONE, modifier) { val ms = clock.ms(tel); paintRing(k.tone, ring, bell, 3f, if (ms < 0f) -1f else ms / 3000f) }
}

/** FILTER: its true response, kind and resonance included; the outline is the knob, the lit curve where it stands now. */
@Composable
fun FilterViz(patch: SynthPatch, tel: SynthTelemetry, modifier: Modifier) {
    val note = 60
    val rest = WaveMath.cutoffAt(patch, note, patch.filterEnv.sustain); val peak = WaveMath.cutoffAt(patch, note, 1f)
    val kind = patch.voice.filterType.coerceIn(0, 4)
    val tags = remember(patch.cutoffHz, patch.filterEnvAmount, kind, patch.filterEnv.sustain) {
        listOf(Tag("", FILTER_TYPES[kind]), if (abs(patch.filterEnvAmount) < 0.01f) Tag("STAYS AT", SynthParams.fmtHz(patch.cutoffHz)) else Tag("ENV", "${SynthParams.fmtHz(peak)} › ${SynthParams.fmtHz(rest)}"))
    }
    DotPicture(tel, "Filter", tags, DECADES, modifier) {
        val live = tel.activeVoices > 0
        paintFilter(kind, patch.resonance, patch.cutoffHz, if (live) tel.cutoffHz.coerceIn(20f, 20000f) else patch.cutoffHz, peak, onLevel(tel))
    }
}

/** AMP and F·ENV: the envelope's real curve, the sounding note riding it at its real level. */
@Composable
fun EnvViz(patch: SynthPatch, tel: SynthTelemetry, amp: Boolean, modifier: Modifier) {
    val env = if (amp) patch.ampEnv else patch.filterEnv
    val spans = remember(env) { FloatArray(4).also { WaveMath.envSpans(env, it) } }
    val tags = remember(patch.ampEnv, patch.filterEnv, patch.cutoffHz, patch.filterEnvAmount, amp) {
        if (amp) listOf(Tag("SETTLES IN", secs(env.attackMs + env.decayMs)), Tag("TAIL", secs(env.releaseMs)))
        else listOf(Tag("CUTOFF", SynthParams.fmtHz(patch.cutoffHz)), Tag("TO", SynthParams.fmtHz(WaveMath.cutoffAt(patch, 60, 1f))))
    }
    val marks = remember(env) { listOf(Mark("A", spans[0] / 2f), Mark("D", spans[0] + spans[1] / 2f), Mark("S", spans[0] + spans[1] + spans[2] / 2f), Mark("R", 1f - spans[3] / 2f)) }
    DotPicture(tel, if (amp) "Loudness envelope" else "Filter envelope", tags, marks, modifier) {
        if (amp) paintEnv(env, spans, tel.ampStage, tel.ampStageTime, tel.ampLevel) else paintEnv(env, spans, tel.fenvStage, tel.fenvStageTime, tel.fenvLevel)
    }
}

/** LFO: what it does over a beat (or a bar, when it's slow), in time with the song, and what it moves by how much. */
@Composable
fun LfoViz(patch: SynthPatch, tel: SynthTelemetry, modifier: Modifier) {
    val l = patch.lfo; val bpm = tel.bpm.floatValue
    val hz = if (l.sync > 0) com.thorbox.app.synth.hzFromSync(l.sync, bpm) else l.rateHz
    val beats = WaveMath.lfoBeats(hz, bpm); val turns = hz * beats * 60f / bpm
    val tags = remember(l, bpm) {
        val by = when (l.target) {
            LfoTarget.PITCH -> String.format(Locale.US, "%.1f st", 2f * l.depth); LfoTarget.CUTOFF -> String.format(Locale.US, "%.1f oct", 4f * l.depth)
            LfoTarget.AMP -> "${(l.depth * 100f).roundToInt()}%"; LfoTarget.SHAPE -> "${(l.depth * 50f).roundToInt()}%"
        }
        listOf(Tag(l.target.name, by), Tag(if (beats == 1) "IN A BEAT" else "IN A BAR", String.format(Locale.US, "×%.1f", turns)))
    }
    val marks = remember(beats) { if (beats == 4) listOf(Mark("1", 0f), Mark("2", 0.25f), Mark("3", 0.5f), Mark("4", 0.75f)) else listOf(Mark("1 BEAT", 0f)) }
    val ball = remember { FloatArray(2) }                          // whole turns so far, the last phase
    DotPicture(tel, "LFO", tags, marks, modifier) {
        val ph = tel.lfoPhase
        if (ph < ball[1] - 0.001f) ball[0] = if (ball[0] + 1f >= turns) 0f else ball[0] + 1f
        ball[1] = ph
        paintLfo(l.shape.ordinal, l.depth, turns, beats, if (tel.activeVoices > 0) ball[0] + ph else -1f)
    }
}

/** PITCH: the fall onto the note, and both octaves. FM: how the brightness fades (TONE). KEYS: the tremolo (TREM). */
@Composable
fun PitchViz(patch: SynthPatch, tel: SynthTelemetry, modifier: Modifier) {
    val clock = remember { NoteClock() }
    if (patch.keys.on) {
        val k = patch.keys
        val tags = remember(k) { if (k.trem <= 0f) listOf(Tag("TREMOLO", "OFF")) else if (k.model == 1) listOf(Tag("TREMOLO", "BOTH SIDES")) else listOf(Tag("", "LEFT"), Tag("", "RIGHT UNDER")) }
        DotPicture(tel, "Tremolo", tags, NONE, modifier) { t -> paintTrem(k.model, k.trem, k.tremHz, if (tel.activeVoices > 0) t * k.tremHz else 0f) }
        return
    }
    if (patch.fm.on) {
        val f = patch.fm; val span = max(200f, f.decayMs * 1.5f)
        val tags = remember(f) { listOf(Tag("FADES IN", secs(f.decayMs)), Tag("SHOWN", secs(span))) }
        DotPicture(tel, "Tone", tags, NONE, modifier) { paintTone(f.tone, f.sustain, f.decayMs, span, clock.ms(tel)) }
        return
    }
    val v = patch.voice; val span = max(200f, v.pitchEnvDecayMs * 1.6f)
    val tags = remember(v, patch.osc1.octave, patch.osc2.octave) {
        (if (v.pitchEnvSemis == 0f) listOf(Tag("", "STARTS ON THE NOTE")) else listOf(Tag("STARTS", signed(v.pitchEnvSemis, "st")), Tag("LANDS IN", secs(v.pitchEnvDecayMs))))
    }
    val marks = remember { listOf(Mark("1", 0.855f), Mark("2", 0.96f)) }
    DotPicture(tel, "Pitch", tags, marks, modifier) { paintPitch(v.pitchEnvSemis, v.pitchEnvDecayMs, span, patch.osc1.octave, patch.osc2.octave, clock.ms(tel)) }
}

/** VOICE: glide, how many voices, what drive does to a sine, and the noise. */
@Composable
fun VoiceViz(patch: SynthPatch, tel: SynthTelemetry, modifier: Modifier) {
    val v = patch.voice
    val tags = remember(v.glideMs, v.mono) { listOf(Tag("GLIDE", if (v.glideMs <= 0f) "OFF" else secs(v.glideMs)), Tag("", if (v.mono) "ONE VOICE" else "16 VOICES")) }
    val marks = remember { listOf(Mark("DRIVE", 0.24f), Mark("NOISE", 0.76f)) }
    DotPicture(tel, "Voice", tags, marks, modifier) { t -> paintVoice(patch, tel.activeVoices, onLevel(tel), t) }
}

/** WIDE: the UNISON voices where they stand and how far they're detuned, CHORUS, SUB. */
@Composable
fun WideViz(patch: SynthPatch, tel: SynthTelemetry, modifier: Modifier) {
    val v = patch.voice
    val tags = remember(v.unison, v.spread, v.chorus) {
        val n = v.unison.coerceIn(1, 4)
        listOf(if (n == 1) Tag("UNISON", "OFF") else Tag("×$n", "${(2f * WaveMath.unisonCents(n - 1, n, v.spread)).roundToInt()} ct APART"), Tag("CHORUS", if (v.chorus <= 0f) "OFF" else "ON"))
    }
    val marks = remember { listOf(Mark("LEFT", 0.03f), Mark("RIGHT", 0.57f), Mark("SUB", 0.83f)) }
    DotPicture(tel, "Width", tags, marks, modifier) { t -> paintWide(patch, onLevel(tel), t) }
}

/** TAPE: the pitch of three held notes over four seconds, hiss behind, and the drive's curve. */
@Composable
fun TapeViz(patch: SynthPatch, tel: SynthTelemetry, modifier: Modifier) {
    val v = patch.voice
    val tags = remember(v.wow, v.flutter) {
        val c = WaveMath.wowCents(v.wow) + WaveMath.flutterCents(v.flutter)
        listOf(Tag("DRIFT", if (c < 0.5f) "NONE" else "${c.roundToInt()} ct"), Tag("", "DRIVE"))
    }
    val marks = remember { listOf(Mark("4 SECONDS", 0.37f)) }
    DotPicture(tel, "Tape", tags, marks, modifier) { t -> paintTape(patch, t) }
}

/** VOX: the mouth on its vowel, the octave, and each singer's wobble. */
@Composable
fun VoxViz(patch: SynthPatch, tel: SynthTelemetry, modifier: Modifier) {
    val x = patch.vox
    val tags = remember(x, patch.voice.unison) { listOf(if (x.level <= 0f) Tag("VOICE", "OFF") else Tag("SINGS", vowelLabel(x.vowel)), Tag("SINGERS", "${patch.voice.unison.coerceIn(1, 4)}")) }
    val marks = remember { listOf(Mark("OCT", 0.56f)) }
    DotPicture(tel, "Voice", tags, marks, modifier) { t -> paintVox(patch, onLevel(tel), t) }
}
