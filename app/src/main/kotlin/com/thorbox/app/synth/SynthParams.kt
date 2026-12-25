// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.synth

import com.thorbox.model.LfoShape
import com.thorbox.model.LfoTarget
import com.thorbox.model.MOD_SLOTS
import com.thorbox.model.ModSource
import com.thorbox.model.SynthPatch
import java.util.Locale
import kotlin.math.cbrt
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/** The four encoder colours, TE-style: every page maps its 4 params to the same 4 colours,
 *  and the page's animation draws each param in its encoder's colour. */
enum class EncoderColor { BLUE, GREEN, WHITE, ORANGE }

/** Engine param ids. These MUST match `synth::Param` in Synth.h. */
object SynthId {
    const val OSC1_SHAPE = 0; const val OSC2_SHAPE = 1; const val OSC2_DETUNE = 2; const val OSC_MIX = 3
    const val OSC1_OCT = 4; const val OSC2_OCT = 5
    const val CUTOFF = 6; const val RESO = 7; const val FENV_AMT = 8; const val KEYTRACK = 9
    const val AMP_A = 10; const val AMP_D = 11; const val AMP_S = 12; const val AMP_R = 13
    const val FENV_A = 14; const val FENV_D = 15; const val FENV_S = 16; const val FENV_R = 17
    const val LFO_RATE = 18; const val LFO_DEPTH = 19; const val LFO_SHAPE = 20; const val LFO_TARGET = 21
    const val GAIN = 22
    const val PENV_AMT = 23; const val PENV_DECAY = 24; const val GLIDE = 25; const val MONO = 26
    const val DRIVE = 27; const val NOISE = 28
    const val UNISON = 29; const val SPREAD = 30; const val FILTER_TYPE = 31; const val SUB = 32; const val CHORUS = 33
    const val ENGINE = 34; const val FM_ALGO = 35; const val FM_RATIO_A = 36; const val FM_RATIO_B = 37
    const val FM_INDEX = 38; const val FM_FEEDBACK = 39; const val FM_DECAY = 40; const val FM_SUSTAIN = 41
    const val KEYS_MODEL = 42; const val KEYS_TONE = 43; const val KEYS_BARK = 44; const val KEYS_TREM = 45; const val KEYS_TREM_HZ = 46; const val KEYS_DECAY = 47
    const val WOW = 48; const val FLUTTER = 49
    const val VOX_LEVEL = 50; const val VOX_VOWEL = 51; const val VOX_OCT = 52; const val VOX_VIBRATO = 53
    const val LFO_SYNC = 54
    const val LFO2_RATE = 55; const val LFO2_DEPTH = 56; const val LFO2_SHAPE = 57; const val LFO2_SYNC = 58; const val LFO2_FADE = 59
    /** The matrix: slot k's source, destination and amount are MOD1_SRC + 3k, + 1 and + 2. */
    const val MOD1_SRC = 60
    /** The params a patch sets. The engine has one more, [WHEEL], that belongs to the performance, not the patch. */
    const val COUNT = 72
    const val WHEEL = 72
}

/** One knob: normalized 0..1 position ↔ patch field, with a display string. */
class Knob(
    val label: String,
    val color: EncoderColor,
    val get: (SynthPatch) -> Float,
    val set: (SynthPatch, Float) -> SynthPatch,
    val format: (SynthPatch) -> String,
    /** A two-sided knob: its middle is "nothing", and its ring lights from there. */
    val mid: Boolean = false,
)

// New pages go at the end: automation lanes are saved by page index.
enum class SynthPage(val label: String) { OSC("OSC"), FILTER("FILTER"), AMP("AMP"), FENV("F·ENV"), LFO("LFO"), PITCH("PITCH"), VOICE("VOICE"), WIDE("WIDE"), TAPE("TAPE"), VOX("VOX"),
    LFO2("LFO 2"), MOD("MATRIX"), MACRO("PLAY") }

/** The filter's kinds, in engine order (synth::FilterKind). */
val FILTER_TYPES = listOf("LP12", "LP24", "HP", "BP", "NOTCH")

/** The FM engine's algorithms and ratios (engine order: synth::kFmRatios). */
val FM_ALGOS = listOf("STACK", "PAIR", "KEYS")
val FM_RATIOS = listOf(0.5f, 1f, 1.41421f, 2f, 3f, 3.5f, 4f, 5f, 7f, 9f, 11f, 14f)

/** The synth's engine as its switch says it: ANALOG (Cool Cat), FM (Pollo Asada) or KEYS (the capybara). */
fun engineLabel(p: SynthPatch) = if (p.keys.on) "KEYS" else if (p.fm.on) "FM" else "ANALOG"

