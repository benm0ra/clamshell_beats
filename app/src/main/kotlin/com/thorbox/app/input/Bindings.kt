// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.input

import com.thorbox.app.AppState
import com.thorbox.app.TopView
import com.thorbox.model.Deck

/**
 * What the face buttons drive while playing. The instrument editors (SAMPLE · SYNTH · DRUMS) and the
 * editors that *are* the controls (STEPS · MIXER) keep the buttons; everywhere else (VISUAL, or the
 * FX deck under an instrument) the buttons follow the deck under your thumbs, the way a hardware
 * box's pads and cursor always act on what's in front of you.
 */
enum class PlayCtx(val title: String) { SAMPLER("SAMPLE"), SYNTH("SYNTH"), DRUM("DRUMS"), SEQ("STEPS"), SONG("SONG"), MIX("MIXER"), DUCK("DUCK"), FX("FX"), LIVE("LIVE"), LIVE_SCRATCH("SCRATCH") }

/** The KEYS deck shows CHORDS and the buttons play the synth: the face buttons and D-pad play the key's chords. */
fun chordButtons(s: AppState): Boolean = s.deck.value == Deck.KEYS && s.chords.layoutChords.value && playContext(s) == PlayCtx.SYNTH

fun playContext(s: AppState): PlayCtx {
    if (s.stage.on.value) return when (s.stage.page.value) {
        com.thorbox.app.live.LivePage.PADS, com.thorbox.app.live.LivePage.SETUP -> PlayCtx.LIVE
        com.thorbox.app.live.LivePage.SCRATCH -> PlayCtx.LIVE_SCRATCH      // LIVE's buttons, with the record under the right stick
        com.thorbox.app.live.LivePage.FX -> if (s.scratching) PlayCtx.LIVE_SCRATCH else PlayCtx.FX
    }
    val deck = s.deck.value
    return when (val v = s.topView.value) {
        TopView.SEQ -> PlayCtx.SEQ
        TopView.MIX -> PlayCtx.MIX
        TopView.DUCK -> PlayCtx.DUCK
        TopView.SONG -> PlayCtx.SONG
        else -> if (deck == Deck.FX) PlayCtx.FX else when (v) {
            TopView.SAMPLER -> PlayCtx.SAMPLER
            TopView.SYNTH -> PlayCtx.SYNTH
            TopView.DRUM -> PlayCtx.DRUM
            else -> when (deck) {                     // VISUAL: the deck decides
                Deck.KEYS -> PlayCtx.SYNTH
                Deck.DRUMS -> PlayCtx.DRUM
                Deck.STEP -> PlayCtx.SEQ
                else -> PlayCtx.SAMPLER
            }
        }
    }
}

/**
 * The button map as text, for the SELECT-hold cheat sheet and SETTINGS → CONTROLS. [InputRouter]
 * implements exactly these: change both together.
 */
object Bindings {
    val shift: List<Pair<String, String>> = listOf(
        "◀ ▶" to "screen, same track",
        "▲ ▼" to "deck, same track",
        "L1 R1" to "previous / next track",
        "L3" to "sound / steps · hold: mute",
        "L2 R2" to "tempo −1 / +1",
        "A" to "NAV cursor ↔ PLAY",
        "B" to "undo",
        "X" to "tap tempo",
        "Y" to "metronome",
        "START" to "play from bar 1",
        "R3" to "LIVE",
    )
    /** SELECT + … while LIVE is on. */
    val liveShift: List<Pair<String, String>> = listOf(
        "R3" to "leave LIVE",
        "B" to "CLEAN: effects off, your mix back on the bar",
        "◀ ▶" to "pads / FX / SCRATCH / SETUP",
        "▲ ▼" to "when patterns change",
        "L2 R2" to "tempo −1 / +1",
        "X" to "tap tempo",
        "Y" to "metronome",
        "A" to "NAV cursor ↔ buttons",
    )
    val liveAlways: List<Pair<String, String>> = listOf(
        "START" to "play · hold to stop",
        "B · BACK" to "back to the pads, then out",
    )
    const val SHIFT_TAP = "tap alone = REC"
    const val LIVE_TAP = "tap alone = REC JAM · recording: tap twice to keep it"

    val nav: List<Pair<String, String>> = listOf(
        "D-pad · L-stick" to "move",
        "A" to "press · hold = hold / long-press",
        "A on knob" to "grab: ◀▶ fine · ▲▼ coarse · X reset",
        "A on grid" to "enter: D-pad cell · A play · B out",
        "R-stick" to "turn the focused control",
        "L1 tap · R1" to "top / bottom screen",
        "L1 hold" to "note repeat (play pads / keys with A)",
        "L2 R2" to "previous / next screen, same track",
        "X Y" to "previous / next deck",
        "START" to "play / stop",
        "B" to "close · back · then leave NAV",
    )

