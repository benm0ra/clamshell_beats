# VOX kits

The built-in VOX kits (`app/src/main/assets/vox/`) are short vocal lines in the author's voice, recorded once
with ElevenLabs (his own voice clone, Pro plan, `eleven_v4`) and shipped with the app. ElevenLabs' terms
apply to them, not the GPL or CC0: see `app/src/main/assets/vox/LICENSE.txt`.

## How they were made

1. Four takes, one per group, each line separated by a pause (`...`):
   - ad-libs: `[excited] Yeah! ... Uh! ... Huh! ... Ayy! ... Woo! ... [laughs] Ha! ... Hey! ... Okay! ... Come on! ... Whoa! ... Yessir! ... Let's go!`
   - hype: `[hyped] Turn it up! ... Run it back! ... One more time! ... Drop it! ... Check it! ... Here we go! ... Bring it in! ... [proud] Clamshell Beats! ... Velvet Crates!`
   - counts: `[confident, rhythmic] One. ... Two. ... Three. ... Four. ... One, two, three, four!`
   - phrases: `[low, laid-back] Listen. ... Break it down. ... From the top. ... The beat goes on. ... Stop. ... Mm. ... Ooh. ... [whispering] Yeah.`
2. `slice.py take.mp3 clips/ Name1 Name2 …` cuts a take at its pauses: one WAV per line, trimmed, faded
   (4 ms in, 20 ms out) and peak-normalized to −1 dBFS.
3. `build_kits.py clips/ app/src/main/assets/vox app/src/main/kotlin/com/thorbox/app/sampler/VoxKits.kt`
   lays 16 lines per kit back to back (60 ms apart) into a 44.1 kHz Ogg Vorbis file (stereo, both sides equal: the app's FLAC loading came back half as long on Android) and writes the pad regions.

Not in a kit (there are 34 lines and 32 pads): "Mm" and the whispered "Yeah".