/** Line [k] of the patch's mod matrix (an empty one if it has fewer). */
fun SynthPatch.slot(k: Int): com.thorbox.model.ModSlot = mods.getOrNull(k) ?: com.thorbox.model.ModSlot()
/** The patch with line [k] of its matrix replaced (no empty lines kept at the end, so "nothing assigned" is always the same patch). */
fun SynthPatch.withSlot(k: Int, s: com.thorbox.model.ModSlot): SynthPatch {
    if (k !in 0 until MOD_SLOTS) return this
    val list = MutableList(MOD_SLOTS) { slot(it) }
    list[k] = s
    return copy(mods = list.dropLastWhile { it == com.thorbox.model.ModSlot() })
}

/** The KEYS engine's models (engine order). */
val KEYS_MODELS = listOf("TINE", "REED", "TONEWHEEL")
/** TONEWHEEL's TONE as the registration it's nearest to. */
/** VOX's vowel as it sounds: the vowel it's nearest to, or the two it sits between. */
fun vowelLabel(v: Float): String {
    val names = arrayOf("OOH", "AH", "MM")
    val x = v.coerceIn(0f, 2f); val i = x.toInt().coerceAtMost(1); val f = x - i
    return when { f < 0.1f -> names[i]; f > 0.9f -> names[i + 1]; else -> "${names[i]}›${names[i + 1]}" }
}
/** The tempo divisions a synced LFO steps through, slow to fast (engine order: synth::kSyncBeats, 1-based there). */
val SYNC_BEATS = listOf(16f, 8f, 4f, 2f, 1.5f, 1f, 0.75f, 2f / 3f, 0.5f, 1f / 3f, 0.25f, 1f / 6f, 0.125f)
val SYNC_LABELS = listOf("4 BARS", "2 BARS", "1 BAR", "1/2", "1/4.", "1/4", "1/8.", "1/4T", "1/8", "1/8T", "1/16", "1/16T", "1/32")
/** The division (1..13) nearest to [hz] at [bpm], and back. */
fun syncFromHz(hz: Float, bpm: Float): Int { val beats = ln(bpm / 60f / hz.coerceAtLeast(0.01f)); return 1 + SYNC_BEATS.indices.minBy { kotlin.math.abs(ln(SYNC_BEATS[it]) - beats) } }
fun hzFromSync(sync: Int, bpm: Float): Float = (bpm / 60f / SYNC_BEATS[(sync - 1).coerceIn(0, SYNC_BEATS.size - 1)]).coerceIn(0.05f, 20f)

fun drawbarLabel(tone: Float) = when { tone < 0.17f -> "JAZZ"; tone < 0.5f -> "GOSPEL"; tone < 0.83f -> "ROCK"; else -> "FULL" }

object SynthParams {
    // ---- curves (normalized ↔ physical) ----
    fun hzFromN(n: Float) = 20f * 1000f.pow(n.coerceIn(0f, 1f))                  // 20 Hz … 20 kHz
    fun nFromHz(hz: Float) = (ln(hz / 20f) / ln(1000f)).coerceIn(0f, 1f)
    fun msFromN(n: Float) = 1f + 9999f * n.coerceIn(0f, 1f).pow(3)                // 1 ms … 10 s, fine at the short end
    fun nFromMs(ms: Float) = cbrt(((ms - 1f) / 9999f).coerceIn(0f, 1f))
    fun lfoHzFromN(n: Float) = 0.05f * 400f.pow(n.coerceIn(0f, 1f))                // 0.05 … 20 Hz
    fun nFromLfoHz(hz: Float) = (ln(hz / 0.05f) / ln(400f)).coerceIn(0f, 1f)

    fun shapeName(s: Float): String {
        val names = arrayOf("SIN", "TRI", "SAW", "SQR")
        val x = s.coerceIn(0f, 1f) * 3f
        val i = x.toInt().coerceAtMost(2)
        val f = x - i
        return when { f < 0.08f -> names[i]; f > 0.92f -> names[i + 1]; else -> "${names[i]}›${names[i + 1]}" }
    }
    fun fmtHz(hz: Float) = if (hz >= 1000f) String.format(Locale.US, "%.1fk", hz / 1000f) else "${hz.roundToInt()}"
    fun fmtMs(ms: Float) = if (ms >= 1000f) String.format(Locale.US, "%.2fs", ms / 1000f) else "${ms.roundToInt()}ms"
    private fun pct(v: Float) = "${(v * 100).roundToInt()}%"
    private fun signedPct(v: Float) = String.format(Locale.US, "%+d%%", (v * 100).roundToInt())

