# Architecture

A map of the code for people working on it. For what the app does, read the [manual](MANUAL.md). For
how to contribute (rules, tests, PRs), read [CONTRIBUTING.md](../CONTRIBUTING.md).

## The big picture

```
 touch / gamepad / tilt
        │
        ▼
  Compose UI (app/ui) ──reads──► AppState + controllers (app/…)      main thread
        │                              │
        └──── calls ───────────────────┤
                                       ▼
                          NativeEngine.kt (engine/, Kotlin facade)
                                       │ JNI (jni_bridge.cpp: validate, then marshal)
                                       ▼
                     AudioEngine (C++) ── Command ──► SpscQueue ──►  audio thread
                                       ◄── AudioEvent / atomics ──    (Oboe callback)
```

- There are three Gradle modules:
  - **`core-model`** is plain Kotlin and JVM-tested. It holds the project model, the file format, presets and the MIDI writer.
  - **`engine`** is the C++ real-time engine plus its Kotlin facade, `NativeEngine`.
  - **`app`** is everything Android: state, controllers, UI and input.
- **Two threads matter.**
  - The **main thread** owns all app state and is the only producer of engine commands.
  - The **audio thread** (the Oboe callback) owns all DSP state. It never allocates, locks, logs or calls Java.
  - Two other threads exist: a worker thread inside the engine decodes and time-stretches samples, and coroutines handle file I/O.
- **One frame clock.** `AppState`'s Choreographer callback runs once per vsync. It polls engine events, reads telemetry, runs `GrooveController.onFrame` (pattern changes, song steps, automation, meters), integrates the sticks, and bumps `telemetry.frame`. Canvas code that animates reads `telemetry.frame` inside its draw lambda, so a frame redraws without recomposing. With nothing sounding and nobody at the controls, `telemetry.frame` rests at ten a second (`FrameRest`). What moves by itself (characters, machines, a progress light) reads `telemetry.alive`, which never rests.

## engine/ (C++20, `engine/src/main/cpp`)

| File | What it is |
|---|---|
| `AudioEngine.h` | The engine class: every command, buffer and telemetry atomic. Start here. |
| `AudioEngine.cpp` | Part 1: stream lifecycle, the main-thread API (each call pushes a `Command`), sample loading on the worker, polling. |
| `AudioRender.cpp` | Part 2: **the audio thread**. `onAudioReady` → `renderFloat` (drain commands, sequencer, voices) → `mixChunk` (strips, DUCK, master FX, master, meters). |
| `AudioExport.cpp` | Part 3: the offline bounce (EXPORT). It parks the live callback and renders on the main thread. |
| `Commands.h`, `SpscQueue.h` | The `Command` / `AudioEvent` types and the lock-free ring that carries them between threads. |
| `Sequencer.h` | Clock, patterns, swing, probability, ratchets, note repeat, metronome. It also does **scenes**: pattern changes swapped in on an exact sample. |
| `SamplerVoice.h`, `Synth.h`, `DrumSynth.h` | The three instruments. |
| `MasterFx.h`, `Ducker.h`, `Loudness.h` | The 12 punch-in FX, the sidechain ducker (DUCK) and the R128 meter. |
| `Decoder.*`, `PcmFile.h`, `Stretch*.h` | Decoding through MediaCodec, our own WAV/AIFF reader, and time-stretch. |
| `Analysis.*`, `Spectrum.h` | Key and BPM detection, transients; the visualizer and analyzer spectra. |
| `Export.h` | Streaming WAV and FLAC writers (our own FLAC encoder). |
| `jni_bridge.cpp` | The trust boundary. It validates every value from Kotlin before the engine sees it. |

**Adding an engine feature** usually takes five steps:
1. Add a `CmdType` and its handling in `AudioEngine::handleCommand` (AudioRender.cpp).
2. Add a main-thread method that pushes the command (AudioEngine.cpp).
3. Add a JNI function (`jni_bridge.cpp`).
4. Add a `NativeEngine` method.
5. Add a test in `engine/src/test/cpp`. The host tests compile the engine against tiny Oboe/Android stubs and run it under ASan and UBSan, so no device is needed.

