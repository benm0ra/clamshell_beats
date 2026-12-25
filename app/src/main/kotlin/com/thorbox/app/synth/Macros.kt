// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.synth

import com.thorbox.model.Macro
import com.thorbox.model.MacroMove
import com.thorbox.model.SynthCategory
import com.thorbox.model.SynthPatch
import com.thorbox.model.guessCategory
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The PLAY page's four macros: big knobs named for what they do to THIS sound (COLOR, PUNCH, SLIDE, SPACE…), each
 * moving a handful of parameters together. The middle is the sound as saved, exactly; left and right are two
 * different directions, and the readout says which.
 *
 * They bend the patch on its way to the engine ([effective]) and never write into it, so EDIT's knobs stay where you
 * put them (their rings show the bend) and coming back to the middle is always coming back to the sound.
 *
 * Which four: a few signature sounds have their own ([tuned]); every other sound gets them from its family and its
 * engine ([derive]). The first time one is turned they are written into the patch with their ranges, so a saved
 * position means the same thing for good, even if the defaults here change later.
 */
object Macros {
    const val HOME = 0.5f
    const val COUNT = 4

    /** The four macros of [p]: its own if any has been moved, else the ones picked for it, at rest. */
    fun of(p: SynthPatch): List<Macro> = p.macros.takeIf { it.size == COUNT } ?: tuned(p) ?: derive(p)

    /** [p] with macro [k] at [n]. All four back in the middle = nothing kept: the patch as it was. */
    fun turn(p: SynthPatch, k: Int, n: Float): SynthPatch {
        val pos = SynthParams.snapMid(n)
        val list = of(p)
        if (k !in list.indices || list[k].pos == pos) return p
        val next = list.mapIndexed { i, m -> if (i == k) m.copy(pos = pos) else m }
        return p.copy(macros = if (next.all { it.pos == HOME }) emptyList() else next)
    }

    /** The patch the engine plays: every macro off its middle bends its parameters towards their ends. */
    fun effective(p: SynthPatch): SynthPatch {
        if (p.macros.none { it.pos != HOME }) return p
        var out = p
        for (m in p.macros) {
            val t = (m.pos.coerceIn(0f, 1f) - HOME) * 2f
            if (t == 0f) continue
            for (mv in m.moves) {
                val end = (if (t > 0f) mv.hi else mv.lo) ?: continue
                val knob = SynthParams.byKey[mv.param] ?: continue       // a newer version's parameter: leave it
                val base = knob.get(out)
                out = knob.set(out, (base + (end.coerceIn(0f, 1f) - base) * abs(t)).coerceIn(0f, 1f))
            }
        }
        return out
    }

    /** The macros' bend written into the patch, all four back in the middle: the same sound, ready for a different engine. */
    fun bake(p: SynthPatch): SynthPatch = if (p.macros.isEmpty()) p else effective(p).copy(macros = emptyList())

    /** What a macro's readout says: "BRIGHT 40", "DARK 15", or "AS IS" in the middle. */
    fun label(m: Macro): String {
        val pct = (abs(m.pos - HOME) * 200f).roundToInt()
        return if (pct == 0) "AS IS" else "${if (m.pos > HOME) m.more else m.less} $pct"
    }

    // ---------------------------------------------------------------- picking them

    private fun mv(param: String, lo: Number? = null, hi: Number? = null) = MacroMove(param, lo?.toFloat(), hi?.toFloat())