    val pages: Map<SynthPage, List<Knob>> = mapOf(
        SynthPage.OSC to listOf(
            Knob("SHAPE 1", EncoderColor.BLUE, { it.osc1.shape }, { p, n -> p.copy(osc1 = p.osc1.copy(shape = n)) }, { shapeName(it.osc1.shape) }),
            Knob("SHAPE 2", EncoderColor.GREEN, { it.osc2.shape }, { p, n -> p.copy(osc2 = p.osc2.copy(shape = n)) }, { shapeName(it.osc2.shape) }),
            Knob("DETUNE", EncoderColor.WHITE, { (it.osc2.detuneCents + 100f) / 200f },
                { p, n -> p.copy(osc2 = p.osc2.copy(detuneCents = (n * 200f - 100f).roundToInt().toFloat())) },
                { String.format(Locale.US, "%+dct", it.osc2.detuneCents.roundToInt()) }, mid = true),
            Knob("MIX", EncoderColor.ORANGE, { it.oscMix }, { p, n -> p.copy(oscMix = n) },
                { "${(100 - it.oscMix * 100).roundToInt()}·${(it.oscMix * 100).roundToInt()}" }),
        ),
        SynthPage.FILTER to listOf(
            Knob("CUTOFF", EncoderColor.BLUE, { nFromHz(it.cutoffHz) }, { p, n -> p.copy(cutoffHz = hzFromN(n)) }, { fmtHz(it.cutoffHz) }),
            Knob("RESO", EncoderColor.GREEN, { it.resonance }, { p, n -> p.copy(resonance = n) }, { pct(it.resonance) }),
            Knob("ENV AMT", EncoderColor.WHITE, { (it.filterEnvAmount + 1f) / 2f }, { p, n -> p.copy(filterEnvAmount = n * 2f - 1f) }, { signedPct(it.filterEnvAmount) }, mid = true),
            Knob("KEY TRK", EncoderColor.ORANGE, { it.keyTracking }, { p, n -> p.copy(keyTracking = n) }, { pct(it.keyTracking) }),
        ),
        SynthPage.AMP to adsrKnobs(amp = true),
        SynthPage.FENV to adsrKnobs(amp = false),
        SynthPage.LFO to listOf(
            Knob("RATE", EncoderColor.BLUE, { rateN(it.lfo.rateHz, it.lfo.sync) },
                { p, n -> p.copy(lfo = if (p.lfo.sync > 0) p.lfo.copy(sync = syncFromN(n)) else p.lfo.copy(rateHz = lfoHzFromN(n))) },
                { rateLabel(it.lfo.rateHz, it.lfo.sync) }),
            Knob("DEPTH", EncoderColor.GREEN, { it.lfo.depth }, { p, n -> p.copy(lfo = p.lfo.copy(depth = n)) }, { pct(it.lfo.depth) }),
            Knob("WAVE", EncoderColor.WHITE, { it.lfo.shape.ordinal / 4f },
                { p, n -> p.copy(lfo = p.lfo.copy(shape = LfoShape.entries[(n * 4f).roundToInt().coerceIn(0, 4)])) },
                { LFO_WAVES[it.lfo.shape.ordinal] }),
            Knob("TARGET", EncoderColor.ORANGE, { it.lfo.target.ordinal / 3f },
                { p, n -> p.copy(lfo = p.lfo.copy(target = LfoTarget.entries[(n * 3f).roundToInt().coerceIn(0, 3)])) },
                { it.lfo.target.name }),
        ),
        SynthPage.PITCH to listOf(
            Knob("P.ENV", EncoderColor.BLUE, { (it.voice.pitchEnvSemis + 48f) / 96f },
                { p, n -> p.copy(voice = p.voice.copy(pitchEnvSemis = (n * 96f - 48f).roundToInt().toFloat())) },
                { String.format(Locale.US, "%+dst", it.voice.pitchEnvSemis.roundToInt()) }, mid = true),
            Knob("P.DECAY", EncoderColor.GREEN, { nFromMs(it.voice.pitchEnvDecayMs.coerceAtMost(5000f)) },
                { p, n -> p.copy(voice = p.voice.copy(pitchEnvDecayMs = msFromN(n).coerceAtMost(5000f))) }, { fmtMs(it.voice.pitchEnvDecayMs) }),
            Knob("OCT 1", EncoderColor.WHITE, { (it.osc1.octave + 3) / 6f },
                { p, n -> p.copy(osc1 = p.osc1.copy(octave = (n * 6f).roundToInt() - 3)) }, { String.format(Locale.US, "%+d", it.osc1.octave) }, mid = true),
            Knob("OCT 2", EncoderColor.ORANGE, { (it.osc2.octave + 3) / 6f },
                { p, n -> p.copy(osc2 = p.osc2.copy(octave = (n * 6f).roundToInt() - 3)) }, { String.format(Locale.US, "%+d", it.osc2.octave) }, mid = true),
        ),
        SynthPage.VOICE to listOf(
            Knob("GLIDE", EncoderColor.BLUE, { cbrt(it.voice.glideMs / 2000f) },
                { p, n -> p.copy(voice = p.voice.copy(glideMs = if (n < 0.02f) 0f else 2000f * n * n * n)) },
                { if (it.voice.glideMs <= 0f) "OFF" else fmtMs(it.voice.glideMs) }),
            Knob("MONO", EncoderColor.GREEN, { if (it.voice.mono) 1f else 0f },
                { p, n -> p.copy(voice = p.voice.copy(mono = n >= 0.5f)) }, { if (it.voice.mono) "MONO" else "POLY" }),
            Knob("DRIVE", EncoderColor.WHITE, { it.voice.drive }, { p, n -> p.copy(voice = p.voice.copy(drive = n)) }, { pct(it.voice.drive) }),
            Knob("NOISE", EncoderColor.ORANGE, { it.voice.noise }, { p, n -> p.copy(voice = p.voice.copy(noise = n)) }, { pct(it.voice.noise) }),
        ),
        SynthPage.WIDE to listOf(
            Knob("UNISON", EncoderColor.BLUE, { (it.voice.unison - 1) / 3f },
                { p, n -> p.copy(voice = p.voice.copy(unison = 1 + (n * 3f).roundToInt().coerceIn(0, 3))) },
                { if (it.voice.unison <= 1) "OFF" else "×${it.voice.unison}" }),
            Knob("SPREAD", EncoderColor.GREEN, { it.voice.spread }, { p, n -> p.copy(voice = p.voice.copy(spread = n)) }, { pct(it.voice.spread) }),
            Knob("CHORUS", EncoderColor.WHITE, { it.voice.chorus }, { p, n -> p.copy(voice = p.voice.copy(chorus = if (n < 0.02f) 0f else n)) },
                { if (it.voice.chorus <= 0f) "OFF" else pct(it.voice.chorus) }),
            Knob("SUB", EncoderColor.ORANGE, { it.voice.sub }, { p, n -> p.copy(voice = p.voice.copy(sub = if (n < 0.02f) 0f else n)) },
                { if (it.voice.sub <= 0f) "OFF" else pct(it.voice.sub) }),
        ),
        // TAPE: the pitch drift, plus the VOICE page's NOISE (hiss) and DRIVE (saturation) where a tape has them
        SynthPage.TAPE to listOf(
            Knob("WOW", EncoderColor.BLUE, { it.voice.wow }, { p, n -> p.copy(voice = p.voice.copy(wow = if (n < 0.02f) 0f else n)) },
                { if (it.voice.wow <= 0f) "OFF" else pct(it.voice.wow) }),
            Knob("FLUTTER", EncoderColor.GREEN, { it.voice.flutter }, { p, n -> p.copy(voice = p.voice.copy(flutter = if (n < 0.02f) 0f else n)) },
                { if (it.voice.flutter <= 0f) "OFF" else pct(it.voice.flutter) }),
            Knob("HISS", EncoderColor.WHITE, { it.voice.noise }, { p, n -> p.copy(voice = p.voice.copy(noise = n)) }, { pct(it.voice.noise) }),
            Knob("DRIVE", EncoderColor.ORANGE, { it.voice.drive }, { p, n -> p.copy(voice = p.voice.copy(drive = n)) }, { pct(it.voice.drive) }),
        ),
        SynthPage.VOX to listOf(
            Knob("VOX", EncoderColor.BLUE, { it.vox.level }, { p, n -> p.copy(vox = p.vox.copy(level = if (n < 0.02f) 0f else n)) },
                { if (it.vox.level <= 0f) "OFF" else if (it.vox.level >= 0.98f) "VOICE" else pct(it.vox.level) }),
            Knob("VOWEL", EncoderColor.GREEN, { it.vox.vowel / 2f }, { p, n -> p.copy(vox = p.vox.copy(vowel = n * 2f)) }, { vowelLabel(it.vox.vowel) }),
            Knob("OCTAVE", EncoderColor.WHITE, { (it.vox.octave + 2) / 4f },
                { p, n -> p.copy(vox = p.vox.copy(octave = (n * 4f).roundToInt().coerceIn(0, 4) - 2)) }, { String.format(Locale.US, "%+d", it.vox.octave) }, mid = true),
            Knob("VIBRATO", EncoderColor.ORANGE, { it.vox.vibrato }, { p, n -> p.copy(vox = p.vox.copy(vibrato = n)) }, { pct(it.vox.vibrato) }),
        ),
    )

