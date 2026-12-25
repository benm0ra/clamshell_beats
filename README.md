<img src="docs/app-icon.png" width="120" alt="Clamshell Beats app icon: a screen of dots and four pads, one lit orange">

# Clamshell Beats

**A free, open-source groovebox for the AYN Thor dual-screen handheld, and phones: sampler, synths, drums, scratching, a full mixer and a LIVE mode, in your pocket.**
It works the MPC way: chop it, put it on 16 pads, play it in, swing it. The big picture lives on the top screen and your hands live on the bottom one, with every control reachable from the Thor's buttons too.

> **Status: public beta (0.9.0-beta.1).** Everything below works today on the Thor. Expect rough edges, and please [report them](../../issues/new/choose).
> Unofficial: not affiliated with AYN or Akai Professional (see [NOTICE](NOTICE)). License: **GPL-3.0-or-later**.

<p align="center"><img src="docs/img/beta/drums.jpg" width="100%" alt="DRUMS: the beat and the kit's little scene in dots on the top screen, 16 pads on the bottom screen"></p>

## Get the beta

1. On the Thor, download the newest APK from **[Releases](../../releases)** (or the rolling **[dev build](../../releases/tag/dev)**, newest and least tested).
2. Open it and allow *Install unknown apps* for your browser or file manager.
3. After that, the app updates itself: **SET → SYSTEM → UPDATES**. **BETA** follows the tagged releases, **DEV** gets every build that passes the checks. Updates install over the top and keep your projects and presets.

📖 The **[user manual (PDF)](docs/Clamshell-Beats-Manual.pdf)** covers every screen, button and feature, with screenshots ([source](docs/MANUAL.md)). What changed is in the **[changelog](CHANGELOG.md)**.

## What's in the beta

