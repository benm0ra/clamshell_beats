# Beta test on hardware

One session on the real devices before the `v0.9.0-beta.1` tag. These are the features built since the last
test on the Thor. The emulator can't check them: real screens, sound, Wi-Fi and controllers. Tick each line.
If something's off, write down what you did and what happened (a phone video is best), and keep going.

**Get the build:** SET → SYSTEM → UPDATES → CHECK on the DEV channel. Or install
`ClamshellBeats-dev-debug.apk` from the repo's `dev` release.

## 1. Sound and load (Thor, 5 min)

- [ ] SET → SYSTEM → **LOAD TEST → RUN**. It finishes in a few seconds and shows a percentage. Note it: ____ %
- [ ] Play the demo with **DSP LOAD** showing. The number moves, the peak holds, and nothing clicks or drops out.
- [ ] Turn everything up (8 tracks, chords, reverb and echo). If audio struggles, a warning says what to turn down.

## 2. Eight tracks (Thor, 10 min)

- [ ] **+ TRACK** until there are 8. Each add works and the picker's ADD button is on screen.
- [ ] The picker shows the rat, Cool Cat, Big Dawg and **Pollo Asada**. Adding Pollo gives an FM track with FM sounds.
- [ ] MIXER with 8 tracks: names and levels are readable (no "+0,(" or single letters). Long-press a name to open the track menu.
- [ ] Every track plays, mutes and solos. MASTER shows loudness live.

## 3. Playing chords from the buttons (Thor, 5 min)

- [ ] KEYS → CHORDS: **A · X · Y** play I · IV · V, and the D-pad plays ii · iii · vi · vii.
- [ ] Hold **R1** for 7ths, **L3** steps the PLAY style, **R3** turns BASS on and off.
- [ ] Close and reopen the project: the CHORDS settings are kept.

## 4. Ableton Link (Thor + Live, or a phone with a Link app, same Wi-Fi, 10 min)

- [ ] SET → MIDI → **ABLETON LINK** on. The top bar's tempo reads **link · 1** (one other app).
- [ ] Change the tempo on either side: the other follows.
- [ ] Press PLAY: it waits for the next bar, then plays in time with the other app (listen for flamming kicks).
- [ ] With **START/STOP SYNC** on, starting and stopping on one side does the same on the other.
- [ ] Export a song with Link on: the export sounds normal (Link doesn't affect it).

## 5. MIDI controllers (Thor + a USB or Bluetooth keyboard, 10 min)

- [ ] A synth track plays from the keyboard. The **pitch wheel** bends it (±2 semitones). The **sustain pedal** holds notes.
- [ ] SET → MIDI → **MIDI LEARN**: touch a synth knob, then move a knob on the controller. It's mapped and moves the knob.
- [ ] Map a mixer fader, the tempo, and PLAY / STOP. They work, and they still work after closing and reopening the app.
- [ ] Tap a mapping to remove it.

## 6. SYNC IN (Thor + a DAW or drum machine sending MIDI clock, 10 min)

- [ ] SET → MIDI → **SYNC IN** on. The top bar reads **midi in** when the clock arrives.
- [ ] START on the master starts the app on the beat. They stay together for several minutes (no drift, no flamming).
- [ ] STOP, move the master's position, then CONTINUE: the app picks up at the same bar.
- [ ] Change the master's tempo while playing: the app follows smoothly.

## 7. WI-FI MIDI (Thor + Mac on the same Wi-Fi, 10 min)

- [ ] SET → MIDI → **WI-FI MIDI: ON**. The page says WAITING and shows the address.
- [ ] Mac: Audio MIDI Setup → Window → Show MIDI Studio → the globe (Network). *Clamshell Beats (…)* is under
  **Directory**. Select it and press **Connect**. The app says **1 CONNECTED**.
  - Not listed? On the Mac, press **+** under Directory and add the address and port the app shows.
- [ ] In the DAW, pick the network session as a MIDI input. Notes played in the app reach the DAW (with SENDS TO
  set to WI-FI MIDI and a **channel** given to the track in SET → MIDI).
- [ ] Notes from the DAW play the app (PLAYS THE APP: WI-FI MIDI or ALL).
- [ ] DAW clock → **SYNC IN** over WI-FI MIDI. It stays in time as well as over USB.
- [ ] The other way: **CLOCK OUT: ON** with SENDS TO set to WI-FI MIDI. A DAW following the session's clock stays in time.
- [ ] Turn WI-FI MIDI off: the Mac shows the session gone.

## 8. Other devices (if you have them)

- [ ] **Pixel 7 / any phone:** the app opens in landscape, with **SHAPE** and **PLAY** pages switched from the
  rail at the right, with the track bar under them. Android's Back goes to the screen before. SET → LOOK → LAYOUT →
  **SPLIT** shows both. The phone MIXER page has readable strips with full-height faders.
- [ ] **Retroid Pocket + Dual Screen Add-On:** the deck is on the add-on screen. SET → LOOK → **SWAP SCREENS**
  moves it to the other screen right away. The pads stay square.

## 9. The basics still work (Thor, 10 min)

- [ ] Load a loop on SAMPLE: it's chopped onto 16 pads and plays from the pads.
- [ ] DRUMS, SCRATCH and the FX deck (the FX readout shows the effect's values live).
- [ ] SONG: arrange two patterns and play them through.
- [ ] EXPORT a WAV and play it in another app.
- [ ] Close the app with music playing, reopen it: the project is as you left it.

## When it's done

- Everything ticked → push the tag: `git tag v0.9.0-beta.1 && git push origin v0.9.0-beta.1`. The Release
  workflow builds, signs and publishes it, with the changelog's "What's new".
- Something failed → note the section and line, and send it with the video. Fixes go in before the tag.