    private val LFO_WAVES = arrayOf("SIN", "TRI", "SAW", "SQR", "S&H")
    private fun rateN(hz: Float, sync: Int) = if (sync > 0) (sync - 1) / (SYNC_BEATS.size - 1f) else nFromLfoHz(hz)
    private fun syncFromN(n: Float) = 1 + (n.coerceIn(0f, 1f) * (SYNC_BEATS.size - 1)).roundToInt()
    private fun rateLabel(hz: Float, sync: Int) = if (sync > 0) SYNC_LABELS[(sync - 1).coerceIn(0, SYNC_LABELS.size - 1)] else String.format(Locale.US, "%.2fHz", hz)

    /** LFO 2, the matrix's four depths and the four macros. */
    private val motionPages: Map<SynthPage, List<Knob>> by lazy {
        mapOf(
            SynthPage.LFO2 to listOf(
                Knob("RATE 2", EncoderColor.BLUE, { rateN(it.lfo2.rateHz, it.lfo2.sync) },
                    { p, n -> p.copy(lfo2 = if (p.lfo2.sync > 0) p.lfo2.copy(sync = syncFromN(n)) else p.lfo2.copy(rateHz = lfoHzFromN(n))) },
                    { rateLabel(it.lfo2.rateHz, it.lfo2.sync) }),
                Knob("DEPTH 2", EncoderColor.GREEN, { it.lfo2.depth }, { p, n -> p.copy(lfo2 = p.lfo2.copy(depth = n)) }, { pct(it.lfo2.depth) }),
                Knob("WAVE 2", EncoderColor.WHITE, { it.lfo2.shape.ordinal / 4f },
                    { p, n -> p.copy(lfo2 = p.lfo2.copy(shape = LfoShape.entries[(n * 4f).roundToInt().coerceIn(0, 4)])) }, { LFO_WAVES[it.lfo2.shape.ordinal] }),
                Knob("FADE", EncoderColor.ORANGE, { cbrt((it.lfo2.fadeMs / 5000f).coerceIn(0f, 1f)) },
                    { p, n -> p.copy(lfo2 = p.lfo2.copy(fadeMs = if (n < 0.02f) 0f else 5000f * n * n * n)) },
                    { if (it.lfo2.fadeMs <= 0f) "OFF" else fmtMs(it.lfo2.fadeMs) }),
            ),
            SynthPage.MOD to List(MOD_SLOTS) { k ->
                Knob("MOD ${k + 1}", EncoderColor.entries[k], { (it.slot(k).depth + 1f) / 2f },
                    { p, n -> p.withSlot(k, p.slot(k).copy(depth = snapMid(n) * 2f - 1f)) }, { if (it.slot(k).source == ModSource.OFF) "OFF" else signedPct(it.slot(k).depth) }, mid = true)
            },
        )
    }
    /** The middle of a two-sided knob is a real place: within a hair of it is it (so MIDI's 64 and a slow turn both land there). */
    fun snapMid(n: Float) = if (kotlin.math.abs(n - 0.5f) < 0.012f) 0.5f else n.coerceIn(0f, 1f)

