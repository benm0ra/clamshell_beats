# Changelog

What changed, newest first. Releases are the `v*` tags; everything since the last tag is under
**Unreleased**. Add a line here in the same PR as the change, written for players (what it does for
them), not for developers.

## Unreleased

### Player-facing
<<<<<<< HEAD
- **Demo song: Velvet Crates**: a four-bar boom bap loop on all eight tracks (a chopped break, two kits, KEYS e-piano, bass ducked by the kick, organ, FM vibes, strings), in C minor at 90 BPM. The first launch opens it; SET → SYSTEM → DEMO SONG opens it any time as a new project (yours is saved first, and the demo only saves once you change it).
- **DEMO BENCH** (SET → SYSTEM): plays the demo song for 8 bars and measures the audio engine live (average, worst block, dropouts), so you know what a real 8-track song costs on your device.
- **KEYS synth, with Velvet Capy**: a third synth engine for hip hop, soul and jazz: a modelled TINE electric piano, a buzzier REED one and a TONEWHEEL drawbar organ with percussion, key click and a rotary speaker. BARK makes it growl when played hard; tremolo, damper and ring-down that fades faster up high. Eight ELECTRIC sounds (SUITCASE, DUSTY RHODES, BARK EP, WURLI 200, WURLI GRIT, JAZZ ORGAN, GOSPEL ORGAN, ROCK ORGAN), dice and mutate. Add it from + TRACK as Velvet Capy, a capybara in a beret who sways on the swing, nods on 2 and 4, and gets his own big stage behind the keys.
=======
- **Fix: opening a project could show (and play) an empty pattern** when the project before it was on another pattern or playing a song. Its notes are there now.
- **VISUAL → LIVE replaces PLASMA**: a dot-matrix visualizer that's also useful. It shows the position, tempo and loudness in big dot digits, the bar's steps, every track's level in its instrument's colour (yellow from −6, red from −1, with peak hold), the mix's spectrum with falling peaks, and a scope along the bottom, all fading like phosphor. VISUAL opens on it.
- **STEPS, redesigned**: the whole beat at once on drum and sampler tracks (a row per sound, tap or drag to place hits, brightness is velocity), a track strip to pick what you edit, the selected row's VEL / PROB / GATE in a lane strip lined up under the grid, and row tools: shift ◀ ▶, **EVEN** (spread n hits evenly over the bar), **COPY ALL** bars, **CLR ROW**. The play, record, BPM and TAP keys that repeated the top bar are gone (TAP stays with the groove controls), and the controls sit in two slim rows instead of three.
- **DUCK and several synths**: a track you add (or switch) to an instrument that already dips under DUCK now dips too, so SYNTH 2 pumps like SYNTH instead of playing straight through, and the app tells you. DIPS has **ALL SYNTHS** to dip every synth track at once.
- **HAPTICS** (SET → CONTROLS): a short tap under your finger on the touch deck's pads and keys, when you place a step, and when a fader passes 0 dB, so unity is easy to find without looking. LIGHT (default), STRONG or OFF; only on devices with a vibration motor, and never for MIDI or the buttons.
>>>>>>> fix/project-open-pattern-race
- **Switch between tracks of the same kind**: with two sampler tracks (or synths, or drum tracks), press SAMPLE (or PADS) again to show the next one, or tap the track switch at the top of the page, which names the track shown (SAMPLER 2 · 2/3 ▸); it shows on the Thor's top screen too. Tapping a name on MIXER still works too.
- **The mixer lines up**: every strip's top part has the same height, so the EQ, pan, level and fader rows sit level across the mixer however much a strip has to say (a long sample name, DUCKED, DUCK KEY). Routing is one line.
- **Pollo Asada in dots**: on the mixer and in the instrument picker he's now a 20 × 16 dot character like the rat, Cool Cat and Big Dawg (white phosphor, the same eyes for mute / solo / clipping). He bobs on the beat and pecks on the off-beat. His big stage on the SYNTH page keeps its colours, like the other stages.
- **The goat holds the MASTER** (the G.O.A.T.): a new 20 × 16 dot character with horns, ears and a beard, who head-bangs on every beat; his eyes go red when the mix clips. BLIP keeps the empty tracks.
- **Cool Cat is the analog synth**: the picker calls him "analog synth" beside Pollo's "fm synth", the synth page's switch reads ANALOG / FM (it said VA), and the mixer strip says ANALOG or FM.
- **STEPS, redesigned**: the whole beat at once on drum and sampler tracks (a row per sound, tap or drag to place hits, brightness is velocity), a track strip to pick what you edit, the selected row's VEL / PROB / GATE in a lane strip lined up under the grid, and row tools: shift ◀ ▶, **EVEN** (spread n hits evenly over the bar), **COPY ALL** bars, **CLR ROW**. The play, record, BPM and TAP keys that repeated the top bar are gone (TAP stays with the groove controls), and the controls sit in two slim rows instead of three.
- **DUCK and several synths**: a track you add (or switch) to an instrument that already dips under DUCK now dips too, so SYNTH 2 pumps like SYNTH instead of playing straight through, and the app tells you. DIPS has **ALL SYNTHS** to dip every synth track at once.
- **HAPTICS** (SET → CONTROLS): a short tap under your finger on the touch deck's pads and keys, when you place a step, and when a fader passes 0 dB, so unity is easy to find without looking. LIGHT (default), STRONG or OFF; only on devices with a vibration motor, and never for MIDI or the buttons.
- **VISUAL → LIVE replaces PLASMA**: a dot-matrix visualizer that's also useful. It shows the position, tempo and loudness in big dot digits, the bar's steps, every track's level in its instrument's colour (yellow from −6, red from −1, with peak hold), the mix's spectrum with falling peaks, and a scope along the bottom, all fading like phosphor. VISUAL opens on it.