## core-model/ (`com.thorbox.model`)

- `Models.kt` has the domain types: samples, pads, synth patches, clips and notes, tracks.
- `ProjectFile.kt` is the saved project, as versioned JSON. New fields need defaults so old projects still open, plus a line in `ProjectManager.snapshot` and `AppState.applyProject` unless they sit inside an object that's already saved. `ProjectCodec.encodeFile` seals the text with a CRC-32 (first field, skipped by older apps); `read` says `Ok`, `Newer` or `Damaged`, and keeps fields it doesn't know in a `Carry` that the next save writes back. Raise `minReader` only for a change that older apps can't skip. `ProjectCodecTest`, `ProjectFormatTest` and `SongTest` cover round trips.
- `ProjectDigest` works out a project's card, `ProjectClean` tames an imported one, `ProjectTemplates` are NEW's starting points.
- `Duck.kt`, `FactoryPresets.kt` and `MidiWriter.kt` hold the DUCK settings and presets, the factory sounds, and the .mid export.

## app/ (`com.thorbox.app`)

| Package / file | What it owns |
|---|---|
| `AppState.kt` | The app's state root: tracks, the current view, settings, loading, the mic, the frame ticker. One instance per process. |
| `groove/GrooveController.kt` | Everything time-based: transport, the 8 tracks' clips, **patterns and SONG**, DUCK, the mixer, punch-in FX, automation, live recording. |
| `groove/GrooveLogic.kt` | Pure functions (scales, quantize, steps, generators), JVM-tested. |
| `groove/Automation.kt` | Automation lanes: recording and playback. |
| `sampler/SamplerController.kt` | One per sampler track: chops, pads, pitch, stretch, KEY LOCK matching. |
| `drums/DrumController.kt` | One per drum track: the kit and its voices. |
| `export/Exporter.kt` | EXPORT. It drives the offline bounce from the frame callback and writes the files through MediaStore. |
| `project/ProjectManager.kt` | When to save and open, on one low-priority thread; the main thread only takes a snapshot. Leaving a project waits until it's on disk. |
| `project/ProjectStore.kt` | The files (no Android): each save is write, fsync, rename; `previous.json`, rolling and kept `versions/`; samples shared by all versions and swept only when none names them; deleted projects wait 30 days. `ProjectStoreTest` cuts the power at every step. |
| `project/ProjectZip.kt` | SHARE / IMPORT, one `.clamshell.zip`. Import trusts nothing: names, sizes as unpacked, audio headers, values. |
| `input/` | `InputRouter` (gamepad → actions by context), `Bindings` (what each button does where, which also feeds the cheat sheet), `Nav` (the NAV cursor), `TiltController`. |
| `dual/` | The two screens: which composable goes on which display (a Presentation, or a second Activity as fallback). |
| `ui/` | Compose screens, one file per page (`SongScreen`, `DuckScreen`, `MixScreen`, …), plus `Theme` / `Tokens` / `Components` for the look and `AnimKit` for spring animation. The characters live in `BiscuitCat`, `Drummer` and the rat in `DuckScreen`. |

**Adding a page** takes four steps:
1. Add a value to `TopView` (AppState), and its deck in `Flow.pairFor` if it isn't the track's own.
2. Add a rail button and a branch in `SessionScreen`.
3. Add a `PlayCtx` in `Bindings` (buttons and the cheat sheet) and its handling in `InputRouter`.
4. Add a debug launch extra in `MainActivity` and a screenshot in `tools/smoke-test.sh` (and `thor-shots.ps1`).

## Selection and navigation

`Flow.kt` holds the rules as pure functions (`FlowTest` checks them, including 20,000 random presses after which both
screens must still show the selected track). `AppState` carries them out; nothing else may set `topView`, `deck` or
`groove.seqTrack`.

1. **One track is selected** (`selectedTrack`, stored in `groove.seqTrack`). An instrument screen or deck on show is
   always that track's. `samplerTrack`, `synthTrack` and `drumTrack` only remember the last one of each kind.
