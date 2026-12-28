#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Launch smoke test: install the debug APK on a running emulator/device, launch it, and fail if it
# doesn't stay alive: on a single screen, and with a simulated 1080x1240 second display (the Thor's
# bottom screen). Then every feature gets driven and photographed. Logs and screenshots land in ./smoke/.
# With no arguments it runs every part; name some to run only those (see the end of the file).
set -u
PKG=com.clamshellbeats.app
ACT=com.thorbox.app.MainActivity   # code package differs from the application id
APK=$(ls app/build/outputs/apk/debug/*.apk | head -1)
OUT=smoke; mkdir -p "$OUT"
fail=0

run_case() {
  local name=$1
  adb shell am force-stop $PKG
  adb logcat -c
  adb shell am start -W -n $PKG/$ACT | tee "$OUT/$name-start.txt"
  sleep 20
  adb logcat -d -v threadtime > "$OUT/$name-logcat.txt"
  adb exec-out screencap -p > "$OUT/$name.png" || true
  if adb shell pidof $PKG >/dev/null; then
    echo "::notice::[$name] app is running after 20 s"
  else
    echo "::error::[$name] app is NOT running: it crashed or closed"
    fail=1
  fi
  # Surface Java and native crashes right in the job log.
  if grep -qE "FATAL EXCEPTION|Fatal signal|AndroidRuntime: Process|Abort message" "$OUT/$name-logcat.txt"; then
    echo "::group::[$name] crash"
    grep -E -A60 "FATAL EXCEPTION|Fatal signal|\*\*\* \*\*\* \*\*\*" "$OUT/$name-logcat.txt" | head -200
    echo "::endgroup::"
    fail=1
  fi
  echo "::group::[$name] app log"
  grep -E "thorbox|Thorbox|oboe|AAudio|$PKG" "$OUT/$name-logcat.txt" | tail -80
  echo "::endgroup::"
}

# The app stopped answering (an ANR): say so, with where its main thread was. Without this a hang only shows up as
# whatever step came next ("sampler could not load ..."), and says nothing about its cause.
check_hang() {
  local name=$1
  adb logcat -d | grep -q "ANR in $PKG" || return 0
  echo "::error::[$name] the app hung (ANR)"; fail=1
  echo "::group::[$name] main thread"
  adb shell dumpsys activity lastanr | grep -A45 '"main" prio' | head -60
  adb shell dumpsys dropbox --print data_app_anr | grep -A70 '"main" prio' | head -160
  echo "::endgroup::"
}

# Visit every view and deck while playing, poke the buttons, and make sure nothing crashes.
tour() {
  local name=$1
  adb logcat -c
  adb shell am start -n $PKG/$ACT --ez nav false >/dev/null; sleep 1   # the tour presses the PLAY-mode buttons
  for v in SYNTH DRUM SEQ MIX VIZ SAMPLER; do
    adb shell am start -n $PKG/$ACT --es view $v --ez play true >/dev/null; sleep 2
    for k in BUTTON_A DPAD_RIGHT DPAD_DOWN BUTTON_A BUTTON_X BUTTON_THUMBR BUTTON_Y; do adb shell input keyevent KEYCODE_$k; done
    sleep 1; adb exec-out screencap -p > "$OUT/$name-view-$v.png" || true
    adb shell input keyevent KEYCODE_BUTTON_B        # after the shot: B goes back to the screen before
  done
  for d in DRUMS KEYS STEP FX PADS; do
    adb shell am start -n $PKG/$ACT --es deck $d >/dev/null; sleep 2
    adb exec-out screencap -p > "$OUT/$name-deck-$d.png" || true
  done
  # Fill the song: a second synth, a second drum machine, another sampler; then play everything.
  for k in SYNTH DRUMS SAMPLER SYNTH DRUMS; do adb shell am start -n $PKG/$ACT --es add $k >/dev/null; sleep 1; done
  for v in MIX SYNTH DRUM SEQ SAMPLER; do adb shell am start -n $PKG/$ACT --es view $v --ez play true >/dev/null; sleep 2
    adb exec-out screencap -p > "$OUT/$name-8tracks-$v.png" || true; done
  # NAV cursor: walk both screens with the buttons only (move, press, switch screen, flip views/decks)
  adb shell am start -n $PKG/$ACT --ez nav true >/dev/null; sleep 1
  for k in DPAD_DOWN DPAD_RIGHT DPAD_RIGHT BUTTON_R1 DPAD_DOWN DPAD_RIGHT BUTTON_L1 BUTTON_R2 DPAD_DOWN BUTTON_Y DPAD_LEFT BUTTON_L2 DPAD_UP; do
    adb shell input keyevent KEYCODE_$k; done
  adb exec-out screencap -p > "$OUT/$name-nav.png" || true
  adb shell am start -n $PKG/$ACT --ez nav false >/dev/null; sleep 1
  check_hang "$name"
  # Sampler end to end: the demo break goes through load → analysis → auto-chop → pads, then plays.
  adb shell am start -n $PKG/$ACT --es view SAMPLER --es deck PADS --ez demo true >/dev/null
  for _ in $(seq 1 30); do adb logcat -d | grep -q "loaded Demo break" && break; sleep 1; done   # the dual emulator is slow
  sleep 1; adb exec-out screencap -p > "$OUT/$name-sampler-demo.png" || true
  if ! adb shell pidof $PKG >/dev/null; then echo "::error::[$name] app died loading the demo break"; adb logcat -d -b crash | tail -60; fail=1
  elif ! adb logcat -d | grep -q "loaded Demo break"; then echo "::error::[$name] demo break never finished loading"; adb logcat -d | grep -i thorbox | tail -30; fail=1
  else echo "::notice::[$name] sampler: demo break loaded and chopped"; fi
  # VOX: a built-in kit (FLAC from the APK's assets) lands already chopped, one line per pad
  adb logcat -c; adb shell am start -n $PKG/$ACT --es view SAMPLER --es vox ADLIBS >/dev/null
  for _ in $(seq 1 30); do adb logcat -d | grep -q "loaded VOX ADLIBS" && break; sleep 1; done   # the dual emulator is slow
  if ! adb shell pidof $PKG >/dev/null; then echo "::error::[$name] app died loading VOX ADLIBS"; adb logcat -d -b crash | tail -60; fail=1
  elif ! adb logcat -d | grep -q "loaded VOX ADLIBS"; then echo "::error::[$name] VOX ADLIBS never finished loading"; adb logcat -d | grep -i -E 'thorbox|vox' | tail -30; fail=1
  elif ! adb logcat -d | grep -q "restore: kept 16 of 16 regions"; then echo "::error::[$name] VOX ADLIBS lost pads: $(adb logcat -d | grep 'restore: kept' | tail -1)"; fail=1
  else echo "::notice::[$name] sampler: VOX ADLIBS loaded, 16 of 16 pads"; fi
  # Every file type the sampler takes, through the real load path: WAV (8/16/24-bit, float), AIFF,
  # AIFF-C, and the platform-decoded ones (MP3 / FLAC / OGG / M4A) when ffmpeg is on the runner.
  gen=$(mktemp -d); python3 "$(dirname "$0")/make-test-audio.py" "$gen"
  if command -v ffmpeg >/dev/null; then
    for x in mp3 flac ogg m4a; do ffmpeg -loglevel error -f lavfi -i "sine=frequency=220:duration=2" -ac 2 "$gen/tone.$x" || true; done
    ffmpeg -loglevel error -f lavfi -i "sine=frequency=220:duration=2" -ac 1 "$gen/tone-mono.flac" || true   # mono FLAC: once came back half as long
  else echo "::warning::[$name] no ffmpeg on the runner: MP3/FLAC/OGG/M4A loads not tested"; fi
  # into the app's own private folder (run-as works on the debug build), so no storage permission is involved
  dev=/data/data/$PKG/files/cifiles; adb shell run-as $PKG mkdir -p files/cifiles
  for f in "$gen"/*; do
    b=$(basename "$f"); adb push "$f" "/data/local/tmp/$b" >/dev/null; adb shell chmod 644 "/data/local/tmp/$b"
    adb shell run-as $PKG cp "/data/local/tmp/$b" "files/cifiles/$b"
    adb logcat -c
    adb shell am start -n $PKG/$ACT --es view SAMPLER --es deck PADS --es loadfile "$dev/$b" >/dev/null
    # wait for the decode (up to 30 s: a slow CI emulator can take far longer than a phone; a fixed 4 s was flaky)
    for _ in $(seq 1 30); do adb logcat -d | grep -q "loaded $b" && break; sleep 1; done
    if adb logcat -d | grep -q "loaded $b"; then echo "::notice::[$name] sampler $(adb logcat -d | grep -o "loaded $b: [0-9]* frames @[0-9]*" | tail -1)"
      # the ffmpeg tones are 2 s at 44.1 kHz: a decoder that hands back the wrong length shows up here
      case "$b" in tone*) fr=$(adb logcat -d | grep -o "loaded $b: [0-9]*" | tail -1 | grep -o '[0-9]*$')
        if [ -n "$fr" ] && { [ "$fr" -lt 86000 ] || [ "$fr" -gt 91000 ]; }; then echo "::error::[$name] $b decoded to $fr frames, expected ~88200 (2 s): $(adb logcat -d -s ThorboxDecoder | grep -E 'track [0-9]+:|flac:' | tail -2 | sed 's/.*ThorboxDecoder: //' | tr '\n' ' ')"; fail=1; fi;; esac
    else echo "::error::[$name] sampler could not load $b"; adb logcat -d | grep -E "Thorbox|NuMediaExtractor|NdkJavaVM|can't open" | tail -15; fail=1; fi
  done
  adb exec-out screencap -p > "$OUT/$name-sampler-loaded-file.png" || true
  for t in 0 1 2 3 4 5 6; do                             # SETTINGS pages, then the meters strip + recorder sheet
    adb shell am start -n $PKG/$ACT --ei settings $t >/dev/null; sleep 2
    adb exec-out screencap -p > "$OUT/$name-settings-$t.png" || true
  done
  adb shell am start -n $PKG/$ACT --ei settings -1 --ez meters true --es view SYNTH --ez play true >/dev/null; sleep 3
  adb exec-out screencap -p > "$OUT/$name-meters.png" || true
  adb shell am start -n $PKG/$ACT --ez meters false --ez mic true >/dev/null; sleep 2
  adb exec-out screencap -p > "$OUT/$name-mic.png" || true
  adb shell am start -n $PKG/$ACT --ez mic false >/dev/null; sleep 1
  adb shell am start -n $PKG/$ACT --es deck FX --ei fx 7 >/dev/null; sleep 3      # REVERB engaged, then its tail
  adb exec-out screencap -p > "$OUT/$name-reverb.png" || true
  adb shell am start -n $PKG/$ACT --ei fx -1 >/dev/null; sleep 3
  # (one look now: the per-theme shots went with the LOOK picker)
  adb logcat -d -v threadtime > "$OUT/$name-tour-logcat.txt"
  if ! adb shell pidof $PKG >/dev/null || grep -qE "FATAL EXCEPTION|Fatal signal" "$OUT/$name-tour-logcat.txt"; then
    echo "::error::[$name] crashed during the UI tour"
    grep -E -A60 "FATAL EXCEPTION|Fatal signal" "$OUT/$name-tour-logcat.txt" | head -150
    fail=1
  else
    echo "::notice::[$name] UI tour OK (all views + decks)"
  fi
}

# SAMPLE at the current size ($2 names it): both scopes, the loop editor with INFINITE's loop held, the pitch methods, KEYS on a pad.
sampler_shots() {
  local d="$1" n="$2"
  adb shell am start -n $PKG/$ACT --es view SAMPLER --es deck PADS --es sampletab CHOP >/dev/null; sleep 2; adb exec-out screencap -p > "$d/sample-$n-chop.png"
  adb shell am start -n $PKG/$ACT --es sampletab SEQ >/dev/null; sleep 1.5; adb exec-out screencap -p > "$d/sample-$n-seq.png"
  adb shell am start -n $PKG/$ACT --es sampletab PITCH >/dev/null; sleep 1.5; adb exec-out screencap -p > "$d/sample-$n-pitch.png"
  # PITCH + TIME with a key to move and a tempo of its own, then the tempo's face (narrow screens show one at a time)
  adb shell am start -n $PKG/$ACT --ei samplekey 9 --ei pitchshift 3 --ei stretchspeed 80 --ei pitchface 0 >/dev/null; sleep 4; adb exec-out screencap -p > "$d/sample-$n-key.png"
  adb shell am start -n $PKG/$ACT --ei pitchface 1 >/dev/null; sleep 3; adb exec-out screencap -p > "$d/sample-$n-tempo.png"
  adb shell am start -n $PKG/$ACT --ez pitchmore true >/dev/null; sleep 3; adb exec-out screencap -p > "$d/sample-$n-more.png"
  adb shell am start -n $PKG/$ACT --ez pitchmore false --ez pitchreset true --ei samplekey -1 --ei pitchface 0 >/dev/null; sleep 1.5
  adb shell am start -n $PKG/$ACT --ez choosemethod true >/dev/null; sleep 4; adb exec-out screencap -p > "$d/sample-$n-methods.png"
  # the loop editor: pad 6's loop found by INFINITE, held so the playhead circles, then SHAPE's envelope over the slice
  adb shell am start -n $PKG/$ACT --ei padedit 1 --ei padsel 5 --ez infinite true >/dev/null; sleep 2
  adb shell am start -n $PKG/$ACT --ei padhold 5 >/dev/null; sleep 1; adb exec-out screencap -p > "$d/sample-$n-loop.png"
  adb shell am start -n $PKG/$ACT --ei padhold -1 --ei padedit 2 >/dev/null; sleep 1.5; adb exec-out screencap -p > "$d/sample-$n-shape.png"
  # KEYS on the pad (the deck is the right half in the split), then back to the pads
  adb shell am start -n $PKG/$ACT --ei padedit 0 --ez samplekeys true >/dev/null; sleep 1.5; adb exec-out screencap -p > "$d/sample-$n-keys.png"
  adb shell am start -n $PKG/$ACT --ez samplekeys false --es padtool COPY >/dev/null; sleep 1.5; adb exec-out screencap -p > "$d/sample-$n-copy.png"
  adb shell am start -n $PKG/$ACT --es padtool NONE --ei padedit -1 --es sampletab CHOP --ei padsel 0 >/dev/null; sleep 1
  adb logcat -d -s ClamshellSmoke | grep infinite | tail -1
}

# Clean screenshots for reviewing the UI (published to the ci-shots branch by CI): Thor-top-sized
# landscape, scratch session, demo break + a pattern on every track, playing.
# Every part starts by itself (CI runs each on its own emulator): on three tracks (base) or the 8-track demo song (base_song).
key() { adb shell input keyevent "KEYCODE_$1"; sleep 0.4; }
L() { adb shell am start -n $PKG/$ACT "$@" >/dev/null; }
fresh() {
  mkdir -p "$OUT/shots"
  adb shell wm size 1920x1080; adb shell wm density 360; adb shell settings put global animator_duration_scale 0; sleep 2
  adb shell am force-stop $PKG
  adb shell am start -W -n $PKG/$ACT --ez scratch true --es layout SPLIT >/dev/null; sleep 6   # (one display: the shots below are both screens side by side)
}
base() {
  fresh
  adb shell am start -n $PKG/$ACT --ez demo true --es view SAMPLER >/dev/null; sleep 6
  adb shell am start -n $PKG/$ACT --ez dice true --ez play true >/dev/null; sleep 3
}
base_song() { fresh; L --ez demosong true; sleep 8; }
# after a part: still alive, and the display back as it was
part_end() {
  if ! adb shell pidof $PKG >/dev/null; then echo "::error::[$1] the app died"; adb logcat -d -b crash | tail -60; fail=1; fi
  adb shell am force-stop $PKG
  adb shell settings put system font_scale 1.0; adb shell wm size reset; adb shell wm density reset; sleep 2
  echo "::notice::[$1] screenshots so far: $(ls "$OUT/shots" | wc -l)"
}

shots_sampler() {
  local d="$OUT/shots"; base
  adb exec-out screencap -p > "$d/sampler.png"
  # sampler: the waveform with a slice playing, then the PAD scope's five tabs (what PAD EDIT was)
  adb shell am start -n $PKG/$ACT --es view SAMPLER >/dev/null; sleep 2; adb exec-out screencap -p > "$d/wave.png"
  for pg in 0 1 2 3 4; do adb shell am start -n $PKG/$ACT --es view SAMPLER --ei padedit $pg >/dev/null; sleep 1.5; adb exec-out screencap -p > "$d/padedit-$pg.png"; done
  adb shell am start -n $PKG/$ACT --ei padedit -1 >/dev/null; sleep 1
  sampler_shots "$d" split
  adb shell am start -n $PKG/$ACT --ez toponly true --es libwidth NORMAL >/dev/null; sleep 1
  sampler_shots "$d" top
  adb shell am start -n $PKG/$ACT --ez toponly false >/dev/null; sleep 1
  # VOX: the ad-libs kit on the pads, a line playing; then the demo break back for the shots after this
  adb shell am start -n $PKG/$ACT --es view SAMPLER --es vox ADLIBS >/dev/null; sleep 5; adb exec-out screencap -p > "$d/vox-adlibs.png"
  adb shell am start -n $PKG/$ACT --es vox HYPE >/dev/null; sleep 5; adb exec-out screencap -p > "$d/vox-hype.png"
  adb shell am start -n $PKG/$ACT --ez demo true --es view SAMPLER >/dev/null; sleep 5
  # LIBRARY: a made-up sample pack (long names, folders) in the column, OPEN (wide: here it covers the sample side),
  # then in RECENT order; the width is put back for the shots after this
  adb shell am start -n $PKG/$ACT --es view SAMPLER --ez libdemo true --es libwidth NORMAL >/dev/null; sleep 2; adb exec-out screencap -p > "$d/library-column.png"
  adb shell am start -n $PKG/$ACT --es libwidth OPEN >/dev/null; sleep 2; adb exec-out screencap -p > "$d/library-open.png"
  adb shell am start -n $PKG/$ACT --ez librecent true >/dev/null; sleep 2; adb exec-out screencap -p > "$d/library-recent.png"
  adb shell am start -n $PKG/$ACT --ez librecent false --es libwidth NORMAL >/dev/null; sleep 1
  adb shell am start -n $PKG/$ACT --es view DRUM >/dev/null; sleep 3
  for i in 1 2 3 4 5 6; do adb exec-out screencap -p > "$d/drums-$i.png"; sleep 0.35; done
  adb shell am start -n $PKG/$ACT --es kit CRATE_DUST --ei drumpage 2 >/dev/null; sleep 3
  adb exec-out screencap -p > "$d/drums-dust.png"
  adb shell am start -n $PKG/$ACT --ei drumpage 0 >/dev/null; sleep 1
  for v in SYNTH SEQ MIX VIZ; do adb shell am start -n $PKG/$ACT --es view $v >/dev/null; sleep 3; adb exec-out screencap -p > "$d/$v.png"; done
  # the cat on the SYNTH screen: one shot per sound family (each has its own thing to knead)
  for p in WARM_PAD 808_CLASSIC ACID_LINE SQUARE_LEAD E-PIANO TRAP_BELL ROBOT; do
    adb shell am start -n $PKG/$ACT --es view SYNTH --es synth $p --ez play true >/dev/null; sleep 2; adb exec-out screencap -p > "$d/cat-$p.png"
  done
  # the Thor's top screen on its own (the deck lives on the other panel there), in every theme:
  # the synth hero (cat | waveform), the drum screen and the mixer
  for th in genesis studio bodega cyberpunk vintage pastel terminal grayscale; do
    adb shell am start -n $PKG/$ACT --ez toponly true --es theme $th --es view SYNTH --es synth WARM_PAD --ez play true >/dev/null; sleep 2.5
    adb exec-out screencap -p > "$d/top-synth-$th.png"
  done
  adb shell am start -n $PKG/$ACT --es theme pastel --es view SYNTH --es synth E-PIANO >/dev/null; sleep 2; adb exec-out screencap -p > "$d/top-synth-pastel-keys.png"
  adb shell am start -n $PKG/$ACT --es view DRUM >/dev/null; sleep 2; adb exec-out screencap -p > "$d/top-drums-pastel.png"
  # the track bar with three tracks, over STEPS (picking one keeps STEPS up); the synth muted
  adb shell am start -n $PKG/$ACT --es view SEQ --ei track 2 --ei mutetrack 1 >/dev/null; sleep 2; adb exec-out screencap -p > "$d/top-tracks-3.png"
  adb shell am start -n $PKG/$ACT --ei mutetrack 1 >/dev/null; sleep 0.5
  # SONG: patterns + a song, playing in song mode; then the key sheet with KEY LOCK on
  adb shell am start -n $PKG/$ACT --es view SONG --ez songdemo true >/dev/null; sleep 2
  adb shell am start -n $PKG/$ACT --ez play true >/dev/null; sleep 1; adb exec-out screencap -p > "$d/top-song.png"
  adb shell am start -n $PKG/$ACT --ez play false --ez keylock true --ez keysheet true >/dev/null; sleep 2; adb exec-out screencap -p > "$d/top-keysheet.png"
  adb shell am start -n $PKG/$ACT --ez keylock false --ez keysheet false >/dev/null; sleep 1
  # EXPORT: the sheet; then a real bounce of the pattern ×2 (FLAC, stems, MIDI): files on disk, the result sheet
  adb shell am start -n $PKG/$ACT --es view SONG --ez exportsheet true >/dev/null; sleep 2; adb exec-out screencap -p > "$d/top-export.png"
  adb logcat -c || true
  adb shell am start -n $PKG/$ACT --ez exportsheet false --es exportnow pattern-flac-stems-midi >/dev/null; sleep 2.5
  adb exec-out screencap -p > "$d/top-exporting.png"
  for _ in $(seq 1 90); do adb logcat -d -s Thorbox | grep -q "export:" && break; sleep 1; done
  sleep 1; adb exec-out screencap -p > "$d/top-export-done.png"
  if adb logcat -d -s Thorbox | grep -q "export: EXPORTED"; then
    echo "::notice::[export] $(adb logcat -d -s Thorbox | grep 'export: EXPORTED' | tail -1 | sed 's/.*export: //')"
    adb shell 'ls -l "/sdcard/Music/Clamshell Beats/Exports/"*' || true
    ex=$(mktemp -d); adb pull "/sdcard/Music/Clamshell Beats/Exports" "$ex" >/dev/null 2>&1 || true
    if command -v ffprobe >/dev/null; then
      find "$ex" -name '*.flac' -print0 | while IFS= read -r -d '' f; do
        ffmpeg -v error -i "$f" -f null - && echo "decodes: $(basename "$f") $(ffprobe -v error -show_entries format=duration -of csv=p=0 "$f") s" || { echo "::error::[export] export doesn't decode: $f"; touch "$ex/bad"; }
      done
      [ -e "$ex/bad" ] && fail=1
    fi
    rm -rf "$ex"
  else
    echo "::error::[export] export never finished"; adb logcat -d -s Thorbox | tail -20; fail=1
  fi
  adb shell am start -n $PKG/$ACT --ez exportsheet false >/dev/null; sleep 1
  # DUCK: off (nothing picked yet), then keyed off the kick and playing, in pastel and genesis, several frames (the rat pumps)
  adb shell am start -n $PKG/$ACT --es view DUCK >/dev/null; sleep 2; adb exec-out screencap -p > "$d/top-duck-off.png"
  adb shell am start -n $PKG/$ACT --ez duckdemo true --ez play true >/dev/null; sleep 2
  for i in 1 2 3 4; do adb exec-out screencap -p > "$d/top-duck-pastel-$i.png"; sleep 0.17; done
  adb shell am start -n $PKG/$ACT --es theme genesis --es duckpreset HEAVY_DILLA_PUMP >/dev/null; sleep 2
  for i in 1 2 3 4; do adb exec-out screencap -p > "$d/top-duck-$i.png"; sleep 0.17; done
  adb shell am start -n $PKG/$ACT --es theme pastel >/dev/null; sleep 1
  adb shell am start -n $PKG/$ACT --es view MIX >/dev/null; sleep 2; adb exec-out screencap -p > "$d/top-mix-pastel.png"
  adb shell am start -n $PKG/$ACT --ei eqdemo 1 >/dev/null; sleep 2; adb exec-out screencap -p > "$d/eq-pastel.png"
  adb shell am start -n $PKG/$ACT --es theme genesis >/dev/null; sleep 2; adb exec-out screencap -p > "$d/eq-genesis.png"
  adb shell am start -n $PKG/$ACT --ei eqdemo -1 --es view MIX >/dev/null; sleep 2; adb exec-out screencap -p > "$d/top-mix-eq.png"
  adb shell am start -n $PKG/$ACT --es theme pastel >/dev/null; sleep 1
  adb shell am start -n $PKG/$ACT --ez toponly false --es theme genesis >/dev/null; sleep 1
}

# FX, SCRATCH, the recorder, SETTINGS, NAV and the instruments with their decks
shots_play() {
  local d="$OUT/shots"; base
  adb shell am start -n $PKG/$ACT --ez play false --es synth INIT >/dev/null; sleep 1
  adb shell am start -n $PKG/$ACT --es view DRUM --es deck FX >/dev/null; sleep 4; adb exec-out screencap -p > "$d/fx.png"
  # FX SCENES: three on (FILTER, SLICER, ECHO). First with animations off, as this emulator runs (the still poses), then moving.
  for i in 1 6 8; do adb shell am start -n $PKG/$ACT --ei fx $i >/dev/null; sleep 0.4; done
  sleep 2; adb exec-out screencap -p > "$d/fx-still.png"
  adb shell settings put global animator_duration_scale 1; sleep 2; adb exec-out screencap -p > "$d/fx-on.png"
  adb shell am start -n $PKG/$ACT --ei fx -1 >/dev/null; sleep 0.5
  for i in 9 3 0; do adb shell am start -n $PKG/$ACT --ei fx $i >/dev/null; sleep 0.4; done; sleep 2; adb exec-out screencap -p > "$d/fx-on-2.png"
  adb shell am start -n $PKG/$ACT --ei fx -1 >/dev/null; sleep 0.5
  for i in 5 4 10; do adb shell am start -n $PKG/$ACT --ei fx $i >/dev/null; sleep 0.4; done; sleep 2; adb exec-out screencap -p > "$d/fx-on-3.png"
  adb shell am start -n $PKG/$ACT --ei fx -1 >/dev/null; sleep 0.5
  # one effect on the XY surface, a finger holding it: its scene fills the pad
  adb shell am start -n $PKG/$ACT --ei latch 8 >/dev/null; sleep 1; adb shell am start -n $PKG/$ACT --ez fxxy true >/dev/null; sleep 2
  adb shell input swipe 1650 560 1650 560 6000 & sleep 3; adb exec-out screencap -p > "$d/fx-xy-held.png"; wait $!
  adb shell am start -n $PKG/$ACT --ez fxxy false --ez dry true >/dev/null; sleep 1
  # SCRATCH: the turntable on the deck, the record's waveform on top
  adb shell am start -n $PKG/$ACT --es deck FX --ez turntable true >/dev/null; sleep 3; adb exec-out screencap -p > "$d/scratch.png"
  adb shell am start -n $PKG/$ACT --ez turntable false >/dev/null; sleep 0.5
  adb shell am start -n $PKG/$ACT --ei latch 8 >/dev/null; sleep 0.3
  adb shell am start -n $PKG/$ACT --ei latch 1 >/dev/null; sleep 0.3
  adb shell am start -n $PKG/$ACT --ei latch 4 --ez fxxy true >/dev/null; sleep 3; adb exec-out screencap -p > "$d/fx-xy.png"
  adb shell am start -n $PKG/$ACT --ez fxxy false --ez dry true --es deck PADS >/dev/null; sleep 1
  adb shell settings put global animator_duration_scale 0
  adb shell am start -n $PKG/$ACT --es view DRUM --es deck DRUMS >/dev/null; sleep 2; adb exec-out screencap -p > "$d/drums16.png"
  adb shell am start -n $PKG/$ACT --es levels TUNE >/dev/null; sleep 1.5; adb exec-out screencap -p > "$d/levels.png"
  adb shell am start -n $PKG/$ACT --es levels OFF --es deck PADS >/dev/null; sleep 1
  adb shell am start -n $PKG/$ACT --es view SAMPLER --ez mic true >/dev/null; sleep 2; adb exec-out screencap -p > "$d/mic.png"
  # record a real take: grant the permission, record 3 s, stop → the review screen
  adb shell pm grant $PKG android.permission.RECORD_AUDIO || true
  adb logcat -c || true
  adb shell am start -n $PKG/$ACT --ez recstart true >/dev/null; sleep 3; adb exec-out screencap -p > "$d/mic-rec.png"
  adb shell am start -n $PKG/$ACT --ez recstop true >/dev/null; sleep 2; adb exec-out screencap -p > "$d/mic-review.png"
  sleep 4; adb exec-out screencap -p > "$d/mic-review-later.png"
  adb logcat -d -s ClamshellMic:* | tee "$d/mic-log.txt" | tail -20
  adb logcat -d -b crash,main "*:E" | grep -i -E "clamshell|thorbox|AndroidRuntime|FATAL" | tail -30 | tee "$d/mic-errors.txt" || true
  adb shell dumpsys activity activities | grep -E "mResumedActivity|topResumedActivity" | head -3 | tee -a "$d/mic-errors.txt" || true
  if ! grep -q "capture: " "$d/mic-log.txt"; then echo "RECORDER FAILED: no audio was captured"; exit 1; fi
  if ! grep -q "stop: ok=true" "$d/mic-log.txt"; then echo "RECORDER FAILED: take didn't finish cleanly"; exit 1; fi
  adb shell am start -n $PKG/$ACT --ez mic false >/dev/null; sleep 1
  adb shell am start -n $PKG/$ACT --es view SYNTH --ez meters true >/dev/null; sleep 3; adb exec-out screencap -p > "$d/meters.png"
  adb shell am start -n $PKG/$ACT --es view SYNTH --es deck STEP --ez dry true --ez stepdemo true >/dev/null; sleep 2; adb exec-out screencap -p > "$d/step-deck.png"
  adb shell am start -n $PKG/$ACT --ez meters false --ei settings 0 >/dev/null; sleep 2; adb exec-out screencap -p > "$d/settings.png"
  adb shell am start -n $PKG/$ACT --ei settings 1 >/dev/null; sleep 2; adb exec-out screencap -p > "$d/settings-look.png"
  adb shell am start -n $PKG/$ACT --ei settings 3 >/dev/null; sleep 2; adb exec-out screencap -p > "$d/settings-audio.png"
  adb shell am start -n $PKG/$ACT --ei settings 4 >/dev/null; sleep 2; adb exec-out screencap -p > "$d/settings-midi.png"
  # LICENSES: the list, and a text that's read from the app's assets
  adb shell am start -n $PKG/$ACT --es license LIST >/dev/null; sleep 2; adb exec-out screencap -p > "$d/settings-licenses.png"
  adb shell am start -n $PKG/$ACT --es license LICENSE >/dev/null; sleep 6; adb exec-out screencap -p > "$d/settings-license-gpl.png"
  # WI-FI MIDI on: listening and advertised (nothing can connect from here; the protocol is covered by RtpMidiTest)
  adb shell am start -n $PKG/$ACT --ei settings 4 --ez wifimidi true >/dev/null; sleep 3; adb exec-out screencap -p > "$d/settings-wifimidi.png"
  adb shell am start -n $PKG/$ACT --ez wifimidi false --ei settings -1 >/dev/null; sleep 1
  adb shell am start -n $PKG/$ACT --ei settings -1 >/dev/null; sleep 1
  # NAV + buttons, driven by real key events: cursor, a grabbed knob, the bottom screen, a pad grid, the cheat sheet
  adb shell am start -n $PKG/$ACT --es view SYNTH --es deck PADS --ez nav true >/dev/null; sleep 2; adb exec-out screencap -p > "$d/nav-1.png"
  for k in DPAD_DOWN DPAD_DOWN DPAD_DOWN DPAD_DOWN; do key $k; done; adb exec-out screencap -p > "$d/nav-2-moved.png"
  key BUTTON_A; key DPAD_RIGHT; key DPAD_UP; adb exec-out screencap -p > "$d/nav-3-grab.png"
  key BUTTON_R1; adb exec-out screencap -p > "$d/nav-4-bottom.png"
  for k in DPAD_DOWN DPAD_DOWN DPAD_DOWN; do key $k; done; key BUTTON_A; key DPAD_RIGHT; adb exec-out screencap -p > "$d/nav-5-grid.png"
  key BUTTON_B; key BUTTON_B; key BUTTON_B
  adb shell am start -n $PKG/$ACT --ez nav false --ez controlmap true >/dev/null; sleep 3; adb exec-out screencap -p > "$d/controlmap.png"
  adb shell am start -n $PKG/$ACT --ez controlmap false --es view DRUM --es deck FX >/dev/null; sleep 1.5
  key DPAD_RIGHT; key DPAD_DOWN; adb exec-out screencap -p > "$d/fx-buttons.png"
  # PHOSPHOR: the dot-matrix look, characters on the mixer strips moving with the beat, then the instrument picker
  adb shell am start -n $PKG/$ACT --es theme phosphor --es view MIX --ez play true >/dev/null; sleep 3; adb exec-out screencap -p > "$d/phosphor-mixer.png"
  adb shell am start -n $PKG/$ACT --ei instpicker 1 >/dev/null; sleep 3; adb exec-out screencap -p > "$d/phosphor-picker.png"
  adb logcat -d -s ClamshellSmoke | grep instpicker | tail -1
  # the picker for a NEW track (pick a character, then ADD), the case the Thor couldn't reach before
  adb shell am start -n $PKG/$ACT --ei instpicker -2 >/dev/null; sleep 1; adb shell am start -n $PKG/$ACT --ei instpicker -1 >/dev/null; sleep 2; adb exec-out screencap -p > "$d/picker-new.png"
  adb logcat -d -s ClamshellSmoke | grep instpicker | tail -2
  adb shell am start -n $PKG/$ACT --ei instpicker -2 --es view SYNTH >/dev/null; sleep 7; adb exec-out screencap -p > "$d/phosphor-synth.png"
  # phases 4 and 5: the characters' stages, grids, pads and keys, knobs and the song, all in dots (playing)
  adb shell am start -n $PKG/$ACT --es view DRUM --es deck DRUMS >/dev/null; sleep 7; adb exec-out screencap -p > "$d/phosphor-drums.png"
  # DOTTED OUT (docs/DESIGN.md): DRUMS layout B, the bottom grid as pads (PLAY) and as the kick's steps (STEP), the landscape playing
  adb shell am start -n $PKG/$ACT --es view DRUM --es deck DRUMS --ez drumstep false --ez play true >/dev/null; sleep 3; adb exec-out screencap -p > "$d/dots-drums-play.png"
  adb shell am start -n $PKG/$ACT --es view DRUM --es deck DRUMS --ez drumstep true >/dev/null; sleep 4; adb exec-out screencap -p > "$d/dots-drums-step.png"
  adb shell am start -n $PKG/$ACT --ez drumstep false >/dev/null; sleep 1
  adb shell am start -n $PKG/$ACT --es view SEQ --es deck KEYS >/dev/null; sleep 2; adb exec-out screencap -p > "$d/phosphor-steps.png"
  adb shell am start -n $PKG/$ACT --es view SONG --es deck PADS >/dev/null; sleep 2; adb exec-out screencap -p > "$d/phosphor-song.png"
  adb shell am start -n $PKG/$ACT --es deck PADS --es view DUCK >/dev/null; sleep 2; adb exec-out screencap -p > "$d/phosphor-duck.png"
  adb shell am start -n $PKG/$ACT --es view SAMPLER --es deck PADS >/dev/null; sleep 7; adb exec-out screencap -p > "$d/phosphor-sampler.png"
  adb shell am start -n $PKG/$ACT --es view DRUM --es deck DRUMS >/dev/null; sleep 1
  adb shell am start -n $PKG/$ACT --es view SYNTH --es deck KEYS >/dev/null; sleep 7; adb exec-out screencap -p > "$d/phosphor-keys.png"
  # the CHORDS layout: the key's chords before playing, then V7 held (G7 in C), then an arp on vi
  adb shell am start -n $PKG/$ACT --es view SYNTH --es deck KEYS --ez chords true >/dev/null; sleep 2; adb exec-out screencap -p > "$d/chords-idle.png"
  adb shell am start -n $PKG/$ACT --ei chordext 1 --ei chordkey 7 >/dev/null; sleep 2; adb exec-out screencap -p > "$d/chords-v7.png"
  adb shell am start -n $PKG/$ACT --ei chordext -1 --ei chordstyle 3 --ei chordkey 9 >/dev/null; sleep 2; adb exec-out screencap -p > "$d/chords-arp.png"
  adb shell am start -n $PKG/$ACT --ei chordkey -1 --ei chordstyle 0 --ez chords false >/dev/null; sleep 1
  # the big-sound pass: JUNO STRINGS on the WIDE page with a chord held; the FILTER page's kind button
  adb shell am start -n $PKG/$ACT --es view SYNTH --es deck KEYS --ez chords true --es synthpreset JUNO_STRINGS --es synthpage WIDE --ei chordkey 0 >/dev/null; sleep 3; adb exec-out screencap -p > "$d/synth-wide.png"
  adb shell am start -n $PKG/$ACT --es synthpreset BIG_SUB --es synthpage FILTER --ei chordkey 5 >/dev/null; sleep 2; adb exec-out screencap -p > "$d/synth-filter-lp24.png"
  # HAZE: a psych pad on the TAPE page (WOW / FLUTTER / HISS / DRIVE) with a chord held
  adb shell am start -n $PKG/$ACT --es synthpreset VELVET_HAZE --es synthpage TAPE --ei chordkey 3 >/dev/null; sleep 2; adb exec-out screencap -p > "$d/synth-tape.png"
  # the FM engine with Pollo Asada: FM PIANO, a chord pecked on the piano; then BELL TREE crowing
  adb shell am start -n $PKG/$ACT --es view SYNTH --es deck KEYS --ez chords true --es synthpreset FM_PIANO --es synthpage OSC --ei chordkey 2 >/dev/null; sleep 2; adb exec-out screencap -p > "$d/fm-piano.png"
  adb shell am start -n $PKG/$ACT --es synthpreset BELL_TREE --es synthpage PITCH --ei chordkey 7 >/dev/null; sleep 1; adb exec-out screencap -p > "$d/fm-bell.png"
  # KEYS: Velvet Capy on a tine e-piano chord, then the organ (drawbars on the lid, the rotary pulsing)
  adb shell am start -n $PKG/$ACT --es view SYNTH --es deck KEYS --ez chords true --es synthpreset DUSTY_RHODES --es synthpage OSC --ei chordkey 2 >/dev/null; sleep 2; adb exec-out screencap -p > "$d/keys-tine.png"
  adb shell am start -n $PKG/$ACT --es synthpreset JAZZ_ORGAN --es synthpage PITCH --ei chordkey 5 >/dev/null; sleep 1; adb exec-out screencap -p > "$d/keys-organ.png"
  adb shell am start -n $PKG/$ACT --ei chordkey -1 --ez chords false --es synthpage OSC >/dev/null; sleep 1
}

# the synth's pages and display, SOUNDS, STEPS, VISUAL, MASTER and RESAMPLE
shots_synth() {
  local d="$OUT/shots"; base
  # SYNTH, round 2: PLAY's macros (at rest, then turned), each stage of the path, LFO 2 armed over CUTOFF, the matrix; split, then the Thor's top screen
  for only in false true; do
    pre=synth2; [ $only = true ] && pre=top-synth2
    adb shell am start -n $PKG/$ACT --ez toponly $only --es view SYNTH --es deck KEYS --es synthpreset WARM_PAD --es synthpage MACRO --ez play true >/dev/null; sleep 3; adb exec-out screencap -p > "$d/$pre-play.png"
    adb shell am start -n $PKG/$ACT --es macro 0:0.85,2:0.2 >/dev/null; sleep 2; adb exec-out screencap -p > "$d/$pre-macros.png"
    for p in OSC FILTER AMP LFO WIDE; do adb shell am start -n $PKG/$ACT --es synthpage $p >/dev/null; sleep 2; adb exec-out screencap -p > "$d/$pre-$p.png"; done
    adb shell am start -n $PKG/$ACT --es synthpreset SLOW_TIDE --es synthpage FILTER --es arm LFO2 >/dev/null; sleep 2; adb exec-out screencap -p > "$d/$pre-assign.png"
    adb shell am start -n $PKG/$ACT --es arm OFF --es synthpage MOD >/dev/null; sleep 2; adb exec-out screencap -p > "$d/$pre-matrix.png"
  done
  adb shell am start -n $PKG/$ACT --es synthpage MACRO --ez toponly false --ez play false >/dev/null; sleep 2
  # the synth display: each picture idle (the preview) and with a chord held, split and on the Thor's top screen;
  # then each page's picture with a note sounding
  for lay in split top; do
    [ $lay = top ] && L --ez toponly true
    for v in WAVE SHAPE SPECTRUM; do
      L --ez play false --es view SYNTH --es deck KEYS --ez chords false --es synthpreset ACID_LINE --es synthpage FILTER --ei chordkey -1 --es scope $v; sleep 3
      adb exec-out screencap -p > "$d/scope-$lay-$v-idle.png"
      L --es synthpreset JUNO_STRINGS --ei chordkey 0; sleep 2.5; adb exec-out screencap -p > "$d/scope-$lay-$v-playing.png"
    done
  done
  for pg in OSC FILTER AMP FENV LFO PITCH VOICE WIDE TAPE; do
    L --es synthpreset VELVET_HAZE --es synthpage $pg --es scope WAVE --ei chordkey 3; sleep 1.5; adb exec-out screencap -p > "$d/scope-page-$pg.png"
  done
  L --es synthpreset FM_PIANO --es synthpage OSC --ei chordkey 3; sleep 1.5; adb exec-out screencap -p > "$d/scope-page-FM.png"
  L --es synthpreset JAZZ_ORGAN --es scope SPECTRUM --ei chordkey 3; sleep 1.5; adb exec-out screencap -p > "$d/scope-page-ORGAN.png"
  # the motion, with animations on, filmed: a still can't be timed to a quarter of a second. Each film becomes one sheet of
  # frames in order: notes landing on the wave, the same in SHAPE, and SYNTH <-> DRUMS opening
  L --ei chordkey -1 --es view DRUM; adb shell settings put global animator_duration_scale 1; sleep 1
  L --es view SYNTH --es synthpreset ACID_LINE --es synthpage OSC --es scope WAVE; sleep 3
  film() {   # name, then what happens while it runs
    local n=$1 pid; shift
    adb shell screenrecord --time-limit 5 --size 960x540 /sdcard/film.mp4 & pid=$!
    sleep 1.2; "$@"; wait $pid || true
    adb pull /sdcard/film.mp4 "$OUT/film-$n.mp4" >/dev/null 2>&1 || true
    ffmpeg -y -loglevel error -i "$OUT/film-$n.mp4" -vf "mpdecimate,setpts=N/30/TB,scale=640:-1,tile=4x9" -frames:v 1 "$d/motion-$n.png" || echo "::warning::no film of $n"
  }
  notes() { L --ei chordkey 0; sleep 0.8; L --ei chordkey 4; sleep 0.8; L --ei chordkey -1; }
  turns() { L --es view DRUM; sleep 1; L --es view SYNTH; }
  film wave notes
  L --es scope SHAPE; sleep 1; film shape notes
  film sweep turns
  L --es view DRUM --ez play true; sleep 3; adb exec-out screencap -p > "$d/motion-land.png"
  L --es view SYNTH --ez play false; sleep 1
  adb shell settings put global animator_duration_scale 0
  L --ei chordkey -1 --es synthpage OSC --es scope WAVE --ez toponly false; sleep 1
  # SOUNDS, the synth's sound browser: every shelf, then FM with two stars and TINE KEYS being tried, a FIND by tag,
  # the gamepad cursor walking the grid, B (back to the sound from before), and the top screen on its own
  adb shell am start -n $PKG/$ACT --ez play false --es view SYNTH --es deck KEYS --es synthpreset WARM_PAD --ez sounds true --es soundshelf ALL >/dev/null; sleep 3; adb exec-out screencap -p > "$d/sounds-all.png"
  adb shell am start -n $PKG/$ACT --es soundfav WARM_PAD,FM_PIANO,TINE_KEYS --es soundshelf FM --es soundtry TINE_KEYS >/dev/null; sleep 2; adb exec-out screencap -p > "$d/sounds-fm-try.png"
  adb shell am start -n $PKG/$ACT --es soundshelf ALL --es soundfind BRIGHT >/dev/null; sleep 2; adb exec-out screencap -p > "$d/sounds-find.png"
  adb shell am start -n $PKG/$ACT --es soundfind _ --es soundshelf FAVS --ez nav true >/dev/null; sleep 2
  key DPAD_RIGHT; key DPAD_RIGHT; key DPAD_DOWN; adb exec-out screencap -p > "$d/sounds-nav.png"
  key BUTTON_B; sleep 1; adb exec-out screencap -p > "$d/sounds-back.png"
  adb shell am start -n $PKG/$ACT --ez nav false --ez toponly true --ez sounds true --es soundshelf ALL >/dev/null; sleep 3; adb exec-out screencap -p > "$d/top-sounds.png"
  adb shell am start -n $PKG/$ACT --ez sounds false --ez toponly false >/dev/null; sleep 1
  # STEPS: the whole beat of the drum track (a row per sound, the lane strip under it), then a synth's note grid
  adb shell am start -n $PKG/$ACT --es deck DRUMS >/dev/null; sleep 1; adb shell am start -n $PKG/$ACT --es view SEQ >/dev/null; sleep 3; adb exec-out screencap -p > "$d/steps-drums.png"
  adb shell am start -n $PKG/$ACT --es deck KEYS >/dev/null; sleep 1; adb shell am start -n $PKG/$ACT --es view SEQ >/dev/null; sleep 3; adb exec-out screencap -p > "$d/steps-synth.png"
  # STEPS → ALL with three tracks, EDIT open under one track, a held step's details; then the STEP deck on the drums
  adb shell am start -n $PKG/$ACT --ez stepsall true >/dev/null; sleep 2; adb exec-out screencap -p > "$d/steps-all-3.png"
  adb shell am start -n $PKG/$ACT --es deck DRUMS --ez stepsall false --ei stepsedit 0 >/dev/null; sleep 2; adb exec-out screencap -p > "$d/steps-edit.png"
  adb shell am start -n $PKG/$ACT --ei stepsedit -1 --ei steppin 0 >/dev/null; sleep 2; adb exec-out screencap -p > "$d/steps-pin.png"
  adb shell am start -n $PKG/$ACT --ei steppin -1 --es deck STEP >/dev/null; sleep 2; adb exec-out screencap -p > "$d/step-deck-drums.png"
  adb shell am start -n $PKG/$ACT --es deck PADS --ez samplerkeys true >/dev/null; sleep 2; adb exec-out screencap -p > "$d/steps-sampler-keys.png"
  adb shell am start -n $PKG/$ACT --ez samplerkeys false >/dev/null; sleep 1
  # VISUAL → LIVE with the demo playing: position, tempo, loudness, track levels, spectrum and scope
  adb shell am start -n $PKG/$ACT --es view VIZ --es deck FX --ez play true >/dev/null; sleep 4; adb exec-out screencap -p > "$d/phosphor-viz.png"
  adb shell am start -n $PKG/$ACT --es view VIZ --es viz BAND >/dev/null; sleep 7; adb exec-out screencap -p > "$d/phosphor-band.png"
  adb shell am start -n $PKG/$ACT --es viz LIVE --ez play false >/dev/null; sleep 1
  adb shell am start -n $PKG/$ACT --es theme pastel --es view MIX >/dev/null; sleep 1
  # MASTER: the bus page with PUNCHY glue working on the playing beat (GLUE open), then LIMIT and LOUDNESS
  adb shell am start -n $PKG/$ACT --ez play true --es masterpreset PUNCHY --ez master true >/dev/null; sleep 4; adb exec-out screencap -p > "$d/master-glue.png"
  adb shell am start -n $PKG/$ACT --ez master false --es masterpreset CLEAN >/dev/null; sleep 1
  # RESAMPLE: the sheet, then bounce the mix onto a new sampler track and see it land (chopped, playing back, sources muted)
  adb shell am start -n $PKG/$ACT --es view MIX --ez resample true >/dev/null; sleep 2; adb exec-out screencap -p > "$d/resample-sheet.png"
  adb logcat -c
  adb shell am start -n $PKG/$ACT --ez resamplego true >/dev/null
  # wait for the bounce to land (it renders faster than real time on a phone, but a slow CI emulator can
  # take a minute): a fixed 10 s sleep made this check flaky
  for _ in $(seq 1 45); do adb logcat -d -s Thorbox:* | grep -q "resample: " && break; sleep 2; done
  adb shell am start -n $PKG/$ACT --es view SAMPLER --es deck PADS >/dev/null; sleep 2; adb exec-out screencap -p > "$d/resample-pads.png"
  adb shell am start -n $PKG/$ACT --es view MIX >/dev/null; sleep 2; adb exec-out screencap -p > "$d/resample-mix.png"
  adb logcat -d -s Thorbox:* | grep -E "resample|export" | tail -5 | tee "$d/resample-log.txt"
  if ! grep -q "resample: " "$d/resample-log.txt"; then echo "RESAMPLE FAILED: nothing was bounced"; exit 1; fi
}

# Eight tracks, the DEMO BENCH and the scenes
shots_tracks() {
  local d="$OUT/shots"; base
  # no build has a separation model, so SAMPLE must not offer STEMS (sampler-after.png)
  adb shell am start -n $PKG/$ACT --es view SAMPLER --es deck PADS >/dev/null; sleep 2; adb exec-out screencap -p > "$d/sampler-after.png"
  # LOAD TEST on the emulator (x86 under emulation: a relative number, not the Thor's)
  adb shell am start -n $PKG/$ACT --ez loadtest true >/dev/null; sleep 20; adb logcat -d -s ClamshellSmoke | grep loadtest | tail -1
  # every free slot filled (synth, drums, sampler, FM in turn): 8 tracks, the mixer at full count
  adb shell am start -n $PKG/$ACT --ez filltracks true --es view MIX >/dev/null; sleep 3; adb exec-out screencap -p > "$d/mixer-8.png"
  # eight tracks of different lengths (12 steps to 64 bars, a 12-letter name): STEPS → ALL a page, WHOLE, EDIT and one track; the
  # mixer on a track, on MASTER; the same on the Thor's top screen alone
  adb shell am start -n $PKG/$ACT --ei polylen 2 --es view SEQ --ez stepsall true --ez play true >/dev/null; sleep 4; adb exec-out screencap -p > "$d/steps-all-8.png"
  adb shell am start -n $PKG/$ACT --ei stepsedit 1 >/dev/null; sleep 2; adb exec-out screencap -p > "$d/steps-all-8-edit.png"
  adb shell am start -n $PKG/$ACT --ei stepsedit -1 --ez toponly true >/dev/null; sleep 3; adb exec-out screencap -p > "$d/top-steps-all-8.png"
  adb shell am start -n $PKG/$ACT --ei polylen 64 >/dev/null; sleep 3; adb exec-out screencap -p > "$d/top-steps-all-64.png"
  adb shell am start -n $PKG/$ACT --ez stepswhole true >/dev/null; sleep 3; adb exec-out screencap -p > "$d/top-steps-whole-64.png"
  adb shell am start -n $PKG/$ACT --ez stepswhole false --ez stepsall false --ei trackpick 3 >/dev/null; sleep 3; adb exec-out screencap -p > "$d/top-steps-one-8.png"
  adb shell am start -n $PKG/$ACT --es view MIX --ei mixpick 7 >/dev/null; sleep 3; adb exec-out screencap -p > "$d/top-mix-8.png"
  adb shell am start -n $PKG/$ACT --ei mixpick 8 >/dev/null; sleep 2; adb exec-out screencap -p > "$d/top-mix-8-master.png"
  adb shell am start -n $PKG/$ACT --ez toponly false --ei polylen 1 --ez play false --ei mixpick 0 >/dev/null; sleep 2
  # several sampler tracks: SAMPLE names the one shown (SAMPLER · 1/n ▸) and pressing SAMPLE again steps to the next
  adb shell am start -n $PKG/$ACT --es view SAMPLER >/dev/null; sleep 3; adb exec-out screencap -p > "$d/sample-tracks.png"
  adb logcat -d -s ClamshellSmoke | grep filltracks | tail -1
  # DEMO BENCH: the 8-track demo song played live for 8 bars; the load goes in the log and in ci-shots (bench.txt, kept per commit)
  adb shell am start -n $PKG/$ACT --ez demobench true --es view MIX >/dev/null; sleep 12; adb exec-out screencap -p > "$d/demo-mixer.png"; sleep 20
  adb logcat -d -s ClamshellSmoke | grep -E 'demobench|loadtest' | tail -2 | sed 's/.*ClamshellSmoke: //' | tee "$d/bench.txt"
  adb shell am start -n $PKG/$ACT --es view SYNTH --ez play true >/dev/null; sleep 3; adb exec-out screencap -p > "$d/demo-keys.png"
  # SCENES: a synth sound's little machine on the whole top screen (the walker, the lift), its split layout, the mixer's small
  # windows, the setting, then PETS. CI turns animations off (which rightly leaves a still pose), so they go on for these.
  adb shell settings put global animator_duration_scale 1
  adb shell am start -n $PKG/$ACT --ez toponly true --es stageart SCENES --es view SYNTH --es scene rope --ez play true >/dev/null; sleep 4; adb exec-out screencap -p > "$d/top-scene-rope.png"
  adb shell am start -n $PKG/$ACT --es view SYNTH --es scene lift >/dev/null; sleep 4; adb exec-out screencap -p > "$d/top-scene-lift.png"
  for s in springs spiro plates divers; do adb shell am start -n $PKG/$ACT --es view SYNTH --es scene $s >/dev/null; sleep 3; adb exec-out screencap -p > "$d/top-scene-$s.png"; done
  adb shell am start -n $PKG/$ACT --es scene AUTO --es view MIX >/dev/null; sleep 4; adb exec-out screencap -p > "$d/top-scene-mixer.png"
  adb shell am start -n $PKG/$ACT --ez toponly false --es view SYNTH >/dev/null; sleep 4; adb exec-out screencap -p > "$d/scene-split.png"
  adb shell am start -n $PKG/$ACT --ei settings 1 >/dev/null; sleep 2; adb exec-out screencap -p > "$d/scene-setting.png"
  adb shell am start -n $PKG/$ACT --ei settings -1 --es stageart PETS --es view SYNTH >/dev/null; sleep 3; adb exec-out screencap -p > "$d/scene-pets.png"
  # the picker with the characters, then with the machines (moving), and BAND with the machines
  adb shell am start -n $PKG/$ACT --ei instpicker 1 >/dev/null; sleep 3; adb exec-out screencap -p > "$d/picker-pets.png"
  adb shell am start -n $PKG/$ACT --ei instpicker 1 --es stageart SCENES >/dev/null; sleep 4; adb exec-out screencap -p > "$d/picker-scenes.png"
  adb shell am start -n $PKG/$ACT --ei instpicker 0 >/dev/null; sleep 4; adb exec-out screencap -p > "$d/picker-sampler.png"
  adb shell am start -n $PKG/$ACT --ei instpicker -2 --es view VIZ --es viz BAND >/dev/null; sleep 5; adb exec-out screencap -p > "$d/band-scenes.png"
  adb shell am start -n $PKG/$ACT --es viz LIVE --es view SYNTH >/dev/null; sleep 1
  adb shell settings put global animator_duration_scale 0
  adb shell am start -n $PKG/$ACT --es stageart SCENES --es view MIX >/dev/null; sleep 1; adb shell am start -n $PKG/$ACT --es view SYNTH --es scene plates >/dev/null; sleep 3; adb exec-out screencap -p > "$d/scene-still.png"
  adb shell am start -n $PKG/$ACT --es scene AUTO >/dev/null; sleep 1
  # Check both rows with all eight musicians before changing the display size.
  adb shell am start -n $PKG/$ACT --es view VIZ --es viz BAND >/dev/null; sleep 8; adb exec-out screencap -p > "$d/demo-band.png"
  adb shell am start -n $PKG/$ACT --es viz LIVE --es view SYNTH --ez play false >/dev/null; sleep 1
}

# LIVE and REC JAM, the track bar, the way back, the first run
shots_live() {
  local d="$OUT/shots"; base_song
  # LIVE, on the 8-track demo with three patterns: the split layout, the Thor's top screen, the Thor's deck, then (below) a phone.
  # Each: playing, a pattern and two mutes waiting for their line, a BUILD climbing, DROP held, just after it has slammed back in
  L --es view SONG --es deck PADS --ez songdemo true; sleep 1; L --ez play true; sleep 2; adb exec-out screencap -p > "$d/song-split.png"
  adb logcat -c; L --ez jam true                                             # REC JAM runs through all of LIVE's shots below
  L --ez live true --es livequant END; sleep 3; adb exec-out screencap -p > "$d/live-split.png"
  L --ei livequeue 2; L --ei livemute 2; sleep 0.4; adb exec-out screencap -p > "$d/live-split-queued.png"
  L --es livepage SETUP; sleep 1; adb exec-out screencap -p > "$d/live-split-setup.png"
  L --es livepage SCRATCH; sleep 1.5; adb exec-out screencap -p > "$d/live-split-scratch.png"; L --es livepage PADS; sleep 0.5
  # the runner turns animations off, and LIVE honours that (no landscape, no ring): one shot like that, then as a player sees it
  L --ez toponly true; sleep 2; adb exec-out screencap -p > "$d/live-top-still.png"
  L --ez live false; adb shell settings put global animator_duration_scale 1; L --ez live true; sleep 3; adb exec-out screencap -p > "$d/live-top.png"
  L --ei livequeue 1; sleep 0.6; adb exec-out screencap -p > "$d/live-top-queued.png"
  L --ei livemute 0; sleep 3; L --ez livebuild true; sleep 5; adb exec-out screencap -p > "$d/live-top-build.png"; sleep 7
  L --ez livedrop true; sleep 1; adb exec-out screencap -p > "$d/live-top-drop.png"
  L --ez livedrop false; for i in 1 2 3 4; do adb exec-out screencap -p > "$d/live-top-slam-$i.png"; done
  L --ez toponly false --ez deckonly true; adb shell wm size 1240x1080; sleep 3; adb exec-out screencap -p > "$d/live-deck.png"
  L --ei livestore 0; L --ei livequeue 0; L --ei livemute 3; sleep 0.4; adb exec-out screencap -p > "$d/live-deck-queued.png"
  L --ez livedrop true --ez livefill true; sleep 0.6; adb exec-out screencap -p > "$d/live-deck-drop.png"; L --ez livedrop false --ez livefill false
  L --es livepage SETUP; sleep 1; adb exec-out screencap -p > "$d/live-deck-setup.png"
  L --es livepage FX; sleep 1; adb exec-out screencap -p > "$d/live-deck-fx.png"; L --es livepage PADS
  adb shell settings put system font_scale 1.3; sleep 4; L --ez deckonly true; sleep 2; adb exec-out screencap -p > "$d/live-deck-font13.png"   # (a new font scale recreates the activity)
  adb shell settings put system font_scale 1.0; sleep 4
  L --ez live false --ez deckonly false --ez toponly true; adb shell wm size 1920x1080; sleep 3; L --es view SONG; sleep 2; adb exec-out screencap -p > "$d/top-song-8.png"
  # REC JAM: the whole set is one WAV, longer than the 30 s it used to stop at, with sound in it and a true header
  L --ez jam false; sleep 6
  set_file=$(adb shell 'ls -t /sdcard/Music/Clamshell*Beats/Sets/*.wav 2>/dev/null | head -1' | tr -d '\r'); [ -n "$set_file" ] && adb pull "$set_file" "$OUT/set.wav" >/dev/null
  python3 - "$OUT/set.wav" > "$d/set.txt" <<'PY' || { echo "::error::[live] REC JAM: the set isn't what was played"; fail=1; }
import array, os, struct, sys
p = sys.argv[1]
if not os.path.exists(p): print("set: no file"); sys.exit(1)
b = open(p, "rb").read(); rate, data = struct.unpack("<I", b[24:28])[0], struct.unpack("<I", b[40:44])[0]
a = array.array("h", b[44:44 + data // 4 * 4]); secs = len(a) / 2 / rate
loud = sum(1 for k in range(int(secs)) if max(map(abs, a[k * rate * 2:(k + 1) * rate * 2:7]), default=0) > 300)
print(f"set: {secs:.1f} s at {rate} Hz, header {'right' if data == len(b) - 44 else 'WRONG'}, sound in {loud} of {int(secs)} seconds")
sys.exit(0 if secs > 30.5 and data == len(b) - 44 and loud > secs * 0.3 else 1)
PY
  # and every frame the engine played is in it (the emulator plays slower than the clock on the wall, so that says nothing)
  adb logcat -d -s ClamshellSmoke:* | grep -o "set recorded: .*" >> "$d/set.txt"
  grep -qE "wrote ([0-9]+) of \1 frames played, breaks=0" "$d/set.txt" || { echo "::error::[live] REC JAM: some of the set is missing"; fail=1; }
  cat "$d/set.txt"; rm -f "$OUT/set.wav"
  L --ez live true; sleep 0.5; L --ez controlmap true; sleep 2; adb exec-out screencap -p > "$d/live-controls.png"; L --ez controlmap false
  L --ez live false --ez toponly false --ez play false --es view SAMPLER; adb shell settings put global animator_duration_scale 0; sleep 1
  if ! adb shell pidof $PKG >/dev/null; then echo "::error::[live] the app died in LIVE"; adb logcat -d -b crash | tail -60; fail=1; fi
  # The track bar with all eight, on the Thor's top screen: every instrument and STEPS, one track muted
  adb shell am start -n $PKG/$ACT --ez toponly true --es view SYNTH --ei mutetrack 0 --ez play true >/dev/null; sleep 3; adb exec-out screencap -p > "$d/top-tracks-8-synth.png"
  for v in DRUM SAMPLER SEQ; do adb shell am start -n $PKG/$ACT --es view $v >/dev/null; sleep 2; adb exec-out screencap -p > "$d/top-tracks-8-$v.png"; done
  adb shell am start -n $PKG/$ACT --ez toponly false --ei mutetrack 0 --ez play false >/dev/null; sleep 1
  # a mixer strip opens its sound and B, then the system Back, come back to the mixer, still on that track
  adb shell am start -n $PKG/$ACT --ez nav false --es view MIX >/dev/null; sleep 1
  for k in BUTTON_B BACK; do
    adb shell am start -n $PKG/$ACT --ei opentrack 1 >/dev/null; sleep 1; key $k
    n0=$(adb logcat -d -s ClamshellSmoke | grep -c 'flow: ' || true)
    adb shell am start -n $PKG/$ACT --ez flowlog true >/dev/null
    for _ in $(seq 1 15); do sleep 1; [ "$(adb logcat -d -s ClamshellSmoke | grep -c 'flow: ' || true)" -gt "$n0" ] && break; done     # (a busy emulator is slow to say)
    f=$(adb logcat -d -s ClamshellSmoke | grep 'flow: ' | tail -1 || true); echo "$k: $f"
    echo "$f" | grep -q 'flow: MIX .* 1' || echo "::warning::$k from a mixer strip's sound didn't return to MIXER on track 2: $f"
  done
  # FIRST RUN: QUICK START over the demo song (stopped, then playing), a tour page, the Thor's top screen on its own,
  # then a TRY key (CHORDS): the card closes, the deck opens on the chords and its status line says what to do
  adb shell am start -n $PKG/$ACT --es view SAMPLER --es deck PADS --ez welcome true >/dev/null; sleep 2; adb exec-out screencap -p > "$d/welcome.png"
  adb shell am start -n $PKG/$ACT --ez play true >/dev/null; sleep 2; adb exec-out screencap -p > "$d/welcome-playing.png"
  adb shell am start -n $PKG/$ACT --ei welcomepage 1 >/dev/null; sleep 1.5; adb exec-out screencap -p > "$d/welcome-tour.png"
  adb shell am start -n $PKG/$ACT --ez toponly true --ei welcomepage 0 >/dev/null; sleep 2; adb exec-out screencap -p > "$d/welcome-top.png"
  adb shell am start -n $PKG/$ACT --ez toponly false >/dev/null; sleep 1
  adb shell am start -n $PKG/$ACT --es welcometry CHORDS >/dev/null; sleep 2; adb exec-out screencap -p > "$d/welcome-try-chords.png"
  adb shell am start -n $PKG/$ACT --ez welcome false --ez chords false --ez play false --es deck PADS >/dev/null; sleep 1
}

# A phone
shots_phone() {
  local d="$OUT/shots"; base_song; L --es view SONG --ez songdemo true; sleep 1
  # a phone (Pixel 7: 2400×1080 at 420 dpi, landscape): PAGES, SHAPE and PLAY a full screen each
  adb shell wm size 2400x1080; adb shell wm density 420; sleep 3
  adb shell am start -n $PKG/$ACT --es layout AUTO --ei page 0 --es view SYNTH >/dev/null; sleep 3; adb exec-out screencap -p > "$d/phone-shape.png"
  adb shell am start -n $PKG/$ACT --es synthpage LFO >/dev/null; sleep 2; adb exec-out screencap -p > "$d/phone-synth-motion.png"
  adb shell am start -n $PKG/$ACT --es synthpage MOD >/dev/null; sleep 2; adb exec-out screencap -p > "$d/phone-synth-matrix.png"
  adb shell am start -n $PKG/$ACT --es synthpage MACRO >/dev/null; sleep 1
  adb shell am start -n $PKG/$ACT --ei page 1 --es deck PADS >/dev/null; sleep 4; adb exec-out screencap -p > "$d/phone-play.png"
  adb shell am start -n $PKG/$ACT --ei page 1 --es deck KEYS >/dev/null; sleep 4; adb exec-out screencap -p > "$d/phone-keys.png"
  adb shell am start -n $PKG/$ACT --ei page 1 --es deck FX --ei fx 7 >/dev/null; sleep 4; adb exec-out screencap -p > "$d/phone-fx.png"
  adb shell wm size 1240x1080; adb shell wm density 360; sleep 3                       # the FX deck at the Thor's bottom screen's size
  adb shell am start -n $PKG/$ACT --es layout PAGES --ei page 1 --es deck FX --ei fx 11 >/dev/null; sleep 4; adb exec-out screencap -p > "$d/bottom-fx.png"
  adb shell am start -n $PKG/$ACT --ei fx -1 --es layout AUTO --es deck PADS >/dev/null; sleep 1
  adb shell wm size 2400x1080; adb shell wm density 420; sleep 3
  adb shell am start -n $PKG/$ACT --ei page 0 --es view MIX >/dev/null; sleep 4; adb exec-out screencap -p > "$d/phone-mixer.png"
  adb shell am start -n $PKG/$ACT --ei page 0 --es view SEQ --ez stepsall true >/dev/null; sleep 4; adb exec-out screencap -p > "$d/phone-steps-all.png"
  adb shell am start -n $PKG/$ACT --ez stepsall false >/dev/null; sleep 3; adb exec-out screencap -p > "$d/phone-steps.png"
  # STEPS on a phone's page: a piano roll's keys beside it, and EDIT open (the keys step aside)
  adb shell am start -n $PKG/$ACT --ei track 3 >/dev/null; sleep 3; adb exec-out screencap -p > "$d/phone-steps-roll.png"
  adb shell am start -n $PKG/$ACT --ei stepsedit 0 >/dev/null; sleep 3; adb exec-out screencap -p > "$d/phone-steps-edit.png"
  adb shell am start -n $PKG/$ACT --ei stepsedit -1 --ei track 0 >/dev/null; sleep 1
  adb shell am start -n $PKG/$ACT --ei page 0 --es view SYNTH --ez sounds true --es soundshelf FAVS >/dev/null; sleep 3; adb exec-out screencap -p > "$d/phone-sounds.png"
  adb shell am start -n $PKG/$ACT --ez sounds false >/dev/null; sleep 1
  adb shell am start -n $PKG/$ACT --ez welcome true >/dev/null; sleep 3; adb exec-out screencap -p > "$d/phone-welcome.png"
  adb shell am start -n $PKG/$ACT --ez welcome false >/dev/null; sleep 1
  # the library OPEN on a phone: wide enough to share, so the sample stays beside it
  adb shell am start -n $PKG/$ACT --ei page 0 --es view SAMPLER --ez libdemo true --es libwidth OPEN >/dev/null; sleep 3; adb exec-out screencap -p > "$d/phone-library.png"
  adb shell am start -n $PKG/$ACT --es libwidth NORMAL >/dev/null; sleep 1
  sampler_shots "$d" phone
  # the PLAY page: the pads with their row, then KEYS on pad 6; and the system's biggest usual font
  adb shell am start -n $PKG/$ACT --ei page 1 --es deck PADS >/dev/null; sleep 2; adb exec-out screencap -p > "$d/phone-pads.png"
  adb shell am start -n $PKG/$ACT --ei page 1 --ei padsel 5 --ez samplekeys true >/dev/null; sleep 2; adb exec-out screencap -p > "$d/phone-samplekeys.png"
  adb shell am start -n $PKG/$ACT --ez samplekeys false --ei page 0 --es view SAMPLER --ei padedit 1 >/dev/null; sleep 1
  adb shell settings put system font_scale 1.3; sleep 3; adb shell am start -n $PKG/$ACT --es layout AUTO --ei page 0 --es view SAMPLER --ei padedit 1 >/dev/null; sleep 3; adb exec-out screencap -p > "$d/phone-sample-bigtext.png"
  adb shell settings put system font_scale 1.0; sleep 2
  # LIVE on a phone: the deck opens by itself (PLAY), SHAPE is the stage view; then SONG
  L --es view SONG --ei page 0 --ez play true; sleep 3; adb exec-out screencap -p > "$d/phone-song.png"
  L --ez live true --es livequant END; sleep 1; L --ei livequeue 1; sleep 0.5; adb exec-out screencap -p > "$d/phone-live.png"
  L --ei page 0; sleep 1.5; adb exec-out screencap -p > "$d/phone-live-top.png"
  L --ez live false --ez play false; sleep 1
}

# LIVE's SCRATCH page: the record on the stage (split, the Thor's top screen, a phone), VIEW off, with Remove animations, DROP and BUILD
# beside the record on the deck; then QUICK START's MAKE A BEAT, which has to land on DRUMS with the pads under it.
stage_shots() {
  local d="$OUT/shots" f=""; base_song
  shot() { adb exec-out screencap -p > "$d/stage-$1.png"; }
  adb shell settings put global animator_duration_scale 1
  L --es view SONG --es deck PADS --ez songdemo true; sleep 2
  L --ez live true --es livequant END --ez play true; sleep 3
  L --es livepage SCRATCH; sleep 3; shot split-idle
  L --ez scratchdemo true; sleep 6; shot split
  L --ei livequeue 2; sleep 0.6; shot split-queued
  L --ez scratchview false; sleep 2; shot split-view-off; L --ez scratchview true
  L --ez toponly true --ez scratchdemo true; sleep 6; shot top
  L --ei livequeue 1; sleep 0.6; shot top-queued; sleep 10
  L --ez livebuild true; sleep 5; shot top-build; sleep 8
  L --ez livedrop true; sleep 1.5; shot top-drop; L --ez livedrop false; sleep 3
  L --ez live false; adb shell settings put global animator_duration_scale 0; L --ez live true --es livepage SCRATCH --ez scratchdemo true; sleep 6; shot top-still
  L --ez toponly false --ez deckonly true; adb shell wm size 1240x1080; sleep 4; L --ez scratchdemo true; sleep 4; shot deck
  L --ez livedrop true; sleep 1; shot deck-drop; L --ez livedrop false; sleep 3
  L --ez livebuild true; sleep 3; shot deck-build; L --ez livebuild true; sleep 1
  L --ez deckonly false --es layout AUTO; adb shell wm size 2400x1080; adb shell wm density 420; sleep 4
  L --ei page 1 --ez scratchdemo true; sleep 6; shot phone-deck
  L --ei page 0 --ez scratchdemo true; sleep 6; shot phone-top
  L --ez scratchdemo false --ez live false --ez play false --es layout SPLIT; adb shell wm size 1920x1080; adb shell wm density 360; sleep 4
  L --es view SAMPLER --es deck PADS --ez welcome true; sleep 4; shot welcome
  adb logcat -c || true; L --ez makebeat true; sleep 3; shot beat
  L --ez flowlog true
  for _ in $(seq 1 15); do sleep 1; f=$(adb logcat -d -s ClamshellSmoke | grep 'flow: ' | tail -1 || true); [ -n "$f" ] && break; done
  echo "$f" | grep -q 'flow: DRUM DRUMS 2' || { echo "::error::[stage] MAKE A BEAT didn't open DRUMS and its pads: '$f'"; fail=1; }
  adb shell wm size 2400x1080; adb shell wm density 420; sleep 4
  L --es layout AUTO --ei page 0 --ez welcome true; sleep 4; shot phone-welcome
  L --ez makebeat true; sleep 3; shot phone-beat
  part_end stage
}

# SPLIT on a phone, about 914 x 411 dp (a Pixel 7 held flat): every screen beside a deck, on the 8-track demo song. Stands on its own.
# The emulator won't go wider than 1920 px (2400x1080 at 420 dpi comes out as 1920x1080, 731 dp), so it's the same size in dp at fewer pixels.
phone_split_shots() {
  local d="$OUT/shots" n pid; mkdir -p "$d"
  ps_go() { adb shell am start -n $PKG/$ACT "$@" >/dev/null; }
  ps_shot() { sleep "${2:-3}"; adb exec-out screencap -p > "$d/phone-split-$1.png"; }
  adb shell am force-stop $PKG; adb shell wm size 1920x864; adb shell wm density 336; sleep 3
  adb shell am start -W -n $PKG/$ACT --ez welcome false --es layout SPLIT >/dev/null; sleep 8
  pid=$(adb shell pidof $PKG | tr -d '\r')
  ps_go --ez demosong true; sleep 10
  ps_go --es layout SPLIT --ez toponly false --ez deckonly false --ez nav false --ez play true; sleep 2
  ps_go --es view SYNTH --es synthpage MACRO; ps_shot SYNTH 4
  ps_go --es view SYNTH --es synthpage FILTER --es deck KEYS; ps_shot KEYS
  ps_go --es synthpage MOD; ps_shot MATRIX 2
  ps_go --es synthpage MACRO --ez chords true; ps_shot CHORDS 2; ps_go --ez chords false
  ps_go --es view SEQ --es deck STEP --ez stepsall false; ps_shot STEP
  ps_go --es view DRUM --es deck DRUMS; ps_shot DRUM
  ps_go --es view SEQ --ez stepsall false; ps_shot SEQ
  adb shell input tap 880 168; ps_shot SEQ-VEL 2; adb shell input tap 880 168       # its VEL key: the lane strip in the dice's place, and back
  ps_go --ei stepsedit 0; ps_shot SEQ-EDIT 2; ps_go --ei stepsedit -1
  ps_go --es view SEQ --ez stepsall true; ps_shot SEQ-ALL
  ps_go --ez stepsall false --es view SAMPLER --es deck PADS; ps_shot SAMPLER
  ps_go --es view MIX; ps_shot MIX
  ps_go --es view SONG; ps_shot SONG
  ps_go --es view VIZ --es deck FX; ps_shot FX
  ps_go --es view DRUM --es deck DRUMS --ez nav true; ps_shot NAV; ps_go --ez nav false
  ps_go --ei settings 0; ps_shot PROJECTS 5; ps_go --ei settings -1
  ps_go --es license LIST; ps_shot LICENSES 5; ps_go --es license NOTICE; ps_shot LICENSE-TEXT 6; ps_go --ei settings -1
  ps_go --es view SONG --ez songdemo true; sleep 1; ps_go --ez live true --es livequant END; sleep 6; ps_go --ei livequeue 1; ps_shot LIVE 1
  # a small phone, 731 x 411 dp, where the last words have to give
  ps_go --ez live false; adb shell wm size 1920x1080; adb shell wm density 420; sleep 4
  ps_go --es layout SPLIT --es view SYNTH --es deck KEYS; ps_shot small-SYNTH
  ps_go --es view DRUM --es deck DRUMS; ps_shot small-DRUM
  ps_go --es view SAMPLER --es deck PADS; ps_shot small-SAMPLER
  ps_go --es view SEQ; ps_shot small-SEQ
  ps_go --es view MIX; ps_shot small-MIX
  ps_go --es view SONG; ps_shot small-SONG
  ps_go --ez live true; ps_shot small-LIVE 6
  # three tracks: the mixer's strips are wider
  ps_go --ez live false; adb shell wm size 1920x864; adb shell wm density 336; sleep 3
  ps_go --ez scratch true; sleep 5; ps_go --es layout SPLIT --es view MIX; ps_shot MIX-3
  n=$(adb shell pidof $PKG | tr -d '\r')
  if [ -z "$n" ] || [ "$n" != "$pid" ]; then echo "::error::[phone split] the app died (pid $pid, now ${n:-none})"; adb logcat -d -b crash | tail -60; fail=1; fi
  ps_go --ez live false --ez play false --es layout AUTO; sleep 1
  adb shell am force-stop $PKG; adb shell wm size reset; adb shell wm density reset; sleep 2
}

# SAVES: change something, wait for autosave, kill the process the hard way (no onStop), reopen: the session must have
# the same fingerprint. Then a version, a share + import round trip, and the PROJECTS page at each size.
saves() {
  local d="$OUT/shots"; mkdir -p "$d"
  go() { adb shell am start -n $PKG/$ACT "$@" >/dev/null; }
  # the print once it's settled (saved, samples landed): "<hash> id=… state=… name=…"
  print_of() { adb logcat -c || true; go --ez saveprint true; sleep 2; adb logcat -d -s ClamshellSmoke:* | grep -o "saveprint: .*" | tail -1 | tr -d '\r'; }
  adb shell am force-stop $PKG; adb shell wm size 1920x1080; adb shell wm density 360; sleep 2
  adb shell am start -W -n $PKG/$ACT --ez welcome false >/dev/null; sleep 8
  go --ez demosong true; sleep 8
  go --ez saveedit true --ez keepversion true; sleep 8
  # the app edits itself, leaves saving to autosave, prints its fingerprint and dies by SIGKILL (nothing flushed on the way)
  local a b old new; old=$(adb shell pidof $PKG | tr -d '\r')
  adb logcat -c || true; go --ez savekill true; sleep 18
  adb logcat -d -s ClamshellSmoke:* > "$OUT/savekill.txt"
  a=$(grep -o "saveprint: .*" "$OUT/savekill.txt" | tail -1 | tr -d '\r')
  new=$(adb shell pidof $PKG | tr -d '\r')                                   # Android may start it again by itself: another pid
  if [ -z "$old" ] || [ "$new" = "$old" ]; then echo "::error::[saves] the app wasn't killed (pid $old, now $new): nothing was tested"; fail=1
  else
    adb shell am start -W -n $PKG/$ACT --ez welcome false >/dev/null; sleep 12
    b=$(print_of)
    { echo "killed pid $old, now $(adb shell pidof $PKG | tr -d '\r')"; grep -o "savekill: .*" "$OUT/savekill.txt"; echo "before: $a"; echo "after:  $b"; } | tee "$d/saves.txt"
    if ! grep -q "savekill: autosaved=true" "$OUT/savekill.txt" || [ -z "$a" ] || [ "$a" != "$b" ] || ! echo "$a" | grep -q "state=SAVED"; then
      echo "::error::[saves] the session didn't come back as it was: '$a' / '$b'"; fail=1
    else echo "::notice::[saves] killed (SIGKILL) and reopened: the same session"; fi
  fi
  # share the project as one file and import it again
  adb logcat -c || true; go --ez shareproject true; sleep 25
  adb logcat -d -s ClamshellSmoke:* | grep "shareproject" | tee -a "$d/saves.txt"
  if ! grep -qE "list ([0-9]+) -> " "$d/saves.txt" || grep -qE "list ([0-9]+) -> \1$" "$d/saves.txt"; then echo "::error::[saves] share + import didn't add a project"; fail=1; fi
  # a set the app is killed in the middle of is there the next time
  go --ez play true; sleep 3; go --ez jam true; sleep 14; adb shell am force-stop $PKG; sleep 3
  adb logcat -c || true; adb shell am start -W -n $PKG/$ACT --ez welcome false >/dev/null; sleep 12
  adb logcat -d -s ClamshellSmoke:* | grep "set rescued" >> "$d/saves.txt" || { echo "::error::[saves] a set cut off by a kill wasn't rescued"; fail=1; }
  # back everything up, lose a project, import it (twice): it's back, once
  go --ez projectsdemo true; sleep 6; adb logcat -c || true; go --ez toponly true --ei settings 0 --ez backuptest true; sleep 45
  adb logcat -d -s ClamshellSmoke:* | grep "backuptest" | tee -a "$d/saves.txt"
  python3 - "$d/saves.txt" <<'PY' || { echo "::error::[saves] the backup didn't bring the lost project back exactly once"; fail=1; }
import re, sys
m = re.search(r"list (\d+) -> (\d+) -> (\d+) -> (\d+), back=(\d+) already=\d+, same=(\w+)", open(sys.argv[1]).read())
sys.exit(0 if m and int(m[1]) - 1 == int(m[2]) and m[1] == m[3] == m[4] and m[5] == "1" and m[6] == "true" else 1)
PY
  # PROJECTS on the Thor's top screen, on a split screen and on a phone
  go --ez toponly true --ei settings 0; sleep 6; adb exec-out screencap -p > "$d/projects-few.png"
  adb exec-out screencap -p > "$d/top-projects.png"
  go --ei projectspick 3; sleep 6; adb exec-out screencap -p > "$d/top-projects-picked.png"
  go --es projectspane NEW; sleep 6; adb exec-out screencap -p > "$d/top-projects-new.png"
  for _ in 1 2; do adb shell input swipe 1300 850 1300 250 2500; sleep 1; done; sleep 2;   # (slow: a quick one can reach a busy emulator as a tap)
  adb exec-out screencap -p > "$d/top-projects-files.png"
  go --ei projectspick 1 --es projectspane VERSIONS; sleep 6; adb exec-out screencap -p > "$d/top-projects-versions.png"
  go --es projectspane LIST --ez toponly false --es layout SPLIT; sleep 6; adb exec-out screencap -p > "$d/projects-split.png"
  go --ei projectspick 2; sleep 6; adb exec-out screencap -p > "$d/projects-split-picked.png"
  adb shell wm size 2400x1080; adb shell wm density 420; sleep 3
  go --es layout PAGES --ei page 0 --ei settings 0; sleep 6; adb exec-out screencap -p > "$d/phone-projects.png"
  adb shell settings put system font_scale 1.3; sleep 3; go --ei settings 0; sleep 6; adb exec-out screencap -p > "$d/phone-projects-large.png"
  adb shell settings put system font_scale 1.0
  adb logcat -d -b crash "*:E" | grep -E "clamshell|thorbox" && { echo "::error::[saves] crashed"; fail=1; }
  adb shell am force-stop $PKG; adb shell wm size reset; adb shell wm density reset; sleep 2
}

# The optimized (minified, shrunk) release build: what a tagged release ships. R8 can strip code that only
# JNI or reflection reaches, so make sure it launches, plays and stays open. It installs over the debug
# build (same key), keeping data, like an update does on the Thor.
release() {
  local REL=app/build/outputs/apk/release/app-release.apk
  if [ -f "$REL" ]; then
    adb shell am force-stop $PKG
    if adb install -r -d "$REL"; then
      adb logcat -c
      adb shell am start -n $PKG/$ACT >/dev/null; sleep 10
      RPID=$(adb shell pidof $PKG | tr -d '\r')
      adb shell am start -n $PKG/$ACT --es view DRUMS --es deck DRUMS >/dev/null; sleep 2
      adb shell input keyevent KEYCODE_BUTTON_START; sleep 4; adb shell input keyevent KEYCODE_BUTTON_START
      adb shell am start -n $PKG/$ACT --es view SYNTH --es deck KEYS >/dev/null; sleep 3
      mkdir -p "$OUT/shots"; adb exec-out screencap -p > "$OUT/shots/release-build.png"
      adb logcat -d -v threadtime > "$OUT/release-logcat.txt"
      # only our own process's lines count: the emulator's other apps log errors of their own (Google
      # Messages' UnsatisfiedLinkError once failed this check). Same process still running = no restart.
      NOW=$(adb shell pidof $PKG | tr -d '\r')
      awk -v p="$RPID" '$3 == p' "$OUT/release-logcat.txt" > "$OUT/release-logcat-app.txt"
      PAT="FATAL EXCEPTION|Fatal signal|UnsatisfiedLinkError|NoSuchMethodError|ClassNotFoundException"
      if [ -z "$RPID" ] || [ "$NOW" != "$RPID" ] || grep -qE "$PAT" "$OUT/release-logcat-app.txt"; then
        echo "::error::[release] the optimized build crashed (pid at launch: ${RPID:-none}, now: ${NOW:-none})"
        grep -E -A20 "$PAT" "$OUT/release-logcat-app.txt" | head -60; fail=1
      else echo "::notice::[release] the optimized build launched, played and stayed open"; fi
    else echo "::error::[release] the optimized build didn't install"; fail=1; fi
  fi
}

# `tools/smoke-test.sh` runs everything, one after the other; `tools/smoke-test.sh live phone` only those parts.
# CI gives each part an emulator of its own (the matrix in .github/workflows/ci.yml).
[ $# -gt 0 ] || set -- sampler play synth tracks live stage phone single dual saves release
adb install -r "$APK"
for part in "$@"; do
  echo "::group::part: $part"; t0=$SECONDS
  case $part in
    sampler|play|synth|tracks|live|phone) "shots_$part"; part_end "$part"
      if [ "$part" = phone ] && declare -F phone_split_shots >/dev/null; then phone_split_shots; fi ;;
    stage) stage_shots ;;
    single) run_case single; L --ez welcome false; tour single ;;
    dual)                                 # simulate the Thor's bottom screen as a secondary display
      adb shell settings put global overlay_display_devices 1080x1240/320; sleep 5
      run_case dual; L --ez welcome false; tour dual
      adb shell settings delete global overlay_display_devices; sleep 3 ;;
    saves) saves ;;
    release) release ;;
    *) echo "::error::no such part: $part"; fail=1 ;;
  esac
  echo "::endgroup::"; echo "part $part: $((SECONDS - t0)) s"
done
exit $fail
