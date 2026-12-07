# PHOSPHOR

PHOSPHOR is Clamshell Beats' dot-matrix look: near-black surfaces, one signal-orange accent, and
everything that moves drawn as lit dots on a fixed grid. It ships as a theme (⚙ → LOOK) and grows
screen by screen; NIGHT LINE '79 (docs/ART_STYLE.md) stays until it covers every screen.

## Rules

1. **Light means sound.** Lit dots show audio that is playing, about to play or just played. Static UI is quiet grey.
2. **One thing glows.** The accent (#FF6A13) marks the single focus: the playhead, the selection, the armed control.
3. **Show the active layer only.** Controls appear for what's selected; the rest of the screen holds content.
4. **Dots stay put.** Motion is brightness changing on a fixed grid, with sub-dot anti-aliasing and phosphor decay.
5. **Thumbs first.** 48 dp targets or larger; the gamepad reaches everything.

## Tokens

| Token | Hex | Use |
| --- | --- | --- |
| void | #000000 | background, display windows |
| surface 1 / 2 / 3 | #0B0D10 / #14171C / #1D2128 | panels / cells / pressed |
| hairline | #262B33 | dividers |
| text high / mid / low | #EDEFF2 / #9AA3AE / #5C6470 | values / labels / hints |
| dot off / on | #1A1E24 / #E8ECF1 | the ghost grid / lit dots |
| accent | #FF6A13 | live and selected |
| caution | #FFD23F | −6 to −1 dBFS, CPU strain |
| record | #FF2B4A | record, clip |

Type: Inter for text, JetBrains Mono for labels (`app/src/main/res/font`, OFL), and the built-in 5 × 7
matrix font for live readouts (`DotFont`).

## Motion

A **dot field** (`ui/phosphor/DotField.kt`) holds a target and a shown intensity per cell. A rise lands
in one frame; a fall decays as shown × e^(−dt/τ), timed by the real frame dt, so 60, 90 and 120 Hz look
the same. A position between dots lights its neighbours in proportion (`splat`). Lit dots are drawn in
8 brightness buckets per colour, one `drawPoints` call each; nothing allocates per frame.

## Instrument characters

Every instrument is a character on a 20 × 16 grid (`ui/phosphor/Characters.kt`): the rat (SAMPLER),
Biscuit (SYNTH), Big Dawg (DRUMS), BLIP (MASTER and empty tracks). Each moves with its own track on the
beat (the rat nods, Biscuit sways, Big Dawg drops on the kick and flicks a stick on the snare, BLIP
bounces its antennae), wears an accessory for the track's sound, and shows mute, solo and clipping with
its eyes. Tapping one opens the instrument picker.
