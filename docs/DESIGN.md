# DESIGN: dotted out

This is the source of truth for how Clamshell Beats looks. It was locked on 2026-12-09, from the
mockups on the design canvas: the language sheet, the beat visual, and DRUMS layout B. When a screen
and this file disagree, this file wins. Change it first, then the code.

It supersedes the colour and type rules in `docs/PHOSPHOR.md`. The dot engine described there
(`DotField`, `DotFont`, the characters' stages) is kept and is how most of this is drawn.

## The idea

Everything on both screens is made of dots: type, icons, keys, pads, knobs, meters, grids and the
characters. The background is black, and the only thing that isn't black is light.

There is one look. The LOOK picker is gone; the classic palettes stay in the code only until the last
screen has moved onto this language.

The top screen (1920 × 1080, about 853 × 480 dp) is the display. The bottom screen (1240 × 1080) is
where you play. Both are touch, but each screen's layout is built for that split.

## Light

| Role | Colour | Use |
| --- | --- | --- |
| black | `#000000` | every background |
| dot off | `#16191E` | the unlit grid that shows the dot field is there |
| dot dim | `#56606C` | idle outlines, beat markers (3.3 : 1 on black: a control's edge needs 3 : 1) |
| white | `#E8ECF1` | lit chrome dots, values, selection |
| mid | `#9AA3AE` | labels |
| low | `#6B7480` | hints |
| record | `#FF2D3A` | recording and clipping, everywhere |

**Each instrument glows its own colour.** The controls are white. An instrument's displays (its
grid hits, waveform, knob rings, the beat visual) light up in that instrument's gradient. The
gradient goes from its deep colour at rest to its hot colour at full level:

| Instrument | Name | Deep → hot |
| --- | --- | --- |
| DRUMS | fire | `#FF2800` → `#FF6E0A` → `#FFC814` → `#FFF078` |
| SYNTH | ice | `#143CA0` → `#148CDC` → `#3CDCE6` → `#C8FFFA` |
| SAMPLER | aurora | `#1428C8` → `#1478E6` → `#1ED278` → `#A0FF8C` |
| SONG, MIXER, VISUAL | neon | `#5A14B4` → `#BE28C8` → `#FF50AA` → `#FFBEE6` |

## States

Every control has four states, and only these four:

- **idle:** a dim, dotted outline with mid-grey type.
- **selected:** a lit dot field behind white type, with a white dotted outline.
- **live** (sounding, playing now): the instrument's hot colour at full brightness, with a glow.
- **record:** red, with a glow.

Nothing else glows. A control that isn't doing anything stays dim.

## Type

- **Doto** (OFL, `res/font/doto.ttf`) for every word and number. It is a dot-matrix face, so text
  belongs to the same grid as everything else.
- **`DotFont`**, the built-in 5 × 7 font, for numbers that move every frame: the clock, BPM and meters.
- **Sizes in sp:** 12 for labels (caps, tracked), 16 for names and values, 22 for big values, and 32+
  for the screen's one headline. Nothing goes below 12 sp; Doto is unreadable smaller than that.
- **Nothing truncates or clips.** A label that doesn't fit is a layout bug, not a reason for an ellipsis.

## Building blocks

- **Dot key:** a rounded, dotted outline (2 dp dots) at least 44 dp tall. Selected fills with a lit dot
  field. Every button in the app becomes one of these.
- **Dot pad:** a dot field with the sound's name in Doto. A hit lights the field in the instrument's
  hot colour and blooms. The selected pad has a white dotted outline.
- **Dot knob:** a ring of dots. The lit arc shows the value in the instrument's colour, and a white
  dot marks the pointer. The label sits under it and the value under that.
- **Dot card:** a panel is a card with a dotted outline. It holds a label, a big value, a dot chart and a
  footer line. The card that is playing is *filled*: its whole field lights in the instrument's colour.
- **Icons:** 11 × 11 dots, one per screen: SAMPLE, SYNTH, DRUMS, STEPS, SONG, MIXER, DUCK, VISUAL, SET.
- **Loaders:** 5 × 5 dot patterns (wave, rain, pulse) for anything busy, like splitting stems, loading a
  kit or saving.

## Shared controls (locked)

Laid out like a hardware panel and a DAW's control bar (Teenage Engineering, Ableton), so they read the
same on every screen.

- **Screen keys** (top screen, left, 72 dp wide): eight dot keys in four groups by job, with wider gaps
  between groups: SAMPLE · SYNTH · DRUMS (make), STEPS · SONG (arrange), MIXER · DUCK (mix), VISUAL. Each
  is its icon over its name over its identity dots, at least 44 dp tall.
- **Top bar** (44 dp, across the top screen): BPM and KEY on the left; PLAY / STOP, bar.beat and the
  bar's 16 step dots in the centre; the master meter, SET and ? on the right.
- **Deck tabs** (bottom screen, 48 dp): PADS · KEYS · DRUMS · STEP · FX, each with its instrument's icon
  (PADS = SAMPLE, KEYS = SYNTH, STEP = STEPS), its name and its identity dots.
- **Status line** (bottom screen, foot): identity dots, the track's name, what's selected, bar.beat and
  four beat lights.
- **Identity dots:** three small dots in an instrument's gradient mark everything that belongs to it:
  dim at rest, full when it's the one showing. STEPS takes the colour of the track it edits; SONG,
  MIXER, DUCK and VISUAL are neon.
- **States** are the four above: a screen key or tab is *live* in its colour while its instrument
  sounds and *record* red while it records. There are no other marker dots.
- **The transport lights white**, the same on every screen.

## The beat visual: the landscape

When a beat plays, a field of dots rises from the floor of the top screen in the instrument's
gradient:

- **Columns** are frequency bands, lows on the left.
- **Rows** roll back in time: the newest row is at the front.
- **Height** is loudness, and colour climbs the gradient with height.
- **Perspective:** far dots are smaller and dimmer, so it reads as a landscape.

When the transport stops, it settles flat and fades out over about a second. It sits behind the
screen's content, and anything drawn over it keeps a black field behind it: every key, label, step dot
and number has its own, so the landscape glows in the gaps between them but never under one. The VISUAL screen shows
the same landscape full screen.

## DRUMS (locked: layout B, one grid for pads and steps)

**Top screen: the beat is the hero.**

1. **Kit row:** the screen's name, then the kit with ‹ ›, dice, undo and save. Tap the name to browse kits.
2. **Info and Big Dawg:**
   - On the left: pattern A/B, groove, feel and swing as one line, with the groove controls under it.
   - On the right: Big Dawg in his own window (240 × 150 dp), not a corner stamp. He is drawn on a finer
     96 × 60 dot stage (locked: direction C): a shaded bulldog in his cap, with a scowl, rose ears, jowls,
     an underbite and his gold chain, behind a kit drawn in dots. The kit rests as deep-fire embers and
     each piece flashes hot on its hit; the kick's front head carries his paw print.
3. **The pattern:** every lane by 16 steps, full width, on black. Lane names are on the left with the
   selected lane lit, and step numbers are under the grid. Hits are lit by velocity; the playhead column
   glows fire.
4. **The breathing grid** (locked: option 4 of four): while the beat plays, the pattern's own empty
   steps are the beat visual. Each column is a band (lows left) and its empty steps warm in fire from
   the bottom up with that band's level. Hits and the playhead stay brighter than any breathing dot.
5. **Lanes:** the automation lanes under the grid.
6. **The floor:** the landscape, in fire, lives only below the pattern, behind the lanes row.

**Bottom screen: one 4 × 4 grid with two jobs.** A **PLAY / STEP** switch sits above the grid.

- **PLAY:** the 16 buttons are the pads (pad 1 bottom-left), with velocity, 16 LEVELS and REPEAT as
  before.
- **STEP:** the 16 buttons are steps 1–16 of the selected drum, left to right and top to bottom. A
  step that has a hit is lit, and the playhead sweeps across them. Tap to toggle a step. The bar pager
  reaches steps beyond 16.
- **Beside the grid:** the selected drum's name with ‹ › to change it, the SOUND / MIX / DUST pages, and
  that page's four knobs.
- **The switch is remembered:** the bottom screen opens the way you last left it.

## SAMPLER (first pass: today's layout, in dots)

- Every control, card and knob is dots (the shared building blocks, "One look, everywhere").
- **Slices:** each slice's colour is a step along aurora (blue → green), spread so neighbours differ,
  on the waveform, the chop pattern and the pads.
- **Pads:** dot pads. A black pad with a dim dot field in its slice's colour, lit while it sounds; the
  selected pad has a white dotted outline; an empty pad shows the unlit field.
- A layout of its own (as DRUMS got) comes after this pass has been tested on the Thor.

## SYNTH (first pass: today's layout, in dots)

- Every control, card and knob is dots, the knobs in ice.
- **Displays:** the oscillator, filter, envelope and LFO pictures, the preset meter and the keys draw in
  four steps along ice (deep → hot) where the classic looks used the four encoder colours.
- Cool Cat stays the dot cat. A layout of its own comes after Thor testing.

## STEPS (first pass: today's layout, in dots)

- **Track colours are instrument colours:** a section's colour (and so every track's, `kindColor`) is
  its instrument's: SAMPLE aurora, SYNTH ice, DRUMS fire; STEPS, MIXER, FX and VISUAL neon. This is the
  colour on STEPS, SONG and MIXER alike, the same family as the identity dots.