    /** The macros on this sound's PLAY page, as knobs named for what they do. */
    private fun macroKnobs(p: SynthPatch): List<Knob> = Macros.of(p).mapIndexed { k, m ->
        Knob(m.name, EncoderColor.entries[k], { Macros.of(it).getOrNull(k)?.pos ?: Macros.HOME }, { q, n -> Macros.turn(q, k, n) },
            { Macros.of(it).getOrNull(k)?.let(Macros::label) ?: "" }, mid = true)
    }

    /** Every knob a macro (or anything else that names a parameter) can move, by a key that never changes: saved in patches. */
    val byKey: Map<String, Knob> by lazy {
        fun k(p: SynthPage, i: Int) = pages.getValue(p)[i]
        fun f(p: SynthPage, i: Int) = fmPages.getValue(p)[i]
        fun e(p: SynthPage, i: Int) = keysPages.getValue(p)[i]
        fun m(i: Int) = motionPages.getValue(SynthPage.LFO2)[i]
        mapOf(
            "shape1" to k(SynthPage.OSC, 0), "shape2" to k(SynthPage.OSC, 1), "detune" to k(SynthPage.OSC, 2), "mix" to k(SynthPage.OSC, 3),
            "cutoff" to k(SynthPage.FILTER, 0), "reso" to k(SynthPage.FILTER, 1), "envAmt" to k(SynthPage.FILTER, 2),
            "attack" to k(SynthPage.AMP, 0), "decay" to k(SynthPage.AMP, 1), "sustain" to k(SynthPage.AMP, 2), "release" to k(SynthPage.AMP, 3),
            "fAttack" to k(SynthPage.FENV, 0), "fDecay" to k(SynthPage.FENV, 1),
            "lfoRate" to k(SynthPage.LFO, 0), "lfoDepth" to k(SynthPage.LFO, 1), "lfo2Rate" to m(0), "lfo2Depth" to m(1),
            "pitchEnv" to k(SynthPage.PITCH, 0), "pitchDecay" to k(SynthPage.PITCH, 1),
            "glide" to k(SynthPage.VOICE, 0), "drive" to k(SynthPage.VOICE, 2), "noise" to k(SynthPage.VOICE, 3),
            "spread" to k(SynthPage.WIDE, 1), "chorus" to k(SynthPage.WIDE, 2), "sub" to k(SynthPage.WIDE, 3),
            "wow" to k(SynthPage.TAPE, 0), "flutter" to k(SynthPage.TAPE, 1),
            "vox" to k(SynthPage.VOX, 0), "vowel" to k(SynthPage.VOX, 1), "vibrato" to k(SynthPage.VOX, 3),
            "fmTone" to f(SynthPage.PITCH, 0), "fmDecay" to f(SynthPage.PITCH, 1), "fmHold" to f(SynthPage.PITCH, 2), "fmBite" to f(SynthPage.OSC, 3),
            "keysTone" to e(SynthPage.OSC, 1), "keysBark" to e(SynthPage.OSC, 2), "keysDecay" to e(SynthPage.OSC, 3),
            "keysTrem" to e(SynthPage.PITCH, 0), "keysSpeed" to e(SynthPage.PITCH, 1),
        )
    }

