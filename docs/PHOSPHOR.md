# PHOSPHOR

PHOSPHOR is Clamshell Beats' dot-matrix look: near-black surfaces, one signal-orange accent, and
everything that moves drawn as lit dots on a fixed grid. It ships as a theme (⚙ → LOOK) and grows
screen by screen. The NIGHT LINE '79 illustrations (docs/ART_STYLE.md) are retired: the characters' stages are dots in every look.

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
the same. A position between dots lights its neighbours in proportion (`splat`). In a field whose slots are one gradient (`cools`) a falling dot also cools
from hot to deep. Lit dots are drawn in
8 brightness buckets per colour, one `drawPoints` call each; nothing allocates per frame.

## Instrument characters

With SCENES picked (SET → LOOK), the picker, the mixer strips and VISUAL → BAND show little machines instead (DESIGN.md, SCENES). With PETS, the picker and BAND use 40 × 32 dot portraits. The sampler rat has a pink ear, tail and nose, Big Dawg wears amber, Cool Cat wears cyan, Pollo Asada has a red comb, Velvet Capy wears gold and BLIP lights up in purple. Portraits move in whole cells above a stationary deck. BAND reads each track’s meter and dims players silenced by mute or solo. Mixer faces use 20 × 16 cells, with GOAT on master.

Every instrument is a character on a 20 × 16 grid (`ui/phosphor/Characters.kt`): the rat (SAMPLER),
Cool Cat (SYNTH), Big Dawg (DRUMS), Pollo Asada (the FM synth), the goat (MASTER), BLIP (empty tracks). Each moves with its own track on the
beat (the rat nods, Cool Cat sways, Big Dawg drops on the kick and flicks a stick on the snare, BLIP
bounces its antennae), wears an accessory for the track's sound, and shows mute, solo and clipping with
its eyes. Tapping one opens the instrument picker.

## Top bar and mixer (phases 2 and 3)

`ui/phosphor/PhosphorBar.kt`. The top bar sits above every top-screen view when PHOSPHOR is on. Its readouts
are `DotText` fields (the 5 × 7 font, right-aligned, redrawn each frame in the draw phase). Only the
playhead glows. Mixer strips draw their fader, meters and pan through `phosphorFader` / `phosphorPan`, one
`StripDots` per strip, using the same fader law and gestures as the classic strip. Meter colours: white,
caution from −6 dBFS, record from −1, plus a peak-hold dot and a red clip row.

## App icon

`tools/icon/make_icon.py` writes the adaptive icon (foreground, monochrome, background colour): black,
a hit's waveform in white dots on a dim grid, four pads below with one orange. Edit the script, not the XML.

## Stages, grids, pads, knobs, song (phases 4 and 5)

- **Stages** (`ui/phosphor/DotStages.kt`): Cool Cat (SYNTH), Big Dawg (DRUMS) and the rat (DUCK) on 64 × 40
  dot fields in black windows, in every look. Cool Cat and the rat are their mixer sprites; Big Dawg has a stage-sized
  sprite (28 × 24, shoulders and chain) and sits behind his kit; everything they do is
  read from the engine (patch + synth telemetry, drum hits, the duck's gain reduction).
- **Grids:** the drum grid and the piano roll are a dot per step (lit by velocity, the playhead's notes
  orange); the step lanes are a column of dots per step, lit to the value.
- **Pads and keys:** flat keycaps (drum and sampler pads in their tint, the keys dark) with a three-dot
  LED that lights orange on a hit.
- **Knobs:** a ring of 25 dots over the 270° travel, the value dot orange while turning.
- **Song:** a row of bars, a dot each, parts named above; the bar under the playhead glows.
- **Synth pages:** their strokes are drawn as runs of dots.
- **Line drawings** (FX icons, EQ and master curves, analyser, VISUAL): `phStroke()` turns a stroke into a
  run of dots in PHOSPHOR (solid in other looks; hairlines stay solid).
- **Sample waveform:** dot columns on a 4 dp grid, small dots for the peaks, bigger for the body (RMS).
- **DUCK meter:** the squash as a dot row, the BOUNCE history as dot columns, the key against WEIGHT as dots.
- **Chrome:** `graffFrame` is a hairline, `glass` / `bezel` / `sheet` the flat surfaces (S1, void) with a
  hairline; `HwButton` keeps its surface when active (S3) and lights an LED (accent, record for warnings),
  so "one thing glows" holds even on busy screens.

## Design pass

- **Type:** three sizes, fixed faces. Live numbers in the dot font; values (13 / 16 sp, medium) and labels
  (caps, 11 sp, mid grey) in JetBrains Mono; names, titles (16 sp semibold) and sentences (12 sp) in Inter.
  Buttons use the label role whatever size a screen asks for. Corners: controls 5, pads 7, panels 10, sheets 12 dp.
- **Pads:** dark keys. The pad's colour shows only as an edge along the bottom, its waveform (sampler) and
  the glow when it's hit; the LED lights orange.
- **SAMPLE screen:** the sample and its waveform always; under them CHOP · PAD · KEY · TEMPO tabs show one
  layer of controls at a time (the "show the active layer only" rule).
- **Orange** is for the live and the selected only: big readouts are white.
- **Signature moments:** blinks when idle, a perk when the transport starts, Big Dawg's eyes flash orange on
  a hard kick (velocity ≥ 0.9), the rat's go red past 18 dB of ducking and he nibbles his slice when it's
  quiet. Stage dots are drawn at 0.8 of the pitch (bolder than readouts).
- **Motion between views:** `DotDissolve`: a void dot screen shrinks away over 220 ms (FastOutSlowIn),
  a few dots flashing orange in the first half.
