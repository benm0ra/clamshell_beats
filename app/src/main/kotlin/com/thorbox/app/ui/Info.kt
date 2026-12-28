// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import com.thorbox.app.ui.dots.dottedOutline
import androidx.compose.ui.draw.drawBehind
import com.thorbox.app.input.navClickable

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/**
 * The info line (an info view, for touch): touch any button, knob or slider and a
 * strip says, in plain words, what it does: the deck's status line where one is on show and the words
 * fit it, else over the top bar, so it never covers what you're working on. It fades after a few
 * seconds and never blocks a touch. One glossary covers every control, looked up by the label it
 * already shows, so nothing needs wiring per screen. The ? chip turns it off for experienced users.
 */
object Info {
    val enabled = mutableStateOf(true)
    val title = mutableStateOf("")
    val body = mutableStateOf<String?>(null)
    val stamp = mutableIntStateOf(0)

    /** How many letters the deck's status line can take, in its two lines (0: no deck on show). */
    val deckRoom = mutableIntStateOf(0)
    private var deckLine: Any? = null
    fun deckShows(line: Any, letters: Int) { deckLine = line; deckRoom.intValue = letters }
    /** Only the line that's there can take itself away: the new one may have arrived before the old one left. */
    fun deckGone(line: Any) { if (deckLine === line) { deckLine = null; deckRoom.intValue = 0 } }

    /** Something to say, and the deck's status line is where it goes. With NAV on, NAV's own line says it. */
    val onDeck: Boolean get() = enabled.value && !com.thorbox.app.input.Nav.on.value &&
        body.value.let { it != null && title.value.length + 2 + it.length <= deckRoom.intValue }

    /**
     * Hints fade out as you learn them: each one shows itself at most [PER_SESSION] times per launch,
     * so the strip helps a newcomer and then stops covering the controls for everyone else.
     * Long-press ? for the tour; tap ? to switch hints off entirely.
     */
    private const val PER_SESSION = 2
    private val seen = HashMap<String, Int>()

    /** Feedback for something a button just did (undo, track switch, tempo): always shows, never rationed. */
    fun toast(t: String, text: String) { title.value = t; body.value = text; stamp.intValue++ }

    /** Called by HwButton / Encoder / DragValue with their visible label. Unknown labels are ignored. */
    fun show(label: String) {
        if (!enabled.value) return
        val (key, text) = Glossary.lookup(label) ?: return
        val n = seen[key] ?: 0
        if (n >= PER_SESSION) return
        seen[key] = n + 1
        title.value = key; body.value = text; stamp.intValue++
    }
}

