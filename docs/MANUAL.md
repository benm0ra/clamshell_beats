# Clamshell Beats — User Manual

A touch-first sampler and synth groovebox for the AYN Thor dual-screen handheld. Chop it, put it on 16 pads, play it in, swing it. The big picture lives on the top screen, your hands on the bottom.

This manual covers the current version of the app, on the Thor and on phones. It is written to be read on a phone or printed, and it is rebuilt from `docs/MANUAL.md` with `tools/build-manual.py`, so it can grow with the app.

## 0. The first minute

The very first launch opens the demo song, **Velvet Crates**, with the **QUICK START** card on top: **PLAY THE DEMO** starts it (the key lights while it plays; START does the same). **MAKE A BEAT**, beside it, starts one of your own: a new project at 90 BPM with the BOOM BAP kit, a bass and keys loaded and no notes yet, open on DRUMS with the pads ready. Tap **REC** (or press **SELECT**) and play them: it loops, and what you play is in it. The status line says so too. Anything of yours that was open is saved first. **TRY ONE** takes you straight to a fun part with the music running: **PADS** (tap the chops), **CHORDS** (the KEYS deck's chord buttons, all in key), **SCRATCH** (the record on the FX deck) or **FX XY** (a filter and an echo latched, one square to steer both). Each one closes the card, opens its deck (the PLAY page on a phone) and leaves a short "do this" in the deck's status line for a few seconds. **TOUR** has three short pages (screens and buttons, learning any control, making your own); **SKIP** or B closes it. The D-pad reaches every key on the card. See it again any time: hold **?** or SET → CONTROLS → **QUICK START**.

## 1. The two screens

The **top screen** (the wide 6" panel) shows what you're working on: the sampler, the synth, the drums, the steps, the mixer or the visuals. Pick one with the **screen keys** down its left, grouped by job: SAMPLE · SYNTH · DRUMS (make sounds), STEPS · SONG (arrange), MIXER · DUCK (mix) and VISUAL. Each key shows its icon, its name and three small **identity dots** in its instrument's colour (fire for drums, ice for the synth, aurora for the sampler, neon for the mix screens). A key glows in that colour while its instrument is sounding, and red while it records.

The **bottom screen** (the near-square panel) is the **Touch Deck** under your thumbs: PADS · KEYS · DRUMS · STEP · FX. Each tab carries the same icon and identity dots as its screen key. Switching the deck to PADS or KEYS also switches the top screen to the sampler or synth, and the screen keys do the same the other way. Along its bottom edge a **status line** names the track the deck plays (with its identity dots) and what's selected on it: the sample, pad and play mode on PADS, the key and octave on KEYS, the kit on DRUMS. On the right are the bar and beat, with four beat lights (the playing beat lights white). While the NAV cursor is on the bottom screen, its own status line takes that spot.

Across the top runs the **top bar**, laid out like a DAW's: **BPM** and **KEY** on the left, **PLAY**, **STOP** and **REC** with the bar.beat in the middle, the master level, **UNDO**, **SET** and **?** on the right. (Very wide screens also show the bar's 16 steps; narrow ones put BPM and KEY on a second row.)

- **BPM:** drag sideways, a tenth at a time. Double-tap rounds it. **KEY:** tap for the key sheet.
- **PLAY** lights white while playing. Press it again to drop back to bar 1.
- **STOP** stops and lets the echoes ring out. Press it again and every sound is cut at once.
- **REC** records what you play and what you move onto the pattern; it's red while it's on. Pressed while stopped, it starts the music too.
- **UNDO** (↶) takes back the last change.
- **SET** (the cog) opens the settings; hold it to keep a version of the project. This manual also writes it as **⚙**.
- **?** turns the hints on and off; hold it for QUICK START.
- Hold the **level meter** for diagnostics.

**The track bar** runs down the right edge of the top screen: a tile for each of your tracks, up to eight, with its name and its level in its instrument's colour. The lit tile is the **selected track**: the deck plays it, STEPS edits it and REC records onto it.

- **Tap a tile** to select that track. If you're on SAMPLE, SYNTH or DRUMS, the screen changes to that track's instrument. STEPS, SONG, DUCK and VISUAL stay where they are.
- **Tap the lit tile** to go between the track's **sound** and its **steps**.
- **Hold a tile** to mute the track; hold it again to bring it back. A muted track says MUTE where its level was (on a phone, its name is struck through).
- **+** adds a track. It's there while you have fewer than eight.

**Pressing a key that's already lit** does something too. SAMPLE, SYNTH and DRUMS (or PADS, KEYS and DRUMS) step through your tracks of that kind. STEPS goes between all tracks and one. SONG opens LIVE. VISUAL goes back to where you were.

The bar gives way to the strips on MIXER, which do the same jobs: tap a strip's name to open its sound, or its fader to pick that channel. Moving a fader, or pressing M or S, doesn't change what the deck plays, so you can ride one track while you play another.

**Getting back.** **B**, or Android's Back, returns to the screen you came from. Open a sound from a mixer strip, tweak it, press B, and you're on that strip again. With nowhere left to go, Back leaves the app; while the beat plays it asks for a second press first.

**What's under each screen.** The deck always plays the selected track. STEPS brings the STEP deck with it for a synth. Pick another deck and that screen remembers your choice; an FX or STEP deck you picked yourself stays put as you move between screens. Each synth track also keeps its own page and octave, so it's as you left it when you come back.

![The sampler on the top screen, the pads on the bottom](img/sampler.jpg)

## 2. Playing with the buttons

Everything can be driven from the Thor's buttons as well as by touch. The app opens in **NAV**: the D-pad walks the controls on both screens like a console menu, and a status line says what the cursor is on and what each button does there. **SELECT + A** switches to **PLAY**, where the buttons play the instrument instead. **Hold SELECT** to see the whole button map on screen.

| NAV | |
|---|---|
| D-pad · left stick | move to the nearest control that way (off the edge: the other screen) |
| A | press · hold for pads, keys and hold-buttons · held 0.5 s = long-press |
| A on a knob or fader | grab it: ◀ ▶ fine, ▲ ▼ coarse, X back to default, A or B let go |
| A on a grid | enter it (pads, keys, step grids, FX tiles): D-pad walks the cells, A plays / toggles, X does the cell's second job (latches an effect, opens a step), B steps out |
| right stick | turns the knob, fader or value the cursor is on |
| L1 tap · R1 | top / bottom screen |
| L1 hold | note repeat while you play pads or keys with A |
| L2 · R2 | previous / next screen for this track: its sound, STEPS, SONG, MIXER, DUCK, VISUAL |
| X · Y | previous / next deck for this track: its own, STEP (synths), FX |
| START | play / stop |
| B | let go · step out · close the sheet · back from a track you opened · leave NAV |

**SELECT is Shift** in every view: L1 / R1 previous / next track, ◀ ▶ this track's next screen, ▲ ▼ its next deck, L3 the track's tile (press: sound or steps, hold: mute), L2 / R2 tempo −1 / +1, A NAV ↔ PLAY, B undo, X tap tempo, Y metronome, START play from bar 1, **R3 LIVE**. Tap SELECT on its own for **REC** (in LIVE: **REC JAM**).

## 3. The sampler

### Loading a sample

Tap **FOLDER** (at the top of the library) once to give the app your samples folder; after that the library on the left lists everything in it. Tap a file to load it onto the current sampler track. WAV (8/16/24/32-bit and float), AIFF / AIFF-C, MP3, FLAC, OGG and M4A all load. Files that start with "._" (Mac leftovers) are hidden.

No samples yet? While a track is empty, the sample area and the pads offer **DEMO** (a built-in 90 BPM break), **VOX** (below) and **MIC**.

**Reading the library.** Each sound gets up to two lines for its name, broken between its parts (\_ - .), and only loses its middle if it still doesn't fit, never its numbered end. Under the name, in grey: the file type and size, then its length, tempo and key once you've loaded it once. Files sit under their folder's breadcrumb (Samples › Drums › Kicks). The sound on the pads is lit and says ON THE PADS; one that's loading glows.

- **›** at the top of the library opens it wide (**OPEN**) so long names show in full: on a wide screen it takes a bit over half and the waveform stays beside it; on a narrow one it covers the sample side. **‹ NARROW** puts it back; **‹** in the column hides it and **›** brings it back. The app remembers how you left it. With NAV on, the D-pad reaches these keys like any other.
- **A-Z / RECENT** switches the order: by folder and name, or the sounds you loaded last first.
- **Long-press** a sound to star it (when the library is open, tap its **☆**). Starred sounds sit at the top, and **★ n** shows only those (tap it again for everything).

**VOX: built-in vocal lines.** Two kits of ad-libs and hype lines come with the app, recorded in the author's voice. Each one lands already chopped, one line per pad:

- **ADLIBS**: Yeah, Uh, Huh, Ayy, Woo, Ha, Hey, Okay, Come on, Whoa, Yessir, Let's go, then a count-in on pads 13–16: One, Two, Three, Four.
- **HYPE**: Turn it up, Run it back, One more time, Drop it, Check it, Here we go, Bring it in, the "Clamshell Beats" and "Velvet Crates" tags, "One, two, three, four!", Listen, Break it down, From the top, The beat goes on, Stop, Ooh.

Load them from **VOX ADLIBS** / **VOX HYPE** under BUILT-IN at the top of the library list, or from **VOX** in the empty sample area. Pitch, reverse, chop and sequence them like any sample. They're CC0: use them in anything you release, no credit needed.

While a file loads, a **loading card** shows its name, size and the track it's going to, a progress bar through the steps (open → decode → key & tempo → chop), the time so far and an estimate, and **CANCEL**. Long files load their **first 10 minutes**; the app says so when it does. Decoding runs as fast as the phone's decoder allows, and key and tempo detection on long songs listens to excerpts, so a whole album side is ready in seconds.

The sample's **key and BPM** are detected and shown next to the project's. What you can do with them is on **SAMPLE → PITCH**, below.

Loops come back at exactly the right length, so they stay in time, and turning the tempo or key only renders the last setting you land on.

### Two scopes: the SAMPLE and the PAD

The two keys over the waveform say what you're working on.

- **SAMPLE** (with the sample's name, key, tempo and length): the whole thing. Tabs **CHOP** (how it's cut), **PITCH** (key, time, method), **SEQ** (its pattern) and the **STEMS** key. Press the SAMPLE key again to hear all of it, and once more to stop.
- **PAD** (with the pad's number and what's set on it): the pad you last hit. The waveform zooms into that pad's slice, and the tabs **TUNE · LOOP · SHAPE · FILTER · MUTE** hold everything about it. Hit another pad and the screen follows. Press the PAD key again for the next pad.

**L3** on the controller (PLAY mode) switches between them. **PLAY** (hold) and **STOP** at the end of the tabs let you hear the sample, or the pad, from up here. With more than one sampler track, the key that says **1/2** goes to the next one.

Values have no outline: drag them sideways or up, double-tap to reset. Values that move in steps (semitones, ms) also take a tap: the left half is one less, the right half one more. With the NAV cursor, A grabs a value, ◀ ▶ is fine, ▲ ▼ coarse, X resets.

### Pitch and time

**SAMPLE → PITCH** is for the whole sample. Everything renders from the original, so the quality never degrades, and the sound you have plays on until the new one is ready (the waveform says RENDERING).

- **METHOD** is how the track is stretched and repitched. Press it, pick one and listen; DONE closes.

| Method | For |
|---|---|
| AUTO | listens to the sample and picks for you (every new sample starts here) |
| BEATS | drums and loops: every hit stays sharp |
| TONES | chords, pads and whole songs: smooth |
| VOCAL | voices: a new pitch, the same singer |
| TEXTURE | smears anything into a grainy wash |
| CLASSIC | the method before this one. Only shown on projects made with it, so they keep sounding the same |

- **KEY MATCH** moves the sample into the project's key by the smallest step.
- **STRETCH** changes its tempo with the pitch kept: SYNC to the project tempo, HALF, DOUBLE, or FIT to 1, 2, 4 or 8 bars (good for field recordings with no clean tempo).
- **ALL PADS** moves every pad up or down together, on top of each pad's own pitch. The left stick's flick does this while the tab is open.
- **USE KEY+BPM** does the opposite of matching: the project takes the sample's key and tempo.

**PAD → TUNE** is for one pad:

- **PITCH** and **FINE** (semitones and cents). On its own, pitch works like a turntable: higher is faster.
- **KEEP LENGTH** pitches the pad without changing how long it is.
- **FORMANT** moves the character of a voice, small to big, apart from its pitch. It works on its own too, with PITCH at 0.
- **KEYS** plays the pad like an instrument (below).

### Sampling from a turntable, synth or phone (LINE IN)

Plug a class-compliant USB audio interface into the USB-C port, or a cable into the headset jack, and choose it in **SETTINGS → AUDIO → INPUT**. **MIC** then records from it: in stereo when the interface has two channels, and without the phone-call processing the built-in mic uses (no automatic gain, no noise suppression), so levels and dynamics stay as they are. Set the level on the source or the interface; **GAIN** in the recorder adds up to +24 dB if it's quiet. The headset jack takes a mono microphone-level signal, so a line or phone output wants a TRRS adapter and the source turned down.

### Stems

**STEMS** (beside the SAMPLE tabs) splits the track's sample into **drums, bass, other and vocals**, on the Thor itself: nothing is uploaded. Tap **SPLIT WHOLE SAMPLE**, or **SPLIT PAD n SLICE** to separate only the selected pad's slice (much quicker on a long song; the stems stay the sample's full length so the chops still line up, and outside the slice all the audio stays in OTHER). A progress bar shows how far it's got and about how long is left, and **CANCEL** stops it. It takes a while (the separation model is big), so you can close the sheet and keep playing; the STEMS button shows the percentage. The four stems are saved as WAVs in Music/Clamshell Beats/Stems/<project>/, at the sample's own length and rate, and they always add back up to exactly the original.

Then, with your chops, pad settings, KEY MATCH and STRETCH kept as they are:

- **▶** beside a stem plays it straight away, so you can hear what's in it (■ stops). The track is then on that stem.
- **USE** a stem: the track plays just that one. Drums alone to chop a break, the vocal alone for an acapella.
- **MIX:** set each stem's **LEVEL** (drag; double-tap resets), with **M** to mute and **S** to solo, then **APPLY MIX** to hear that balance. Turn the vocal off for an instrumental, or pull the bass down to put your own under it.
- **TO TRACKS:** every stem you can hear gets its own sampler track (named DRUMS, BASS…), with the same chops, playing the same notes in every pattern, at the level you set, on the same fader, pan, EQ and feel as the track you split. The track you split is muted, so the beat sounds the same until you start changing it. Stems that don't fit in the 8 tracks are skipped, and the app says which.
- **ORIGINAL:** back to the sample you split. **NEW SPLIT** goes back to it too and starts over, to split something else.

The key and tempo stay those of the original sample, since a drum stem on its own has no key.

A split is **saved with the project**: open it again and USE, MIX and ORIGINAL are where you left them. The project keeps its own copy of the original. The stems themselves stay in Music, so if you delete them there, or open a shared project on another device, you'd split again.

### The waveform

![The waveform with its slices and the pattern lane](img/wave.jpg)

The waveform is drawn in **slices**, each in its pad's colour: the big dots are the loudness you hear (RMS), the small ones the peaks. Red dots along the top mark clipping. The line underneath counts **bars** when the sample has a tempo, and time otherwise. On a wide screen the bottom-right corner gives the length, sample rate, mono or stereo and the peak level.

Tap a slice to hear it and select its pad. Drag a **numbered flag** to move where the slice starts (the pad next door shares that edge). In PAD the flags are **START** and **END**.

**Zoom in for precise chops:** pinch with two fingers to zoom around the spot between them, and slide them to move along. Zoomed in, one finger drags a flag (down to the sample) or scrolls the view. A strip at the bottom shows where you are in the whole sample. **Double-tap**, or press **FIT**, to go back.

**With the buttons:** NAV onto the waveform and press A. ◀ ▶ picks a flag (or a loop handle), ▲ ▼ moves it, A plays, B steps out.

### Loops, and INFINITE

**PAD → LOOP** sets how the pad plays: **ONE SHOT** (the whole slice, however short the tap), **NOTE ON** (while held, then it fades over RELEASE) or **LOOP** (round and round while held).

**INFINITE** does the work for you: it searches the slice for the most seamless loop, turns LOOP on, sets both points and a crossfade to suit, and tells you how well the ends join (97% and up is SEAMLESS). Best on a held note, a pad, a vowel, or room tone. If nothing in the slice stays steady (a drum hit), it loops the whole slice with a long crossfade and says so.

By hand, on the waveform:

- Drag **IN** and **OUT** along the bottom. Let go and the handle settles on the nearest zero crossing, so the join doesn't click.
- **XFADE** melts the end of the loop into its start: the two crossing ramps over the end. A pad you switch to LOOP yourself starts with 10%.
- **FWD / PING / BACK** is the direction: forwards, there and back, or backwards.
- **TAIL:** let go and the pad plays on past OUT to the end of its slice, instead of fading.
- **LATCH:** a hit starts the pad and the next hit stops it, so it runs with your hands free. STOP cuts it too.

### Chopping

Loading a sample chops it at its transients onto **16 pads** (pad 1 bottom-left, like an MPC). Re-chop with **AUTO** (DETECT sets how sensitive), **÷4 / ÷8 / ÷16** equal slices, **RANDOM** (16 slices cut at random places, on the hits where it can; every tap is a new flip), or **TAP-CHOP** (the sample plays; tap pads where you want the cuts). **NORMALIZE** brings every chop to the same loudness (tap again to undo). A new chop gives every pad its own slice and a whole-slice loop again; **UNDO** brings the old chops, copies and loops back.

### Playing the pads

Pads fire on touch-down, and how hard you hit is where you hit: the top of a pad is loud, the bottom soft. Each pad shows its number, its slice's waveform, how it plays (nothing for a one shot, a bar for NOTE ON, a ring for LOOP), its mute group (G1…G16) if it has one, its pitch and the slice's length.

**One at a time (the default):** playing a pad silences whatever the track's other pads were playing, like a classic chopped-loop sampler, so chops never pile up. To let pads layer, turn **1 AT A TIME** off in **PAD → MUTE**. It's a track setting, saved with the project. Mute groups and mute targets still apply when it's off. **STOP** on the SAMPLE screen lights up whenever anything on the sampler is sounding and cuts it all, one-shots and loops included (R3 on the controller in PLAY mode).

**Note repeat:** tap **RPT** on the deck to latch it on (tap again: off), or hold it; then hold a pad to retrigger it on the grid you pick (1/8 … 1/32T, swing-aware). On the controller, hold **L1** while you play.

**16 LEVELS** (the **LEVELS** key) spreads the selected pad across all 16: press once for velocity, again for TUNE (−8 … +7 semitones), again for off. Note repeat works there too.

**On the pads, without a menu**, in the row under them:

- **COPY:** press it, then hit the pad the selected one goes to. Its slice and every setting go along, so you can have the same chop twice: one straight, one reversed and an octave down.
- **SWAP:** press it, then hit the pad to trade places with.
- **MUTE:** press it, then hit pads to mute and unmute them, as many as you like. Press MUTE again to play. A muted pad is skipped by the pattern too, and doesn't cut the others.
- **UNDO** takes back the last change, whatever it was. A drag is one step. Everything on this screen can be undone, the chops included.

### KEYS: play a pad like an instrument

Press **KEYS** under the pads (or on **PAD → TUNE**) and the KEYS deck plays the pad across its keys, at any pitch. SCALE, CHORDS, CHORD, the octave keys and note repeat all work as they do on the synth.

- **The pad is the root note.** With the keys locked to a scale, the key's root one octave up is the pad exactly as it sounds, and every key is in the scale. The small number on a key is how far it is from there, in semitones. Unlocked (CHROM), the keys count from the pad: 0 is the pad as it is.
- **‹ PAD n ›** over the keys picks another pad. **KEEP LENGTH** stops high keys from racing. **PADS** goes back.
- **REC** writes what you play into this sampler track's pattern, beside the pad hits. In the pattern lane those notes are outlined cells with their number ("+3"). With KEYS open, tapping an empty step writes the last keys you played.
- Going back to the pads keeps the part playing. KEYS stays lit, and the KEYS tab opens on this pad while you're on this track. Press the KEYS tab once more for the synth. To switch it off (key notes fall silent), press **KEYS** on PAD → TUNE.
- An INFINITE loop and KEYS turn a second of any sound into a pad instrument.

### Writing a beat from your chops

![The pattern lane](img/pattern.jpg)

**SAMPLE → SEQ**, right under the waveform, is the sampler track's **pattern**: one cell per 1/16 step, each showing the pad that plays there (in its colour, with its number; the selected pad's hits are outlined).

**Length and bars:** the strip above the lane sets how long the pattern is. Use **÷2 / − / + / ×2**, up to **64 bars** (− stops at 8 steps; ÷2 goes on down to a single one). The lane shows one bar at a time. For longer patterns, **< >** or a tap on the bar strip turns the page (lit bars have notes, and the playhead's bar is marked). **FOLLOW** turns the pages with the playhead.

- **Tap a step** to put the selected pad there (you hear it). Tap again to take it off. Select another pad and keep tapping to build the beat.
- **Long-press a step** to clear everything on it.
- **SEQ CHOPS** writes the chops in their original order and timing (by the sample's tempo, its FIT bars or half / double time, up to 4 bars), so the loop plays back as pad hits. Rearrange from there.
- **REC** records what you play on the pads, live, in time.
- **CLEAR** empties the pattern (UNDO brings it back).
- **SWING** on the right swings it (drag; double-tap for straight).

The **STEPS** view on the top screen and the **STEP** deck on the bottom edit the same pattern in more detail (velocity, probability, ratchets, conditions, locks).

### Everything on a pad

The PAD's five tabs hold it all.

| Tab | Settings | On the waveform |
|---|---|---|
| TUNE | PITCH, FINE, KEEP LENGTH, FORMANT, KEYS | the slice |
| LOOP | INFINITE, ONE SHOT · NOTE ON · LOOP, direction, XFADE, TAIL, LATCH | the loop and its handles |
| SHAPE | LEVEL, PAN, ATTACK, DECAY (HOLD, or a fade after the hit), RELEASE, TOUCH (how much softer a soft hit is), REVERSE | the envelope |
| FILTER | CUTOFF (a low-pass, OFF at the top), RESONANCE | (its curve is beside the values) |
| MUTE | MUTE PAD, 1 AT A TIME (the whole track), GROUP, CUTS PADS, OVERLAP | the slice |

A **mute group** makes pads cut each other off, like an open and a closed hi-hat: put both in group 1 and the closed hat chokes the open one. **CUTS PADS** makes this pad stop up to two others when it plays: press it, hit those pads, press it again. With **OVERLAP** off, a new hit cuts the pad's last one; on, they ring together. Everything is saved with the project.

**How loops, LATCH and KEYS behave.** What's before the loop's start plays once, then the loop holds for as long as the pad does; **REVERSE** plays forward to the loop's end once and then backwards. The crossfade fades in the sound leading up to the loop's start, so the loop keeps its exact length (only when the sample has nothing before that point does it get a little shorter). A **latched** pad ignores your letting go: its next hit stops it, from your finger or from the pattern. STOP stops the latched pads the pattern started; ones you started by hand keep running until you hit them again, a mute group cuts them, or you press **■ STOP** on the sampler. **KEYS** notes each hold until you let that note go, even on a ONE SHOT pad, and 1 AT A TIME doesn't cut them.

## 4. The field recorder

**MIC** opens the recorder: a live waveform, a clip warning and a clock. Stop to review: **▶ PLAY** the take, **DISCARD**, **REDO**, or **KEEP → PADS**, which lays it on a sampler track, already chopped: the one you're on, else the last one you used, else a new one. A take can be up to 10 minutes long. Nothing is saved until you KEEP it; then it's in *Music/Clamshell Beats/Field Recordings*. If a take can't be saved (the storage is full), it stays under review: free some space and press KEEP again. A recording that stops by itself (the interface was unplugged) keeps what it got until then. **GAIN** lifts a quiet source by up to 24 dB.

### Resample

**RESAMPLE** bounces part of your beat onto a sampler track's 16 pads, so you can chop it and flip it: build a loop, bounce it, then rearrange the slices into something new. Open it from **RESAMPLE** at the top of the sample library, in the MIXER, or from a track's menu there (which picks that track).

- **FROM:** **MIX** (everything, as you hear it right now, with the master FX) or one track on its own (heard even if it's muted).
- **LENGTH:** this pattern once (**LOOP**), **×2** or **×4**, or the whole **SONG**.
- **ONTO:** a **NEW TRACK** (a sampler track called RESAMPLE), or one of your sampler tracks, whose sample is replaced. Picking the track you're bouncing resamples it **in place**.
- **MUTE WHAT I BOUNCED** (on by default) mutes the source afterwards, so the chops don't double the original.

It renders faster than real time, like EXPORT, and lands cut into **16 equal slices**, so every slice sits on the grid. A pattern bounce also arrives **playing its slices in order**, so the beat sounds the same until you start moving pads around. KEY LOCK leaves a resample alone, because it's already in the project's key. The WAV is kept in *Music/Clamshell Beats/Resamples/<project>*, and UNDO takes back the new track's pattern.

## 5. The synth

![The synth on PLAY: four knobs picked for the sound, its wave, and its scene](img/synth.jpg)

A 16-voice, two-oscillator morphing synth (sine → triangle → saw → square), a resonant low-pass filter with its own envelope, amp envelope, an LFO, pitch envelope (the 808 boom), glide, mono legato, drive and noise. It also has a second LFO, tempo sync and a small modulation matrix.

**The screen, top to bottom:** the sound's name with what you can do to it, the **signal path**, a picture of the sound, and the knobs. Double-tap a knob to reset it.

### PLAY: four knobs that fit the sound

The synth opens on **PLAY**: four big macros, picked for the sound you're on. A pad gets COLOR, BLOOM, MOTION and SPACE; an 808 gets PUNCH, BOOM, SLIDE and GRIT; an electric piano gets TOUCH, RING, SWAY and GRIT; ACID LINE has SQUELCH and ACCENT.

- **The middle is the sound as saved**, exactly (the knob reads AS IS). Left and right are two directions, and the readout names them: DARK 30, BRIGHT 60. Double-tap goes back to the middle.
- Each macro moves several settings together. It bends them without changing them: on the other pages the knobs stay where you put them, and a white dot on each ring shows where the macro has taken it.
- They record like any knob (REC, PLAY, turn), work with MIDI LEARN and the sticks, and their position is saved with the sound.
- Under the knobs, a strip shows the moves you've recorded (see *Automation* in section 7). Wide screens also have **DICE NOTES** there, which writes a new pattern for the track, with its own **UNDO**.

### The signal path: five stages, one line

The dotted line under the name is the synth itself, left to right: **SOURCE → FILTER → AMP → MOTION → SPACE**. It turns into each stage's picture as it passes: the wave, the filter's curve, the volume envelope with a dot riding it, the LFOs, and how wide the sound opens. It lights as notes play. Press a stage to shape it; press it again for its next page (in PLAY mode, D-pad ◀ ▶ walks them all).

| Stage | Pages |
|---|---|
| **SOURCE** | the engine (**ANALOG**, **FM** or **KEYS**) with its **OSC** and **PITCH** pages (they change with the engine), and **VOX** |
| **FILTER** | **FILTER** and its envelope, **F·ENV** |
| **AMP** | the volume envelope, and **VOICE** (glide, mono, drive, noise) |
| **MOTION** | **LFO 1**, **LFO 2** and the **MATRIX** |
| **SPACE** | **WIDE** and **TAPE** |

On the Thor's top screen two pages sit side by side; the bright one is what the sticks turn.

### MOTION: making a sound move

- **SYNC** (on each LFO) locks it to the tempo: RATE then steps through 4 BARS … 1/32, with dotted and triplet values. While the song plays, a synced LFO sits on the bar, so a wobble lands on the beat every time round. Try TEMPO WOBBLE.
- **LFO 2** has RATE, DEPTH, WAVE and **FADE** (how long it waits to come in after each note, the way a singer adds vibrato late: LATE BLOOMER). It moves nothing until you assign it.
- **ASSIGN**: press it on LFO 1, LFO 2 or F·ENV (or ASSIGN VEL / ASSIGN WHEEL on MATRIX), then **turn the knob you want moved**, on any page. How far you turn is how far it moves; dots outside the ring show the range and the white dot starts moving. Knobs that can't be assigned dim. Double-tap takes the assignment off. **DONE** when finished. With the gamepad it's the same: press ASSIGN, move to a knob, turn it.
- What can be moved: pitch (DETUNE, P.ENV or an octave knob), CUTOFF, the wave's shape (SHAPE, or TONE on FM and KEYS), VOWEL, pan (SPREAD) and level (SUSTAIN).
- **MATRIX** lists all four lines: the source, what it moves, and how far (left of the middle moves it the other way). Tap a source or a destination for the next one; OFF clears the line.
- **WHEEL** is a MIDI keyboard's mod wheel. Without one, turn **TILT** on (FX deck) and lean the Thor. In sounds that don't use WHEEL, the mod wheel still turns LFO 1's DEPTH.

### The display

**The display** shows the sound itself, in dots. Tap a picture's name (or tap or swipe the picture) to change it; the app remembers your choice.
- **WAVE:** two cycles of the note you played last. It stands still however you bend it, so what moves is the sound: two detuned oscillators sliding past each other, the filter opening. The thin wave behind is the oscillators **before** the drive and filter; the bright one is what comes out.
- **SHAPE:** the last second of the wave, newest in front, rolling back to the horizon. An envelope is a hill, an LFO a swell, a slow fold is detune or tape wobble.
- **SPECTRUM:** every harmonic of the note, low on the left, with the filter's curve drawn over them. The dim caps show where each one stood before the filter; the lit part is what got through.

Turn a knob and the part it works on lights up, with its name and value in the corner. With nothing playing the display shows a **PREVIEW**: what this sound does when you play it. In a chord it follows the note you played last. If your device has **Remove animations** on, the display changes in calm steps instead of rolling.

Each page has its own picture beside it, drawn from the same maths as the sound: the filter's true curve, the envelopes with your note riding them, the LFO over a beat or a bar of your song, the unison voices where they stand between left and right.

### Sounds

**Presets:** factory sounds in families (808, BASS, LEAD, KEYS, PLUCK, PAD, WEIRD, FM, ELECTRIC…). Tap the name to browse (SOUNDS, below), ◀ ▶ to step, **DICE** rolls a brand-new sound in the family, **MUTATE** nudges the one you have, **UNDO** steps back, **SAVE** keeps your own: give it a name (**DICE NAME** thinks of one) and a category. **A/B** plays the sound as it was saved so you can compare; the key then says **SAVED**. Press it again for your edit, which is never lost.

Five sounds show off MOTION: TEMPO WOBBLE, SLOW TIDE, LATE BLOOMER, TOUCH BELL (play it harder, it rings brighter) and GATED CHOIR.

**SOUNDS (the sound browser):** tap the sound's name. The shelves sit down the side (across the top on a narrow screen): **ALL**, **FAVS** (your stars), **RECENT** (the last sounds you kept), one per sound family, and **YOURS** (the sounds you saved), each with how many it holds. Every sound shows its name and a line about it: the engine (ANALOG, FM or KEYS) and what you'd hear, read straight off the patch (BRIGHT, DARK, WIDE, SLOW, SHORT, GRITTY, MOVING, GLIDE…).
- **Try** a sound with a tap (or A): it goes on the track at once, so the keys and the pattern play it, and with the transport stopped it plays a short phrase. Tap it again (or **KEEP**) to keep it; **BACK** (or B) puts back the sound you had. After KEEP, UNDO still returns to it.
- **Star** a sound by holding it (or hold A), or with **STAR** at the bottom. **DELETE** shows for your own sounds (it asks once).
- **FIND** narrows the shelf by name, family or tag (BASS, FM, BRIGHT); A opens the keyboard. The **A-Z** key steps through the first letters that have sounds (hold it for all again), handy with the gamepad.
- Choosing a family also sets the family for ◀ ▶ and **DICE**.

**Bigger sounds.** The **FILTER** page has a button for the filter's kind: **LP12** (the classic), **LP24** (steeper and fatter, for basses and acid), **HP** (thins a sound from below), **BP** (only a band, like a telephone) and **NOTCH** (cuts a band out; sweep it with the LFO for a phaser). The **WIDE** page makes a sound bigger: **UNISON** stacks up to 4 copies of the oscillators per note, **SPREAD** detunes them and spreads them left to right, **CHORUS** is a Juno-style stereo chorus (lush on pads, keys and strings), and **SUB** adds a square wave an octave under oscillator 1 for weight. Try SUPERSAW, JUNO STRINGS, BIG SUB, THIN PLUCK and NOTCH SWEEP to hear them.

**TAPE: the wobble.** The **TAPE** page makes a sound drift like an old tape machine, on every engine (ANALOG, FM and KEYS). **WOW** is a slow pitch drift: half of it moves the whole sound (the tape slowing and speeding), half moves each note on its own, so a held chord smears and beats instead of sitting still. A little (10–30%) is warm and woozy; all the way is seasick. **FLUTTER** is a fast, small shiver. **HISS** and **DRIVE** are the VOICE page's NOISE and DRIVE, here too because tapes have both. Older sounds have WOW and FLUTTER off, so they sound as they always did.

**HAZE: the psych bank.** Sixty-two lush, woozy sounds for psych-pop and hip hop, spread over the families (most of them use TAPE and CHORUS):
- **PAD**: VELVET HAZE, SUNDAY HALO, LAVA DRIFT, PHASE GARDEN (a slow phaser), SLOW MOTION, SOFT FOCUS, MELTED STRINGS, GOLDEN HOUR, ULTRAVIOLET, HAZE CHOIR.
- **KEYS** (chord stabs and keys): WOOZY KEYS, VELVET STAB, PSYCH STAB, CANDY CHORDS, SYRUP ORGAN, FADED POLAROID, NEON CHORD, MIRAGE KEYS, SOFT BRASS, HONEY STAB.
- **ELECTRIC** (wobbly tape keys): TAPE TINES, WARPED SUITCASE, MOTEL REED, SUNDAZE ORGAN, MELLOW TINES.
- **FM** (glass): GLASS EP, PRISM BELLS, DEW DROPS, SOFT MALLET, AURORA PAD.
- **PLUCK**: GLASS PLUCK, MOONLIT HARP, BUBBLE PLUCK, WARBLE PLUCK, HALO PLUCK, KOI POND, TAPE PLUCK, MARBLE PLUCK.
- **LEAD** (dreamy, with glide): DREAM LEAD, SYRUP LEAD, ASTRAL FLUTE, LIQUID SINE, FUZZ LEAD, SILK LEAD, SPACE SIREN.
- **BASS**: DEEP VELVET, PSYCH FUNK, ROUND BASS, TAPE BASS, SLIPPERY BASS, VELOUR BASS.
- **808**: 808 VELVET, 808 WARBLE, 808 HONEY, 808 SYRUP, 808 MIDNIGHT.
- **WEIRD** (textures): VHS DREAM, MELTING CLOCK, KALEIDOSCOPE, OCEAN TAPE, SUN FLARE, REVERSE SWELL.

Every factory sound is level-matched, so stepping through presets doesn't jump in volume.

**VOX: a voice you can play.** The **VOX** page turns any sound into singing. The voice is the developer's own, singing three long vowels, and it plays at whatever note you press. **VOX** fades the synth out and the voice in (all the way up, you only hear the voice). **VOWEL** moves the mouth from **OOH** through **AH** to **MM** (put it on the LFO's slow sweep or automate it for a talking pad). **OCTAVE** moves the voice up or down against the note. **VIBRATO** gives every unison singer its own wobble, so with **UNISON** on the WIDE page you get a small choir instead of copies. The filter, envelopes, chorus and CHORDS all work on the voice. It works on every engine: under FM bells or a Rhodes it's a soft "ooh" behind the keys. It sounds most natural from about C2 to C5; far above that it starts to sound like a cartoon. Try VOX CHOIR, OOH PAD, MM BASS and AH LEAD.

**FM: Pollo Asada.** The engine keys on **SOURCE** (**ANALOG**, **FM**, **KEYS**) switch a sound between the two morphing oscillators and an **FM engine**: three sine waves that push each other around, the way the classic 80s keyboards made electric pianos, bells and punchy basses. Everything else (filter, envelopes, WIDE, CHORDS) works the same. In FM mode two pages change:

- **FM**: **ALGO** (how the sines are wired: **STACK**, deep and growly; **PAIR**, rich; **KEYS**, a tone with a bell on top), **RATIO A** / **RATIO B** (whole ratios sound musical, odd ones like ×3.5 or ×√2 ring like bells and metal), **BITE** (grit).
- **TONE**: **TONE** (dull → bright → bells; harder hits are brighter, like a real electric piano), **T.DECAY** (how fast the brightness fades after each hit), **T.HOLD** (how much stays while you hold), **OCTAVE**.

The **FM** family starts with eight classics: FM PIANO, TINE KEYS, BELL TREE, FM BASS, MARIMBA, VIBES, CRYSTAL PAD and KOTO, and DICE can roll new ones. To add one, tap **+ TRACK** and pick **Pollo Asada (fm synth)** next to the rat, Cool Cat and Big Dawg: his starting points are the first nine FM sounds, and with none picked the track starts on FM PIANO.

With **PETS** on (SET → LOOK → SCENES), **Pollo Asada** takes over from Cool Cat on the top screen: a rooster on an electric piano. He pecks a key on every note (it lights orange, and a note floats off), crows in a warm glow when the tone is bright, hops off the keys on loud low notes, pecks crumbs when nothing's playing, and falls asleep after a quiet spell.

**KEYS: Velvet Capy.** The third engine is a **modelled electric piano and organ**, made for hip hop, soul and jazz chords. Pick a **MODEL**:

- **TINE**: the bell-ish electric piano. A soft touch is round, a hard one barks.
- **REED**: the buzzier electric piano, gritty when you dig in.
- **TONEWHEEL**: a drawbar organ. TONE steps through four registrations (JAZZ → GOSPEL → ROCK → FULL), with percussion and key click.

On KEYS the pages become **BODY** (MODEL, TONE, BARK = how much it growls when played hard, DECAY = how long a held note rings, or the organ's click and percussion) and **TREM** (TREM = tremolo, or the rotary speaker on the organ, SPEED, DAMPER = how fast a note stops when you let go, OCTAVE). The filter opens and the amp envelope becomes a damper when you switch to KEYS; the rest of the synth (filter, chorus, WIDE, CHORDS, the arp) still works.

The **ELECTRIC** family has thirteen sounds to start from: SUITCASE, DUSTY RHODES, BARK EP, WURLI 200, WURLI GRIT, JAZZ ORGAN, GOSPEL ORGAN and ROCK ORGAN, plus the five wobbly HAZE keys (TAPE TINES, WARPED SUITCASE, MOTEL REED, SUNDAZE ORGAN, MELLOW TINES). DICE rolls new ones and MUTATE nudges TONE, BARK, TREM and DECAY. To add one, tap **+ TRACK** and pick **Velvet Capy (keys synth)**: his starting points are the first nine ELECTRIC sounds, and with none picked the track starts on SUITCASE. The mixer strip says KEYS.

With **PETS** on, **Velvet Capy** takes over the top screen: a capybara in a beret behind his keys. He leans into the swung off-beat and nods on 2 and 4, lights the key of every note (a note drifts off), stands drawbars on the lid for the organ, pulses a speaker beside him with the tremolo or rotary, throws sparks off the keys when a barky patch is played hard, and dozes off after a quiet spell.

### SCENES: the little machine

Every sound brings its own small machine, moved by what you play. It takes the synth screen's window, and with up to four tracks a small copy sits on the track's mixer strip. The same sound always brings the same one.

- **ROPE WALKER:** the rope is the sound. Notes throw it, a bright sound makes it jagged, a long one lets it swing on, and detune adds a second rope.
- **SPRING LINE:** a row of weights in step. DETUNE drifts them into a wave.
- **THE LIFT:** pitch is a floor. A short sound snaps to it, a long one glides. CUTOFF is how many windows are still lit.
- **DRAWING MACHINE:** a wheel riding on a wheel, which is what FM does. TONE grows the small wheel, the ratios add petals.
- **PLATE SPINNER:** every note spins one up. The longer the sound, the longer before it wobbles.
- **HIGH DIVERS:** every note is a dive. The board rings as long as the note, and BARK is the splash.

**Tap** the machine for another one. **Hold** it to pin it to this track whatever sound you load (a small pin shows in the corner); hold again to let it follow the sound. Both are saved with the project.

**SET → LOOK → SCENES** switches between **SCENES** and **PETS**, the characters below. With Android's *Remove animations* on, a scene is a still picture that brightens with the sound.

### The cat

(With **PETS** picked in SET → LOOK → SCENES.)

Beside the picture of the sound sits Cool Cat, in dots. She makes biscuits on something that suits the sound's family: a **pillow** (PAD), a **waterbed** (808), a **speaker** (BASS), a **turntable** (LEAD), a **keyboard** (KEYS, the notes you hold light up), a **guitar** (PLUCK) or **slime** (WEIRD). And she reads your patch.

| You turn | She |
|---|---|
| SHAPE 1 / 2, MIX | her tail is the waveform (smooth for sine … square for square) |
| DETUNE | a ghost twin sits beside her; MIX makes it more solid |
| CUTOFF, ENV AMT, KEY TRK | how many of the city's lights are on in her window (the live cutoff) |
| RESO | her whiskers light up (orange near the top) |
| ATTACK / RELEASE, volume | her paws press in time while notes sound |
| LFO | a moth flies on it (wing beat = rate, how far it roams = depth); on pitch it bobs her head, on volume it pulses her glow, on shape it wiggles her tail |
| OCT 1 / 2 | low sits her down, high lifts her up |
| P.ENV / P.DECAY | she hops on every note |
| MONO off | every extra note held brings a kitten |
| DRIVE · NOISE | a mohawk · static crackling round her |

### SCALE: sixteen keys that fit

The KEYS deck has two layouts; the two buttons at its top left switch. **SCALE** is a 4 × 4 keyboard with the lowest note at the bottom left.

- **The key button** (it shows your key, like C MINOR) keeps every pad in the scale. Tap it for **CHROM**, all twelve notes. While KEY LOCK holds the project in one key, it stays in key.
- **OCT− / OCT+** moves the keyboard, from −2 to +3.
- **CHORD** makes each key play a three-note chord, named on the key.
- The top of a key plays louder than the bottom. Slide a finger across the keys to run through them.
- **RPT** and its rates repeat what you hold, as on the pads.

### CHORDS: one finger, one chord

**CHORDS** works like a chord synth: the left thumb picks what kind of chord, the right picks its root on a one-octave keyboard, and one finger plays the whole chord.

- **KEY mode** (on by default, the button shows your key): with no button held, every key plays the chord that belongs to your key. In C major, D plays D minor and G plays G major. Each key is labelled with its **roman numeral** (I, ii, V…) and the chord's name. Keys outside the key are dimmed; they still play, as a borrowed major chord. Tap the button for **FREE**, where a key with no button held plays a single note.
- **Chord types:** **DIM · MIN · MAJ · SUS** (sus4). Hold one while you play, or tap it to latch it on (tap again to let go).
- **Colours:** **6 · m7 · M7 · 9** add notes on top, alone or together (MAJ + M7 + 9 = maj9). In KEY mode with no type held they come from the key too, so either 7 button gives the key's own seventh (G7 on V, Dm7 on ii).
- **VOICING ‹ ›** walks the chord up or down through its inversions. Chords always move to the nearest notes, the way a pianist's hand does, so a progression sounds smooth without thinking about it. **OCTAVE ‹ ›** moves everything an octave.
- **BASS** adds the chord's root down low.
- **PLAY:** how a chord sounds: **BLOCK** (all the notes at once), **STRUM** (low to high, like a guitar), **SLOP** (loose, human timing), **ARP** and **ARP ×2** (one note at a time, over one or two octaves, at the rate beside it: 1/8, 1/16, 1/16T or 1/32). Arps lock to the tempo, and keep going while the transport is stopped.
- **REC** records what you play into the synth's pattern (strums and arps note for note), and STEP REC writes a whole chord per step.
- **Saved with the project:** the layout, KEY / FREE, PLAY and its rate, BASS, VOICING, OCTAVE and any latched colours come back when you reopen the project.
- **With the Thor's buttons** (PLAY mode, CHORDS showing), seven buttons play the seven chords of your key: **A · X · Y** are **I · IV · V**, and the D-pad **◀ ▲ ▶ ▼** is **ii · iii · vi · vii**. Hold **R1** to add each chord's 7th, click **L3** for the next PLAY style and **R3** to turn BASS on or off. The sticks still turn the four knobs. Hold SELECT to see the map.

**On the top screen**, the synth's page gives way to the chord: its name, big, its roman numeral and its job in the key (**HOME** where the song rests, **AWAY** lifting off, **TENSION** wanting to go home, **COLOUR** borrowed from outside the key), its notes on a keyboard, and **NEXT**: the chords that usually follow it. Those also glow on the keyboard, so you can learn progressions by following the light. Before you play, it shows the key's seven chords as a cheat sheet.

## 6. The drums

![The drum screen: the kit's scene beside the beat](img/drums.jpg)

The drum synth has 16 sounds built from 10 models (kick, snare, clap, hat, tom, rim, cowbell, cymbal, zap, shaker) and 16 factory kits.

**The top screen shows the beat.**
- **Kit row:** the kit, with < >, DICE, UNDO and SAVE. Tap its name to browse. Kits you saved say YOURS: hold one, then tap it to delete it.
- **Beside the scene:** the selected drum with DICE SOUND, the pattern controls (DICE BEAT and its UNDO, CLEAR, banks A = sounds 1–8 and B = 9–16) and the groove: tap the feel's name (or < >) to step through the feels, and drag FEEL or SWING sideways to set them.
- **The pattern:** the bank's eight sounds by 16 steps, full width, with the automation and the bar strip (the pattern's length, and which bar you see) under it. Hits glow in fire, deeper when soft and hotter when hard. While the beat plays, the empty steps glow with the music, lows on the left. Tap a lane's name to hear it and select it, and tap a step to toggle it.

While the beat plays, a landscape of fire-coloured dots rises behind it all and moves with the music.

**The bottom screen is where you play.** Its 4 × 4 grid has two jobs, set by **PLAY / STEP**:
- **PLAY:** all 16 sounds under your fingers. **RPT** repeats what you hold: tap it to keep it on, or hold it while you play. The keys beside it pick the rate (1/8 … 1/32T).
- **STEP:** the same 16 buttons are steps 1–16 of the selected drum (pick it with < >), lit where there's a hit, with the playhead sweeping across them. Tap to toggle. The bar strip under the grid sets the pattern's length and pages past step 16.

Use the arrows to choose a drum. The key between them (**EDIT KICK**) opens its knobs; **DONE** closes them.

- **SOUND:** TUNE, DECAY, TONE, SNAP. **MIX:** MODEL (which of the 10 it's built from), DRIVE, LEVEL, PAN.
- **DUST** is the whole kit's character: CRUNCH, MUFFLE, TAPE and DUST (vinyl crackle).
- **16 LEVELS** (with the deck on PLAY) spreads this one drum over all 16 pads, low to high: by **VEL**, **TUNE**, **DECAY** or **TONE**. The key then reads 16 · TUNE. **OFF** puts the kit back.

The deck remembers whether you left it on PLAY or STEP.

### BIG DAWG

(With **PETS** picked in SET → LOOK → SCENES.)

BIG DAWG, in dots, plays exactly the kit that's loaded. Only the pieces your sounds use are on stage (a cowbell voice adds a cowbell, ZAP a little pad, SHAKE a shaker, two toms a rack and a floor tom, a cymbal called RIDE the ride). Each piece flashes when its sound hits, as bright as the hit and for as long as the sound's decay; the kick and toms grow when tuned down; the hi-hat opens on an open hat. His paws go to what they play (open-handed: hats, crash and clap with one paw, snare, toms, ride and bell with the other), and his head drops on the kick.

### The drum scenes

With **SET → LOOK → SCENES** on, a kit gets a little machine instead of BIG DAWG. All 16 pads do something of their own in it, harder hits do it bigger, and after a bar it knows your pattern: hammers go up before the beat and land on it, late ones late.

- **DROP TEST:** sixteen things dropped on two springy floors. The kick is the one with a number on it.
- **THE NEIGHBOURS:** a house of sixteen flats in the same places as the pads. Whoever is making the noise has the light on.
- **MUSIC BOX:** your pattern as pins on a turning drum, with the next bar coming up the front.
- **THE LEAKS:** a wet attic with a pot under every drip.
- **THE KITCHEN:** dough on the kick, a cleaver on the snare, and a carrot that gets shorter.
- **THE FAIR:** the kick is the strength tester. Only a full-force hit rings the bell.

They follow the selected pad's sound: TUNE is how big and slow things are, DECAY how long they ring, TONE how bright the lights are, and dirt (DRIVE, CRUNCH, TAPE) how hard it all shakes.

## 7. Steps, groove and recording

**STEPS has two views:** **ALL** shows every track at once, and one track in detail. **ALL**, or the STEPS key again, zooms out; a track's name (press it once more when it's selected) zooms in; **B** always comes back out.

### ALL: every track on one screen

One row per track, up to eight: its name, **M** (mute), its length and its steps.

- **Drums and samplers** stack a dot for each hit on a step, brighter when it's harder. The bottom dot is hottest where the selected sound plays. **Synths** show their notes as a small piano roll.
- **Tap a step** to put a hit there or take it away: the selected sound on drums and samplers, the last notes you played on a synth. **Drag** along a row to paint. **Hold** a row to open EDIT for it.
- **Tap a name** to select the track, tap it again to open it. **M** mutes at once; swipe down the column to mute several.
- **Length:** drag it right for longer, left for shorter (half a bar, then whole bars). Nothing is lost until you let go. A shorter track repeats under the longer ones, dimmer, after a dotted line; tapping a repeat edits the step it repeats. Every row has its own playhead, so you can see 12 steps drift against 16.
- **Long patterns** show a bar at a time (a wide screen shows a two-bar pattern whole). Turn the page with **< >** and **FOLLOW**; **WHOLE** fits the whole pattern on the screen, up to 64 bars. Tap a bar there to go to it.
- **ERASE** (hold it, or **R1**): while it plays, the selected track's notes go as the playhead reaches them.
- **Buttons:** ◀ ▶ step, ▲ ▼ track, A toggles, X opens the track, Y mutes it.

### One track

- **The top row** has **ALL**, **EDIT**, **AUTO** (what automation is recorded; the number counts the moves), **CLK** (the metronome), **TAP** (tap the tempo, three times or more), **SWING**, its grid (**1/8** or **1/16**) and **QUANT** (how hard your playing is pulled onto the grid). On a narrow screen AUTO to QUANT are behind **GROOVE**. The track bar at the right edge picks the track.
- **Length:** **÷2 / − / + / ×2** and the bar strip, as on SAMPLE → SEQ.
- **The pattern.** A drum or sampler track shows a row per sound (eight at a time), a column per step. Tap a cell to place or remove a hit, or drag along a row to paint. Brighter dots are louder hits, faded ones are chance steps, and a white speck marks one with a ratchet, a condition or locks. Tap a row's name to select it (on drums you hear it too).
- **PADS / KEYS** on a sampler track switches between its pads and the notes played on it with KEYS (C4 is the pad's own pitch), as a piano roll. Every step tool then works on those notes.
- **The piano roll** opens on the octave the notes are in. Notes out of sight leave a mark on the top or bottom edge, and **OCT− / OCT+** lights up on that side; a note outside the locked key is a ring between two rows.
  - Tap to add a note or take it off. Drag a note sideways to change its length, up or down to change its pitch.
  - Beside it: the key's root and scale (tap for the next), **AUTO KEY** (take the key from the sample) and **IN KEY / FREE** (only the scale's notes, or all twelve). It reads **KEY LOCK** while the project's lock is on; tapping it then switches the lock off.
- **Hold a step** (on the grid, the piano roll or the lane strip) to open its details, < > to move to the next one, **DONE** to close. They are **RATCHET** (×1 to ×4), **CONDITION** (play on one pass out of 2, 3 or 4, or only with FILL held in LIVE), **NUDGE** (early or late), **CHANCE** and **VELOCITY**. A synth's step can also keep its own CUTOFF, RESO, ENV AMT and DECAY; double-tap one to let it go.
- **Row tools,** beside the beat, for the selected row: **EVEN − / +** spreads that many hits as evenly as they go over each bar (3 gives the tresillo, 4 four on the floor, 8 straight eighths); **< >** slide it a step; **CLR ROW** clears it; the last key shows the other eight sounds.
- **The lane strip,** under the pattern and lined up with it: **VEL**, **PROB** or **GATE** for each step of the selected row (or the piano roll's notes). Drag up and down on a step to set it.
- **The bottom row:** **ERASE** (hold it while it plays), **DICE** (it says what it rolls: BEAT, PAD 1, NOTES) with its **UNDO**, **MUTATE** (a small change), **CLEAR**, **DENSITY** (how busy a roll is) and **CHANCE** (rolls some steps that only play sometimes). On a piano roll also **1 / 2 / 3 OCT**, how far a roll reaches, and **FIX SCALE**, which moves wrong notes into the key.

### EDIT: change a whole pattern

**EDIT** opens under the pattern, so you see and hear each change. Pick what, press a key; the bottom row says what it's **ON**: the selected sound, the track, or **ALL TRACKS**. Every press is one undo step (SELECT + B), even across eight tracks.

| | |
|---|---|
| **BAR** | COPY the bar on screen, PASTE it over another, FILL ALL bars with it, CLEAR it |
| **PATTERN** | COPY it to another track or pattern, PASTE, DOUBLE it (twice as long, played twice), CLEAR |
| **MOVE** | everything a step or a beat earlier or later, wrapping round |
| **PITCH** | a note or an octave down or up; in key while the scale is locked. Drums and pads stay put |
| **TIMING** | QUANTISE onto the grid, HALF WAY there, or HUMANISE timing and velocity |

Pads paste onto pads and notes onto notes. Copied with ALL TRACKS, each track pastes back to its own.

### The STEP deck

The **STEP** deck works like a hardware step sequencer, for the track you're on: 16 keys on top, the 16 steps of a bar under them. On a synth the keys are notes in your key, with **OCT− / OCT+**; on a drum or sampler track they're its 16 sounds, and the steps belong to the one you last pressed. With STEPS on the top screen you see the whole pattern there while you put notes into it here. With any other screen on top, the deck has its own DICE, UNDO and bar strip.

- **Play a key, then tap an empty step:** that note goes in. Whatever you last played is remembered, chords included.
- **Hold keys, then press a step:** those notes go in. **Hold a step, then press keys:** each key adds that note, or takes it off if it's already there. While you hold a step, its notes light up on the keys (and you hear them when stopped).
- **Hold a step and press a later one:** the note lasts until that step. Press the later step again and the note ties over into the next one.
- **Tap a lit step** to clear it. **Hold a lit step** to open its details on the top screen (ratchet, condition, chance…). Let go and it's copied; then tap an empty step to paste. Playing a key, or **DROP COPY**, forgets the copy.
- **STEP REC** (synths): play keys and they fill the steps one after another, with a chord on a single step. Use **‹ ›** to move without writing; going back lets you hear what's there.

**Metronome:** **CLK** on STEPS (or Y) turns it on. Only you hear it: it's never recorded or exported. **⚙ → AUDIO** sets its sound (CLICK, WOOD, COWBELL, HAT), level and beat-1 accent, a **count-in** of 1 or 2 bars before recording (press ● REC while stopped; a big countdown shows the beats left), and whether it clicks only while recording.

### Automation: moves that repeat

Turn **REC** on, press **PLAY** and move something: a synth knob, a drum knob, a mixer fader or pan, the master fader, a pad's pitch, or an effect on the FX deck. The move is recorded and repeats with the pattern. Grab the control again while it plays to take over.

- The strip under the knobs on SYNTH → PLAY, and under the pattern on DRUMS, shows that track's moves as lines. **CLEAR** (press twice) wipes them.
- **STEPS → AUTO** lists every move of the pattern you're on. **✕** removes one, **CLEAR ALL** all of them.

### Groove

Each drum track has its own feel, on the DRUMS screen: STRAIGHT, MPC 60, GRIT, DRUNK, LAZY, BOOM BAP, TRAP or HOUSE, with **FEEL** for how much of it. **SWING** is for the whole song: 50 – 75 %, on 1/8 or 1/16.

## 8. Patterns, songs and the key

![SONG](img/song.jpg)

**SONG** (on the rail, after STEPS) is where loops become a track. It holds one idea in three places: the **pads** are your loops, the **strip** across the top is the order they play in, and **LIVE** is you playing them by hand (the next chapter).

- **The pads are your 16 patterns.** The lit one is the pattern you're on: SYNTH, DRUMS and STEPS edit it. A coloured dot for each track that has notes, a pink ring on the ones the song uses. Tap another to switch. While it plays, the change waits for its line and the pad counts the beats down; tap it again to call it off. The playing pad fills as it goes round.
- **The strip is your song.** Each part is a key as wide as it plays, filling while it does. A long song scrolls sideways.

To make a song:

1. Make a beat in pattern 1 (SYNTH, DRUMS or STEPS).
2. **DUPLICATE** it: you're on the copy straight away (while it plays, when the pattern comes round; a song that's playing isn't left for it). Change it: a chorus, a break, a drop. **CLEAR** empties the pattern you're on.
3. Tap a pattern, then the **+** key at the end of the strip. It goes after the part you've picked, or at the end.
4. **PLAY SONG.**

Tap a part to change it beside the pads: **- / +** for how many times it plays (up to 16), **EARLIER / LATER** to move it, **PLAY FROM HERE**, **EDIT** to work on its pattern (that changes every part using it), **REMOVE**. A part from a LIVE take can be a stretch of a pattern (4 BARS) and can leave tracks out: they show as hollow dots, and **ALL IN** brings them back.

In the header:

- **LIVE** takes both screens for a performance.
- **PLAY KEY** sets what PLAY starts: the **SONG**, or the **PATTERN** you're on. Launching a pattern by hand leaves the song.
- **CHANGES** sets when a pattern you tap takes over: **NOW** and **BEAT** come in where the bar already is, **BAR** from the top on the next bar line, **END** when the playing one has gone round. It's the same setting as PATTERNS in LIVE.
- **SONG END** sets whether the song starts again (LOOP) or stops.
- **REC JAM** writes down what you play (see *Live takes and variations*). When you stop, **ADD JAM** appears at the end of the strip.

Recording, automation and the playheads all count from the start of the current pattern, so each pattern loops on its own beat 1. **Each pattern has its own automation:** moves you record go into the pattern you're on and change with it, like the notes. DUPLICATE copies them too.

**KEY LOCK** holds the whole project in one key. Tap **KEY** in the top bar for the key sheet. Pick the root and the scale (MAJOR, MINOR, DORIAN, MIXO or PENTA), or **FOLLOW SAMPLE** to take the key of whatever you load. Then press **KEY LOCK OFF** to turn it on: it reads **KEY LOCK ON**. Locked:

- Every sampler track is key-matched to it, including samples you load later.
- Synth patterns snap into the scale as they play. The notes you wrote are kept, so turning the lock off brings them back.
- The keys stay in scale, and the key stops following whatever sample you load.
- Change the key and everything moves with it.

**Arranging with the controller (SONG):** **L1 / R1** pick a part of the song (it lights on the timeline; past either end picks none). With a part picked, **◀ ▶** move it earlier or later, **▲ ▼** change how many times it repeats, and **B** removes it. With none picked, the D-pad moves over the 16 patterns, **A** switches to one and **X** adds the pattern you're on to the song.

### EXPORT

![EXPORT](img/export.jpg)

**EXPORT** (in the SONG header) bounces your track to audio files, faster than real time. The speakers stay quiet while it works.

- **WHAT:** the **SONG** (all of it, or **FROM** / **TO** a stretch of parts), or the current **PATTERN** × loops.
- **FILE:** **WAV** or **FLAC**, **24-bit** or **16-bit** (dithered), **48 kHz** or **44.1**.
- **STEMS ON** writes a file per track as well as the mix. Only tracks you can hear and that have notes get a stem.
- **FX ON MIX** (the default): each stem is its track after the fader, pan and DUCK, before the master FX. Line them up in a DAW and they add up to the dry mix, so you can mix and add effects there. The mix file has the FX.
- **FX ON STEMS**: each stem is rendered on its own with the master FX on it, echo and reverb tails included. This takes one pass per track.
- **TAIL ↘** keeps going after the last note until the echoes and reverb have died away. **TAIL CUT** stops exactly at the end, for loops that line up.
- **+ MIDI** saves a .mid of the same stretch next to the audio.

The summary line under the options says how long the bounce is, what files it makes and about how much space they take ("~48 MB": exact for WAV; FLAC is an estimate, since it depends on the music).

Press **EXPORT**. A bar shows the progress on both screens; **CANCEL** (or **B**) stops it and keeps nothing. If a sample is still loading, or being stretched, it waits for that first and says so; when nothing gets ready for a minute, it stops and tells you which track, instead of leaving it out. Leave the app and the export pauses until you're back. The files land in **Music/Clamshell Beats/Exports/<project>/**, named after the project ("Beat 3 - song.flac", "Beat 3 - song - 02 SYNTH.flac"). **SHARE** sends them to any app that takes audio. What you hear is what you get: the bounce plays the same song parts, automation and DUCK as playing it live, sample for sample.

## LIVE: playing the song by hand

LIVE is for a set, a video or just seeing where a beat goes. It takes both screens: the top one becomes a stage display you can read across a room, the bottom one becomes your controls. **Nothing in it changes a pattern**, REC is off, and STOP has to be held, so you can't end or spoil anything by accident.

**In:** hold **SONG** on the top screen or **FX** on the bottom one, from anywhere. Or tap LIVE on SONG (or SONG again when you're on it), or press **SELECT + R3**. **Out:** the arrow at the top left, BACK, or SELECT + R3. The music never stops, and everything is as you left it. The buttons switch to playing LIVE (SELECT + A still brings the NAV cursor).

### Two rules for everything

- **It lands on a line.** **PATTERNS** and **TRACKS** at the top say which: NOW, the next BEAT, the next BAR, or (patterns) the END of the one playing. What's waiting blinks and counts down. Press as many tracks as you like before the line: they all move together.
- **A tap stays, a hold goes back.** Tap a pattern or a track and it stays changed. Keep holding after it has changed, and letting go puts it back: a mute just for a bar, a break just for a moment. A pattern you go back to is where it would have been by now, as if it had never stopped. Let go before the change lands and it counts as a tap.

### The pads and the tracks

The 16 patterns are the big field, the 8 tracks are under it. An empty pattern can't be launched (that would be silence). Tap the playing pattern, or the waiting one, to call a change off. Notes still ringing when a pattern changes ring out.

A track key shows its level in its colour, and goes dark with MUTE when it's out. **SOLO** turns the track keys into solos while it's lit. **ALL IN** brings every track back.

### The moves

- **DROP** (hold): everything is cut, now. **Let go and it slams back in on the next one**, with the first kick untouched. Letting go a hair late still counts. SETUP picks tracks that play through it: a vocal, a riser, a hat.
- **BUILD** (tap): over 1, 2, 4 or 8 bars the low end leaves, the mix starts to roll in 1/4s, then 1/8s, 1/16s and 1/32s, and noise rises, and then all of it is gone on the drop. Anything you press meanwhile, a pattern or a mute, **waits for that drop**. Tap BUILD again to call it off. SETUP switches the parts: FILTER, ROLL, RISE, and HIT (a thump and a crash on the drop).
- **FILL** (hold): steps set to **FILL** play, and so do all the a:b and chance steps. A drum track without FILL steps doubles its hits and rolls the snare through beat 4. To write your own, set a step's CONDITION to FILL (only while it's held) or NO FILL (only while it isn't).
- **ROLL** (hold): the whole mix repeats its last 1/4, 1/8, 1/16 or 1/32, always on the grid however late you press.

**FX** and **SCRATCH** open in place of the pads, and the same key brings the pads back.

On the **SCRATCH** page, **DROP** and **BUILD** stay with you, beside the record (under it where the screen is narrow), and do exactly what they do on the pads page: cut everything with one hand and scratch into the one with the other. The track on the record is cut too, unless SETUP lets it play through DROP.

**REC JAM** from the buttons: tap **SELECT**. The stage shows REC and how long it has run. To keep the set, tap SELECT, and again within two and a half seconds when it asks, so a stray tap can't end the recording. Holding SELECT, or using it with another button, never records.

### Mixes A to D, and CLEAN

**Hold a letter** to store the mix you hear: levels, pans, mutes, solos and latched effects. (On an empty letter, a tap stores too.) **Tap it** and it comes back: on the line (JUMP), or gliding there over 1 to 8 bars, set in SETUP. They're saved with the project.

**CLEAN** is for when it's all gone wrong. Effects, BUILD, ROLL and DROP let go, and the mix you came into LIVE with returns on the next bar. Press it again to have it now.

### The stage display

The playing pattern is the big number on the left. When a change is coming, the big number on the right is the beats left and the next pattern stands between them. Under that: where you are in the pattern (or how far a BUILD has climbed), what's thrown at the mix, and every track with its level. While the mix is dropped out, a ring of dots closes in and reaches the middle exactly on the one. (With Android's *Remove animations* on, only the count shows.)

**While you scratch**, the record is on the stage too, between the two numbers: its waveform with the white needle, and under it your scratch written as notation. The line below says what's on it. The numbers, the count, the REC clock and the levels stay where they are (the numbers a size smaller where the screen is narrow); the next pattern's number stands beside the count. The deck's **VIEW** key takes the record off the stage and puts it back. (With *Remove animations* on, it changes six times a second instead of rolling.)

### LIVE on the buttons

| | |
|---|---|
| D-pad · A | choose a pad or track · launch or mute (hold = while you hold) |
| L1 | jump between patterns and tracks |
| R1 hold | DROP |
| Y · X hold | BUILD · FILL |
| L2 | BUILD by hand: pull it in as far as you like, let go and it drops on the next beat |
| R2 | ROLL, shorter the further you pull |
| left stick | filter: ◀ low-pass, ▶ high-pass, up for bite; it springs back |
| right stick | ▲ echo (sideways picks its time), ▼ reverb |
| L3 · R3 | SCRATCH · ALL IN |
| SELECT, tapped | REC JAM · while it records: tap twice to keep the set |
| START | play · hold to stop |
| B · BACK | back to the pads, then out |
| SELECT + | R3 leave · B CLEAN · ◀ ▶ pads / FX / SCRATCH / SETUP · ▲ ▼ when patterns change · L2 R2 tempo · X tap tempo · Y metronome |

**On the SCRATCH page** the buttons do the same, except where the record needs them:

| | |
|---|---|
| right stick | circle it to turn the record |
| R2 | the fader: past half way flips it |
| L3 · B | back to the pads |
| R3 | nothing (it's easily clicked while you scratch) |
| R1 hold · Y · X hold · L2 · left stick | DROP · BUILD · FILL · BUILD by hand · filter, as before |
| D-pad · L1 · A | choose and launch or mute, as before: the status line says what you're on |

## 9. Mixer and FX

**With five tracks or more** (or on a narrow screen) the mixer changes shape: the selected channel gets a panel across the top, and the strips keep the name, **M**, **S**, level, pan and fader. MASTER is always on the right.

- **The panel** has the channel's name (tap it to open the track), its sound, its **EQ** curve, **LEVEL**, **PAN**, **FX** (which effects play on this track alone; tap to choose them) and **DUCK** (tap to dip this track under the key). **MORE** opens the track's menu (below). **+** adds a track while a slot is free. On MASTER the panel shows the live loudness, the **BUS** curve, **RESAMPLE** and **SAVE MIDI**.
- **Tap a fader** to bring its channel up in the panel, tap a name to open the track, hold a name for the menu.
- **The three dots** on a strip light when its EQ, FX or DUCK is in use; the last brightens as the duck pulls.
- **Swipe across the M or S keys** to mute or solo several tracks at once. They flip as you touch them.
- **Double-tap** a fader for 0 dB, or a pan for the centre.

**The track menu** (**MORE**, **CHANNEL**, or ⋯ on the strip) has **OPEN**, **EQ**, **FX** (which effects play on this track alone), **INSTRUMENT**, **DUCK THIS TRACK**, **OPEN DUCK PAGE**, **RESAMPLE**, **CLEAR PATTERN** and **REMOVE TRACK**.

**Rename a track:** open its menu and tap the name at the top: type up to 12 characters (KICK, BASS, CHOPS). The channel takes the name, it's saved with the project, and stems from EXPORT use it in their file names. Clear it to go back to the instrument's name.

**Remove a track:** **REMOVE TRACK** at the bottom of its menu, then **SURE?**. Its sound goes, and its notes in every pattern; UNDO can't bring them back. The last track of a kind can't be removed.

![The mixer](img/mixer.jpg)

**With up to four tracks** each strip has everything on it. The header has **CHANNEL** (the selected track's menu, FX included), **+ TRACK** (opens the instrument picker; it's there while a track slot is free), **RESAMPLE** and **SAVE MIDI**. With MASTER picked, CHANNEL reads **BUS**. From the top down, each strip has:

- **Name** (tap to open the track) and **⋯** (the track menu; on a narrow strip, hold the name instead).
- **Who and what:** the track's character (tap it to change the instrument) and what's on the track: the synth preset (and ANALOG for Cool Cat or FM for Pollo), the drum kit, or the sample with its number of chops, then how many notes or hits its pattern holds and how long it is. 
- **Routing**, only when there is some: punch-in effects sent to just this track (FX ECHO), DUCK KEY when this track drives the duck, DUCKED 40% when the duck pulls it down, and MIDI CH 3 when it plays outboard gear. MASTER shows which bus stages are on (EQ · GLUE · LIMIT) and the **whole mix live**: short-term loudness in LUFS, the true peak (PK) and, while GLUE or LIMIT works, how far it's pulling the mix down (GR).
- **EQ**: a little picture of the track's EQ curve (a flat line until you touch it). Tap it for the EQ page.
- **Pan** above the fader. It only follows sideways drags, so a fader move can't pan by accident. It moves relative to where you touch, and a double-tap re-centres it. The readout says C, L40 or R25.
- **Fader** on its own, with the dB readout above it (and the pan's beside it). Grab it anywhere: it moves relative to your finger and never jumps to it. The scale marks +6, 0, −6, −12, −24, −48 and −∞; a double-tap returns to 0 dB.
- **LED meters** (left and right) with peak hold, and a **clip light** that stays on for a moment after an overload.
- **M / S** for mute and solo. On a track that DUCK turns down, a thin bar shows how far it's ducked right now.

**SAVE MIDI** writes the pattern you're on, every track, four times round, as one .mid file in Downloads. Drag it into your DAW. For the whole song as MIDI, use EXPORT.

### EQ (per track)

Every track has its own EQ for getting a mix to sit: tap the curve on its strip. The page shows the EQ curve over 20 Hz – 20 kHz on top of a live analyzer of the track, drawn in dots: grey is the track before the EQ, colour is after it, so you can see what you're cutting. Up to **eight bands**, each a numbered handle in its own colour.

**On the curve**

- **Add a band:** double-tap an empty spot, or just drag from one (the new band comes with your finger). On the far left it's a low cut, on the far right a high cut, anywhere else a bell. **+ BAND** adds one in the widest gap.
- **Move a band:** drag it. Sideways is frequency; up and down is its boost or cut (up to ±30 dB). On a band with no gain (cuts, notch, band pass), up and down sets its Q instead.
- **Width:** pinch with two fingers (spread = wider).
- **Hear one band on its own:** hold it still for half a second (SOLO, until you let go). A bell or notch plays its band, a shelf the side it works on, a cut what it's taking away.
- **Double-tap a band** to set its gain back to 0.

**The picked band** (tap its handle or its chip in the row under the curve)

- **Shape:** BELL, LOW SHELF, HIGH SHELF, LOW CUT, HIGH CUT, NOTCH, BAND PASS, TILT (each button shows the shape). A tilt pivots around its frequency: lows go one way, highs the other.
- **FREQ, GAIN, Q** exactly (drag, or the D-pad). On a cut, Q is **RESO**: above 0.71 it adds a bump at the corner. **dB/OCT** steps a cut's slope: 6, 12, 18, 24, 36 or 48.
- **DYN** makes the band dynamic: it only moves when that part of the sound gets loud. A negative DYN (say −6) with **THRESH** around −30 tames a harsh or boomy spot only when it flares up; a positive one lifts a part only while it plays. The handle grows a bar showing the range, a marker shows where it is right now, and the curve moves with it (the still curve stays faint behind).
- **ON / BYPASS** takes just this band out; **SOLO** latches the audition; **✕** removes the band.

**Around it:** **PRE + POST / POST / OFF** picks what the analyzer shows; **±6 / 12 / 18 / 30 dB** zooms the view; **OUT** is the EQ's output level. **START** sets the whole EQ to a starting point you then adjust (CLEAN, ROOM, KICK, BASS, HATS, WARM, AIR, LO-FI, FLAT, and two dynamic ones: DEHARSH and UN-BOOM). **EQ ON** / **BYPASSED** compares with the dry sound. Every change glides or crossfades, so nothing clicks, even switching a shape while it plays. **‹ ›** steps through the tracks so you can do the whole mix from this page. UNDO (SELECT + B) takes back EQ moves too, one drag at a time. Projects from before the band EQ open with their old settings as bands.

The EQ comes before the fader, pan and DUCK, like an insert, and it's in your exports and stems. A track that DUCK listens to as its KEY is heard post-EQ: a high-passed kick ducks the others without its sub.

### The FX deck

The **FX** deck has twelve punch-in effects. Hold a tile to engage it, and move your finger for its X / Y.

- **LATCH:** press it, then tap effects to switch them on and off, hands free. Press LATCH again to go back to holding.
- **XY** (with an effect latched) turns the deck into one big pad that moves every latched effect together. Tap an effect's name there to let it go.
- **ALL DRY** kills every effect. **TILT**, **TO** and **SCRATCH** are below.
- TONE: filter + drive, isolator, lo-fi. TIME: looper, scatter, slicer. SPACE: tape echo, reverb, resonator. MEDIA: vinyl, cassette, tape stop.

**The little machines.** Each tile shows what its effect does. Off, it waits, dim and still; on, it moves in tempo, and your X and Y work the machine the way they work the sound:

- **FILTER**, a submarine: it dives for low-pass and takes off for high-pass. Resonance is the sonar; DRIVE lights the engine room.
- **ISOLATOR**, three jellies (low, mid, high): the band you cut gets the press.
- **LO-FI**, a passport photo: a lower rate is bigger blocks, fewer bits is fewer shades.
- **LOOPER**, a toy train: one lap is one loop. In reverse it backs up.
- **SCATTER**, a frog on lily pads, one pad per slice of the bar: he shows you how often slices get moved (his exact slices are his own).
- **SLICER**, a salami under a guillotine: what comes out is the gate pattern.
- **ECHO**, a ball on a staircase: one bounce per repeat, as high as the repeat is loud. Past 100% feedback it never settles.
- **REVERB**, one clap in a room: SIZE builds the room, TONE its walls, and the clap runs round it for the real decay time.
- **RESONATOR**, a bird on a tuning fork: a longer fork is a lower note, and it shakes for as long as the note rings.
- **VINYL**, a skater on a warped record: WOW is the warp, DUST trips her.
- **CASSETTE**, a tape with a face: it gets old, and it shouts.
- **TAPE STOP**, a runner on a treadmill: pull the plug and he slows with the tape; SPIN throws him off the back.

On the **XY** surface the latched effects' machines play large behind the markers. With Android's **Remove animations** on, they hold a still pose that follows X and Y.

**Playing the XY.** The marker sits exactly under your finger: the field is the tile's middle (between the name and the readout), and the margins around it still play, pinned to the nearest edge, so the extremes are easy to hit. A finger keeps steering the tile it pressed even if it slides off it. Let go of a held tile and the effect goes dry at once; a **latched** effect (LATCH, or the **XY** surface) stays exactly where you left it. Moves reach the sound in about 5 ms, smoothed so a sweep never steps or zips.

**What the readouts mean** (all the engine's real values): FILTER shows the cutoff in Hz (OPEN in the centre), RES or DRV in % above half; ECHO and LOOPER their division, and in the top readout its length in ms at the current tempo; TAPE STOP how long the stop or spin takes; LO-FI the sample rate and bits; VINYL the wow depth in ms; REVERB the decay time and the tone's corner frequency; ISOLATOR the band it cuts (LOW, LO+MID, MID, MID+HI, HIGH) and by how many dB; SCATTER 1/16 slices or 1/8 WILD.

**TILT.** Turn it on, hold an effect and lean: lean right = X right, tip the top edge away = Y up. Whatever way you hold the device when the effect engages is zero (hold still for a moment as you press). A small lean (1.5°) does nothing, so a steady hand stays put; **SET → CONTROLS → TILT RANGE** sets how far you lean to sweep half the pad: 15°, 30° (default) or 45°. It follows the screen's rotation, so a phone works either way round. Let go and it's back to where your finger was. **Shake** the Thor twice, sharply, and it rolls the dice for the screen on top: a new sound on SYNTH, a new beat on DRUMS, a new pattern on STEPS.

**The readout** (top row, between TO and ALL DRY) shows the effect you're on: its name and both values in real units as you slide (**FILTER LP 820 · RES 40%**, **ECHO 1/8 · FB 60%**, **RESONATOR D#3 · RING 70%**), and where it plays if you sent it to one track (→ SYNTH). With nothing playing it shows the last effect you touched (or the cursor's) and what each axis does. The status line at the bottom lists every effect that's on with its values, or **ALL DRY**.

### MASTER (the master bus)

Tap **MASTER** (its name, or the **BUS** curve on its strip) for the master bus. Across the top is the signal chain, each stage showing what it's doing right now: **EQ → GLUE → the master fader → LIMIT = LOUDNESS**. Tap a stage to open it underneath. **CLEAN · GENTLE GLUE · PUNCHY · LOUD · OFF** set the whole bus and leave the EQ's bands alone (**OFF** switches the EQ off too); everything stays adjustable and UNDO takes moves back.

- **EQ:** the same EQ as the tracks (bands, analyzer, dynamics), for the whole mix. A low cut around 25–30 Hz clears rumble; a gentle high shelf adds air.
- **GLUE:** a bus compressor that pulls the mix together.
  - **2:1 / 4:1 / 10:1** sets the ratio. THRESHOLD, ATTACK and RELEASE work as usual; **AUTO** release lets go faster after a single hit than after a long loud stretch, so it doesn't pump.
  - **MAKEUP** brings the level back up, and **MIX** blends in the uncompressed mix (parallel compression).
  - **SIDECHAIN HP** stops the kick's sub from driving it.
  - The graph shows the curve, and the meter shows the gain reduction as it happens. A couple of dB on the loud hits is the classic glue.
- **LIMIT:** a brickwall after the master fader. Nothing gets past the **CEILING** (−0.3 dB by default), so a hot mix is caught instead of clipping. **INPUT (PUSH)** drives the mix into it for loudness; RELEASE sets how fast it lets go. It looks 1.5 ms ahead to catch every peak, and adds no delay when it's off. It's on in every new project (and in older ones when you open them), and it's transparent until the mix would clip.
- **LOUDNESS:** short-term, momentary and integrated LUFS and the peak, against a **TARGET**: −14 (STREAMING), −11 (LOUD) or −9 (CLUB). It tells you how far off you are and what to turn. **RESET INTEGRATED** starts the long measurement again.

The master bus is in your exports. Stems are taken before it, so they still sum to the dry mix.

### The mixer in dots

In the mixer, faders, meters and pan are dots. The fader is a bar of three dots, lit in the track's colour on the channel you've picked. The meters light white, turn yellow from −6 dB and red from −1 dB, keep a peak dot per side, and light their top dot red after a clip. Falling levels fade out like an old screen.

### Instrument characters

Every instrument is a dot-matrix character. With **PETS** picked in SET → LOOK → SCENES, and up to four tracks, a mixer strip shows its track's character at the top (with SCENES picked, synths and drums show their little machine there):

- **The rat** plays the SAMPLER. It nods on every beat; its whiskers twitch on the off-beat.
- **Cool Cat** plays the analog synth (a synth track in ANALOG mode: two morphing oscillators through a filter). It sways over two beats, and a glint runs across its shades each bar.
- **Big Dawg** plays the DRUMS. It drops on the kick and flicks a stick on the snare.
- **Pollo Asada** plays the FM synth (a synth track in FM mode). He bobs on the beat and pecks on the off-beat. On the SYNTH page he gets his own big stage, in colour.
- **Velvet Capy** plays the keys synth (a synth track on the KEYS engine). A capybara in a beret: he leans into the swung off-beat and nods on 2 and 4. On the SYNTH page he gets his own big stage, behind his keys.
- **The goat** holds the MASTER (the G.O.A.T.). He head-bangs on every beat, and his eyes go red when the mix clips.
- **BLIP** sits on empty tracks.

A character only moves while its own track is sounding, and breathes (with the odd blink) when it isn't. It wears what its track is playing: Cool Cat gets headphones for a bass sound, a halo for a pad, a third eye for something weird; Big Dawg's cap carries a badge for each kit; the rat holds a mic for a mic take and loop arrows for a resample. Its eyes show the track's state: closed when muted, bright white when soloed, red when it clips.

**Tap a character** (or its machine) for the **instrument picker**: pick the rat, Cool Cat, Pollo Asada, Velvet Capy or Big Dawg, and one of its starting points (a sound family, a kit, or where the sample comes from), then **use**. Switching between the sampler and the drums keeps the pattern (both play 16 pads); to or from the synth, you choose **keep notes** or **clear**. UNDO takes the switch back. The last track of a kind can't change instrument (the editors need one): add another first. **+ TRACK** opens the same picker.

In the instrument picker, **▶ HEAR** plays the starting point you've picked before you commit: a chord and a little run for a synth sound, a bar of beat for a kit. It plays on this track if it's already that kind, otherwise on the first unmuted track that is. Then the track's own sound comes straight back, with no undo step and nothing changed. The sample sources (library, mic, resample) have nothing to hear in advance.

### FX on one track

Every effect plays on the whole mix unless you move it. Hold **TO** (top of the FX deck, next to SCRATCH) and tap an effect: each tap moves it to the next track (ALL → SAMPLER → SYNTH → DRUMS → … → ALL). The tile says where it plays (→ DRUMS, in the track's colour). On the controller, **R3** (click the right stick) does the same for the effect under the cursor. Then play it as usual: punch, latch, XY, tilt. A routed effect sits on the track's channel after its EQ and before its fader; an engaged effect moves with it, and an echo or reverb tail rings out where it was.

### SCRATCH (FX deck)

Tap **SCRATCH** on the FX deck and the bottom screen becomes a turntable; the top screen shows the record: the last 4 s of the track as a waveform, the beat grid, and a white needle where the record is while it's what you hear. Pick what's on the record along the top: a track (SAMPLER, SYNTH, DRUMS, or any you added), or one of the built-in scratch sounds, **AHH** (a sung "aaah") and **STAB** (a brass stab), which play through the chosen track's channel.

- **Touch the record**: it stops under your finger. With **CUE BEAT** (the default) it lands on the last beat, so your first push plays a hit; tap it for **CUE NOW**, which lands right where the track is.
- **Turn it**: the record follows your hand exactly, clockwise forwards, anticlockwise back. One turn is 2.4 s of audio. Every touch sample your screen takes goes to the engine with its own time, so the pitch glides smoothly even on slow drags and through every change of direction, with no stepping or clicks. The sound swells with the record's speed, like a cartridge: slow drags are soft, fast cuts jump out.
- **Let go**: the record keeps your speed and the motor's torque pulls it back to 33⅓ (flick it backwards for a spinback: the motor fights it, slows it, and spins it forwards again), then it slips back on the beat. Grab it while it's still spinning and it catches under your finger, like vinyl on a slipmat.
- **STOP / START** (next to CUT) is the turntable's start/stop button: **STOP** cuts the motor and the record winds down to a standstill (the classic brake); **START** spins it back up to speed and it slips back to the track.
- **TORQ HI / MID / LO** sets how hard the motor pulls, like the start/brake settings on a DJ turntable: **HI** reaches 33⅓ in 0.2 s and stops in 0.3 s (a scratch deck), **MID** (the default) 0.45 s and 0.8 s, **LO** 1.2 s and 2 s (lazy spin-ups, long power-downs).
- **The crossfader** along the bottom: drag it (or tap where you want it). The record sounds with it at the open end (marked in the track's colour). Tap the curve key to step through **SMOOTH** (fades across), **DIP** (full to halfway, then fades), **SHARP** (a hard cut with a 4 % cut-in, the default) and **HAIR** (a razor cut 1 % from the closed end, for the fastest transforms and crabs). Every cut opens and closes in under a millisecond, never with a click, and lands exactly when your finger crossed the cut-in, in time with the record. **REV** swaps its ends (the hamster switch).
- **CUT** (hold) flips the fader while you hold it: with the fader open it cuts, pulled closed it opens (then it reads **OPEN**). That's your fader hand for chirps, transforms and flares.
- **AUTO 8 / 16 / 32** chops the fader in time for you.
- **HOLD BAR** keeps the last whole bar on the record while the track plays on, so you can scratch the same phrase again and again.

On the controller (PLAY mode): **circle the right stick** to turn the record (one circle is one turn; let go and it spins back up), and pull **R2** as the fader hand (past half flips the fader, like CUT).

With **HAPTICS** on (SET → CONTROLS), you feel a light notch under your finger every eighth of a turn and a heavier one each time the record passes the point where you touched it (the cue), so you can find your sound without looking.

The top screen also shows your scratch as **notation**, the way turntablists write it down: up is forwards on the record, across is time; a solid line where you heard it, faint dots where the fader cut it.

The screen keys still work while you scratch: they show that screen on top and the deck keeps scratching; **VIEW** puts the record back on top. In LIVE, VIEW shows it on the stage or takes it off.

The record holds the last ~10 s of the track (a record left stopped longer than that fades out), recorded while SCRATCH is open. The strobe dots on the platter's rim stand still at 33⅓ and drift when the speed is off. **‹ FX** goes back to the effects.

### DUCK (sidechain)

![DUCK: the rat, caught as far as the mix ducks](img/duck.jpg)

**DUCK** (on the rail, after MIXER) makes tracks dip every time a **KEY** hits, then swell back up in time. That's the boom-bap pump: the chop breathes with the kick while the drums stay punchy. It's one sidechain compressor for the whole mix.

- **KEY** is what makes it duck: a track, or **BEAT** (a ghost kick on every quarter note, no drum needed). With a drum track you pick one voice (**KICK ▸**: tap to step through the kit's first eight sounds, then ALL DRUMS), so only the kick pumps the mix and the snare doesn't.
- **DIPS** are the tracks that get ducked: tap as many as you like. Drums usually stay dry. A track can't duck itself. With two or more synth tracks, **ALL SYNTHS** dips every one of them at once (tap again for none). A track you add or switch to an instrument that already dips joins DIPS by itself, and the app says so, so a second synth pumps like the first.
- **The six knobs** (kid name = the real control):

| Knob | Real control | Range | What you hear |
|---|---|---|---|
| WEIGHT | threshold | −60 … 0 dB | how hard the key must hit before anything ducks (lower = ducks more often) |
| SQUASH | ratio | 1:1 … ∞:1 | how far it pushes the targets down: a nudge at 2:1, a slam at ∞ |
| SNAP | attack | 0.1 … 50 ms | how fast it grabs. Fast lets the kick's click through clean |
| BOUNCE | release | 20 … 1000 ms | how fast the targets swell back. This is the swing of the pump |
| PUMP | mix | 0 … 100 % | how much of the ducking you hear |
| LOUD | makeup | 0 … +12 dB | turns the ducked tracks back up so the mix stays loud |

- **Presets** set the sound and keep your routing: **BOOM BAP POCKET** (the chop dips under every kick), **HEAVY DILLA PUMP** (deep and slow, the loop breathes), **SUBTLE GLUE** (a nudge), **LO-FI GHOST** (a soft, slow swell). **ON / OFF** keeps every setting. It needs a KEY and at least one track that DIPS.
- **The rat** has his eye on the cheese in the trap. The bar comes down as far as the mix ducks and pins him; as the mix swells back, along the BOUNCE curve, he pushes it up and crawls out. The sign above him shows the dB he's ducking (red past 12).
- **The meter** beside him shows how far the targets are down right now, the last 3 seconds of it as a curve (the dips are the kicks, the climbs are BOUNCE), and the key's level against the **WEIGHT** line: cross the line and it ducks.

Older projects that used the mixer's PUMP open with those settings moved onto the DUCK page.

### VISUAL

The VISUAL screen key opens the visualizer. Pick a mode along the top.

- **LIVE** (where it opens): the song at a glance, in dots. Across the top: where you are (bar.beat), the tempo and the mix's short-term loudness (LUFS), and the bar's 16 steps with the playing one lit. Below, **TRACKS**: each track's level, left and right, in its instrument's colour, turning yellow from −6 dBFS and red from −1, with a peak dot that holds a moment; muted tracks stay dark. Beside them, **SPECTRUM**: the mix from low to high, with falling peak caps. Along the bottom, the waveform itself, leaving phosphor trails. Everything fades like an old screen.
- **BAND** shows one musician per loaded track, in track order. Each player responds to their own level. Tap their portrait to edit the track, **M** to mute or **S** to solo. **REC JAM** starts a live take. Tap **KEEP JAM** to stop and save it.
- **ANALYZER**: a measuring spectrum you can touch for readouts.
- **SPECTRA** and **ORBIT**: big glossy bars and a circular scope, for show. **GLASS** in the corner changes the frosted panels.
- On LIVE, SPECTRA and ORBIT, a tap on the picture goes to the next one.

## 10. Projects and settings

Everything saves itself: two seconds after you stop changing things, at least every 15 seconds while you don't, and when you leave the app. It never stops the music. The last project reopens at launch. Each project keeps its own copy of its samples, so it still opens after the originals are moved or deleted.

**Is it saved?** The **SET** key has a small dot while something isn't on disk yet, and none when everything is. **Red** means it can't be saved, usually because the storage is full: it keeps trying while you play, and PROJECTS says why.

### PROJECTS (SET → PROJECTS)

Every beat has a line: a picture of its first two bars (a row per track in its instrument's colour, and three for the drums: kicks, snares, the rest), its name, when you last touched it, its tempo and key.

- **Find one:** type in **FIND** (a name, a key like *c minor*, a tempo), press the order key (RECENT, NAME, TEMPO), or the star to list only starred ones.
- **Open it:** press it to select it, then press it again or **OPEN**. The project you're in is saved first. If that isn't possible, nothing closes and you choose what to do.
- **KEEP VERSION** (for the project you're in) keeps it exactly as it is now, as v1, v2, v3…, for good, while it plays on. **Holding SET** does the same from any screen.
- **VERSIONS** lists the ones you kept and automatic ones (one every few minutes you work, thinning out to one a day for the last week). **GO BACK TO THIS** makes one the project again, and keeps how it was before as a version too. **OPEN AS A NEW PROJECT** leaves the project alone.
- **COPY** makes a second project and stays where you are. **SAVE AS** goes on in the new one. **RENAME** has **ROLL A NAME** for when you don't want to type.
- **DELETE** has an **UNDO**, and a deleted project waits 30 days under *Deleted* at the foot of the list (**BRING BACK**, or **DELETE NOW**). The project you're in can't be deleted.

**NEW** starts **Blank**, or from a tempo, a kit and sounds that fit together (Boom bap, Lo-fi, Trap, House). The demo song is there too. **TEMPLATE** on any project adds it there as your own starting point.

**Back up everything.** **NEW → Back up everything** puts every project with its samples and kept versions, your templates, and your own synth sounds and kits in one file in Downloads/Clamshell Beats, and opens Android's share sheet so you can put a copy somewhere safe. **Uninstalling the app deletes your projects**, so do this first, or when you change devices. **NEW → Import a file** reads it back: it adds what isn't there and leaves the rest alone, so importing it twice does no harm. A project counts as there when it's what the backup has, even if you renamed it, or when that backup already brought it back, even if you've changed it since. If you changed a project after backing it up, the backup's comes back beside yours, once. So does one that's damaged here or has lost samples the backup has. To get a project out of the backup again, delete yours first. Whatever couldn't go in (a damaged project, a missing sample) is named when the backup is made. If the file is cut short or the device fills up, what came back stays: import it again for the rest. You can keep playing during a backup; what you change meanwhile goes in the next one. Automatic versions, deleted projects and the settings in SET aren't in it. A STEMS split comes back only if its files are still in Music on that device.

**Pass it on.** **SHARE** puts a project and its samples in one file, *name*.clamshell.zip, in Downloads/Clamshell Beats, and opens Android's share sheet. **NEW → Import a file** reads one: it joins the list without touching what you're playing. **NEW → Share my sounds** does the same for every synth sound and kit you've saved. The file is an ordinary zip, so the samples can be taken out on a computer. SHARE leaves the project's versions out.

**If something went wrong.** A save that was damaged is replaced by the newest one that wasn't, and the app says which. If a sample is missing, the project opens anyway: load the sample on that track again and its chops come back. A project saved by a newer version of the app asks you to update, and is left as it is.

### Settings

**⚙ → LOOK:** the app has one look now, everything in dots, so LOOK holds **METERS** (a strip across the top), **HINTS** (what you just touched, explained), **SCENES** (little machines, or PETS, the characters), **GLASS** (FULL / SUBTLE / OFF), **120 HZ** (smoother, uses more battery), **LAYOUT** (one screen: pages or side by side) and **SWAP SCREENS**, one row each with what it does beside its switch.

**Phones and other one-screen devices.** On a phone the app runs in landscape with two pages, each a full screen: **SHAPE** (the Thor's top screen: sample, synth, drums, steps, mixer) and **PLAY** (its bottom screen: pads, keys, drums, steps, FX). Switch with the rail at the right edge, which holds the track bar too, so your tracks are in reach on both pages. **SET → LOOK → LAYOUT** picks AUTO (pages on phones, side by side on tablets), PAGES or SPLIT.

**SPLIT on a phone** shows a screen and the deck side by side, in shorter layouts. DRUMS keeps the kit, the pattern keys and the grid; undo a kit with the top bar's UNDO. On STEPS, the **VEL** key (it names the lane: VEL, PROB or GATE) swaps the row of dice for the lane strip and back. MIXER always has one channel panel over slim strips. The deck's status line shows only with the NAV cursor on or a hint to give. In LIVE the deck takes the bigger half. On a small phone the sample library opens over the sample instead of beside it.

**Other dual-screen handhelds.** The app puts the session (screens, mixer) on the wider panel and the deck (pads, keys) on the squarer one, so the Thor and the Retroid Pocket Duo just work. With two screens the same shape, like a Retroid Pocket 5 or Mini with the Dual Screen Add-On, the app's own screen gets the session: if the add-on is clamped above and you'd rather play on the screen in your hands, turn on **SWAP SCREENS** (it swaps at once). On a 16:9 deck the 4×4 pads keep their shape in the middle; keys, steps and FX use the full width.

**DEFAULTS:** what a blank project starts with. Set the tempo, swing, key and click the way you like them, then **SAVE AS DEFAULT**. **CLEAR** goes back to 90 BPM, straight, C minor, following the sample's key.

**AUDIO:**
- **OUTPUT** picks where the sound goes: the speaker, headphones, a USB audio interface, HDMI or Bluetooth. Bluetooth adds delay, so play live on the others.
- **INPUT** picks what the field recorder records from.
- **METRONOME** settings are covered in section 7.

**ABLETON LINK** (top of the MIDI page) plays in time with other Link apps on the same Wi-Fi: Ableton Live, Bitwig, Logic, Koala, another Thor and many more.
- **LINK: ON** joins the session. Everyone shares one tempo (change it here or in any other app and it changes for all) and the bars line up: your bar 1 lands on theirs. The page says how many other apps are in time with you.
- **PLAY** with others in the session waits for the session's next bar line and starts on it (the page says it's waiting). Alone, PLAY starts at once and makes that bar 1 for whoever joins.
- **START/STOP SYNC** shares PLAY and STOP too: start Live and the Thor starts on the next bar, stop the Thor and Live stops.
- The Thor and the other devices need to be on the same Wi-Fi network (or the same USB / Ethernet network). A guest network that keeps devices apart won't work. Link leaves the session while the app is in the background and rejoins when you come back.
- *Ableton Link is a trademark of Ableton AG; Clamshell Beats isn't affiliated with Ableton.*

**WI-FI MIDI** (under Link) makes the app a MIDI device a Mac or PC on the same Wi-Fi can use, with no cable: notes, knobs and clock both ways.
- Turn **WI-FI MIDI: ON**. The app appears on the network as *Clamshell Beats (your device)*.
- **Mac:** open Audio MIDI Setup, choose Window → Show MIDI Studio, click the globe (Network). Pick the app under **Directory** and press **Connect**. Your DAW then sees the session as a MIDI port.
- **Windows:** install rtpMIDI (free, from Tobias Erichsen), pick the app under Directory and press **Connect**.
- If the app isn't listed, add it by the address the page shows (for example 192.168.1.20 : 5004).
- Once connected, **WI-FI MIDI** is a device under **PLAYS THE APP** and **SENDS TO** like any cable: play the app from the DAW, send tracks' notes and **CLOCK OUT** to it, or follow its clock with **SYNC IN**. Clock over Wi-Fi is timed by when the computer sent it, not when it arrived, so SYNC IN stays steady on a busy network.
- The connection stays up while the app is in the background; the app only plays what arrives while it's open. Up to 4 computers at once.

**MIDI** works with USB and Bluetooth MIDI gear, and WI-FI MIDI. A light shows incoming messages.
- **PLAYS THE APP** picks the keyboard or pad controller (ALL, one, or NONE).
  - Notes go to the track you're on (**OMNI**), or channels 1–8 go to tracks 1–8.
  - Pads and drum sounds start at C1 (36).
  - CC 74 / 71 move the synth's cutoff / resonance and CC 1 its LFO depth. CC 7 / 10 set the track's volume / pan. **CC 64** is the sustain pedal (synth notes hold until it comes up) and the **pitch wheel** bends the synth (± 2 semitones; **PITCH WHEEL ±** changes the range).
- **MIDI LEARN** puts your controller's own knobs, faders and buttons on the app's controls. Turn **LEARN** on, touch a control in the app (a synth knob, a mixer fader or pan, the master fader) or pick **PLAY / STOP / REC**, then move a knob or press a button on the controller: done. Learn as many as you like, then turn LEARN off. The list shows each mapping (tap one to remove it; **CLEAR ALL** removes the lot). Mappings belong to the controller, so they're kept with the app and work in every project; a learned CC wins over the fixed ones above.
- **SYNC IN** plays in time with outside MIDI clock (a DAW, a drum machine, a sequencer): its tempo, beat for beat (the app locks onto the clock, not just near it, even over Bluetooth's jitter), and its START, STOP and CONTINUE, including where in the song it continues from (Song Position). The tempo in the top bar moves with it. If the clock stops coming, the app keeps its own time again. SYNC IN wins over Ableton Link while both are on and the clock is running.
- **SENDS TO** picks the device the app plays.
  - **CLOCK OUT** keeps drum machines and DAWs in time.
  - Give a track a **channel** to send its notes (pattern and live) to outboard. Drums send General MIDI notes. Mute the track in the MIXER to hear only the outboard.
  - **TIMING** nudges what's sent if the outboard runs early or late.
  - **To a computer over the cable:** plug the Thor into the computer, pull down Android's notifications, tap the USB note and choose **MIDI**. **COMPUTER (USB CABLE)** then shows up here and under the inputs: send notes and CLOCK OUT to your DAW, or take its clock with SYNC IN.

**CONTROLS:** the **NAV CURSOR** on or off, **START IN NAV** (off: the app opens in PLAY), **TILT** and its range, **HAPTICS** (a short tap under your finger when you hit a pad or a key on the deck, press a button, place a step, or drag a fader through 0 dB; LIGHT, STRONG or OFF; only shown if the device can vibrate, and never for MIDI or the buttons), the **CONTROLLER MAP** kept on screen, **QUICK START** (the first launch's card again). Every on-screen button flashes the same way when pressed and, with HAPTICS on, ticks lightly under your finger. **SYSTEM:** audio status, diagnostics and logs, version, and:
- **DSP LOAD**, live: how much of the time each audio block may take the engine is using, now and at its peak. Dropouts start near 100 %. While you play, the app warns when the audio gets near its limit or drops out.
- **LOAD TEST**: renders a heavy 8-track scene (FM and VA pads in unison playing chords, a bass, three drum tracks, reverb and echo) quietly in the background and says how much of one core it took: under 35 % is plenty of headroom. Your project isn't touched.
- **DEMO BENCH**: the real-world number. Opens the demo song (your project is saved first), plays 8 bars and watches the audio engine live: the average load, the load at its busiest moments and any dropouts. Under 60 % at its busiest is comfortable.
- **DEMO SONG**: opens **Velvet Crates**, the demo, as a new project (yours is saved first). It's what the very first launch opens: a four-bar boom bap loop in C minor at 90 BPM on all eight tracks. BREAK (the demo break, chopped and muffled), DRUMS (BOOM BAP kit, with the kick ducking the bass), PERC (ghost shakers and a rim), KEYS (Velvet Capy on DUSTY RHODES: Cm9, Abmaj9, Fm9, G7b9), BASS, ORGAN, VIBES (Pollo Asada on FM) and VOX (the VOX HYPE kit: "Check it!" into bar 3, "Run it back!" into the top). It only lands in PROJECTS once you change something.

### Playing with TalkBack

- **Pads and keys:** each has its own name. Double-tap plays it for a moment. The actions menu has **Hold** / **Let go** on keys and on everything that works while it's held (ERASE, CUT, LIVE's DROP, and STOP there), and **Select** and **Mute** on the sampler's pads.
- **Knobs and faders:** they read their value; change it the way you change any slider in TalkBack. The actions have a finer step and **Reset**.
- **Step grids, the piano roll, the waveform and the FX tiles** are one control each. It says the cell you're on and what's in it. **Next**, **Previous**, **Row up** and **Row down** move, double-tap switches it. While a long pattern plays, turn **FOLLOW** off first, so the bar under you stays put.
- **Position, the master level, LIVE's stage display and VISUAL's LIVE** change too fast to read out: double-tap them to hear them.
- **Touch only for now:** turning the record in SCRATCH, zooming the waveform, dragging on the EQ curve (its keys do the same), and sending an effect to one track with TO.

## 11. Button map (PLAY mode)

| View | Buttons |
|---|---|
| SAMPLE | D-pad picks a pad · A / R1 hold plays it · left stick ◀ ▶ ±1 st, ▲ ▼ ±12 st (the pad, or all pads while SAMPLE → PITCH is open) · X play mode · Y reset pitch · L3 SAMPLE / PAD · R3 stop the sound |
| SYNTH | sticks = the four encoders · ◀ ▶ page, ▲ ▼ octave · A / R1 hold = root (or chord) · X chord mode · Y reset page · L3 next preset · R3 DICE |
| DRUMS | ◀ ▶ step, ▲ ▼ sound · A toggle step · R1 hold plays the sound · sticks = encoders · X dice beat · Y undo · L3 next kit · R3 dice kit |
| STEPS, one track | ◀ ▶ step, ▲ ▼ the lane's value · right stick ▲ ▼ row (pad or drum) · A toggle · R1 hold erases while it plays · X dice · Y undo · L3 open its sound · B back to ALL |
| STEPS, ALL | ◀ ▶ step, ▲ ▼ track · A toggle · R1 hold erases while it plays · X opens the track · Y mutes it · L3 open its sound |
| LIVE | see the LIVE chapter |
| SONG | D-pad picks a pattern · A switches to it (on the line CHANGES says) · X adds the one you're on to the song · Y ▶ plays the song / one pattern · L3 duplicate · R3 KEY LOCK · L1 / R1 pick a part of the song: then ◀ ▶ move it, ▲ ▼ repeats, B removes it |
| MIXER | ◀ ▶ channel, ▲ ▼ ±1 dB · A mute · Y solo · X open its sound · L3 its steps · left stick volume · right stick pan |
| DUCK | left stick ◀ ▶ WEIGHT, ▲ ▼ SQUASH · right stick ◀ ▶ SNAP, ▲ ▼ BOUNCE · ▲ ▼ PUMP ±5 % · ◀ ▶ preset · A plays the key · X next key · Y on / off |
| FX deck | D-pad picks an effect · A / R1 hold punches in · sticks sweep X / Y · X latch · Y ALL DRY · R3 sends the effect to the next track |
| SCRATCH | circle the right stick to turn the record · R2 is the fader hand |
| KEYS on CHORDS | A · X · Y play I · IV · V, ◀ ▲ ▶ ▼ play ii · iii · vi · vii · R1 hold adds the 7th · L3 play style · R3 bass |
| always | START play / stop · B back to where you were · SELECT + L1 / R1 track · SELECT + L3 sound or steps, hold to mute · L1 hold note repeat · L2 / R2 filter / stutter punch-in |

## 12. If something's off

- **A sample won't load:** the toast says why (format, too large, unreadable). Files over 10 minutes load their first 10.
- **No sound from a pad:** check the track's strip in the MIXER (mute / solo / level), whether the pad says MUTED, and its LEVEL and CUTOFF under PAD → SHAPE and FILTER.
- **A pad keeps playing:** ■ STOP on the sampler (or R3). To silence everything, press STOP in the top bar twice.
- **Logs for a bug report:** ⚙ → SYSTEM → **DIAGNOSTICS** → SAVE LOG or SHARE LOG, or run `thor-dev.bat` on a PC with the Thor plugged in.

*Clamshell Beats is free software (GPL-3.0-or-later). Unofficial: not affiliated with AYN or Akai Professional. MPC is a trademark of its owner, mentioned only to describe the workflow that inspired this app.*

## Updates

**SET → SYSTEM → UPDATES** keeps the app current without a PC:

1. **CHECK** asks GitHub for the newest build on your channel.
2. **GET** downloads it (about 220 MB, so use Wi-Fi) and checks it against the release's checksum.
3. **INSTALL** saves your project and hands the build to Android's installer. The first time, Android asks you to allow installs from Clamshell Beats: allow it, come back and tap INSTALL again. Then confirm, and the app closes and comes back updated, with your projects and presets.

**CHANNEL** picks what you're offered: **BETA** (tagged releases, for testers; a release build starts here) or **DEV** (every build that passes the checks: newest, least tested).

**AUTO CHECK** (on by default) looks once each time the app starts and tells you when a new build is ready. The app only goes to the internet for this, and only to GitHub.

Installed from **Google Play**? There's no UPDATES section: Play keeps the app up to date. The Play copy and a GitHub copy are signed differently, so neither installs over the other. To switch: SET → PROJECTS → NEW → **Back up everything**, uninstall, install the other one, then NEW → **Import a file**.

Android won't install an older build over a newer one: if the newest dev build comes from another branch with fewer commits, INSTALL says so, and `thor-dev.bat` on the PC can still put it on.


## Live takes and variations

- **SAMPLE → TOOLS** opens the live tools in place of the sample browser. Tap **BACK** to go back.
- Select **1, 2, 4 or 8**, then **CATCH** to save that many bars of recent stereo master output. The window ends at the tap, using the current BPM (4/4), including silence and effects but excluding the monitor click. The audio engine must have run long enough. At most 2 million frames fit, about 41 seconds at 48 kHz.
- **REC JAM** (SONG, LIVE and VISUAL → BAND) **records your whole set**: everything you hear, for as long as you play, scratches, effects, BUILDs and all, without the click. The key shows how long it has run; press it (**KEEP**) to stop. The file is a stereo 16-bit WAV in **Music/Clamshell Beats/Sets**, written as you play. If the app is closed or crashes in the middle of a set, you get it back the next time you open it, all but the last moment; if the battery dies, all but about the last ten seconds. Open the app within a week: Android deletes unfinished files after that. If a file can't be finished (a full storage, say), the app tells you and tries again when it starts. **SHARE THE SET** in LIVE's SETUP (or **SHARE SET** in SAMPLE → TOOLS) sends it to another app. An hour takes about 700 MB; it stops by itself, and keeps what it has, when the storage is nearly full (200 MB left). It goes on when you open another project. A new file starts after about three hours, or if you switch to an audio device with another sample rate. **Leaving the app ends the set:** Home, another app or a file picker in its place, or the power key stop the sound, so they end the recording too. What you played is kept; press REC JAM again for a new file. The screen doesn't turn off by itself.
- It also writes the **arrangement** down: which patterns you launched and which tracks were silent.
- After recording, **ADD JAM** on SONG's strip (or **ADD … TO SONG** in LIVE's SETUP) adds the take as song parts: which pattern, which of its bars, and which tracks were silent (mutes, solos and DROP). It's written to the bar, so changes made on NOW or BEAT round to the bar they mostly filled. **Not in the arrangement:** effects, BUILD, ROLL, FILL, scratches, levels and mixes A to D; those are only in the recording. The parts carry the mutes, so adding a take also unmutes the mixer, except for tracks that never played in it. A song holds 64 parts. Add it before starting another take or leaving the project.
- Long-press a sample to star it and pin it to the top of the library. Tap **‹** for a wider waveform and **›** to bring the library back.
- CATCH writes to **Music/Clamshell Beats/Field Recordings**. **+ CHOP LAST** adds the latest recording (a set's first 10 minutes) on a free sampler track. If it doesn't load, no track is added and you can try again. The original tracks stay intact.
- **FLIP CHOPS** remaps the sequenced pads in this sampler pattern, preserving their rhythm, velocity and repeats. Use **SEQ CHOPS** first for an empty pattern. Optionally select a pad, tap **LOCK PAD**, then flip. **SELECT + B** undoes the change. The lock applies while the tools are open.
- **Hold SET** to keep a version of the project mid-session. The music goes on. SET → PROJECTS → VERSIONS has them.