    /** The macros of [p] from its family and its engine. Ends are relative to where the patch already is, so none lands on a dead knob. */
    fun derive(p: SynthPatch): List<Macro> {
        fun at(key: String) = SynthParams.byKey.getValue(key).get(p)
        /** [down] below and [up] above where the patch has it. */
        fun rel(key: String, down: Float, up: Float) = at(key).let { MacroMove(key, (it - down).coerceIn(0f, 1f), (it + up).coerceIn(0f, 1f)) }

        val color = when {
            p.voice.filterType == 2 -> Macro("COLOR", "FULL", "THIN", listOf(rel("cutoff", 0.3f, 0.2f), rel("reso", 0f, 0.15f)))
            p.keys.on && p.keys.model == 2 -> Macro("DRAWBARS", "MELLOW", "FULL", listOf(mv("keysTone", 0f, 1f), rel("cutoff", 0.25f, 0.1f)))
            p.keys.on -> Macro("TOUCH", "SOFT", "HARD", listOf(rel("keysTone", 0.45f, 0.45f), rel("keysBark", 0.3f, 0.35f), rel("cutoff", 0.3f, 0.1f)))
            p.fm.on -> Macro("COLOR", "DULL", "GLASS", listOf(rel("fmTone", 0.3f, 0.35f), rel("cutoff", 0.25f, 0.1f)))
            p.voice.filterType > 2 -> Macro("COLOR", "LOW", "HIGH", listOf(rel("cutoff", 0.15f, 0.14f), rel("reso", 0.1f, 0.05f)))   // a band or a notch: it moves, not opens
            else -> Macro("COLOR", "DARK", "BRIGHT", listOf(rel("cutoff", 0.2f, 0.28f), rel("reso", 0.1f, 0.1f), rel("envAmt", 0.05f, 0.08f)))
        }
        val grit = Macro("GRIT", "CLEAN", "DIRTY", when {
            p.keys.on -> listOf(rel("keysBark", 1f, 0.6f), rel("drive", 1f, 0.45f))
            p.fm.on -> listOf(rel("fmBite", 1f, 0.55f), rel("drive", 1f, 0.35f))
            else -> listOf(rel("drive", 1f, 0.55f), rel("reso", 0f, 0.12f))
        })
        val space = Macro("SPACE", "CLOSE", "WIDE", listOf(rel("chorus", 1f, 0.6f), rel("spread", 1f, 0.6f), rel("release", 0.12f, 0.14f)))
        // MOTION moves whatever this sound already moves with; a still one gets a little tape
        val motion = when {
            p.keys.on && p.keys.model == 2 -> Macro("ROTOR", "SLOW", "FAST", listOf(mv("keysSpeed", 0.02f, 0.7f), rel("keysTrem", 0.2f, 0.4f)))
            p.keys.on -> Macro("SWAY", "STILL", "DEEP", listOf(rel("keysTrem", 1f, 0.6f), rel("wow", 1f, 0.3f)))
            else -> Macro("MOTION", "STILL", "MOVING", buildList {
                if (p.lfo.depth > 0f) add(rel("lfoDepth", 1f, if (p.lfo.target.name == "PITCH") 0.12f else 0.45f))
                if (p.mods.any { it.source.name == "LFO2" }) add(rel("lfo2Depth", 1f, 0.5f))
                if (p.vox.level > 0f) add(rel("vibrato", 1f, 0.5f))
                add(rel("wow", 1f, if (p.lfo.depth > 0f) 0.2f else 0.4f)); add(rel("flutter", 1f, 0.2f))
            })
        }
        val length = when {
            p.keys.on && p.keys.model == 2 -> Macro("PING", "SMOOTH", "CLICKY", listOf(mv("keysDecay", 0f, 1f)))
            p.keys.on -> Macro("RING", "SHORT", "LONG", listOf(rel("keysDecay", 0.5f, 0.4f), rel("release", 0.1f, 0.15f)))
            p.fm.on -> Macro("RING", "SHORT", "LONG", listOf(rel("fmDecay", 0.2f, 0.2f), rel("decay", 0.18f, 0.18f), rel("release", 0.15f, 0.2f)))
            else -> Macro("LENGTH", "SHORT", "LONG", listOf(rel("decay", 0.15f, 0.2f), rel("release", 0.12f, 0.2f), rel("fDecay", 0.12f, 0.2f)))
        }
        if (p.vox.level >= 0.3f) return listOf(
            if (p.vox.vowel > 1.5f) Macro("MOUTH", "OOH", "AH", listOf(mv("vowel", 0f, 0.5f))) else Macro("MOUTH", "OOH", "MM", listOf(mv("vowel", 0f, 1f))),
            if (p.vox.level > 0.9f) color else Macro("VOICE", "SYNTH", "SINGER", listOf(mv("vox", 0f, 1f))), motion, space)

        return when (if (p.keys.on || p.fm.on) SynthCategory.KEYS else guessCategory(p)) {
            SynthCategory.SUB808 -> listOf(
                Macro("PUNCH", "ROUND", "HARD", listOf(rel("pitchEnv", 0.1f, 0.15f), rel("pitchDecay", 0.05f, 0.03f), rel("cutoff", 0.15f, 0.15f))),
                Macro("BOOM", "SHORT", "LONG", listOf(rel("decay", 0.25f, 0.2f), rel("release", 0.12f, 0.2f))),
                Macro("SLIDE", "STRAIGHT", "GLIDING", listOf(rel("glide", 1f, 0.35f))), grit)
            SynthCategory.BASS -> listOf(color,
                Macro("SNAP", "SMOOTH", "PLUCKY", listOf(rel("envAmt", 0.12f, 0.18f), rel("fDecay", -0.1f, -0.08f), rel("attack", -0.08f, 0f))),
                if (p.lfo.depth >= 0.3f) motion else Macro("SLIDE", "STRAIGHT", "GLIDING", listOf(rel("glide", 1f, 0.35f))), grit)
            SynthCategory.LEAD -> listOf(color, motion, space, grit)
            SynthCategory.PAD -> listOf(color,
                Macro("BLOOM", "QUICK", "SLOW", listOf(rel("attack", 0.3f, 0.18f), rel("fAttack", 0.3f, 0.18f), rel("release", 0.2f, 0.12f))), motion, space)
            SynthCategory.PLUCK, SynthCategory.KEYS -> listOf(color, length, motion, if (p.keys.on || p.fm.on) (if (p.voice.chorus > 0f || p.voice.unison > 1) space else grit) else space)
            else -> listOf(color, motion, space, grit)
        }
    }