object Glossary {
    // Longest-prefix match on the visible label (so "KEY MATCH +3" finds "KEY MATCH", "PAD 7" finds "PAD").
    private val entries: Map<String, String> = linkedMapOf(
        // ---- rail / navigation ----
        "SAMPLE" to "Chop a sample into 16 pads, see its key and tempo, and pitch it to fit your song.",
        "SYNTH" to "The synth. Pick a sound (tap its name), bend it with the four PLAY knobs, or follow the line and shape one stage of it.",
        "DRUMS" to "The drum machine. Tap squares to build a beat, pick a kit, or roll the dice.",
        "CRUNCH" to "Sample-rate + bit-depth crush on the whole kit. Around 50% is the classic 26 kHz / 12-bit sampler grit.",
        "MUFFLE" to "Low-pass on the whole kit: the filtered, dug-from-a-record drum sound.",
        "TAPE STOP" to "Hold to slow the whole mix down to a stop, like a tape machine losing power.",
        "TAPE" to "Tape saturation on the whole kit: glues it, rounds the kick, fattens the snare.",
        "DUST" to "The whole kit through an old sampler, tape and a record: CRUNCH for grit, MUFFLE for that filtered break sound, TAPE to glue it, DUST for crackle.",
        "STEPS" to "The step sequencer: every track at once (ALL), or one in detail. Press STEPS again to switch.",
        "ALL TRACKS" to "Every track on one screen. Tap a step to toggle it, tap a name to pick the track, again to open it, hold a row to edit it.",
        "WHOLE PATTERN" to "Squeeze the whole pattern onto the screen, however long. Tap a bar to go to it.",
        "LENGTH" to "This track's pattern length: drag right for longer, left for shorter. Shorter tracks repeat under the longer ones.",
        "ERASE" to "Hold while it plays: notes go as the playhead reaches them. One sound, or the whole track in ALL.",
        "EDIT PATTERN" to "Copy, paste, double, move, transpose or quantise: one sound, one track or all of them. SELECT + B undoes each.",
        "EDIT BAR" to "The bar on screen: copy it, paste over it, fill every bar with it, or empty it.",
        "EDIT WHOLE" to "The whole pattern: copy it to another track or pattern, play it twice as long, or empty it.",
        "EDIT MOVE" to "Slide the notes earlier or later, a step or a beat at a time. They wrap round the pattern.",
        "EDIT PITCH" to "Move the notes up or down: in key while the scale is locked, else by semitones.",
        "EDIT TIMING" to "Put notes on the grid after the fact, or loosen them so they sound played.",
        "PADS / KEYS" to "A sampler track's two patterns: its pads, or the notes played on KEYS (60 is the pad's own pitch).",
        "TRACK FX" to "Send punch-in effects to this track alone instead of the whole mix.",
        "MIXER" to "Volume, pan, mute and solo for each track, plus the master level.",
        "VISUAL" to "Check levels in LIVE or open BAND to play the mix.",
        "BAND" to "Tap a player to edit its track. M mutes it and S solos it.",
        "REC JAM" to "Records everything you hear, for as long as you play, into Music/Clamshell Beats/Sets. It also writes what you launch and mute down as song parts. Press KEEP to stop.",
        // ---- LIVE ----
        "LIVE" to "Play the song by hand: launch patterns, mute tracks, BUILD and DROP, all in time. SELECT + R3, or hold SONG or FX, from anywhere.",
        "DROP" to "Hold: everything but the tracks you keep is cut. Let go: it slams back in on the next one.",
        "BUILD" to "Filter, roll and rise climb over a few bars and vanish on the drop. Whatever you press meanwhile lands there.",
        "FILL" to "Hold: FILL, a:b and chance steps all play. A drum track without FILL steps doubles up, with a snare roll into the bar.",
        "ROLL" to "Hold: the mix repeats its last 1/4, 1/8, 1/16 or 1/32, on the grid.",
        "ALL IN" to "Every track plays again, no solos, on the next line.",
        "CLEAN" to "Effects, BUILD and DROP let go, and the mix you came into LIVE with is back on the next bar. Again: now.",
        "SOLO" to "While it's lit, pressing a track solos it instead of muting it.",
        "PLAY KEY" to "What PLAY starts: the song, or the pattern you're on.",
        "CHANGES" to "When a pattern you tap takes over: NOW, the next BEAT, the next BAR, or the END of the one playing.",
        "CATCH" to "Save the last few bars of your mix, including effects.",
        "FLIP CHOPS" to "Swap the pads in this pattern while keeping the rhythm. SELECT + B undoes it.",
        "KEEP VERSION" to "Keep this project as it is now, for good, as v1, v2 and so on. It keeps playing. Holding the SET key does the same.",
        "THEME" to "Change how Clamshell Beats looks: eight themes, dark and light. ⚙ → LOOK shows each one live.",
        "STRETCH" to "Time-stretch the whole sample, pitch kept: SYNC to the tempo, half or double time, or FIT it to 1, 2, 4 or 8 bars.",
        "16 LEVELS" to "Spread the selected sound across all 16 pads, graded by velocity, tune, decay or tone. Pad 1 is lowest.",
        "TUNE" to "16 LEVELS by pitch: pad 9 is the sound as it is, −8 to +7 semitones.",
        "NORMALIZE" to "Levels every chop to the same loudness (peaks kept under −1 dBFS). Tap again to put the old levels back.",
        // ---- the SAMPLE screen's two scopes ----
        "WHOLE SAMPLE" to "Work on the whole sample: how it's chopped, its pitch and time, and its pattern. Press again to hear all of it.",
        "PAD SETTINGS" to "Work on one pad: the last one you hit. Everything here follows it. Press again for the next pad.",
        "SAMPLE'S CHOP" to "How the sample is cut onto the 16 pads. Drag a numbered flag on the waveform to move a cut.",
        "SAMPLE'S PITCH" to "The whole sample's key and tempo: press a key to move it there, pull the wave to stretch it.",
        "SAMPLE'S SEQ" to "This track's pattern: tap a step to put the selected pad there.",
        "PAD'S TUNE" to "This pad's pitch, and KEYS to play it like an instrument.",
        "PAD'S LOOP" to "How this pad plays. INFINITE finds a loop for you; drag IN and OUT on the waveform to set your own.",
        "PAD'S SHAPE" to "This pad's level, place and envelope. The dotted line on the waveform is the envelope.",
        "PAD'S FILTER" to "Take the highs off this pad.",
        "PAD'S MUTE" to "Mute this pad, and choose which pads cut each other.",
        "METHOD" to "How this track is stretched and repitched. AUTO picks for you; the others are for drums, chords, voices and washes.",
        "TRANSPOSE" to "Every pad on this track up or down together, on top of each pad's own pitch. Double-tap for 0.",
        "PAD PITCH" to "This pad in semitones. Tap the left or right half for one step, drag to sweep, double-tap for 0.",
        "KEY SHIFT" to "Move the whole sample to another key, its length kept. Press the key you want. WAS is how it was recorded, SONG fits your project.",
        "SAMPLE DETUNE" to "The whole sample's tuning in cents, hundredths of a semitone. Double-tap for 0.",
        "FREE TEMPO" to "The sample's own tempo, its pitch kept, whatever the project does. Double-tap for the tempo it came with.",
        "STRETCH WAVE" to "Pull sideways: longer to the right, shorter to the left. The lines are your project's bars. Double-tap to put it back.",
        "LINK PITCH" to "Pitch follows tempo, like a record: slower is lower. Off, each moves on its own.",
        "RESET PITCH + TIME" to "Back to the key, tuning and tempo it was recorded with.",
        "MORE PITCH + TIME" to "The method, every pad's transpose, USE KEY+BPM and RESET. Press again for the controls you had.",
        "RUN ON" to "Pads play on past the next cut until you hit another. Off, each stops where its slice ends.",
        "PAD SPEED" to "How fast this pad plays, its pitch kept: 50% is twice as long. Double-tap for 100%.",
        "FINE" to "This pad's tuning in cents, hundredths of a semitone.",
        "KEEP LENGTH" to "Pitch without changing length (WARP). Off: like a turntable, higher is faster.",
        "FORMANT" to "Moves a voice's character, small to big, apart from its pitch. Works on any sound.",
        "INFINITE" to "Finds the most seamless loop in this pad's slice and loops it, so the pad can ring for as long as you hold it.",
        "LOOP DIRECTION" to "Which way the loop runs: FWD, PING (there and back) or BACK.",
        "XFADE" to "How much of the loop's end melts into its start. More hides a rough join.",
        "LOOP TAIL" to "Let go and the pad plays on past the loop to the end of its slice, instead of fading.",
        "PAD LATCH" to "A hit starts this pad and the next hit stops it. No holding.",
        "PAD LEVEL" to "This pad's level in dB.",
        "PAD DECAY" to "Fade out this long after the hit. HOLD plays on.",
        "TOUCH" to "How much a soft hit is quieter than a hard one. 0%: every hit the same.",
        "REVERSE" to "Play this pad's slice backwards.",
        "PAD CUTOFF" to "A low-pass on every hit of this pad. All the way up is OFF.",
        "RESONANCE" to "The peak at the filter's cutoff. Needs CUTOFF below OFF.",
        "MUTE GROUP" to "Pads in the same group cut each other, like an open and a closed hi-hat.",
        "1 AT A TIME" to "Every pad on this track cuts the one before it. Off: pads layer.",
        "CUTS" to "Then hit up to two pads: they stop whenever this one plays.",
        "OVERLAP" to "This pad's hits ring over each other. Off: a new hit cuts the last one.",
        "AUTO CHOP" to "Chop wherever a hit starts (kicks, snares, notes).",
        "HEAR SAMPLE" to "Hold to hear the whole sample from the top.",
        "HEAR PAD" to "Hold to play the selected pad.",
        "STOP PADS" to "Cut everything the sampler is playing, latched loops too.",
        // ---- the PADS deck's keys ----
        "PAD COPY" to "Then hit the pad the selected one goes to: its slice and every setting.",
        "PAD SWAP" to "Then hit the pad to trade places with the selected one.",
        "PAD MUTE" to "Mute pads: they don't play, from your fingers or the pattern, until you unmute them.",
        "PAD KEYS" to "Play this pad like an instrument on the KEYS deck: scale, chords and octaves. REC writes it into this track.",
        "WARP" to "Pitch this chop without it speeding up (MPC-style). Off: turntable pitch, higher and faster.",
        "FIT" to "Stretch the sample to exactly that many bars at the project tempo.",
                "DEMO BREAK" to "Load a built-in 90 BPM boom-bap break onto the pads, to try the sampler right away.",
                "VOX" to "Built-in vocal lines, one per pad: ad-libs (yeah, uh, let's go, a count-in) or hype (run it back, drop it, the Clamshell Beats tag).",
        "PROJECTS" to "Every beat you've made. Press one to see it, press it again to open it. The one you're in saves itself.",
        "SAVE AS" to "Go on in a new project from here. The one you opened stays as it was last saved.",
        "RENAME" to "Give this project a new name.",
        "COPY" to "Make a copy of this project (with its samples).",
        "VERSIONS" to "Earlier versions of this project: the ones you kept, and one every few minutes while you worked. Go back to any of them.",
        "SHARE" to "Put this project and its samples in one file, in Downloads, and pass it on. IMPORT A FILE under NEW opens it.",
        "TEMPLATE" to "Make this project a starting point: it shows up under NEW.",
        "BRING BACK" to "Put this deleted project back in the list, with its samples and versions.",
        "GO BACK TO THIS" to "Make this version the project again. How it is now is kept as a version too.",
        "TRY AGAIN" to "Save now. The app also keeps trying by itself.",
        "ONLY STARRED" to "Show only the projects you starred.",
        "STAR" to "Star this project, so you can list just your starred ones.",
                "SETTINGS" to "Settings: projects, theme, the meters strip, hints, start-up defaults, controls, audio status and logs.",
        "LOOK" to "Theme, glass, the meters strip and hints.",
        "DEFAULTS" to "Save the tempo, swing, key and click a fresh launch starts with.",
        "CONTROLS" to "NAV cursor, tilt, haptics, the controller map and QUICK START.",
        "SYSTEM" to "Audio engine status (rate, buffer, dropouts), diagnostics, logs and version.",
        "SAVE AS DEFAULT" to "Start every launch with this tempo, swing, key and click.",
        "▶" to "Play. Starts the song from the top.",
        "■" to "Stop.",
        "●" to "Record. Whatever you play on pads or keys is written into the pattern.",
        // ---- sampler ----
        "AUTO" to "Automation lanes: arm REC, play, and move knobs / faders / FX. Your moves loop. Open to see and clear them.",
        "CLEAR ALL" to "Delete every automation lane.",
        "CHOOSE FOLDER" to "Pick the folder where your samples live (loops, breaks, one-shots). Clamshell Beats only reads it.",
        "RECORD" to "Record a new sample with the Thor's microphone; it lands on the pads, already chopped.",
        "MIC" to "Record from the Thor's microphone (foley, vocals, field sounds) straight onto the pads.",
        "REC" to "Start / stop recording. When you stop, KEEP saves the WAV and chops it onto this sampler track; DISCARD throws it away.",
        "KEEP" to "Save the take to Music/Clamshell Beats/Field Recordings and chop it onto the pads.",
        "DISCARD" to "Throw this take away. Nothing was saved.",
        "REDO" to "Throw this take away and record again.",
        "FOLDER" to "Pick the folder on your device where your samples live.",
        "WIDEN LIBRARY" to "Open the library wide so long sample names show in full. ‹ NARROW puts it back. It stays the way you leave it.",
        "NARROW LIBRARY" to "Back to the library column, with the waveform beside it.",
        "HIDE LIBRARY" to "Hide the library and give the waveform the whole width. › brings it back.",
        "SHOW LIBRARY" to "Bring the sample library back.",
        "A-Z" to "Sorted by folder, then name. Tap for RECENT: the sounds you loaded last come first.",
        "RECENT" to "What you used last comes first. Tap for another order.",
        "★" to "Your starred sounds. ★ n shows only them. Long-press a sound (or tap its ☆ when the library is open) to star it.",
        "CHOOSE SAMPLES FOLDER" to "Pick the folder on your device where your samples live.",
        "KEY MATCH" to "Re-pitch the sample into your song's key (the smallest move that fits).",
        "BPM SYNC" to "Time-stretch the sample to your song's tempo without changing its pitch.",
        "USE SAMPLE KEY+BPM" to "Set your song's key and tempo to match this sample. Nothing gets stretched.",
        "STEMS" to "Split this sample into drums, bass, other and vocals, on the device. Chops stay.",
        "NEW SPLIT" to "Start again: the original back on the track, then split the whole sample or another slice.",
        "SPLIT INTO STEMS" to "Separate the sample into four stems (WAVs in Music/Clamshell Beats/Stems). Takes a while; you can keep playing.",
        "USE" to "This track plays just this stem, with the same chops.",
        "APPLY MIX" to "Print the stem levels you set (M / S too) and play that on this track.",
        "TO TRACKS" to "Give every stem you can hear its own sampler track, same chops and notes; this track gets muted.",
        "ORIGINAL" to "Back to the sample you split.",
        "×2" to "Detected tempo looks half as fast as it should? Double it.",
        "÷2" to "Detected tempo looks twice as fast as it should? Halve it.",
        "AUTO" to "Chop automatically wherever a hit starts (kicks, snares, notes).",
        "DETECT" to "How eager auto-chop is: higher finds more, smaller slices.",
        "÷4" to "Chop the sample into 4 equal slices.",
        "÷8" to "Chop the sample into 8 equal slices.",
        "÷16" to "Chop the sample into 16 equal slices.",
        "TAP-CHOP" to "Play the sample and tap pads in time to drop a chop at that moment.",
        "PAD" to "The pad you're editing. Tap a pad on the bottom screen to pick another.",
        "−" to "Pitch the selected pad down a semitone.",
        "+" to "Pitch the selected pad up a semitone.",
        "ONE-SHOT" to "Pad plays its whole slice once, even if you let go.",
        "HOLD" to "Pad plays only while your finger is on it.",
        "LOOP" to "Pad repeats its slice for as long as you hold it.",
        // ---- synth pages + knobs ----
        // the signal path, the macros, LFO 2 and the matrix (longer labels first where one starts another)
        "SOURCE" to "Where the sound starts: the engine (ANALOG, FM or KEYS) and its pitch.",
        "MOTION" to "What moves the sound by itself: two LFOs, and the MATRIX that decides what they move.",
        "SPACE" to "Width and tape: stacked voices, chorus, sub, and an old tape's drift. On PLAY: close ↔ wide.",
        "COLOR" to "PLAY: darker to the left, brighter to the right. The middle is the sound as saved.",
        "TOUCH" to "PLAY: a soft hand to the left, a hard one to the right. The middle is the sound as saved.",
        "PUNCH" to "PLAY: how hard the 808 knocks at the start. The middle is the sound as saved.",
        "BOOM" to "PLAY: how long the 808 rings. The middle is the sound as saved.",
        "BLOOM" to "PLAY: how slowly the pad opens and fades. The middle is the sound as saved.",
        "SLIDE" to "PLAY: how much notes glide into each other. The middle is the sound as saved.",
        "LENGTH" to "PLAY: shorter to the left, longer to the right. The middle is the sound as saved.",
        "RING" to "PLAY: how long a note rings on. The middle is the sound as saved.",
        "SWAY" to "PLAY: from still to a deep tremolo. The middle is the sound as saved.",
        "ROTOR" to "PLAY: the organ's rotary speaker, slow to fast. The middle is the sound as saved.",
        "DRAWBARS" to "PLAY: the organ from mellow to every drawbar out. The middle is the sound as saved.",
        "PING" to "PLAY: the organ's percussion, from none to a ping. The middle is the sound as saved.",
        "SQUELCH" to "PLAY: cutoff, resonance and envelope together: dull to screaming. The middle is the sound as saved.",
        "WOBBLE" to "PLAY: how deep the filter wobbles. The middle is the sound as saved.",
        "LFO 1" to "The first LFO: a slow wave that moves its TARGET, and anything you ASSIGN it to.",
        "LFO 2" to "A second LFO with no target of its own. ASSIGN, then turn the knob it should move.",
        "RATE 2" to "How fast LFO 2 runs. With SYNC on, it steps through beat divisions.",
        "DEPTH 2" to "Scales everything LFO 2 moves.",
        "WAVE 2" to "LFO 2's shape: smooth, ramp, square, or random (S&H).",
        "FADE" to "How long LFO 2 waits to come in after each note. The way a singer adds vibrato late.",
        "LFO SYNC" to "Locks this LFO to the tempo. While the song plays it sits on the bar, so a wobble lands on the beat every time.",
        "ASSIGN" to "Press it, then turn any knob: that's what gets moved, and by how much. DONE when finished.",
        "MATRIX" to "Four lines of \"this moves that\". Tap a source or a destination for the next one; the knob is how far.",
        "MOD " to "How far this line moves its destination. Left of the middle moves it the other way.",
        "WHEEL" to "A MIDI keyboard's mod wheel. No keyboard? Turn TILT on (FX deck) and lean the Thor.",
        "VEL" to "How hard you play. In 16 LEVELS: pad 1 softest, pad 16 hardest.",
        "A/B" to "Hear the sound as it was saved, then press again for your edit. Your edit is never lost.",
        "BODY" to "The electric piano or organ itself: which model, its tone, how hard it growls and how long it rings.",
        "OSC" to "The two oscillators: the raw tone before any filtering.",
        "SHAPE 1" to "Waveform of oscillator 1: smooth sine → triangle → buzzy saw → hollow square.",
        "SHAPE 2" to "Waveform of oscillator 2.",
        "DETUNE" to "Pull oscillator 2 slightly out of tune for a thicker, wider sound.",
        "MIX" to "Balance between oscillator 1 and 2.",
        "FILTER" to "Shape the brightness: the filter cuts off the high end.",
        "CUTOFF" to "How bright the sound is. Low = dark and muffled, high = open.",
        "RESO" to "Resonance: a whistling peak at the cutoff. High values sound squelchy (acid!).",
        "ENV AMT" to "How much the filter envelope opens the filter on each note.",
        "KEY TRK" to "Higher notes get a brighter filter, like a real instrument.",
        "AMP" to "The volume envelope: how each note starts, holds and fades.",
        "F·ENV" to "The filter envelope: how the brightness moves over each note.",
        "ATTACK" to "How long the note takes to fade in. Short = punchy, long = swelling.",
        "DECAY" to "How long it takes to fall from the peak to the sustain level.",
        "SUSTAIN" to "The level held while you keep the key down.",
        "RELEASE" to "How long the note rings after you let go.",
        "LFO" to "A slow wobble that moves something automatically (pitch, filter, volume or shape).",
        "RATE" to "Wobble speed. With SYNC on, it steps through beat divisions.",
        "DEPTH" to "Wobble amount.",
        "WAVE VIEW" to "The sound itself, two cycles standing still. The ghost behind it is the oscillators before the filter and drive.",
        "SHAPE VIEW" to "The wave over time, newest in front: envelopes are hills, the LFO is a swell, detuned voices fold.",
        "SPECTRUM VIEW" to "Every harmonic of the note under the filter's curve. The dim caps are what the filter took away.",
        "WAVE" to "Wobble shape: smooth, ramp, square, or random (S&H).",
        "TARGET" to "What the wobble moves: pitch (vibrato), cutoff (wah), amp (tremolo) or shape.",
        "PITCH" to "Pitch drop and octaves. The secret of the 808 boom.",
        "P.ENV" to "Each note starts this many semitones off and slides back. Big values = 808 boom or laser zap.",
        "P.DECAY" to "How fast that pitch drop slides back to the note.",
        "OCT 1" to "Octave of oscillator 1.",
        "OCT 2" to "Octave of oscillator 2.",
        "VOICE" to "How notes behave together: glide, mono/poly, drive and noise.",
        "GLIDE" to "Notes slide into each other (portamento). The 808 slide.",
        "MONO" to "MONO plays one note at a time (basses, leads, slides). POLY plays chords.",
        "DRIVE" to "Saturation: adds grit and loudness.",
        "NOISE" to "Mixes in noise: breath, air, grit.",
        // ---- presets / dice ----
        "‹" to "Previous preset.",
        "›" to "Next preset.",
        "MUTATE" to "Nudge the current sound a little. Keeps its character, adds a surprise.",
        "↶" to "Undo the last change.",
        "SAVE" to "Save this sound (or kit) so you can load it again later.",
        "DICE SOUND" to "Roll new settings for the selected drum sound only.",
        "DICE BEAT" to "Roll a whole new drum beat. Undo with ↶ if you don't like it.",
        "DICE NOTES" to "Roll a new melody for this synth track, in key. The sound stays; ↶ undoes it.",
        "DICE PAD" to "Roll new steps for the selected pad. ↶ undoes it.",
        "DICE" to "Roll something new and playable. Undo with ↶ if you don't like it.",
        "CLEAR" to "Empty the pattern.",
        // ---- drums ----
        "SOUND" to "Tune, length, tone and snap of the selected drum sound.",
        "TUNE" to "Pitch of the drum, in semitones.",
        "TONE" to "Darker ↔ brighter (or body ↔ noise, depending on the drum).",
        "SNAP" to "How hard the hit cracks: the click, the sweep, the sizzle.",
        "MODEL" to "Which kind of drum this sound is: kick, snare, clap, hat, tom, rim, bell, cymbal, zap or shaker.",
        "LEVEL" to "Volume of this sound.",
        "PAN" to "Left ↔ right placement.",
        // ---- sequencer ----
        "FEEL" to "How strongly this track's groove template is applied (0% = straight).",
        "GROOVE" to "This track's feel: MPC 60, GRIT, DRUNK, LAZY, BOOM BAP, TRAP or HOUSE timing + accents.",
        "MPC 60" to "Late 16ths (≈62% swing), soft off-beats: the classic hip-hop bounce.",
        "GRIT" to "On a synth: cleaner to the left, dirtier to the right. As a groove: tighter, gritty shuffle (≈56%) with punchy downbeats.",
        "DRUNK" to "Drunk on purpose: every drum on its own clock, nothing quite on the grid.",
        "LAZY" to "Laid back: the snare drags well behind the beat.",
        "BOOM BAP" to "Head-nod swing (≈60%) with the snare sat back a hair.",
        "TRAP" to "Straight timing with rolling hat dynamics.",
        "HOUSE" to "Light shuffle and pushed off-beat 8ths, for EDM hats and chops.",
        "STRAIGHT" to "On the grid, machine-tight.",
        "CLK" to "Metronome click (only you hear it, it's never recorded).",
        "BPM" to "Song tempo. Drag to change, double-tap to reset.",
        "TAP" to "Tap 3+ times in time to set the tempo.",
        "SWING" to "Push every other step late for a laid-back, MPC-style groove.",
        "1/16" to "Swing applies to 16th notes. Tap for 8ths.",
        "1/8" to "Swing applies to 8th notes. Tap for 16ths.",
        "QUANT" to "How hard recorded notes snap to the grid (100% = perfectly on time).",
        "GRID" to "Draw notes on a piano roll.",
        "LANES" to "Edit velocity, gate, chance or note of each step as bars.",
        "VEL" to "Velocity: how hard each step hits.",
        "PROB" to "Chance: how likely each step is to play.",
        "GATE" to "How long each note is held.",
        "NOTE" to "The pitch of each step.",
        "CHANCE" to "Dice also sprinkles steps that only sometimes play.",
        "FIX SCALE" to "Move every note into the current scale.",
        "DENSITY" to "How busy the dice makes the pattern.",
        "UNDO" to "Undo the last pattern change.",
        // ---- FX ----
        "SAVE MIDI" to "Export all tracks as a .mid file in Downloads: drag it into your DAW (drums use General MIDI notes).",
        "ADD TRACK" to "Add a track: pick a sampler, a synth or a drum machine. Up to 8 tracks.",
        "TRACK BAR" to "Your tracks. Tap one to select it; tap the lit one to go between its sound and its steps. Hold one to mute it.",
        "OPEN TRACK" to "Open this track in its editor (sampler, synth or drums).",
        "TRACK MENU" to "This channel: rename it, EQ, FX, duck, change its instrument, resample, clear or remove it.",
        "OPEN" to "Open this project, or this track in its editor. Projects: the one you're in is saved first.",
        "OFF" to "No sidechain on this track.",
        "REMOVE TRACK" to "Delete this track and its pattern.",
        "CLEAR PATTERN" to "Empty this track's pattern.",
        "LATCH" to "Then tap an effect to keep it on without holding it.",
        "XY" to "One XY pad for every latched effect: slide one finger and they all move together.",
        "ALL DRY" to "Every effect off at once, latched ones too.",
        "SAVE LOG" to "Save the app's recent log as a text file in Downloads, to send with a bug report.",
        "SHARE LOG" to "Send the app's recent log to another app (email, chat, Drive).",
        "SCENES" to "SCENES: every sound brings its own little machine. PETS: Cool Cat, Big Dawg and the crew.",
        "PETS" to "PETS: Cool Cat, Big Dawg and the crew. SCENES: every sound brings its own little machine.",
        "LITTLE MACHINE" to "This machine is moved by the sound. Tap for another one, hold to pin it to this track.",
        "TILT" to "Lean the Thor to steer the effect you're holding. Shake to roll the dice.",
        "RPT" to "Note repeat: tap to latch it on (tap again: off), or hold it; then hold a pad or key to retrigger it in time.",
    )
    private val keys = entries.keys.sortedByDescending { it.length }

