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
- **Loaders:** 5 × 5 dot patterns (wave, rain, pulse) for anything busy, like loading a kit
  or saving.

## Values, tabs and actions (round 2, awaiting the owner's look)

A panel of equal dotted boxes hides what matters. Three controls that look like what they do (`ui/dots/DotControls.kt`), first used on
SAMPLE:

- **A value has no outline** (`DotDial`): its label in grey, the value in white, and nine dots lit up to where it sits, in the
  instrument's colour. Drag to change, double-tap to reset; where it moves in whole steps, a tap on the left or right half is one step.
- **A tab has an outline only when it's the one showing** (`DotTabs`).
- **An action is a dot key**, as everywhere (`DotKey`, or `DotIconKey` with an 11 × 11 icon).
- **Groups are made with space**, 4 dp inside a group and 14 dp between, not with a card round them. A card never holds a card.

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

- **Track bar** (round 2, awaiting the owner's look): the tracks, as a 56 dp column at the right edge of the top
  screen, under the top bar. Screens on the left, tracks on the right. It's a column because the Thor's top screen has
  width to spare and no height: a row would have cost DRUMS its lane names.
  - **It supports the screen.** Only the selected tile has a face (the *selected* state, or *record* while armed). The
    others are a 12 sp mid-grey name over five level dots in the instrument's colour, on black, with no outline.
  - **Muted:** MUTE takes the level's place. On a tile under 40 dp tall the name is struck through with white dots
    instead. No red: red is recording and clipping.
  - **Sizes:** tiles share the height, 56 dp at most: 45 dp with eight tracks on the Thor. In SPLIT the bar is 40 dp
    wide between the panes; on a phone it's in the page rail, where eight tiles are about 35 dp tall.
  - It isn't shown on MIXER, whose strips are the tracks, nor where the content area is under 420 dp wide.
- **Back** is B and Android's Back alike. Every jump to a related screen can be undone with it.
- **Names for TalkBack** come from the same label the NAV status line shows (`navClickable`, `navAdjustable`): give
  every control one, and pass `selected` and `state` where it has them (a knob or fader: its value with the unit, and
  `at`). `input/Talk.kt` has the rest: `talkPress` for a held key, `talkAsk` for a drawn readout, `TalkCells` for drawn
  pads. Semantics never read the playhead or a meter. A drawing without semantics (icons, scenes, the landscape) is silent.

### SPLIT on a phone (round 2, awaiting the owner's look)

Under 440 dp tall, SPLIT is as wide as the Thor's top screen but has 70 dp less height, so height is what the short layouts save
(`LocalShortSplit`, `SplitFit`). The Thor, and SPLIT at 1920 × 1080, never use them.

- **The deck gets what it's drawn for, 308 dp**, and the screens get the rest. The pads don't move from screen to screen.
- **Nothing is shown twice.** Screen keys are 56 dp wide. The top bar stays one row from 432 dp. The deck's status line is there only for
  the NAV cursor or a QUICK START hint.
- **DRUMS:** no drum name (it's lit in the grid), kit UNDO (top bar) or machine; the grid gets their height.
- **STEPS:** the lane strip and the dice take turns, on one key named after the lane. While EDIT is open the row tools step aside. On the STEP deck
  the sounds' names run up the keys, like the mixer's narrow strips.
- **SYNTH:** one row for the sound from 430 dp; the matrix stacks its keys over its knobs.
- **MIXER:** always the channel panel over slim strips: the rich strips would leave the faders no travel.
- **LIVE turns the shares round:** the deck takes 58 % in its wide shape, so every key is finger-sized, and the stage view takes the rest.
- **Small phones** (a screen under 400 dp wide): the library is away or over the sample, and the repeat rates slide.

## Changing screens

One move for both screens (`switchFade`, `DotSweep`): the new screen opens through a screen of dots in 240 ms, from the side you're
heading to. Further down the rail opens from below, a tab to the right from the right. The edge is lit in the new screen's colour.
What's behind it shows through, and it can be touched from the first frame. With Remove animations on it's a plain cut.

## The beat visual: the landscape

When a beat plays, a field of dots rises from the floor of the top screen in the instrument's
gradient:

- **Columns** are frequency bands, lows on the left.
- **Rows** roll back in time without a step between them (`LandField`): the newest row is at the front and always now. A row
  keeps the beat it was born with, so a kick is a line of light travelling to the horizon, never a flash of the whole field.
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

## SAMPLER (round 2, awaiting the owner's look)

The job, in order: hit a pad, see its sound, shape it. So **the waveform leads**, the pad you hit comes second, and the
chop tools and settings support them.

**Top screen, top to bottom** (the library stays beside it: hidden, a column, or open wide):

1. **Two scope keys (52 dp).** The whole **SAMPLE** by its name, with key, tempo and length; and the **PAD** you last hit, its
   number big in its slice's colour, with what's set on it. The lit one is what everything below is about. This is the
   only place the two are switched, and L3 does the same.
2. **The waveform**, everything that's left (about 220 dp on the Thor). In SAMPLE it's the whole sample in its slices with
   numbered flags. In PAD it *is* the pad's slice, whichever pad you hit, with START and END. The selected slice climbs to its hot
   colour with loudness; the others stay flat and dim.
   - **LOOP pads:** IN and OUT handles in a lane along the bottom, small arrows running the way the loop runs, the crossfade as
     two crossing ramps, the part after OUT darkened, and the playhead circling as a bright dot.
   - **SHAPE** draws the envelope over the slice in real time, in the loop's place: one picture at a time. The ramps show only on LOOP.
   - The words RENDERING or FINDING A LOOP, with five running dots, sit over a wave that still plays the old sound.
3. **That scope's tabs**, with PLAY (hold) and STOP at the end: SAMPLE has CHOP · PITCH · SEQ; PAD has TUNE · LOOP ·
   SHAPE · FILTER · MUTE. PAD EDIT is gone as a separate sheet: its five pages are the PAD's tabs, so every setting has one home.
4. **The controls of the tab showing**, close under it: one row on the Thor, two rows broken between groups where it's narrow. With big text on a small screen the tabs slide and the side scrolls, so no word is cut and the waveform keeps its height. INFINITE is the
   first and widest on LOOP. A choice with several answers (METHOD, STRETCH) opens in this same place, never as a dialog.

**Bottom screen:** the 16 pads, then one row: COPY · SWAP · MUTE · UNDO, and set apart from them LEVELS · KEYS. COPY and SWAP light
the pads that can take the sound; MUTE turns pads into mute buttons. A one-shot pad carries no mark (it's the usual case); NOTE ON and
LOOP have a 5 × 5 dot mark, and MUTED, KEYS and the mute group are written out.

**KEYS for samples:** the KEYS deck in aurora instead of ice, with a row over it: PADS (back), which pad, KEEP LENGTH. The keys show the
note and how far it is from the pad as it sounds ("+3"). The pattern lane shows KEYS notes as outlined cells with the same number.

**Motion:** one move. Going from SAMPLE to PAD, the waveform zooms from the whole sample into the pad's slice (260 ms, exponential
ease-out), which shows where in the sample it is. From pad to pad it cuts, because you're playing. With Android's animations off it
always cuts.

- **Slices:** each slice's colour is a step along aurora (blue → green), spread so neighbours differ, on the waveform, the
  pattern and the pads. A copied pad keeps its slice's colour.

## SYNTH (round 2, awaiting the owner's look)

- **Task path:** pick a sound, hear and see it, bend it with four macros, or open one stage and shape it.
- **What leads:** the picture of the sound. Then the four PLAY macros (or the open stage's knobs). The signal path and
  the sound's row are chrome: thinner, dimmer.
- **Rows:** the sound (name between < and >, then DICE · MUTATE · UNDO · A/B · SAVE) · the signal path · the picture, with the
  character small beside it · the hands. 10 dp between groups, 4 dp inside one. No cards, no nested outlines.
- **The signal path is one dotted line, not five boxes.** It runs unbroken from SOURCE to SPACE and becomes each stage's
  picture as it passes: the wave, the filter's curve, the envelope with the newest note on it, the LFOs at their real phase,
  and the line opening into left and right. The open stage is the hot part of the line on a faint field; the rest rests in
  deep ice. While a note sounds a soft pulse runs along it (the screen's one focal motion: it says which way the sound
  goes). With Remove animations on, the line lights without the pulse. PLAY stands apart to its left: it is the whole sound.
- **PLAY sits in the same strip** rather than in a separate PLAY / EDIT mode, so nothing is ever more than two presses away
  and there is no mode to be in the wrong one of. The strip never moves between stages.
- **Macros** are two-sided dot knobs: dark in the middle, lit out towards the value. The readout says which way in words.
- **A ring tells the truth:** the lit arc is where you put the knob; a white dot is where the sound really is (a macro's bend,
  an LFO, an envelope, live from the engine). While a source is armed, small white dots outside the ring show how far it
  moves that knob, and knobs it can't move dim.
- **Sizes:** at 640 dp and up, two pages side by side and one row for the sound. Narrower: the name on its own row over five
  equal keys, one page at a time. Under 340 dp (a phone upright): rows of three. If the height runs out, it scrolls.

### The synth display (round 2, awaiting the owner's look)

`SynthScope(patch, telemetry, modifier)` is the synth's hero: the sound itself, on black, in ice. It takes the
largest free area of the screen and has three pictures, each with one thing to read:

| Picture | The one thing | How it's drawn |
| --- | --- | --- |
| WAVE | the shape of the sound | two cycles, thick, over a thin deep-ice ghost of the oscillators before the filter and drive |
| SHAPE | how it moves | the last 1.3 s of cycles, newest in front, nearer lines hiding what's behind them |
| SPECTRUM | what the filter does | a column per harmonic, a dim cap where each stood before the filter, the filter's curve on top |

- **Its words** have their own strip above the picture (never over it): the three names on the left, 48 dp targets,
  the one showing in white over a row of dots; on the right the knob being turned with its value, else the note.
  Narrower than 340 dp it names only the picture showing.
- **Bright means sounding.** Playing burns up to hot ice with a glow; the preview shown in silence stays two steps cooler.
- **Light moves, the wave doesn't bend** (`ScopeMotion.kt`): shape and height are always the sound's own. A note that lands sends a
  crest of light across in 260 ms, left to right as the path runs; held, the path's own pulse runs along the wave in step with it.
- **Pictures never cut:** a new sound, a note after silence and the preview after a note grow out of what was showing, over 0.1 to
  0.3 s. In SHAPE the preview rolls away over the horizon as the note comes in.
- **Movement leaves a wake:** the wave of the last 0.3 s, thin and deep. A still sound covers its own. Afterglow cools down the ice
  gradient (`DotField.cools`) and never greys out.
- **Motion explains:** the wave is locked to the oscillator's phase, so only the sound moves it. While a knob turns, the
  wave it left lingers behind the new one and the part it works on lights up, for under a second. With the system's
  Remove animations on, the pictures change about six times a second with no trails and no rolling.
- **It stops:** nothing is redrawn in silence once the last note and the afterglow have gone.
- **Page pictures** (`SynthViz.kt`) follow the same rules on a smaller field: one thick curve, the sounding note as a white
  ball on it, up to three facts on top that the knobs don't already say, 12 sp or more. When they don't fit, the quiet
  words go first, never half a word.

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

### SONG, one idea (round 2, awaiting the owner's look)

Patterns, the song and launching are the same material, so they share one look and one screen:

- **The strip is the song.** The timeline and the parts list were two pictures of one thing; now each part is a
  key as wide as it plays, filling in neon while it does, never under 56 dp (a long song scrolls). The key at its
  end adds the pattern you're on, right where it will land.
- **The pads** (`PatternPad`) are the same component LIVE launches: number, a dot per track, a ring when the song
  uses it, neon filling while it plays, white and counting while it waits.
- **One panel** beside them for whatever was picked last, the part or the pattern.
- **`QuantKey`**: a setting you step through, its name over its value, in one key.
- KEY left the header: the top bar has it.

## LIVE (round 2, awaiting the owner's look)

The performance mode. It is SONG's other face, so it has no new screen key: **hold SONG** (or press it again when
it's showing), or **hold FX** on the deck. The locked keys and tabs don't move or change; while LIVE is on they step
aside, because the things they do (stop, record, open an editor) are what must not happen on stage. Leaving puts
back exactly what was there.

- **The deck operates.** Three groups, told apart by space: one field, four across (16 patterns, then 8 tracks, so
  the D-pad walks straight through); the moves in a column with **DROP** biggest; the stored mixes, ALL IN and CLEAN
  at the foot. Choices made before a set wait on SETUP. Each move that has a button says so in its corner.
- **The stage view is seen from two metres.** The playing pattern's number and the count to the next change are as
  tall as fits (about 196 dp on the Thor), the tracks 20 sp and up. The landscape rolls behind the tracks, neon.
- **One moment: the DROP.** With the mix held out, the landscape sinks and a ring of dots closes from the edges,
  reaching the middle on the one; then it bursts back out over 0.6 s. A BUILD closes the same ring, fainter, over
  its bars. Nothing else moves for show. Blinks follow the beat, every other beat above 170 BPM, so nothing goes
  over 3 a second, and the burst comes at most twice a second. With *Remove animations* on, there is no ring.
- **The record is on stage while you scratch.** With SCRATCH open, the space between the two numbers holds its waveform and
  needle over the scratch's notation, drawn as SCRATCH's own top screen draws them, in dots three quarters of the stage's, with
  no box, no words (its name goes on the line of what's thrown at the mix) and no black behind it: the DROP's ring passes
  under it. The numbers keep their places and their size; where the record would get less than 30 dots they give up one step, never under
  3 dots a stroke for it. The next pattern's number stands beside the count, and if even that has no room, the words under the count
  name it. A countdown keeps the width it began with, so nothing jumps when 10 becomes 9. With *Remove animations* on, it changes
  six times a second instead of rolling. VIEW takes it off.
- **DROP and BUILD follow you to SCRATCH**, in what the round record leaves of its box: a column at its side, or a row under it
  on a narrow pane. The record shrinks for them only when there's nothing left over, and never under 140 dp; then they aren't there.
- **Recording is a clock.** REC JAM shows how long the set has run, in record red, in the same words everywhere: the
  stage (REC 3:07), its key (KEEP 3:07), and SONG's screen key from any other screen.
- **States** are the four above. *Waiting* is white blinking on the beat, for a pattern, a track or a mix alike.
- **Three shapes:** near-square deck; under 420 dp wide, a second row of keys on top and no status line; much
  wider than tall (a phone), the foot becomes a third column.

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

## FX SCENES (round 2, awaiting the owner's look)

Each FX tile holds a small machine that behaves like its effect (`ui/scenes/FxScenes.kt`), in neon with a white actor.

- **The control leads.** An effect that's off is a dim still at half light, so twelve of them don't compete; only the ones that are
  on move. The marker, the crosshair and the TO label carry their own black, and the scene keeps clear of the name and the readout.
- **It tells the truth.** X, Y and the timing are the engine's own numbers (delay time, loop length, gate pattern, decay, stop time).
- **On in 150 ms, off faster.** No whole-field flashes.
- **Still pose:** with Remove animations on, each shows one telling moment that follows X and Y (ECHO: every repeat at once).
- **Large** on the XY surface: one latched effect fills it, several share it in equal parts.

## SETTINGS and the sheets (first pass, in dots)

- Every sheet and dialog (settings, presets, projects, export, EQ, master, mic, pad edit…) is a dot card:
  black inside a dotted outline.
- **Settings tabs** share their row by the length of their names, 44 dp tall; the SETTINGS title gives
  its room to them (the SET key in the top bar is lit while the sheet is open).
- **Section tags** on every screen header show the section's identity dots instead of grey ones.

## SCENES (round 2, awaiting the owner's look)

Small animated machines that stand for a sound, in the instrument's window (`ui/scenes/`). An original cast: anonymous little
workers in white, their machine in the instrument's colour.

- **One idea each, and it explains the sound.** Before a scene is drawn it has a one-sentence thesis: what you should feel, and
  which part of the sound the motion explains. If a control can't be seen in it, the scene isn't finished.

| Scene | Suits | Notes | Brightness | Movement | Length | Width |
|---|---|---|---|---|---|---|
| ROPE WALKER | analog | throw the rope, and him | jagged or smooth | wind | how long it swings | a second rope |
| SPRING LINE | analog, keys | pull the weights | shine | the beam rocks | how long they bounce | clocks drift into a wave |
| THE LIFT | mono, bass | call it to a floor | windows still lit | the car swings | snaps or glides | a second lift, lagging |
| DRAWING MACHINE | FM | throw the drawing open | the small wheel's size | the sheet turns | how long ink lasts | petals (the ratio) |
| PLATE SPINNER | FM, keys | spin a plate up | the glaze | poles bend | how long before a wobble | bigger china |
| HIGH DIVERS | keys, FM | a diver jumps | glitter | the swell | how long the board rings | the splash |

**THE SPLICER** (sampler, in aurora): a tape in sixteen pieces, one per pad. A hit lifts its piece and the worker cuts it; pitch is the
reels' speed, slice length how long a piece stays up, cutoff the wave, reverse the reels' direction.

- **Light:** lots of black. White is for the person doing the work; the machine uses the instrument's four steps, deep at rest,
  hot only where a note just landed. No full-field flashes.
- **Physics, not easing:** springs, gravity, a real wave on the water. Fixed 1/120 s steps, so every refresh rate looks alike.
- **Idle is alive but calm**, and something small happens now and then (a bird on the pole, a duck, someone gives up on the lift).
- **Two sizes:** a stage of 40 rows (64–112 dots wide), a mixer tile of 24 rows (28–44 wide). Lay out from the grid.
- **A sound keeps its machine:** scene and proportions come from its name. Tap swaps, hold pins to the track (a dot pin, top right).
- **Restraint:** GLASS on SUBTLE or OFF halves the rate and lets a quiet scene rest; Remove animations leaves a settled pose whose
  light follows the level; off screen it doesn't run.
- **The same machine everywhere:** the instrument's screen, its mixer strip and VISUAL → BAND. The instrument picker shows one per card,
  playing a short phrase on the picked card and still on the rest, under plain names (SAMPLER, ANALOG, FM, KEYS, DRUMS).
- **PETS** (SET → LOOK → SCENES) keeps the characters. Empty tracks and MASTER keep theirs either way.

## QUICK START

- **Two ways to start, the same size, side by side:** hear the demo, or MAKE A BEAT. The four TRY keys are smaller, under or beside them.
- A key that leaves the card says what to do next in the deck's status line, in the name's place too, so the words fit half a screen.

## PROJECTS (round 2, awaiting the owner's look)

- **The list leads.** A project is a line, not a box: its beat (two bars, a row per track in the instrument's gradient,
  three for the first drum track, louder hits bigger), its name (16 sp), and one line with when, tempo and key. Only the selected line has an
  outline. The project you're in reads "Playing now".
- **One set of keys, for the selected project.** OPEN, or KEEP VERSION for the one you're in, is the one wide key; the
  rest sit under it in rows of three. Wide: list left, project right. Narrow: the keys open under the line.
- **Panes, not dialogs:** NEW, VERSIONS and DELETED take the project's side; B or BACK returns.
- **Files** (import, back up everything, share my sounds) are the last lines of NEW: two presses however long the list
  is, and not among one project's keys, since they're about all of them.
- **The save light** (an addition to the SET key): nothing when everything is on disk, a white dot while it isn't yet,
  record red when it can't be. Holding SET keeps a version.

## Process

1. Mockups first; a screen's layout is chosen and "locked" before its code changes.
2. One PR per screen. Each PR moves that screen onto this language as a new layout, not a reskin.
3. Each screen is checked against screenshots from the Thor itself (`thor-shots`), not only the emulator.
4. Order: DRUMS, then the shared chrome (rail, top bar and deck tabs, as dot keys with icons) and the
   one-look switch, then SAMPLER, SYNTH, STEPS, SONG, MIXER, DUCK, VISUAL and SETTINGS.