### Developer
- `model/DemoSong.kt` (pure data, `DemoSongTest`); `ProjectManager.openDemo`, first-launch seeding (`demoSeeded`); `AppState.runDemoBench`; CI smoke runs `--ez demobench true` and publishes `bench.txt` with the screenshots, so `ci-shots/by-sha/` keeps a load history per commit.
- `Synth.h`: `Engine` 2 = KEYS (TINE partials + ×7.11 bell + pickup bark; REED harmonics into a soft clip; TONEWHEEL nine drawbars with 4 morphing registrations, percussion, click, rotary via `tremVib`), per-voice DC blocker, pitch-scaled ring-down; `kParamCount` 48 (ids 42–47 appended). Chorus tap index masked (a fuzz-found out-of-bounds read). `KeysMod`, `SynthCategory.ELECTRIC`, `CapyStage.kt`, `Character.CAPYBARA`, picker engines 0/1/2.
- `AppState.tracksOf / currentTrackOf / nextTrackOf`; `Character.ROOSTER` replaces `PolloIcon` (deleted); smoke shot `sample-tracks.png`.
- `ui/StepsBeat.kt` (`BeatGrid`); `GrooveController.cellToggle / cellOn / rowShift / rowEven / rowCopyBar / rowClear / rowHitsInBar`; smoke shots `steps-drums.png`, `steps-synth.png`.
- **ci-shots keeps the last six commits' screenshots** (`by-sha/<commit>/`, newest also at the root) and retries its push when another run got there first: with several PRs in CI at once, one run's push used to be rejected (failing its job) or replace another's screenshots before review.
- `engine_test`: DUCK with three synth tracks, two targeted: both dip by ~24 dB, the third stays at unity.
- `io/Haptics.kt` (predefined TICK / CLICK / HEAVY_CLICK effects, `VIBRATE` permission).
- `phosphor/LiveBoard.kt` (one `DotField` sized to the screen, 7 dp pitch); `levelUnit` tested; the PLASMA shader is gone (no more `RuntimeShader`).

## 0.9.0-beta.1

The first public beta. (Its tag was planned for 2026-12-11 but not pushed then, so everything built since is in it too.)