    fun lookup(label: String): Pair<String, String>? {
        val l = label.trim().uppercase()
        if (l.isEmpty()) return null
        val k = keys.firstOrNull { l == it || l.startsWith("$it ") || (it.length > 1 && l.startsWith(it)) } ?: return null
        return k to entries.getValue(k)
    }
}

/** The strip itself, when the deck's status line can't say it: over the top bar, or [at]. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BoxScope.InfoLine(at: Alignment = Alignment.TopCenter) {
    val stamp = Info.stamp.intValue
    val show = Info.body.value != null && Info.enabled.value && !com.thorbox.app.input.Nav.on.value && !Info.onDeck
    LaunchedEffect(stamp) { if (Info.body.value != null) { delay(3200); Info.body.value = null } }
    AnimatedVisibility(show, Modifier.align(at).padding(vertical = 6.dp).fillMaxWidth(0.86f),
        enter = fadeIn() + slideInVertically { -it / 2 }, exit = fadeOut() + slideOutVertically { -it / 2 }) {
        Row(Modifier.clip(RoundedCornerShape(12.dp)).background(Tb.Void)
            .border(1.dp, Tb.Line, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(Info.title.value, color = Tb.Key, fontWeight = FontWeight.Black, fontSize = 12.sp, letterSpacing = 1.sp,
                maxLines = 1, modifier = Modifier.padding(end = 10.dp))
            Text(Info.body.value ?: "", color = Tb.Text, fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The same words in the deck's status line, on up to two lines of its strip (Info.onDeck says when they fit). */