- **The step lanes** light each step's column of dots in its track's colour, deep at the bottom to hot at
  the top; the playing step burns hot.
- **The synth's piano roll** and its step panel draw in ice.

### STEPS, round 2 (awaiting the owner's look)

Two zooms of the same thing: **ALL** (every track) and **one track**. Going in, the track's row grows to fill the
screen; B, ALL or the STEPS key goes back out (200 ms, off with the system's Remove animations).

- **ALL is a table, not a set of cards.** One row per track, up to eight: name, M, length, steps. Rows have no boxes,
  only a 4 dp gap. The selected row alone has an outline, a lifted ground and a white name.
- **What a row draws:** drums and samplers stack a dot per hit on each step, brighter with velocity; the bottom dot is
  hot where the sound being edited plays. Synths (and a sampler's KEYS) draw a small piano roll. A muted row is dim.
- **Lengths are honest.** A shorter track ends in a dotted line and repeats after it at a third of the brightness; each
  row has its own playhead, so 12 steps against 16 are seen drifting. Over a page (1 bar, 2 where there's width):
  pages with FOLLOW, or WHOLE, which fits up to 64 bars on the row.
- **EDIT is a panel under the pattern, never a sheet over it:** a row of words to pick what (BAR, PATTERN, MOVE, PITCH,
  TIMING), a row of keys that do it, a row of words for what it applies to. Only the keys that act are outlined. On
  one track it takes the place of the lane strip and the dice.
- **Quiet keys:** M and S (here and in MIXER) are a letter on a faint plate until they're on: with up to sixteen on a
  screen, only what's muted or soloed may stand out.

## SONG (first pass: today's layout, in dots)

- **Patterns** are dot keys: the current one selected, live in neon while it plays (filling as it goes),
  one with notes at mid grey, an empty one dim. Track dots in their instrument colours; a small neon ring
  marks a pattern the song uses.
- **Parts** are dot keys too: selected when picked, live in neon while they play.
- **Pattern colours** step along neon; the timeline's playing bar burns hot neon.

## MIXER (first pass: today's layout, in dots)

- Strips are dot cards; the track's colour band is a row of dots in its instrument's colour, and the
  selected strip has a white dotted outline.
- Faders, meters and pan were already dots. The selected strip's fader cap and pan bar now light in its
  instrument's colour; meters stay white, caution yellow and record red.
- **Second pass (information, no dead space):** the strips take the whole width; + TRACK, RESAMPLE and
  SAVE MIDI moved from a full-height side column into the header (with the track count, instead of usage
  hints); MASTER's second line is the mix live (short-term LUFS, true peak, gain reduction). Each strip
  says what's on it beside its character (preset and VA / FM, kit, or sample and chops; notes or hits;
  bars) and, only when it has any, its routing in signal orange (FX sent to it, DUCK KEY / DUCKED, MIDI
  CH). Wide strips put character and words side by side, narrow ones stack them. The pan's value sits
  beside the fader's.

### MIXER, round 2 (awaiting the owner's look)

- **Up to four tracks, with 100 dp each:** the rich strips as above. Under 176 dp the character sits over the words.
- **More tracks, or less width:** one **channel panel** across the top holds everything about the selected channel (name
  and sound, EQ curve, LEVEL, PAN, FX, DUCK). It leads the screen; the strips under it keep only what's scanned and
  grabbed: name, M, S, level, pan, fader and meters. Strips have no boxes, the selected one has an outline.
- **Three dots** at a strip's top right are EQ, FX and DUCK, in the panel's order; lit when in use, and DUCK brightens
  as it pulls.
- **Under 64 dp a strip** (eight on half a screen) the name is written up the side of the fader.
- **MASTER** is always the last strip, set 6 dp apart. Its panel has the live loudness and what's done to the whole
  mix (RESAMPLE, SAVE MIDI).
- **Words that don't fit** lose a bracket, then a word, then letters, or use a shorter wording. Never "...".

## DUCK (first pass: today's layout, in dots)

- DUCK is part of the mix, so it glows **neon**: the gain-reduction meter, the curve and the dot readouts.
- **Presets** are a stepper (‹ name ›) in one look: the four names don't fit one 44 dp row at 12 sp.
- The rat stays as he is (already dots).

## VISUAL (first pass: today's layout, in dots)

- VISUAL glows **neon**: the spectrum, the heat colours of every mode, the beat pulse, the goniometer,
  the low / mid / high bands and the track bars.
- The header drops its tempo and key in one look (the top bar shows them), so the four modes fit.

## SETTINGS and the sheets (first pass, in dots)

- Every sheet and dialog (settings, presets, projects, export, EQ, master, mic, pad edit…) is a dot card:
  black inside a dotted outline.
- **Settings tabs** share their row by the length of their names, 44 dp tall; the SETTINGS title gives
  its room to them (the SET key in the top bar is lit while the sheet is open).
- **Section tags** on every screen header show the section's identity dots instead of grey ones.

## Process

1. Mockups first; a screen's layout is chosen and "locked" before its code changes.
2. One PR per screen. Each PR moves that screen onto this language as a new layout, not a reskin.
3. Each screen is checked against screenshots from the Thor itself (`thor-shots`), not only the emulator.
4. Order: DRUMS, then the shared chrome (rail, top bar and deck tabs, as dot keys with icons) and the
   one-look switch, then SAMPLER, SYNTH, STEPS, SONG, MIXER, DUCK, VISUAL and SETTINGS.