| | |
|---|---|
| <img src="docs/img/beta/live.jpg" alt="LIVE"> | **LIVE.** Hold SONG (or press SELECT + R3) and both screens become a stage. Launch patterns and mute tracks on the beat, the bar or at the end; hold **DROP** and let go for the one, **BUILD** to a drop, FILL, ROLL, and four stored mixes. The top screen counts every change down in big numbers. Nothing you do in it changes a pattern. **REC JAM** records the whole set to a WAV as you play, and can add what you launched to the song. |
| <img src="docs/img/beta/scratch.jpg" alt="SCRATCH"> | **SCRATCH.** Put any track on a record. The bottom screen becomes a turntable: grab it and the track stops under your finger, scratch forwards and back, let go and it's right back on the beat. A crossfader with SMOOTH / DIP / SHARP / HAIR curves and a REV hamster switch, a motor you can STOP and START, CUT, auto-chops in time, spinbacks, two built-in scratch sounds (AHH and STAB), and your scratch drawn as notation on the top screen. On the controller, R2 is the fader hand and the right stick turns the record. |
| <img src="docs/img/beta/eq.jpg" alt="EQ"> | **A modern EQ on every track and the master.** Up to 8 bands: bell, shelves, cuts from 6 to 48 dB/oct with resonance, notch, band pass and tilt. Draw on the curve: double-tap to add a band, drag it, pinch for width, hold to hear it alone. **Dynamic bands** only step in when their part gets loud, and a live dot analyzer shows the track before and after. |
| <img src="docs/img/beta/sampler.jpg" alt="SAMPLER"> | **SAMPLER.** Load a loop and it's chopped onto 16 pads at its transients, with its key and tempo detected. Drag the numbered slice flags, re-chop by grid or by tapping, and KEY MATCH it to your song. Stretch and repitch with **BEATS, TONES, VOCAL or TEXTURE** (AUTO picks), let **INFINITE** find a smooth loop in a slice, and play any pad across the **KEYS**. Record straight from the mic or a USB interface (LINE IN). |
| <img src="docs/img/beta/stems.jpg" alt="STEMS"> | **STEMS.** Split a sample into drums, bass, other and vocals right on the Thor (HT-Demucs; nothing leaves the device). Audition each one, rebalance them, or give each its own track playing the same chops. Works on a single slice too, and the split is saved with the project. |
| <img src="docs/img/beta/keys.jpg" alt="SYNTH"> | **SYNTH.** 16 voices and three engines: ANALOG, FM, and KEYS (electric pianos and organ), with 125 factory sounds. It opens on **PLAY**, four big knobs picked for each sound; the filter, envelopes, two LFOs, matrix, WIDE, TAPE and VOX are a press or two underneath. Every sound brings a **SCENE**, a little machine that moves with what you play. Play it on a 4×4 scale keyboard locked to your key, or with one-finger **CHORDS**, strums and arps. |
| <img src="docs/img/beta/drums.jpg" alt="DRUMS"> | **DRUMS.** A drum synth with 10 models and 16 kits, big pads, a step grid for every drum, DICE BEAT and groove templates (MPC 60, BOOM BAP, DRUNK, TRAP…). Each kit gets its own scene, and all 16 pads do something in it (or switch to PETS, and Big Dawg plays the kit that's loaded). |
| <img src="docs/img/beta/fx.jpg" alt="FX"> | **Punch-in FX.** Twelve little machines, each showing what its effect does: filter, isolator, lo-fi, looper, scatter, slicer, tape echo, reverb, resonator, vinyl, cassette, tape stop. Hold with XY control, latch, tilt the Thor to steer them, and send any effect to a single track with **TO**. |
| <img src="docs/img/beta/duck.jpg" alt="DUCK"> | **DUCK.** Sidechain pumping for the whole mix, keyed from any track. The rat gets caught in the trap as far as the mix ducks, then shoves the bar up and crawls out as it recovers. |
| <img src="docs/img/beta/mixer.jpg" alt="MIXER"> | **MIXER.** 8 tracks with any instrument on any one, each with its own character or scene, EQ, pan, fader, meters, mute and solo. Rename tracks, resample the mix or one track back onto the pads, and choose each track's instrument from the picker (▶ HEAR before you choose). |
| <img src="docs/img/beta/master.jpg" alt="MASTER"> | **MASTER bus.** EQ → GLUE compressor → fader → look-ahead LIMIT → LOUDNESS (LUFS against streaming, loud or club targets), with CLEAN / GENTLE GLUE / PUNCHY / LOUD presets. |
| <img src="docs/img/beta/song.jpg" alt="SONG"> | **SONG and EXPORT.** Your 16 patterns are the loops; the song is one strip of keys as long as they play, arranged by touch or from the controller. Export the song, part of it or a pattern to WAV or FLAC (with the size shown first), with stems and MIDI, faster than real time. |

**And around it:** projects that save themselves every few seconds, with versions to go back to, **Back up everything** in one file and SHARE for one project; **STEPS → ALL**, every track on one screen; automation; Ableton Link, USB, Bluetooth and Wi-Fi MIDI, MIDI LEARN and clock both ways; MPC-style transport (▶ again drops back to bar 1, ■ twice silences every tail); undo for every change (↶ in the top bar or SELECT + B); a sample-accurate sequencer with swing, ratchets, conditions and parameter locks; DICE / MUTATE generators; and NAV, which walks every control on both screens with the D-pad.

## Look: PHOSPHOR

Everything is drawn as dots on black, and the only thing that isn't black is light. The controls are white, and each instrument glows in its own colours: fire for the drums, ice for the synths, aurora for the sampler and neon for the song, mixer and visuals. Synth sounds, drum kits and effects each bring a little machine that moves with them (**SCENES**). The characters are still here too: **the rat** (sampler), **Cool Cat** (analog synth), **Pollo Asada** (FM), **Velvet Capy** (keys), **Big Dawg** (drums), **the goat** (master) and **BLIP** (empty tracks). The design language is in [docs/DESIGN.md](docs/DESIGN.md), and the dot engine in [docs/PHOSPHOR.md](docs/PHOSPHOR.md).

**Dual screen:** the wide 6" panel shows the view you're working in (SAMPLE, SYNTH, DRUMS, STEPS, SONG, MIXER, DUCK, VISUAL), and the near-square 3.92" panel is the deck under your thumbs (PADS, KEYS, DRUMS, STEP, FX). Roles come from screen shape, so it works whichever panel the firmware calls primary.

**One screen:** on a phone the same two screens are pages, SHAPE and PLAY, switched from a rail at the edge. Tablets show them side by side.

## The synth UI

The synth opens on **PLAY**, four macros picked for the sound (a pad gets COLOR, BLOOM, MOTION and SPACE; an 808 gets PUNCH, BOOM, SLIDE and GRIT). The middle is always the sound as saved. Under the name is the **signal path**, one dotted line that is the synth itself. Press a stage to shape it:

| Stage | Pages |
|---|---|
| **SOURCE** | the engine (ANALOG, FM, KEYS) with its OSC and PITCH pages, and VOX |
| **FILTER** | FILTER (LP12, LP24, HP, BP, NOTCH) and its envelope, F·ENV |
| **AMP** | the volume envelope, and VOICE (glide, mono, drive, noise) |
| **MOTION** | LFO 1, LFO 2 and the MATRIX; **ASSIGN**, then turn any knob, and that knob moves by itself |
| **SPACE** | WIDE (unison, spread, chorus, sub) and TAPE (wow, flutter, hiss, drive) |

The display shows the live sound as a **WAVE**, a **SHAPE** (the last second, rolling back) or a **SPECTRUM**, and the scene plays beside it. Double-tap a knob to reset it.
Animations read state only in the draw phase and reuse all buffers.

## Controls

Everything can be driven from the Thor's buttons. The app opens in **NAV**: the D-pad walks the
controls on both screens like a console menu (see below). **SELECT + A** switches to **PLAY**, where
the buttons play the instrument, and back. **Hold SELECT** to see the map on screen (it's built from
the same table the buttons use, so it's always current). ⚙ → CONTROLS → START IN NAV picks which
mode the app opens in.

**SELECT is Shift.** It works in every view.

| SELECT + | |
|---|---|
| **D-pad ←/→** | this track's next screen: its sound · STEPS · SONG · MIXER · DUCK · VISUAL |
| **D-pad ↑/↓** | this track's next deck: its own · STEP (synths) · FX |
| **L1 / R1** | previous / next track |
| **L3** | the track's tile: press for its sound or its steps, hold to mute |
| **R3** | **LIVE** |
| **L2 / R2** | tempo −1 / +1 BPM (hold to keep going) |
| **A** | **NAV** cursor ↔ **PLAY** (see below) |
| **B** | **UNDO**: the last change anywhere (pattern edit, synth sound, drum kit) |
| **X** | tap tempo |
| **Y** | metronome |
| **START** | play from bar 1 |
| *(tap SELECT alone)* | REC (a hold that shows the map doesn't count) |

**Playing.** The face buttons drive the instrument on top (SAMPLE, SYNTH, DRUMS) or the editor
(STEPS, MIXER). On VISUAL, or with the FX deck open, they drive the deck under your thumbs.

| | Buttons |
|---|---|
| **SAMPLE** | D-pad pad cursor (4×4) · A / R1 hold = play · L-stick flick ←/→ ±1 st, ↑/↓ ±12 st (the pad, or all pads on SAMPLE → PITCH) · X play mode · Y reset pitch · L3 SAMPLE / PAD · R3 stop the sound |
| **SYNTH** | sticks = the four encoders · D-pad ←/→ page, ↑/↓ octave · A / R1 hold = root (or chord) · X chord mode · Y reset page · L3 next preset · R3 DICE |
| **DRUMS** | D-pad ←/→ step, ↑/↓ sound · A toggle step · R1 hold = play the sound · sticks = encoders · X dice beat · Y undo · L3 next kit · R3 dice kit |
| **STEPS**, one track | D-pad ←/→ step, ↑/↓ edit the lane · R-stick ↑/↓ row · A toggle step · R1 hold = erase while it plays · X dice · Y undo · L3 open its sound · B back to ALL |
| **STEPS**, ALL | D-pad ←/→ step, ↑/↓ track · A toggle step · R1 hold = erase while it plays · X opens the track · Y mutes it · L3 open its sound |
| **MIXER** | D-pad ←/→ channel, ↑/↓ ±1 dB · A mute · Y solo · X open its sound · L3 its steps · L-stick volume · R-stick pan |
| **FX deck** | D-pad pick an effect · A / R1 hold = punch in · sticks sweep its X/Y while held (or steer every latched effect) · X latch · Y ALL DRY |
| **FX → SCRATCH** | R2 = the fader hand · circle the right stick to turn the record |
| **FX deck** (also) | R3 = send the effect under the cursor to its next track (TO) |
| **SONG** | D-pad pick a pattern · A switch to it · X add the one you're on to the song · Y PLAY starts the song / the pattern · L3 duplicate · R3 KEY LOCK · L1 / R1 pick a part, then ◀ ▶ move it, ▲ ▼ repeats, B removes it |
| **DUCK** | L-stick ←/→ WEIGHT, ↑/↓ SQUASH · R-stick ←/→ SNAP, ↑/↓ BOUNCE · D-pad ↑/↓ PUMP, ←/→ preset · A plays the key · X next key · Y on / off |
| **LIVE** | A launch / mute (hold = while you hold) · L1 patterns ↔ tracks · R1 hold DROP · Y BUILD · X hold FILL · L2 BUILD by hand · R2 ROLL · sticks filter / echo / reverb · L3 SCRATCH · R3 ALL IN |
| **always** | START play/stop · B back · L1 hold = note repeat · L2 / R2 analog = filter / stutter punch-in |

**NAV (SELECT + A): touch-free access to every control on both screens.** A status line on the
screen with the cursor says what it's on and what the buttons do right now.

| NAV | |
|---|---|
| **D-pad / L-stick** | move to the nearest control that way (off the facing edges it hops between the screens) |
| **A** | press · hold for pads, keys and momentary buttons · held 0.5 s = the long-press action |
| **A on a knob / slider / fader** | grab it: ◀▶ fine, ▲▼ coarse, X back to default, A or B let go (the R-stick turns it too) |
| **A on a grid** | enter it (pads, drum pads, keys, FX tiles, step grids): the D-pad walks the cells, A plays / toggles, X latches an FX or opens a step, B steps out |
| **L1 tap / R1** | top / bottom screen |
| **L1 hold** | note repeat while you play pads or keys with A |
| **L2 / R2** | previous / next screen for this track |
| **X / Y** | previous / next deck for this track |
| **B** | let go / step out → close the top sheet → back to where you were → leave NAV |

Switching the bottom deck tab (PADS ↔ KEYS) switches the top view (SAMPLE ↔ SYNTH) too. The rail on the top screen does the reverse.

## Settings (⚙)

The gear in the top bar opens these pages:

| Page | What's there |
|---|---|
| **PROJECTS** | Every beat with a picture of it: find, star, open, copy, share, KEEP VERSION and go back to one, delete with UNDO. NEW has templates, import and **Back up everything**. |
| **LOOK** | The meters strip, hints, SCENES or PETS, glass, 120 Hz, LAYOUT and SWAP SCREENS. |
| **DEFAULTS** | Save the current tempo, swing, key and click as what a blank project starts with. |
| **CONTROLS** | NAV cursor, START IN NAV, tilt and its range, haptics, the controller map, QUICK START. |
| **AUDIO** | Output, input (mic, USB interface, line in), metronome. |
| **MIDI** | Ableton Link, Wi-Fi MIDI, USB and Bluetooth MIDI in and out, MIDI LEARN, clock in and out. |
| **SYSTEM** | UPDATES (BETA / DEV channel, auto check), audio status (sample rate, buffer, dropouts), DSP LOAD, LOAD TEST, DEMO BENCH, the demo song, diagnostics and logs, version. |

## Build

1. Install a recent Android Studio, with **NDK** and **CMake 3.22.1** from *SDK Manager → SDK Tools*. If they're missing, AGP downloads them.
2. Clone with its submodule (Ableton Link): `git clone --recursive …`, or in an existing clone `git submodule update --init --recursive`.
3. Open the folder, let Gradle sync (AGP 8.10.1, Kotlin 2.0.21, Oboe 1.9.0), and run on the Thor over USB or wireless debugging.
4. Command line: `./gradlew :app:installDebug`. Engine tests without Android: `tools/run-host-tests.sh`.
   For **STEMS**, run `tools/models/stems-model.sh` once first: it fetches the separation model (about 160 MB, too big for git), checks it, and puts it in `app/src/main/assets/models/`. Without it the app builds and STEMS says the model is missing. CI does this on every build.
5. Release builds are minified with R8 and signed with the private key when `keystore.properties` (git-ignored) or `THORBOX_KEYSTORE*` env vars exist; until then the Release workflow signs them with the public dev key, so they install over dev builds.
6. **Publishing a release:** create a `v*` tag (for example `v0.9.0-beta.2`) from GitHub's *Releases → Draft a new release*, or `git tag v0.9.0-beta.2 && git push origin v0.9.0-beta.2`. The Release workflow tests, builds and signs the APKs and attaches them to a GitHub Release. Tags containing `-` are marked pre-release.

## Testing on a real Thor (Windows PC)

1. Install scrcpy (it includes adb): `winget install --exact Genymobile.scrcpy`. Then turn on USB debugging on the Thor and allow the PC.
2. Copy `tools/thor-dev.bat` and `tools/thor-dev.ps1` to a folder and double-click the `.bat`. It downloads the newest green build (the rolling **dev** pre-release), installs it, starts it and opens a mirror window per Thor screen. It also saves Android's crash record and the live log to `thor-logs/`.
3. `tools/thor-shots.bat` tours every view, deck and settings page in a scratch session (your projects aren't touched) and saves both screens to `thor-shots/`.

Test builds share one public debug key (`tools/dev-debug.keystore`), so each build installs over the last without wiping app data.

## Device test checklist

1. Both screens light up.
2. **⚙ → SYSTEM → DIAGNOSTICS → SHARE LOG** and attach it to an issue if anything is off. It says how the firmware exposes the two panels.
3. Load a melodic loop: KEY and BPM fill in. Drum one-shots show `—` on purpose.
4. **⚙ → SYSTEM** shows the output mode and buffer (exclusive is the fast path) with 0 dropouts. For a precise number, measure tap-to-tone latency with OboeTester.
5. KEYS deck: chords, glissando, octave shift, key lock follows the loaded sample. No stuck notes after a lid close.
6. The synth sticks: each stick axis moves its coloured encoder smoothly.
7. Leave a LOOP or a held pad playing for 10 minutes: `xruns` stays at 0.

## Architecture

```
core-model/  the project model and file format, presets, MIDI writer (plain Kotlin, JVM-tested)
engine/      C++20 real-time engine (Oboe) + its Kotlin facade, NativeEngine.kt
app/         Android: AppState + controllers (groove, sampler, drums, export, projects), input, dual screen, Compose UI
```

- **Main thread:** Kotlin calls the engine from it only.
- **Audio thread:** never allocates, locks or logs.
- **Between them:** commands cross on a lock-free queue, and telemetry comes back through atomics.

**[docs/DESIGN.md](docs/DESIGN.md)** is the design language, **[docs/PHOSPHOR.md](docs/PHOSPHOR.md)** covers the dot engine and the characters, and **[docs/ART_STYLE.md](docs/ART_STYLE.md)** is the retired NIGHT LINE '79 style. **[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)** is the full map: which file owns what, how a frame runs, how to add an engine feature or a page, and how the tests and CI fit together.

## Performance

- **Audio:** the benchmark's worst case is 8 synth voices, 16 sampler voices, 16 drum voices with the DUST bus, a dense 2 × 400-event pattern with ratchets and p-locks, all 12 punch-in FX and the R128 loudness meter. Measure it with `tools/bench.sh`, and on a device with SET → SYSTEM → LOAD TEST and DEMO BENCH. The UI caps canvas animation at 60 fps on 120 Hz panels (SETTINGS → LOOK → 120 HZ to lift it), and the app's code is AOT-compiled at install from a baseline profile.
  - The callback never allocates, locks or logs.
  - FFTs, time-stretching, decoding and pattern building all run off the audio thread.
- **UI:**
  - Live values are read only in draw lambdas, so a 120 Hz frame never recomposes.
  - Waveforms and brushes are cached per size, and only the playhead redraws each frame.
  - The visualizer FFT runs only when something shows it.
  - Pattern edits are sent to the engine at most once per frame.
- **Build:**
  - Native code is built `-O3` with ThinLTO for `armv8.2-a` (every Thor variant).
  - R8 for release.
  - ProfileInstaller applies Compose's baseline profiles to sideloaded installs.

## Roadmap

**To 1.0:** fix what beta testers find on real Thors · a scratch bank (record your own "ahh" from the mic) · editable automation lanes · a private release key and store listings (Google Play; the App Store after an iOS port).

**Later:** Wi-Fi project transfer · a strum deck.

Ideas and bug reports are welcome in [Issues](../../issues).

## Contributing

Contributions are welcome. Start with [CONTRIBUTING.md](CONTRIBUTING.md) (the workflow, tests and real-time rules) and [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) (the code map). Small issues for a first PR are labelled **good first issue**. Also see [SECURITY.md](SECURITY.md) and the [Code of Conduct](CODE_OF_CONDUCT.md).

## License

Copyright © 2026 the Clamshell Beats contributors. [GPL-3.0-or-later](LICENSE). Third-party notices are in [NOTICE](NOTICE).