@Composable
fun NoticeLine(modifier: Modifier = Modifier) {
    val D = com.thorbox.app.ui.dots.Dot
    Box(modifier.height(NAV_BAR).padding(horizontal = 6.dp), contentAlignment = Alignment.CenterStart) {
        Text(androidx.compose.ui.text.buildAnnotatedString {
            pushStyle(androidx.compose.ui.text.SpanStyle(color = D.White)); append(Info.title.value); pop()
            append("  "); append(Info.body.value.orEmpty())
        }, style = D.label().copy(letterSpacing = 0.sp, lineHeight = 14.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** ? : hints on/off (tap), the welcome tour (long-press). Lives in the rail so it never sits on a control. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun InfoToggle(onTour: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.height(30.dp).clip(RoundedCornerShape(8.dp))
        .background(if (Info.enabled.value) Tb.Raised else Tb.Panel)
        .navClickable(label = "HELP", onLongClick = onTour) { Info.enabled.value = !Info.enabled.value; if (!Info.enabled.value) Info.body.value = null },
        contentAlignment = Alignment.Center) {
        Text("?", color = if (Info.enabled.value) Tb.Key else Tb.Dim, fontWeight = FontWeight.Black, fontSize = 14.sp)
    }
}

/**
 * NAV status: while the cursor is on, the screen that has it shows what's under it and what the
 * buttons do to it right now ("SWING · A grab · R-stick turn"), in a strip both screens keep free at
 * the bottom (NAV_BAR) so it never covers a control; the other screen shows a small marker pointing
 * at where the cursor went. Replaces the hint line while NAV is on (hints are rationed, this isn't).
 */
/** Height of the strip kept free at the bottom of each screen for the NAV status line. */
val NAV_BAR = 30.dp

@Composable
fun BoxScope.NavBadge(state: com.thorbox.app.AppState, thisScreen: Int) {
    val inp = state.input
    if (!inp.navMode.value) return
    val nav = com.thorbox.app.input.Nav
    nav.tick.intValue; nav.current.intValue; nav.grabbed.intValue; nav.entered.intValue      // re-read on every move
    val here = nav.screen.intValue == thisScreen
    if (!here) {
        // a short bright bar on the edge facing the other screen: "the cursor went that way" (covers nothing)
        Box(Modifier.align(if (thisScreen == 0) Alignment.BottomCenter else Alignment.TopCenter).padding(vertical = 2.dp)
            .fillMaxWidth(0.25f).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Tb.Text.copy(alpha = 0.8f)))
        return
    }
    // A toast (undo, track, tempo …) wins for a moment; then the cursor's status.
    val stamp = Info.stamp.intValue
    val fresh = androidx.compose.runtime.remember { mutableStateOf(false) }
    LaunchedEffect(stamp) { if (Info.body.value != null) { fresh.value = true; delay(2200); fresh.value = false } }
    val st = nav.status()
    val toast = fresh.value && Info.body.value != null
    val (title, body) = if (toast) Info.title.value to (Info.body.value ?: "")
        else st ?: ("NAV" to "D-pad to a control")
    // it lives in the strip both screens keep free at the bottom while NAV is on (NAV_BAR)
    Row(Modifier.align(Alignment.BottomCenter).height(NAV_BAR).padding(vertical = 3.dp).fillMaxWidth(0.96f)
        .clip(RoundedCornerShape(8.dp)).background(androidx.compose.ui.graphics.Color.Black)
        .drawBehind { dottedOutline(com.thorbox.app.ui.dots.Dot.Low, 8.dp) }
        .padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        // the dot language: NAV as a small lit tag, what's under the cursor in white, how to use it in grey
        Text("NAV", style = com.thorbox.app.ui.dots.Dot.name(androidx.compose.ui.graphics.Color.Black, 10.sp),
            modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(com.thorbox.app.ui.dots.Dot.White).padding(horizontal = 5.dp, vertical = 1.dp))
        // a toast's title says what happened and its body can be long: the title keeps its room and the body is what's cut.
        // Under the cursor it's the other way round (a sample's name is long, "A press" isn't). The tag already says NAV.
        if (title != "NAV") Text(title, style = com.thorbox.app.ui.dots.Dot.name(com.thorbox.app.ui.dots.Dot.White, 12.sp), maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp).then(if (toast) Modifier else Modifier.weight(1f, fill = false)))
        Text(body, style = com.thorbox.app.ui.dots.Dot.name(com.thorbox.app.ui.dots.Dot.Mid, 11.sp), maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 10.dp).then(if (toast) Modifier.weight(1f) else Modifier))
    }
}