    fun context(c: PlayCtx): List<Pair<String, String>> = when (c) {
        PlayCtx.SAMPLER -> listOf(
            "D-pad" to "choose pad", "A · R1" to "play pad", "L-stick ◀▶" to "pitch ±1",
            "L-stick ▲▼" to "pitch ±12", "X" to "play mode", "Y" to "reset pitch", "L3" to "sample ↔ pad", "R3" to "stop sound")
        PlayCtx.SYNTH -> listOf(
            "sticks" to "the 4 knobs", "◀ ▶" to "page", "▲ ▼" to "octave",
            "A · R1" to "play root", "X" to "chord mode", "Y" to "reset page", "L3 · R3" to "next preset · DICE")
        PlayCtx.DRUM -> listOf(
            "◀ ▶" to "step", "▲ ▼" to "sound", "A" to "toggle step", "R1" to "play sound",
            "sticks" to "the 4 knobs", "X · Y" to "dice beat · undo", "L3 · R3" to "next kit · dice kit")
        PlayCtx.SEQ -> listOf(
            "◀ ▶" to "step", "A" to "toggle step", "R1 hold" to "erase while it plays",
            "one track: ▲ ▼" to "edit lane", "one track: X · Y" to "dice · undo", "one track: B" to "back to ALL",
            "ALL: ▲ ▼" to "track", "ALL: X · Y" to "open it · mute it",
            "R-stick ▲▼" to "row (pad / drum)", "L3" to "open its sound")
        PlayCtx.MIX -> listOf(
            "◀ ▶" to "channel", "▲ ▼ · L-stick" to "volume", "R-stick" to "pan",
            "A" to "mute", "Y" to "solo", "X · L3" to "its sound · its steps")
        PlayCtx.SONG -> listOf(
            "D-pad" to "choose pattern", "A" to "switch to it (on the beat)", "X" to "add it to the song", "Y" to "▶ plays: song / one pattern",
            "L1 · R1" to "pick a song part", "part: ◀ ▶" to "move it", "part: ▲ ▼" to "repeats", "part: B" to "remove it",
            "L3" to "duplicate the pattern you're on", "R3" to "KEY LOCK")
        PlayCtx.DUCK -> listOf(
            "L-stick ◀▶ · ▲▼" to "WEIGHT · SQUASH", "R-stick ◀▶ · ▲▼" to "SNAP · BOUNCE", "▲ ▼" to "PUMP ±5 %",
            "◀ ▶" to "preset", "A" to "play the key", "X" to "next key", "Y" to "ON / OFF")
        PlayCtx.FX -> listOf(
            "D-pad" to "choose effect", "A · R1 hold" to "punch in", "sticks + A" to "sweep X/Y",
            "X" to "latch", "sticks" to "steer latched", "Y" to "ALL DRY", "R3" to "effect → next track")
        PlayCtx.LIVE -> listOf(
            "D-pad · L1" to "choose · patterns ↔ tracks", "A" to "launch / mute · hold = while you hold",
            "R1 hold" to "DROP: let go and it slams back in", "Y" to "BUILD to the drop", "X hold" to "FILL",
            "L2" to "BUILD by hand", "R2" to "ROLL 1/4 … 1/32", "L-stick" to "filter ◀ low · high ▶",
            "R-stick" to "▲ echo · ▼ reverb", "L3 · R3" to "SCRATCH · ALL IN")
        PlayCtx.LIVE_SCRATCH -> listOf(
            "R-stick" to "circle it to turn the record", "R2" to "fader: past half way flips it",
            "R1 hold" to "DROP: let go and it slams back in", "Y" to "BUILD to the drop", "X hold" to "FILL",
            "L2" to "BUILD by hand", "L-stick" to "filter ◀ low · high ▶",
            "D-pad · L1" to "choose · patterns ↔ tracks", "A" to "launch / mute · hold = while you hold",
            "L3 · B" to "back to the pads")
    }

    /** The SYNTH map while the KEYS deck shows CHORDS (see [chordButtons]). Degrees follow the song's key. */
    val chords: List<Pair<String, String>> = listOf(
        "A · X · Y" to "chord I · IV · V", "◀ ▲ ▶ ▼" to "chord ii · iii · vi · vii",
        "R1 hold" to "add the 7th", "sticks" to "the 4 knobs", "L3" to "play style (BLOCK, STRUM, ARP…)", "R3" to "bass on / off")

    val always: List<Pair<String, String>> = listOf(
        "START" to "play / stop",
        "B" to "back to where you were",
        "L1 hold" to "note repeat",
        "L2 · R2" to "filter · stutter punch-in",
    )
}