    private fun ratioLabel(i: Int) = FM_RATIOS[i.coerceIn(0, 11)].let { r -> if (r == r.roundToInt().toFloat()) "×${r.roundToInt()}" else if (i == 2) "×√2" else "×$r" }

    /** In FM mode the OSC page becomes FM and the PITCH page TONE (same slots, so automation follows the slot). */
    private val fmPages: Map<SynthPage, List<Knob>> by lazy {
        mapOf(
            SynthPage.OSC to listOf(
                Knob("ALGO", EncoderColor.BLUE, { it.fm.algo / 2f }, { p, n -> p.copy(fm = p.fm.copy(algo = (n * 2f).roundToInt().coerceIn(0, 2))) },
                    { FM_ALGOS[it.fm.algo.coerceIn(0, 2)] }),
                Knob("RATIO A", EncoderColor.GREEN, { it.fm.ratioA / 11f }, { p, n -> p.copy(fm = p.fm.copy(ratioA = (n * 11f).roundToInt().coerceIn(0, 11))) },
                    { ratioLabel(it.fm.ratioA) }),
                Knob("RATIO B", EncoderColor.WHITE, { it.fm.ratioB / 11f }, { p, n -> p.copy(fm = p.fm.copy(ratioB = (n * 11f).roundToInt().coerceIn(0, 11))) },
                    { ratioLabel(it.fm.ratioB) }),
                Knob("BITE", EncoderColor.ORANGE, { it.fm.bite }, { p, n -> p.copy(fm = p.fm.copy(bite = n)) }, { pct(it.fm.bite) }),
            ),
            SynthPage.PITCH to listOf(
                Knob("TONE", EncoderColor.BLUE, { it.fm.tone }, { p, n -> p.copy(fm = p.fm.copy(tone = n)) }, { pct(it.fm.tone) }),
                Knob("T.DECAY", EncoderColor.GREEN, { nFromMs(it.fm.decayMs.coerceAtMost(8000f)) },
                    { p, n -> p.copy(fm = p.fm.copy(decayMs = msFromN(n).coerceIn(5f, 8000f))) }, { fmtMs(it.fm.decayMs) }),
                Knob("T.HOLD", EncoderColor.WHITE, { it.fm.sustain }, { p, n -> p.copy(fm = p.fm.copy(sustain = n)) }, { pct(it.fm.sustain) }),
                pages.getValue(SynthPage.PITCH)[2].let { o -> Knob("OCTAVE", EncoderColor.ORANGE, o.get, o.set, o.format, mid = true) },
            ),
        )
    }

    /** In KEYS mode (the capybara) the OSC page becomes KEYS and the PITCH page TREM. */
    private val keysPages: Map<SynthPage, List<Knob>> by lazy {
        mapOf(
            SynthPage.OSC to listOf(
                Knob("MODEL", EncoderColor.BLUE, { it.keys.model / 2f }, { p, n -> p.copy(keys = p.keys.copy(model = (n * 2f).roundToInt().coerceIn(0, 2))) },
                    { KEYS_MODELS[it.keys.model.coerceIn(0, 2)] }),
                Knob("TONE", EncoderColor.GREEN, { it.keys.tone }, { p, n -> p.copy(keys = p.keys.copy(tone = n)) },
                    { if (it.keys.model == 2) drawbarLabel(it.keys.tone) else pct(it.keys.tone) }),
                Knob("BARK", EncoderColor.WHITE, { it.keys.bark }, { p, n -> p.copy(keys = p.keys.copy(bark = n)) }, { pct(it.keys.bark) }),
                Knob("DECAY", EncoderColor.ORANGE, { it.keys.decay }, { p, n -> p.copy(keys = p.keys.copy(decay = n)) },
                    { if (it.keys.model == 2) (if (it.keys.decay < 0.02f) "PERC OFF" else "PERC ${pct(it.keys.decay)}") else pct(it.keys.decay) }),
            ),
            SynthPage.PITCH to listOf(
                Knob("TREM", EncoderColor.BLUE, { it.keys.trem }, { p, n -> p.copy(keys = p.keys.copy(trem = if (n < 0.02f) 0f else n)) },
                    { if (it.keys.trem <= 0f) "OFF" else pct(it.keys.trem) }),
                Knob("SPEED", EncoderColor.GREEN, { (it.keys.tremHz - 0.5f) / 9.5f }, { p, n -> p.copy(keys = p.keys.copy(tremHz = 0.5f + 9.5f * n)) },
                    { String.format(java.util.Locale.US, "%.1f Hz", it.keys.tremHz) }),
                pages.getValue(SynthPage.AMP)[3].let { o -> Knob("DAMPER", EncoderColor.WHITE, o.get, o.set, o.format) },
                pages.getValue(SynthPage.PITCH)[2].let { o -> Knob("OCTAVE", EncoderColor.ORANGE, o.get, o.set, o.format, mid = true) },
            ),
        )
    }

