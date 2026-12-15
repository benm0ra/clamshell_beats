// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import com.thorbox.model.LfoTarget
import com.thorbox.model.SynthCategory
import com.thorbox.model.SynthPatch

/** What Cool Cat kneads for each sound family (the dot stage draws it: phosphor/DotStages.kt). */
fun kneadObjectName(c: SynthCategory) = when (c) {
    SynthCategory.PAD -> "PILLOW"
    SynthCategory.SUB808 -> "WATERBED"
    SynthCategory.BASS -> "SPEAKER"
    SynthCategory.LEAD -> "TURNTABLE"
    SynthCategory.KEYS -> "KEYBOARD"
    SynthCategory.PLUCK -> "GUITAR"
    SynthCategory.WEIRD -> "SLIME"
    SynthCategory.FM -> "KEYBOARD"
    SynthCategory.ELECTRIC -> "KEYBOARD"
}

/** What a knob does to the cat, for the caption while you turn it (labels as in SynthParams). */
fun catHint(label: String, patch: SynthPatch): String = when (label) {
    "SHAPE 1", "SHAPE 2" -> "her tail takes the waveform's shape"
    "DETUNE" -> "detune: her out-of-step twin drifts beside her"
    "MIX" -> "mix: tail blends the two shapes · twin gets solid"
    "CUTOFF" -> "cutoff: how many lights are on in her window"
    "RESO" -> "resonance: her whiskers buzz"
    "ENV AMT" -> "envelope amount: each note flashes the lights"
    "KEY TRK" -> "key tracking: high notes light the room up"
    "ATTACK" -> if (patch.ampEnv.attackMs > 0f) "attack: how slowly she presses down" else "attack"
    "DECAY", "SUSTAIN" -> "her paws press as hard as the note is loud"
    "RELEASE" -> "release: how slowly she lifts her paws"
    "RATE" -> "the moth's wings beat at the LFO rate"
    "DEPTH" -> "depth: how far the moth roams"
    "WAVE" -> "the moth flies the LFO's wave"
    "TARGET" -> when (patch.lfo.target) {
        LfoTarget.PITCH -> "LFO → pitch: her head bobs"
        LfoTarget.CUTOFF -> "LFO → cutoff: the lights flicker"
        LfoTarget.AMP -> "LFO → volume: she glows brighter and dimmer"
        LfoTarget.SHAPE -> "LFO → shape: her tail wiggles"
    }
    "P.ENV" -> "pitch drop: she hops on every note"
    "P.DECAY" -> "pitch decay: how long each hop lasts"
    "OCT 1", "OCT 2" -> "octave: low sits her down, high lifts her up"
    "GLIDE" -> "glide: notes slide into each other"
    "MONO" -> if (patch.voice.mono) "mono: she plays alone" else "poly: every extra note brings a kitten"
    "DRIVE" -> "drive grows her mohawk"
    "NOISE" -> "noise: her fur crackles with static"
    else -> ""
}

/** What an FM knob does, for Pollo Asada's caption while you turn it. */
fun polloHint(label: String, patch: SynthPatch): String = when (label) {
    "ALGO" -> when (patch.fm.algo) { 0 -> "stack: B pushes A, A pushes the tone"; 1 -> "pair: A and B both push the tone"; else -> "keys: a tone plus a bell on top" }
    "RATIO A", "RATIO B" -> "whole ratios sound musical · odd ones ring like bells"
    "BITE" -> "bite: grit and growl · he puffs his chest"
    "TONE" -> "tone: dull → bright → bells · bright makes him crow"
    "T.DECAY" -> "how fast the brightness fades after each hit"
    "T.HOLD" -> "how much brightness stays while you hold"
    "OCTAVE" -> "octave: low notes make him hop"
    else -> catHint(label, patch)
}