### Player-facing
- **Fix: phone mixer.** On a phone's mixer page, strips that also show DUCKED or DUCK KEY drew their fader dots over the level readout. Short strips now use a smaller character, EQ and pan, so the fader keeps its height, and the dots always fit their space.
- **Privacy policy** (docs/PRIVACY.md): what the app uses and why. In short, nothing is collected or sent anywhere.
- **WI-FI MIDI** (SET → MIDI): connect a Mac (Audio MIDI Setup → Network) or a Windows PC (rtpMIDI) over Wi-Fi, no cable. It's then a MIDI device like any other: play the app from your DAW, send notes and CLOCK OUT to it, or follow its clock with SYNC IN.
- **Phone layout**: on a single-screen phone the app runs in landscape with SHAPE (the top screen) and PLAY (the deck) a full screen each, switched from a rail at the edge; SPLIT shows both. SET → LOOK → LAYOUT: AUTO / PAGES / SPLIT.
- **Load check**: SET → SYSTEM shows the audio engine's load live (now and peak) and has a LOAD TEST that renders a heavy 8-track scene in the background and says how much headroom this device has; while playing, the app warns when audio is near its limit or drops out, and what to turn down.
- **Welcome tour**: the new characters on + TRACK, and a fourth card on playing with others (Link, controllers and MIDI LEARN, SYNC IN).
- **MIDI LEARN** (SET → MIDI): touch a synth knob, mixer fader or pan, the tempo, or pick PLAY / STOP / REC, then move a control on your controller. Saved with the app for every project; tap a mapping to remove it.
- **Pitch wheel and sustain pedal**: the wheel bends synth tracks (± 2 semitones, adjustable up to 12), and CC 64 holds synth notes until the pedal comes up.
- **SYNC IN locks to MIDI clock**: beat for beat with the master instead of just near its tempo (the engine's phase-locked loop rides out USB / Bluetooth jitter), CONTINUE resumes from the master's Song Position, and the top bar reads midi in while following.
- **Fix: dev updates refusing to install** ("that build is from another branch"). The DEV channel now only ever carries main's build, and build numbers come from the commit time, so a newer build always installs over an older one, including over a pull-request build installed before.
- **Retroid Pocket + Dual Screen Add-On**: SET → LOOK → SWAP SCREENS puts the deck on the other screen (applies at once). Two same-shaped panels no longer confuse the layout (the app's own screen takes the session), and on a 16:9 deck the 4×4 pads keep their shape instead of stretching flat.
- **Ableton Link**: SET → MIDI → ABLETON LINK plays in time with Live, Bitwig, Logic, Koala or another Thor on the same Wi-Fi: one shared tempo, bars lined up (PLAY waits for the session's next bar), and optional START/STOP SYNC. The top bar's tempo reads link · N while you're in a session.
- **8 tracks, readable**: with many tracks the mixer's strips no longer cut names to a letter or the level to "+0,(" (no ⋯ on narrow strips: long-press the name for the track menu), and the instrument picker's characters sit two by two on narrower screens instead of wrapping their names letter by letter.
- **MIXER shows more, wastes less**: the strips take the full width (+ TRACK, RESAMPLE and SAVE MIDI moved into the header; MASTER shows the mix's loudness, peak and gain reduction live); each strip says what's on the track (preset, kit or sample, notes, bars) and, when it has any, its routing (FX sent to it, duck, MIDI channel); the pan's value sits beside the fader's.
- **Sturdier project loading**: a project with a damaged number in it opens with that setting at its default.
- **FX readout**: the FX deck's empty top-row space shows the effect you're on, its two values live in real units (LP 820 · RES 40%, 1/8 · FB 60%…) and its track, or what each axis does when it's off; the status line lists every effect that's on with its values (it used to say "0 effects on" and didn't update).
- **Fix: adding a track on the Thor.** The instrument picker was taller than the top screen, so its add button was off the bottom edge. It's now a wide sheet that fits: characters on the left, starting points and ADD on the right.
- **Pollo Asada in the instrument picker**: + TRACK now offers the FM synth beside the rat, Cool Cat and Big Dawg, with the eight FM sounds as starting points, and FM tracks show Pollo on their mixer strip.
- **CHORDS is saved with the project** (layout, KEY / FREE, PLAY style and rate, BASS, VOICING, OCT, latched colours).
- **Play chords from the Thor's buttons**: with CHORDS showing, A · X · Y play I · IV · V and the D-pad ii · iii · vi · vii of your key; R1 held adds the 7th, L3 steps the PLAY style, R3 turns BASS on and off.
- **MIDI to a computer over USB**: with Android's USB mode set to MIDI, the cable shows up as COMPUTER (USB CABLE) in SET → MIDI.
- **Biscuit is now Cool Cat**: the cat in shades on the synth page has a new name.
- **FM synth, with Pollo Asada**: a VA / FM switch on the synth. FM is three sine operators (ALGO STACK / PAIR / KEYS, RATIO A / B, BITE, TONE with velocity, T.DECAY, T.HOLD) through the same filter, unison, chorus and CHORDS. Eight FM sounds (FM PIANO, TINE KEYS, BELL TREE, FM BASS, MARIMBA, VIBES, CRYSTAL PAD, KOTO), FM dice, and FM KEYS in ADD A TRACK. Pollo Asada, a dot-matrix rooster on an electric piano, is its hero: he pecks the keys, crows when it's bright, hops on the bass and sleeps when it's quiet.
- **Bigger synth**: 16 voices (was 8); a WIDE page with UNISON (up to 4 stacked, detuned oscillator pairs), SPREAD (stereo width), a Juno-style CHORUS and a SUB oscillator; filter kinds LP12 / LP24 / HP / BP / NOTCH on the FILTER page. Several factory sounds use them now, plus four new ones (BIG SUB, THIN PLUCK, JUNO STRINGS, NOTCH SWEEP). Old patches sound exactly as before.
- **CHORDS on the KEYS deck**, in the spirit of a chord synth: chord types (DIM MIN MAJ SUS) and colours (6 m7 M7 9) under the left thumb, a one-octave keyboard under the right, one finger per chord. KEY mode plays your key's own chords and labels each key with its roman numeral; smooth voicings with a VOICING control; BASS; BLOCK / STRUM / SLOP / ARP / ARP ×2 locked to the tempo (the synth arpeggiator); recorded into the pattern. The top screen names the chord, says what it does in the key and lights the chords that usually come next.
- **New icon and logo**: a clamshell handheld in dots, its screen showing a hit's waveform and one pad lit orange.
- **New EQ**, in the style of the big draw-on-the-curve EQs: up to 8 bands (bell, shelves, cuts at 6–48 dB/oct with resonance, notch, band pass, tilt), dynamic bands (DYN + THRESH), hold a band to solo it, pinch for width, a live dot analyzer of the track before and after, output gain, a zoomable range and two dynamic starting points. On every track and the master; old projects convert.
- FX routing (TO) and the SCRATCH deck's setup (fader curve, REV, CUE, AUTO, what's on the record) are saved with the project.
- On the FX deck, **R3** moves the effect under the cursor to its next track (the controller's TO).
- **Rename a track** (#13): tap its name in the strip's menu on MIXER (12 characters); it's saved and names the stems.
- **Arrange the song from the controller** (#12): L1 / R1 pick a part; ◀ ▶ move it, ▲ ▼ repeats, B removes it.
- **UPDATES has channels**: BETA (tagged releases, the default on a release build) or DEV (every green build).
- **EXPORT shows the size** (#11) before you press it ("~48 MB").
- **Updates in the app**: SET → SYSTEM → UPDATES checks GitHub for the newest dev build, downloads it with progress (checked against its checksum), saves your project and installs it over the top, keeping projects and presets. A launch checks once by itself (AUTO CHECK) and says when a new build is ready. The app now asks for internet (only github.com, only for this) and permission to install updates.
- **FX to one track**: hold **TO** on the FX deck and tap an effect to send it to a track instead of the whole mix (ALL → SAMPLER → SYNTH → DRUMS → ALL); the tile shows where it plays. Effects still play on the whole mix until you move them, and an engaged effect moves with it.
- **Bigger DRUMS pads**: on the Thor the pads take the whole deck (about twice the size). The drum's sound (‹ ›, SOUND / MIX / DUST, the knobs, 16 LEVELS) opens over them with **EDIT**; a chip shows when 16 LEVELS is on. REPEAT stays under the pads.
- SCRATCH no longer locks the top screen: a screen key shows that screen while the deck keeps scratching, and **VIEW** brings the record back.
- **MPC-style transport**: ▶ starts from bar 1, and pressed while playing jumps back to bar 1 on the spot (drop the intro again). ■ stops; pressed again it's ALL SOUND OFF: every voice, echo and reverb tail silenced at once.
- **SCRATCH sounds like scratching**: two built-in scratch sounds of our own on the record (AHH, a sung "aaah", and STAB, a brass stab), the sound swells with the record's speed like a cartridge, fast cuts stay bright (the old low-pass dulled them), and the platter is livelier (one turn = 2.4 s).
- **SCRATCH, the fader hand**: a real crossfader strip (SHARP / SMOOTH curve, cut-in, REV hamster switch), CUT flips whatever the fader is doing, R2 on the controller is the fader hand and circling the right stick turns the record. The top screen draws your scratch as notation (record position over time, gaps where you cut).
- **SCRATCH, take two**: a proper turntable (strobe dots, label sticker, tonearm) and the record's waveform with the needle on the top screen. Touches land on the last beat (CUE BEAT/NOW); let go and it keeps your speed and spins back up to 33⅓ (spinbacks); HOLD BAR keeps a bar on the record; AUTO 8/16/32 chops the fader in time. It sounds cleaner on fast cuts, with a little groove noise while it moves.
- **Biscuit in the code rain** (SYNTH): she's a dark, side-on silhouette in falling dot characters, only her shades lit. The rain falls with the loudness, brightens with the cutoff and flashes a column per note; RESO pricks her ears, a pitch drop makes her pounce, a plucky attack makes her swat, DRIVE raises her fur, the tail is the oscillator's wave at the LFO's rate, the octave lifts her head, NOISE scatters specks, and after 8 quiet seconds she lies down.
- **The rat and the trap** (DUCK): every duck snaps the trap's bar down on him as far as the mix ducks (X-eyed past 18 dB); as it recovers he shoves the bar up and crawls out, and free he stands beside the trap with the cheese he stole.
- SCRATCH sounds more like a hip-hop scratch: tighter to your hand, a little vinyl drive on the record, and a FADER mode key: OPEN (hold CUT to cut out) or CLOSED (hold OPEN to let the record through, for chirps and transforms).
- The top bar has its own ▶ PLAY, ■ STOP and ● REC keys (PLAY lights white while running, REC red while recording) instead of one PLAY/STOP toggle.
- SAMPLER: grab a slice's numbered flag and drag it to move that marker. The flags are bigger, turn white while held, move with your finger instead of jumping to it, and slice 1's flag now trims where the sample starts.
- STEMS: each stem has a ▶ to hear it right there (the track switches to it and plays it from the top; ■ stops). Before, USE only swapped the file, so the sheet seemed silent until you played a pad.
- **UNDO on screen**: a ↶ key in the top bar undoes the last change on any track (recorded notes, steps, sound, kit, EQ), the same as B on the controller.
- SAMPLER's step lane shows one bar at a time (pages with the bar pager), so each step is a finger wide; tapping a lit step erases it whichever pad is on it (it used to add the selected pad instead).
- The NAV cursor is four brackets of dots on the control's edge; it no longer covers labels.
- DRUMS lane names shrink to fit their rows instead of overlapping.
- **SCRATCH** (FX deck → SCRATCH): put any track on a record. The bottom screen becomes a platter: touch it and the track stops under your finger, turn it to scratch forwards or back, let go and the track is right back on the beat (slip, like a CDJ). Hold CUT to close the fader for chops. The last ~10 s of the track is on the record.
- **Fixes from the first Thor test**:
  - The bar.beat beside PLAY no longer counts while stopped (it showed the engine's free-running clock); it rests at 1.1.
  - SAMPLER's SEQ CHOPS lane: empty steps are columns of dots (brighter on the beat and the bar) instead of near-black blocks you couldn't see.
  - Changing screen fades both screens in together (140 ms) instead of the top dissolving while the deck snapped.
  - Big Dawg's kit is redrawn cleaner: solid shaded drums, edge-on cymbals, tripod stands. It still rests in embers and lights fire on each hit; the dog is unchanged.
  - The NAV status strip uses the dot look (black, dotted edge).
- **One look, and new controls around every screen** ([docs/DESIGN.md](docs/DESIGN.md), "Shared controls"):
  - **Screen keys** down the left of the top screen, grouped by job (SAMPLE · SYNTH · DRUMS, STEPS · SONG, MIXER · DUCK, VISUAL), each with a dot icon and three identity dots in its instrument's colour. A key glows in that colour while its instrument sounds, and red while it records.
  - **A top bar** like a DAW's: BPM and KEY on the left, PLAY / STOP with the bar.beat and the bar's steps in the middle, the master level, settings and help on the right. PLAY lights white.
  - **Deck tabs** with the same icons and identity dots as the screen keys, and a status line that ends in white beat lights.
  - **One look:** everything is dots now, so the theme picker (and the L3 theme button) is gone.
- **DRUMS, dotted out** (the new design, [docs/DESIGN.md](docs/DESIGN.md)):
  - **Top screen:** the beat is the hero. The kit sits along the top, with the selected drum, the pattern and groove controls beside a bigger Big Dawg, then every lane × 16 steps in dots, full width.
  - **The landscape:** while the beat plays, a fire-coloured landscape of dots rises behind it all and moves with the music.
  - **Bottom screen:** one 4 × 4 grid with two jobs, under a **PLAY / STEP** switch. PLAY gives you the 16 pads; STEP turns the same buttons into steps 1–16 of the selected drum, with the playhead sweeping across them. It remembers which one you were in.
  - **The knobs** for the selected drum moved down beside the grid.
  - **The type** is Doto, a dot-matrix font.
  - **Easier to read:** every key, name, step and number keeps a black field, so the landscape glows between them but never under a word; idle outlines are brighter; hits glow in fire by velocity.
  - **Every control is a dot key:** the dice, groove, FEEL and SWING, REC, the bar strip, 16 LEVELS and REPEAT. Each DICE says what it rolls (DICE SOUND, DICE BEAT).
  - **Big Dawg, redrawn:** on a finer dot stage, a proper bulldog (scowl, rose ears, jowls, underbite, gold chain) behind a kit drawn in dots that rests as embers and flashes fire on each hit, with his paw print on the kick.
  - **The breathing grid:** while the beat plays, the pattern's empty steps glow with the music, column by column (lows on the left), and the landscape lives on the floor below the pattern.
  - **STEP** has the bar strip right under the grid, to set the length and reach steps past 16.
- **Big Dawg, redrawn:** a proper bulldog now: flat-brim cap, brows down over heavy lids, a wide nose, jowls, an underbite with one gold fang, and a gold chain. On the DRUMS stage he's bigger (shoulders and all) and sits behind his kit, the rack tom and kick in front of him.
- **The rat, redrawn:** round ears (one torn), beady eyes, a pointed snout with buck teeth and whiskers; his whiskers twitch up off the beat.
- **The characters come alive:** Biscuit, Big Dawg and the rat blink, perk up when the transport starts; a hard kick hypes Big Dawg (eyes flash orange), a deep duck makes the rat strain (eyes red), and left alone he takes a bite of his slice. Stage dots are bolder.
- **PHOSPHOR view changes** dissolve through a screen of dots (220 ms).
- **LINE IN:** pick a USB audio interface, a line input or the headset jack in SETTINGS → AUDIO → INPUT and the recorder takes it in stereo (when the device has two channels), without the phone-call processing (no automatic gain, no noise suppression), for sampling turntables, synths and phones. The recorder says where it's recording from.
- **PHOSPHOR design pass:** dark pads (the pad's colour as an edge, its waveform and the glow when hit; an orange LED); a type scale with fixed roles (dot font for live numbers, mono for values and labels, Inter for names and sentences; three sizes); tighter corners; the SAMPLE screen shows one layer at a time (CHOP · PAD · KEY · TEMPO tabs under the waveform, STEMS beside the sample); big numbers white, orange only for what's live.
- **PHOSPHOR chrome:** flat surfaces with a hairline (no block shadows, no shine ticks, no glass); buttons stay dark when active and light an LED instead (orange, red for record and warnings), so the screen isn't a wall of colour; sheets and panels on the near-black surfaces; screen tags are three dots.
- **STEMS on a slice:** split just the selected pad's slice (much quicker on a long song); the stems keep the sample's length so the chops line up, and the rest of the sample stays in OTHER. NEW SPLIT starts again on the original.
- **Instrument picker: ▶ HEAR** plays a synth sound (chord and run) or a kit (a bar of beat) before you choose it, then puts the track's own sound back: no undo step, nothing changed.
- **PHOSPHOR, the last screens:** the sample waveform is dot columns (peaks and body), the DUCK meter (squash bar, BOUNCE history, key against WEIGHT) is dots, and the FX icons, EQ and master curves, the analyser and VISUAL draw their lines as dots.
- **SONG:** the pattern pads' tags fit on the Thor's narrow pads (HERE, ▶ PLAY, NEXT, SONG on one line).
- **PHOSPHOR, phases 4 and 5, and the characters in dots:** Biscuit (with her kittens and the moth), Big Dawg and the rat are now dot-matrix characters on black display windows, in every look, still driven by the engine (the patch, the kit's hits, the ducking). In PHOSPHOR the drum grid, step lanes and piano roll are dots, pads and keys are flat keycaps with an LED, knobs are rings of dots, the song is a row of bar dots, and the synth pages draw in dots. The NIGHT LINE '79 illustrations are retired.
- **PHOSPHOR, phase 2 and 3:** a dot-matrix top bar (transport, bar.beat, the bar's steps with the playhead, BPM you can drag, key, pattern, swing, master meter), and dot-matrix faders, meters and pan in the mixer.
- **New app icon:** black, dots only, one orange: a hit's waveform on the top screen, pads below, one lit.
- **STEMS:** split a sample into drums, bass, other and vocals on the device (HT-Demucs; nothing leaves the Thor). Use one stem, rebalance them and apply the mix, or give each its own track playing the same notes. Your chops stay in every case, and the stems always add back up to the original. The APK is bigger now because the model ships inside it.
- **PHOSPHOR**, a new look (⚙ → LOOK): near-black, one signal-orange accent, Inter and JetBrains Mono type, and dot-matrix art.
  - **Instrument characters:** every mixer strip shows its track's instrument as a dot-matrix character: the rat (sampler), Biscuit (synth), Big Dawg (drums), BLIP (master, empty tracks). Each moves to the beat in its own way while its track sounds, wears what the track is playing, and shows mute, solo and clipping with its eyes.
  - **Instrument picker:** tap a character to change the track's instrument and pick a starting sound. Pattern kept between sampler and drums; keep or clear notes to and from the synth; undoable.
- **The MASTER bus.** Tap MASTER in the mixer. The signal chain runs EQ → GLUE (a bus compressor) → fader → LIMIT, then LOUDNESS, with each stage live along the top.
  - **GLUE:** 2:1, 4:1 or 10:1, attack, AUTO release, makeup, parallel MIX and a sidechain high-pass. A curve and a gain-reduction meter show what it's doing.
  - **LIMIT:** a look-ahead brickwall, so a hot mix no longer clips harshly. It's on by default at −0.3 dB, with INPUT to push for loudness.
  - **LOUDNESS:** LUFS against a streaming, loud or club target.
  - **Presets:** CLEAN, GENTLE GLUE, PUNCHY, LOUD and OFF. Undoable, saved with the project and included in exports.
- **RESAMPLE.** Bounce the mix, or one track, onto a sampler track's 16 pads, then chop and flip it.
  - **Length:** one pass of the pattern, ×2, ×4 or the whole song.
  - **Destination:** a new track or one of your sampler tracks, including in place.
  - It renders faster than real time and arrives cut on the grid.
  - A pattern bounce arrives already playing back in order, with the original muted, so nothing changes until you start rearranging.
  - Open it from the sample library, the MIXER, or a track's ⋯ menu.
- **EQ on every track.** Tap the curve on a mixer strip for its EQ:
  - **LOW CUT** and **HIGH CUT** filters, at 12 or 24 dB per octave.
  - Low and high **shelves**, and a **mid bell** with adjustable width.
  - Drag the handles right on the curve, or set exact values underneath.
  - **START** points (CLEAN LOWS, MAKE ROOM, KICK, BASS, HATS, WARM, AIR, LO-FI) to begin from.
  - Click-free bypass for A/B, ‹ › to work through every track, and UNDO for EQ moves.
  - It's in exports and stems, and saved with the project (older projects open flat).
- **One art style: NIGHT LINE '79.** The whole app now follows a single house style taken from late-'70s New York subway graffiti: silver and cascade green, black keylines, one hard shadow, white shine, drips and hard 3D blocks, with Anton and Archivo Black lettering.
  - **The crew:** the rat, Big Dawg and Biscuit all live in the same night-time city and wear the crew's cascade.
  - **Biscuit:** she now kneads in her room by the El, where a train with pieces on its side rolls past, and wears Y2K white-frame chrome shades.
  - **Big Dawg:** his gate piece is a silver and cascade blockbuster.
  - **Buttons, knobs and panels:** these get keylines, hard blocks and a shine when active, on every theme.
  - See `docs/ART_STYLE.md`.
- **The synth STEP deck works like a hardware step sequencer.** Tap an empty step and it gets the note (or chord) you last played. Hold keys and press a step to drop them in, or hold a step and press keys to add or remove notes. Hold a step and press a later one to stretch the note (again to tie it over), and hold and let go to copy a step, then tap an empty one to paste. A held step lights its notes on the keys, and longer notes show their tails across the steps. **STEP REC** fills the steps one after another as you play (‹ › to move).
- **A new fit for the DUCK rat:** a proper hoodie with sleeves, baggy denim stacked on Timbs, a backwards fitted, a gold chain and headphones round his neck (the theme colour is on the sleeve stripes and cap button now, not the whole hoodie). Each kick now hits with a BOOM burst, dust off his boots, a puff through the grate and a little platform shake, all as big as the dip. The tunnel is a real arch.
- **Patterns up to 64 bars**, any length you like (÷2 · − · + · ×2), in every editor. A bar strip shows where the notes are and turns the page, and FOLLOW keeps the page on the playhead.
- **RANDOM chop:** 16 slices cut at random places, on the hits where it can. Every tap is a new flip.
- **Zoom the waveform:** pinch to zoom in and out, slide to move, and drag markers to the sample. Double-tap or FIT shows the whole sample again.
- **Metronome:** four sounds (CLICK, WOOD, COWBELL, HAT), level, beat-1 accent, a 1- or 2-bar count-in before recording with a big countdown, and click only while recording (⚙ → AUDIO).
- **⚙ → AUDIO:** choose the output (speaker, headphones, USB interface, HDMI, Bluetooth) and the field recorder's input.
- **⚙ → MIDI:**
  - Play the app from a USB or Bluetooth MIDI keyboard or pad controller, with CCs for filter, LFO, volume and pan.
  - Follow outside MIDI clock and START / STOP.
  - Send clock, and any track's notes on its own channel, to drive outboard gear, timed to what you hear.
- **A clearer SONG page.** Patterns (your loops) on the left, the song (the order they play in) on the right and as a timeline across the top, with the play button's job and what's playing spelled out in words.
- **EXPORT to WAV / FLAC, with stems.** Bounce the song (or a stretch of it, or a pattern × N) faster than real time: WAV or FLAC, 24 / 16-bit, 48 / 44.1 kHz, and optionally a stem per track (dry, so they sum to the mix, or with the master FX printed on each) and a MIDI file of the same bars. It renders the same song steps, automation and ducking as live playback, sample for sample (host-tested), and our own FLAC encoder is checked bit-exact against a decoder and ffmpeg. Files go to *Music/Clamshell Beats/Exports* and **SHARE** sends them on. Automation is now kept per pattern.
- **PATTERNS + SONG.** There are 16 patterns per project, each a pattern for every track (MPC-style sequences). Launch one and it changes exactly on the bar line: the engine swaps it in at the right sample, so it's never late. Chain patterns into a **song** (× repeats, reorder, loop or stop at the end), copy a pattern to start a variation, and save it all with the project.
- **KEY LOCK.** Pick a key and lock it. Every sampler track key-matches to it (new samples too), synth patterns snap into the scale as they play (your notes are kept), and the keys stay in scale. Change the key and everything follows.
- **Characters with real motion:** spring physics (follow-through, anticipation, squash and stretch) for the rat, the cat and BIG DAWG, tuned with an offline motion sim (`tools/anim-sim`).

- **DUCK, a sidechain page for the whole mix.** One key (the kick alone, any track, or a ghost BEAT) ducks any set of tracks: WEIGHT, SQUASH, SNAP, BOUNCE, PUMP and LOUD are real threshold, ratio, attack, release, mix and makeup. There are four presets (BOOM BAP POCKET, HEAVY DILLA PUMP, SUBTLE GLUE, LO-FI GHOST), a gain-reduction meter with the last 3 s of the pump, and an NYC subway rat on the DUCK ST platform. He holds a slice overhead and squashes by the real gain reduction, then rises on the release. The mixer's PUMP moved here (older projects carry over).

- **Sampler: 1 AT A TIME** (the default). Playing a pad silences the pad before it, so chops never pile up; turn it off in PAD EDIT → MUTE to layer them. Mute groups and targets still work either way.
- **Sampler: transpose ALL.** The PITCH − / + buttons switch between the selected pad and **ALL** pads (a track transpose on top of each pad's pitch, saved with the project).
- **Bottom screen:** a status line where the empty NAV band was (track, sample · pad · mode · 1 AT A TIME, key, kit, bar.beat with beat lights), and pads that show their slice's waveform, play mode, mute group, pitch and length.
- **Light themes:** the synth cat's "closed filter" shading no longer spills over the waveform in Pastel and Vintage, and the NAV cursor no longer hides small labels.

- **Sampler**
  - **Faster loading:** MP3/FLAC/OGG/M4A decode as fast as the phone's decoder allows (the old loop capped it at ~10–15× realtime), and key/tempo detection on long songs listens to excerpts (a 4-minute song ~2.5× faster, 10 minutes ~7×). Long files load their first 10 minutes; WAV/AIFF are read directly; a **loading card** shows each step with an estimate and **CANCEL**.
  - **A waveform that tells you things:** each slice in its pad's colour, RMS body inside a peak outline, clip marks, a time ruler, a beat/bar grid from the detected BPM, length · rate · channels · peak, the selected slice's start → end, and the playhead's time.
  - **■ STOP** lights while anything on the sampler sounds and cuts it all (R3 on the controller).
  - **PAD EDIT**, styled like a hardware sampler's backlit LCD with F1–F6 soft keys: tune, fine, level, pan, reverse, warp · attack, decay, release, velocity → level · low-pass cutoff + resonance · **mute groups** (choke: open/closed hat) and two **mute targets** · ONE SHOT / NOTE ON / LOOP and MONO / POLY. Each page has a picture of what it does. Saved with the project.
  - **Pattern lane under the waveform:** tap a step to put the selected pad there, long-press to clear; **SEQ CHOPS** writes the chops in their original order and timing as a starting point; **●** records live, **✕** clears, **SWING** sits right there.
  - **Note repeat fixed:** in NAV mode L1 only switched screens; now L1 hold = note repeat, L1 tap = top screen. RPT on the decks latches with a tap. 16 LEVELS repeats too.
  - **Field recorder:** MIC input (it used the raw source at −52 dBFS), ▶ PLAY the take, KEEP → PADS lays it on a sampler track.
- **Synth:** half the screen is now **a cat in shades making biscuits** on something that suits the sound family (pillow, waterbed, speaker, turntable, keyboard, guitar, slime), and she reads the patch: her tail is the waveform, detune brings a twin, the cutoff is the room's light, resonance buzzes her whiskers, attack/release set her kneading, the LFO flies a moth, octave sets her size, a pitch drop makes her hop, poly notes bring kittens, drive grows a mohawk, noise makes her fur crackle. Turning a knob captions what it does to her.
- **BIG DAWG, redrawn:** a real right-handed kit seen from the crowd (kick front and centre, rack tom on the kick, snare between his knees, hi-hat with his foot on the pedal, crash, floor tom and ride), one shell finish per kit, a rug; proper elbows (two-bone IK) and short bulldog arms; a hoodie, jeans and sneakers. The bodega corner reacts to the kit: shutter rattle and a glowing piece on the kick, brick flash and flapping posters on the snare, dust and the OPEN sign on the hats, a crash lighting the corner, BODEGA neon following the level, a pumping boombox and a rippling puddle.
- **Mixer, rebuilt:** pan moved above the fader and only follows sideways drags (raising a fader from the bottom used to grab the pan); the fader moves relative to your finger with a dB scale and a double-tap to 0 dB; 28-segment LED meters with peak hold and a clip light; a colour band per track.
- **Themes:** two new ones (**Bodega**, navy + neon; **Vintage**, warm light grey) for eight in all; deeper pads and readable muted text in Pastel; Grayscale pads alternate so neighbours separate. Text on any coloured button or tab now picks dark or light by contrast (light themes' selected tabs used to go blank). **⚙ → LOOK** shows each theme as a live preview tile.
- **UI:** small text is centred everywhere (it sat low and clipped in small chips), drum rows show full names, drum pads share one text size, the characters sit on the left of both instrument screens.
- **Engine:** per-pad sound (pan, envelope, SVF filter, reverse, choke, poly, velocity), StopPads, and [min, max, rms] waveform data; host tests cover all of it.

### Developer
- **The release-build crash check only reads our own process's log** (it failed #72 on another app's UnsatisfiedLinkError), and must find the same process still running. `actions/cache` v4 → v6 (Node 24; replaces #72).
- **Release notes from the changelog**: the Release workflow adds this version's Player-facing lines as "What's new". The beta's sections are merged (its tag was never pushed), and `docs/BETA-TEST.md` is the checklist for the hardware session before tagging.
- The emulator check may run 60 minutes (it was cut off at 40 right after its last check, which also held back the dev build).
- **The NDK is pinned** to 27.3.13750724, the one GitHub's runner image already has, so CI no longer downloads it each build (a failed download broke a main build).
- **Google Play prep** (docs/STORE.md): a `play` build type (`:app:bundlePlay`, the release minus the self-updater, which Play forbids), built and signed by the Release workflow when the private key is set. Targets **API 36** (Play's requirement since Aug 31, 2026): compileSdk / targetSdk 36, AGP 8.10.1, Gradle 8.11.1; the BACK key keeps working the old way (`enableOnBackInvokedCallback=false`). CI builds the bundle and checks it: no self-updater, targetSdk 36, native libraries aligned for 16 KB pages. Store listing, icon, feature graphic and screenshots in `fastlane/metadata/android/en-US/`; privacy policy in `docs/PRIVACY.md`.
- **RTP-MIDI** (`RtpMidi.kt`, pure JVM): Apple's session protocol (IN / OK / NO / BY, the CK clock exchange, RS feedback) and RFC 6295 MIDI lists (delta times, running status, sysex skipped, journal ignored; journal-less sends with the required 0 deltas). Incoming messages are stamped with the sender's RTP time mapped onto ours. `RtpMidiTest`: codec round trips, hand-built packets, 5,000 garbage packets, the wrap of the 32-bit timestamp, and a full session over loopback (invite, clock sync, notes both ways, BYE, refusing a 5th computer). `NetworkMidi.kt` adds Bonjour (`_apple-midi._udp`).
- **SYNC IN in the engine** (`MidiClockSync.h`): MIDI clock as a second `linkc::Clock` source through the Link lock, with a PLL on the pulses' own timestamps, START / CONTINUE / STOP / Song Position, and an absolute (song-position) lock. `midisync_test.cpp`: a jittery simulated master (±0.8 ms): tempo while stopped, START, worst error 0.0008 beats, SPP + CONTINUE from bar 3, a tempo change, the clock going away. Transport readout grows to 25 slots ([24] = sync source).
- **Ableton Link 3.1.2** as a git submodule (`third_party/link`; clone with `--recursive`). The engine talks to it through `linkc::Clock` (LinkClock.h); only LinkSync.cpp includes Link and is built with exceptions. Each audio block follows the session's tempo, starts a waiting PLAY on its bar line, and locks the bar phase (≤ 8 % speed trim for small errors, one playhead jump for big ones). `link_test.cpp` drives the real engine with a scripted session: tempo, waiting start, phase lock to < 0.002 beats, nudges pulled in without stepping back, start / stop sync, tempo commits without echo, Link off. CI checks out submodules.
- **Engine soak test** (`fuzz_test.cpp`, in `tools/run-host-tests.sh`): 12 seeded random sessions × 1,500 blocks drive the real engine the way a player can (track types switched mid-play, patterns swapped and queued, chords, repeats, punch-in FX, EQ / GLUE / LIMIT, tempo, transport), plus out-of-range ids it must refuse, under ASan + UBSan; output must stay finite, under the ceiling, and fall silent once stopped.
- **Projects with NaN / Infinity** (a value that went bad before saving) load with that field at its default instead of passing NaN to the UI; garbage and truncated project files are tested to return null, never throw.
- The emulator check also builds the optimized (minified) release APK, installs it over the debug build and makes sure it launches, plays and stays open.
- STEMS model: `tools/models/stems-model.sh` fetches HT-Demucs (ONNX, pinned by SHA-256), merges duplicate weights and checks it against the full-precision export before it can ship. CI runs it and caches the result; it isn't in git.
- The engine is split by thread (`AudioEngine.cpp` for the main thread, `AudioRender.cpp` for the audio thread, `AudioExport.cpp` for the offline bounce). There's a code map in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md), dead code is gone, and lint has zero findings.