    /** The four knobs on [page] for [patch] (FM and KEYS modes swap two pages). */
    fun knobs(page: SynthPage, patch: SynthPatch): List<Knob> =
        if (page == SynthPage.MACRO) macroKnobs(patch) else motionPages[page] ?: (if (patch.keys.on) keysPages[page] else if (patch.fm.on) fmPages[page] else null) ?: pages.getValue(page)

    /** The tab's name for [page] ("FM" / "TONE" in FM mode). */
    fun pageLabel(page: SynthPage, patch: SynthPatch) = if (page == SynthPage.LFO) "LFO 1" else if (patch.keys.on) when (page) {
        SynthPage.OSC -> "BODY"; SynthPage.PITCH -> "TREM"; else -> page.label
    } else if (patch.fm.on) when (page) {
        SynthPage.OSC -> "FM"; SynthPage.PITCH -> "TONE"; else -> page.label
    } else page.label

    private fun adsrKnobs(amp: Boolean): List<Knob> {
        fun env(p: SynthPatch) = if (amp) p.ampEnv else p.filterEnv
        fun with(p: SynthPatch, e: com.thorbox.model.Adsr) = if (amp) p.copy(ampEnv = e) else p.copy(filterEnv = e)
        return listOf(
            Knob("ATTACK", EncoderColor.BLUE, { nFromMs(env(it).attackMs) }, { p, n -> with(p, env(p).copy(attackMs = msFromN(n))) }, { fmtMs(env(it).attackMs) }),
            Knob("DECAY", EncoderColor.GREEN, { nFromMs(env(it).decayMs) }, { p, n -> with(p, env(p).copy(decayMs = msFromN(n))) }, { fmtMs(env(it).decayMs) }),
            Knob("SUSTAIN", EncoderColor.WHITE, { env(it).sustain }, { p, n -> with(p, env(p).copy(sustain = n)) }, { pct(env(it).sustain) }),
            Knob("RELEASE", EncoderColor.ORANGE, { nFromMs(env(it).releaseMs) }, { p, n -> with(p, env(p).copy(releaseMs = msFromN(n))) }, { fmtMs(env(it).releaseMs) }),
        )
    }