2. **Picking a track never takes away a screen you chose.** SAMPLE, SYNTH and DRUMS change to the track's instrument;
   STEPS, SONG, MIXER, DUCK and VISUAL stay (`pickTrack`). To open the sound, use `selectTrack`.
3. **The deck plays the selected track.** FX stays put when the track changes. STEP edits synths
   (`Flow.STEP_DECK_KINDS`): for drums it opens their own STEP grid, for a sampler it shows STEPS over the pads.
4. **Opening a screen brings its deck:** the one last picked there (per track on STEPS), else `Flow.pairFor`. An FX or
   STEP deck the player picked stays.
5. **Walking the screens or decks with the buttons keeps the track.** The three instrument screens count as one stop.
6. **Back:** each change of screen leaves a stop on the `Trail`. B and Android's Back take the last one. In NAV, B
   follows only links (`selectTrack`, `openSteps`, `openMix`, `openPatternSteps`, `tapTrack`), so it can still leave NAV.
7. **The mixer's focus** (`MixFocus`) is the selected track until another strip's fader, pan, M or S is touched. That
   moves the focus alone, never the deck.

`TrackBar` is in the top screen's shell. Screens don't draw their own track switches: `LocalTrackBar` is true where the
bar is on show, and a second `TrackBar` inside draws nothing.

## Rules that keep it fast

These rules are enforced in review:
- **Audio thread:** no allocation, locks, syscalls, logging or JNI. Anything crossing threads goes through `SpscQueue` or atomics.
- **Main thread only** talks to `NativeEngine`. The command queue has a single producer.
- **Compose:** a value that changes every frame is read inside a draw lambda (`Canvas`, `drawBehind`), or through `derivedStateOf` when text depends on it. It is never read directly in composition. Steady-state frames don't allocate: remember `Path`s, `TextStyle`s and brushes.
- **Work only when it shows.** The visualizer FFT, scope reads and glass redraws all check whether anything is on screen first.

## Tests and CI

| Layer | How to run it | What it covers |
|---|---|---|
| Engine | `tools/run-host-tests.sh` | DSP, sequencer scenes, FX, DUCK, the FLAC/WAV writers, offline == live, under ASan/UBSan |
| Model + logic | `./gradlew :core-model:test :app:testDebugUnitTest` | the project format, presets, GrooveLogic |
| Lint | `./gradlew :app:lintDebug` | `app/lint.xml` lists what's deliberately ignored |
| On an emulator | `tools/smoke-test.sh` (CI runs its parts at once, each on its own emulator) | It launches the app on one and two screens, screenshots every page and theme, loads files, runs an EXPORT and decodes it. |
| On a Thor | `tools/thor-dev.bat`, `tools/thor-shots.bat` | install the newest green build; screenshot both real screens |

CI (`.github/workflows/ci.yml`) runs all of the above on every PR. It also:
- publishes the emulator **screenshots to the `ci-shots` branch** (`git fetch origin ci-shots`), so UI changes can be reviewed without downloading artifacts;
- updates the rolling **`dev` pre-release**, with the optimized APK, which `thor-dev` and the app's updater install, and the debug one, which `thor-shots` needs. Tagging `v*` makes a signed release (`release.yml`).

### Debug launch extras

Debug builds accept `adb shell am start` extras that put the app into a given state, for screenshots and tests. The full list is in `MainActivity.applyLaunchExtras`:
- `view`, `theme`, `deck`, `toponly`, `settings`, `synth`, `play`;
- `songdemo`, `duckdemo`, `duckpreset`, `keylock`, `keysheet`;
- `track` (select), `opentrack` (open its sound), `tracktap`, `mutetrack`, `flowlog`;
- `padedit`, `exportsheet`, `exportnow`, `fx`, `latch` and more.

For example:

```
adb shell am start -n com.clamshellbeats.app/com.thorbox.app.MainActivity --es view SONG --ez songdemo true
```