    /** Hand-tuned macros for the signature sounds, by factory id (an edited copy keeps them until it's diced or mutated). */
    private fun tuned(p: SynthPatch): List<Macro>? = TUNED[p.id.v]?.takeIf { p.fm.on == (it.engine == 1) && p.keys.on == (it.engine == 2) }?.macros

    private class Tuned(val engine: Int, vararg m: Macro) { val macros = m.toList() }
    private fun m(name: String, less: String, more: String, vararg moves: MacroMove) = Macro(name, less, more, moves.toList())

    private val TUNED: Map<String, Tuned> by lazy {
        mapOf(
            "factory:acid-line" to Tuned(0,
                m("SQUELCH", "DULL", "SCREAM", mv("cutoff", 0.24, 0.56), mv("reso", 0.45, 0.95), mv("envAmt", 0.68, 0.94)),
                m("ACCENT", "LONG", "SNAPPY", mv("fDecay", 0.42, 0.17), mv("sustain", 0.95, 0.3)),
                m("SLIDE", "STRAIGHT", "GLIDING", mv("glide", 0, 0.5)), m("GRIT", "CLEAN", "DIRTY", mv("drive", 0, 1))),
            "factory:wobble" to Tuned(0,
                m("WOBBLE", "STILL", "DEEP", mv("lfoDepth", 0, 1), mv("reso", 0.35, 0.7)), m("SPEED", "SLOW", "FAST", mv("lfoRate", 0.4, 0.9)),
                m("BODY", "THIN", "SUB", mv("sub", 0, 1), mv("cutoff", 0.5, 0.36)), m("GRIT", "CLEAN", "DIRTY", mv("drive", 0.1, 1))),
            "factory:reese" to Tuned(0,
                m("COLOR", "DARK", "BRIGHT", mv("cutoff", 0.32, 0.78), mv("reso", 0.1, 0.35)), m("GRIND", "TIGHT", "SWARM", mv("detune", 0.52, 0.72), mv("spread", 0.05, 0.9)),
                m("MOTION", "STILL", "MOVING", mv("lfoDepth", 0, 0.6), mv("lfoRate", 0.15, 0.55)), m("GRIT", "CLEAN", "DIRTY", mv("drive", 0, 0.9))),
            "factory:808-classic" to Tuned(0,
                m("PUNCH", "ROUND", "HARD", mv("pitchEnv", 0.54, 0.77), mv("pitchDecay", 0.2, 0.14)), m("BOOM", "SHORT", "LONG", mv("decay", 0.32, 0.8), mv("release", 0.2, 0.45)),
                m("SLIDE", "STRAIGHT", "GLIDING", mv("glide", 0, 0.45)), m("GRIT", "CLEAN", "DIRTY", mv("drive", 0, 0.85), mv("cutoff", 0.55, 0.85))),
            "factory:supersaw" to Tuned(0,
                m("COLOR", "DARK", "BRIGHT", mv("cutoff", 0.5, 1), mv("envAmt", 0.55, 0.7)), m("SIZE", "SMALL", "HUGE", mv("spread", 0.05, 1), mv("chorus", 0, 0.7), mv("sub", null, 0.4)),
                m("TAIL", "SHORT", "LONG", mv("release", 0.18, 0.6), mv("attack", 0.05, 0.4)), m("GRIT", "CLEAN", "DIRTY", mv("drive", 0, 0.6), mv("reso", null, 0.3))),
            "factory:warm-pad" to Tuned(0,
                m("COLOR", "DARK", "BRIGHT", mv("cutoff", 0.38, 0.85), mv("reso", 0.05, 0.25)), m("BLOOM", "QUICK", "SLOW", mv("attack", 0.12, 0.62), mv("fAttack", 0.15, 0.65)),
                m("MOTION", "STILL", "MOVING", mv("lfoDepth", 0, 0.55), mv("wow", 0, 0.35)), m("SPACE", "CLOSE", "WIDE", mv("chorus", 0, 1), mv("spread", 0.1, 1), mv("release", 0.4, 0.75))),
            "factory:e-piano" to Tuned(0,
                m("TOUCH", "SOFT", "HARD", mv("cutoff", 0.5, 0.95), mv("envAmt", 0.5, 0.78), mv("shape1", 0, 0.2)), m("RING", "SHORT", "LONG", mv("decay", 0.4, 0.75), mv("release", 0.2, 0.55)),
                m("SWAY", "STILL", "DEEP", mv("lfoDepth", 0, 0.6), mv("wow", 0, 0.25)), m("SPACE", "CLOSE", "WIDE", mv("chorus", 0, 1))),
            "factory:fm-piano" to Tuned(1,
                m("TOUCH", "SOFT", "HARD", mv("fmTone", 0.1, 0.85), mv("fmDecay", 0.35, 0.6)), m("RING", "SHORT", "LONG", mv("decay", 0.4, 0.8), mv("release", 0.2, 0.6)),
                m("AGE", "NEW", "WORN", mv("wow", 0, 0.5), mv("flutter", 0, 0.35), mv("noise", null, 0.04)), m("SPACE", "CLOSE", "WIDE", mv("chorus", 0, 0.9), mv("spread", 0, 0.8))),
        )
    }
}