    /** Patch → engine values, indexed by SynthId: the macros applied, clamped to the engine's accepted ranges. */
    fun toEngine(patch: SynthPatch, out: FloatArray) {
        val p = Macros.effective(patch)
        out[SynthId.OSC1_SHAPE] = p.osc1.shape.coerceIn(0f, 1f)
        out[SynthId.OSC2_SHAPE] = p.osc2.shape.coerceIn(0f, 1f)
        out[SynthId.OSC2_DETUNE] = p.osc2.detuneCents.coerceIn(-100f, 100f)
        out[SynthId.OSC_MIX] = p.oscMix.coerceIn(0f, 1f)
        out[SynthId.OSC1_OCT] = p.osc1.octave.coerceIn(-3, 3).toFloat()
        out[SynthId.OSC2_OCT] = p.osc2.octave.coerceIn(-3, 3).toFloat()
        out[SynthId.CUTOFF] = p.cutoffHz.coerceIn(20f, 20000f)
        out[SynthId.RESO] = p.resonance.coerceIn(0f, 1f)
        out[SynthId.FENV_AMT] = p.filterEnvAmount.coerceIn(-1f, 1f)
        out[SynthId.KEYTRACK] = p.keyTracking.coerceIn(0f, 1f)
        out[SynthId.AMP_A] = p.ampEnv.attackMs.coerceIn(0.5f, 10000f)
        out[SynthId.AMP_D] = p.ampEnv.decayMs.coerceIn(1f, 10000f)
        out[SynthId.AMP_S] = p.ampEnv.sustain.coerceIn(0f, 1f)
        out[SynthId.AMP_R] = p.ampEnv.releaseMs.coerceIn(1f, 10000f)
        out[SynthId.FENV_A] = p.filterEnv.attackMs.coerceIn(0.5f, 10000f)
        out[SynthId.FENV_D] = p.filterEnv.decayMs.coerceIn(1f, 10000f)
        out[SynthId.FENV_S] = p.filterEnv.sustain.coerceIn(0f, 1f)
        out[SynthId.FENV_R] = p.filterEnv.releaseMs.coerceIn(1f, 10000f)
        out[SynthId.LFO_RATE] = p.lfo.rateHz.coerceIn(0.05f, 20f)
        out[SynthId.LFO_DEPTH] = p.lfo.depth.coerceIn(0f, 1f)
        out[SynthId.LFO_SHAPE] = p.lfo.shape.ordinal.toFloat()
        out[SynthId.LFO_TARGET] = p.lfo.target.ordinal.toFloat()
        out[SynthId.GAIN] = p.gainDb.coerceIn(-40f, 6f)
        out[SynthId.PENV_AMT] = p.voice.pitchEnvSemis.coerceIn(-48f, 48f)
        out[SynthId.PENV_DECAY] = p.voice.pitchEnvDecayMs.coerceIn(1f, 5000f)
        out[SynthId.GLIDE] = p.voice.glideMs.coerceIn(0f, 2000f)
        out[SynthId.MONO] = if (p.voice.mono) 1f else 0f
        out[SynthId.DRIVE] = p.voice.drive.coerceIn(0f, 1f)
        out[SynthId.NOISE] = p.voice.noise.coerceIn(0f, 1f)
        out[SynthId.UNISON] = p.voice.unison.coerceIn(1, 4).toFloat()
        out[SynthId.SPREAD] = p.voice.spread.coerceIn(0f, 1f)
        out[SynthId.FILTER_TYPE] = p.voice.filterType.coerceIn(0, 4).toFloat()
        out[SynthId.SUB] = p.voice.sub.coerceIn(0f, 1f)
        out[SynthId.CHORUS] = p.voice.chorus.coerceIn(0f, 1f)
        out[SynthId.ENGINE] = if (p.keys.on) 2f else if (p.fm.on) 1f else 0f
        out[SynthId.FM_ALGO] = p.fm.algo.coerceIn(0, 2).toFloat()
        out[SynthId.FM_RATIO_A] = p.fm.ratioA.coerceIn(0, 11).toFloat()
        out[SynthId.FM_RATIO_B] = p.fm.ratioB.coerceIn(0, 11).toFloat()
        out[SynthId.FM_INDEX] = p.fm.tone.coerceIn(0f, 1f)
        out[SynthId.FM_FEEDBACK] = p.fm.bite.coerceIn(0f, 1f)
        out[SynthId.FM_DECAY] = p.fm.decayMs.coerceIn(5f, 8000f)
        out[SynthId.FM_SUSTAIN] = p.fm.sustain.coerceIn(0f, 1f)
        out[SynthId.KEYS_MODEL] = p.keys.model.coerceIn(0, 2).toFloat()
        out[SynthId.KEYS_TONE] = p.keys.tone.coerceIn(0f, 1f)
        out[SynthId.KEYS_BARK] = p.keys.bark.coerceIn(0f, 1f)
        out[SynthId.KEYS_TREM] = p.keys.trem.coerceIn(0f, 1f)
        out[SynthId.KEYS_TREM_HZ] = p.keys.tremHz.coerceIn(0.5f, 10f)
        out[SynthId.KEYS_DECAY] = p.keys.decay.coerceIn(0f, 1f)
        out[SynthId.WOW] = p.voice.wow.coerceIn(0f, 1f)
        out[SynthId.FLUTTER] = p.voice.flutter.coerceIn(0f, 1f)
        out[SynthId.VOX_LEVEL] = p.vox.level.coerceIn(0f, 1f)
        out[SynthId.VOX_VOWEL] = p.vox.vowel.coerceIn(0f, 2f)
        out[SynthId.VOX_OCT] = p.vox.octave.coerceIn(-2, 2).toFloat()
        out[SynthId.VOX_VIBRATO] = p.vox.vibrato.coerceIn(0f, 1f)
        out[SynthId.LFO_SYNC] = p.lfo.sync.coerceIn(0, SYNC_BEATS.size).toFloat()
        out[SynthId.LFO2_RATE] = p.lfo2.rateHz.coerceIn(0.05f, 20f)
        out[SynthId.LFO2_DEPTH] = p.lfo2.depth.coerceIn(0f, 1f)
        out[SynthId.LFO2_SHAPE] = p.lfo2.shape.ordinal.toFloat()
        out[SynthId.LFO2_SYNC] = p.lfo2.sync.coerceIn(0, SYNC_BEATS.size).toFloat()
        out[SynthId.LFO2_FADE] = p.lfo2.fadeMs.coerceIn(0f, 5000f)
        for (k in 0 until MOD_SLOTS) {
            val s = p.slot(k)
            out[SynthId.MOD1_SRC + 3 * k] = s.source.ordinal.toFloat()
            out[SynthId.MOD1_SRC + 3 * k + 1] = s.dest.ordinal.toFloat()
            out[SynthId.MOD1_SRC + 3 * k + 2] = s.depth.coerceIn(-1f, 1f)
        }
    }

    /** Same morph as the C++ oscillator (without band-limiting), for drawing. t in [0,1). */
    fun shapeSample(shape: Float, t: Float): Float {
        val x = shape.coerceIn(0f, 1f) * 3f
        val seg = x.toInt().coerceAtMost(2)
        val f = x - seg
        val sine = kotlin.math.sin(2f * Math.PI.toFloat() * t)
        val tri = 1f - 4f * kotlin.math.abs(t - 0.5f)
        val saw = 2f * t - 1f
        val sqr = if (t < 0.5f) 1f else -1f
        return when (seg) { 0 -> sine * (1 - f) + tri * f; 1 -> tri * (1 - f) + saw * f; else -> saw * (1 - f) + sqr * f }
    }
}
