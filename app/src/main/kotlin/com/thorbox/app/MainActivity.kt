// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app

import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.thorbox.app.dual.DualScreenController
import com.thorbox.app.ui.RoleContent
import com.thorbox.app.ui.SingleScreenContent
import com.thorbox.app.ui.ThorboxTheme
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue

class MainActivity : ComponentActivity() {
    private val topOnly = androidx.compose.runtime.mutableStateOf(false)
    private val deckOnly = androidx.compose.runtime.mutableStateOf(false)
    private lateinit var screens: DualScreenController
    private val state get() = appState
    private val askMic = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok -> state.onMicPermission(ok) }

    private val pickFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let { state.setLibraryRoot(it) }
    }

    // IMPORT (PROJECTS → NEW): any file; ProjectZip decides whether it's one of ours
    private val pickProject = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { state.projects.import(it) } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        screens = DualScreenController(this, state)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                state.folderPickRequests.collect { pickFolder.launch(null) }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                state.micPermissionRequests.collect { askMic.launch(android.Manifest.permission.RECORD_AUDIO) }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                state.projects.importRequests.collect {
                    runCatching { pickProject.launch(arrayOf("application/zip", "application/octet-stream", "application/x-zip-compressed")) }
                        .onFailure { state.projects.tell("This device has no file picker, so a file can't be imported.") }
                }
            }
        }
        if (state.library.root.value != null && state.library.items.value.isEmpty()) state.rescanLibrary()
        // UPDATES: a quiet look for a newer dev build once per launch (not on emulators: CI's screenshots stay clean)
        val emulator = android.os.Build.FINGERPRINT.contains("generic") || android.os.Build.PRODUCT.contains("sdk")
        if (savedInstanceState == null && !emulator) state.checkForUpdateOnLaunch()

        setContent {
            com.thorbox.app.dual.ScreenRate(window, state)
            ThorboxTheme {
                val second by screens.secondShowing.collectAsState()
                androidx.compose.runtime.LaunchedEffect(second) { state.twoScreens.value = second }   // QUICK START's words
                // SWAP SCREENS: re-place the second panel's view when it changes (this panel recomposes by itself)
                val swap = state.swapScreens.value
                androidx.compose.runtime.LaunchedEffect(swap) { screens.refresh() }
                // a phone on its own (no second panel, under 600 dp across): landscape, the way both screens are drawn
                val phone = androidx.compose.ui.platform.LocalConfiguration.current.smallestScreenWidthDp < 600 && !second
                androidx.compose.runtime.LaunchedEffect(phone) {
                    requestedOrientation = if (phone) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                        else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                }
                // debug `--ez toponly true`: draw just the top screen, as the Thor's wide panel does
                if (topOnly.value) RoleContent(ScreenRole.SESSION, state)
                else if (deckOnly.value) RoleContent(ScreenRole.DECK, state)              // `--ez deckonly true`: just the bottom one
                else if (second) RoleContent(screens.activityRole(), state)
                else SingleScreenContent(screens.activityRole(), state)
            }
        }
        // The physical controls drive the screens from the start (the NAV cursor lands on the top screen);
        // SELECT + A switches to PLAY, where they play the instrument. ⚙ → CONTROLS → START IN NAV.
        if (savedInstanceState == null && state.navDefault.value) state.input.setNav(true)
        applyLaunchExtras(intent)
        // Only after setContent: before it the window has no DecorView, and asking for its insets
        // controller crashes (NPE inside PhoneWindow) on Android 13.
        hideSystemBars()
    }

    // Touching the other screen moves window focus there, and Android brings the status bar back on
    // this one. Hide it again whenever focus changes, in either direction.
    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); hideSystemBars() }
    override fun onResume() { super.onResume(); hideSystemBars() }

    override fun onNewIntent(intent: android.content.Intent) { super.onNewIntent(intent); applyLaunchExtras(intent) }

    /** `--es view DRUM --es deck FX`: open a given view/deck (used by the emulator smoke test; harmless otherwise). */
    /** CI: the library filled with a typical sample pack's long names (nothing on disk; only for the screenshots). */
    private fun showLibraryDemo() {
        val names = listOf(
            "" to "Demo break (90 BPM)",          // the name the demo loads under: lit as ON THE PADS
            "Drums/Kicks" to "KSHMR_Kick_Hard_808_Long_Sub_Tail_01.wav",
            "Drums/Kicks" to "KSHMR_Kick_Hard_808_Long_Sub_Tail_02.wav",
            "Drums/Snares" to "Snare - Dusty Vinyl Crack (Tight).aif",
            "Drums/Snares" to "snare_rimshot_layered_wide.flac",
            "Loops/Soul" to "Soul Loop 92 BPM Cmin - Rhodes and Strings (wet).wav",
            "Loops/Soul" to "SoulLoop_88bpm_Fmaj_HornStabs_Dry.mp3",
            "Vocals/Chops" to "Vox_Chop_Female_Ooh_A#_Pitched_Down.wav",
            "Vocals/Chops" to "yeah.wav",
        )
        val items = names.mapIndexed { n, (folder, name) ->
            com.thorbox.app.library.LibraryItem(android.net.Uri.parse("content://com.thorbox.demo/library/$n"), name, folder, 180_000L + n * 911_000L)
        }
        state.library.showDemoListing(items, mapOf(
            items[1].uri.toString() to com.thorbox.app.library.LibraryText.metaLine(1.84, null, null),
            items[5].uri.toString() to com.thorbox.app.library.LibraryText.metaLine(10.43, 92f, "C minor"),
        ))
    }

    private fun applyLaunchExtras(i: android.content.Intent?) {
        // The launcher activity is exported: in release builds no other app may drive it with extras.
        if (!BuildConfig.DEBUG) return
        i?.getStringExtra("viz")?.let { mode ->
            com.thorbox.app.ui.VizMode.entries.firstOrNull { it.name == mode }?.let { state.vizMode.value = it }
        }
        i?.getStringExtra("view")?.let { v -> TopView.entries.firstOrNull { it.name == v }?.let(state::selectTop) }
        i?.getStringExtra("deck")?.let { d -> com.thorbox.model.Deck.entries.firstOrNull { it.name == d }?.let(state::selectDeck) }
        if (i?.hasExtra("drumstep") == true) state.setDrumStepMode(i.getBooleanExtra("drumstep", false))   // CI: the DRUMS deck in STEP / PLAY
        i?.getStringExtra("add")?.let { k -> com.thorbox.model.TrackKind.entries.firstOrNull { it.name == k }?.let(state::addTrack) }
        // CI: load a file from the app's own external folder through the real load path (decoder → analysis → chop)
        i?.getStringExtra("loadfile")?.let { p -> val f = java.io.File(p); state.load(android.net.Uri.fromFile(f), f.name) }
        if (i?.hasExtra("fx") == true) i.getIntExtra("fx", -1).let { id -> if (id >= 0) state.groove.fxDown(id, 0.6f, 0.6f) else for (k in 0 until com.thorbox.engine.NativeEngine.Fx.COUNT) state.groove.fxUp(k) }
        if (i?.hasExtra("nav") == true) state.input.setNav(i.getBooleanExtra("nav", false))
        if (i?.hasExtra("settings") == true) i.getIntExtra("settings", -1).let { t -> state.showSettings.value = t >= 0; if (t >= 0) state.settingsTab.intValue = t }
        // CI: SET → SYSTEM → LICENSES (`--es license LIST`), or one text in it (`--es license NOTICE`)
        i?.getStringExtra("license")?.let { f -> state.settingsTab.intValue = 6; state.showSettings.value = true; com.thorbox.app.ui.LicensesUi.show(f) }
        if (i?.getBooleanExtra("scratch", false) == true) { state.projects.enterScratch(); state.showWelcome.value = false }   // tours never touch your projects
        // CI: QUICK START (`--ez welcome true|false`), its page (`--ei welcomepage 1`), one of its TRY keys (`--es welcometry CHORDS`)
        if (i?.hasExtra("welcome") == true) { if (i.getBooleanExtra("welcome", false)) state.openWelcome() else state.showWelcome.value = false }
        if (i?.hasExtra("welcomepage") == true) state.welcomePage.intValue = i.getIntExtra("welcomepage", 0).coerceIn(0, FirstRun.LAST)
        i?.getStringExtra("welcometry")?.let { n -> FirstRun.Try.entries.firstOrNull { it.name == n }?.let {
            com.thorbox.app.ui.tryFirst(state, it, resources.configuration.smallestScreenWidthDp < 600) } }
        if (i?.getBooleanExtra("demo", false) == true) state.loadDemo()
        if (i?.getBooleanExtra("libdemo", false) == true) showLibraryDemo()                  // CI: a made-up sample folder in the library
        i?.getStringExtra("libwidth")?.let { w -> com.thorbox.app.library.LibWidth.entries.firstOrNull { it.name == w }?.let(state.library::setWidth) }
        if (i?.hasExtra("librecent") == true) state.library.setByRecent(i.getBooleanExtra("librecent", false))
        i?.getStringExtra("vox")?.let { id -> com.thorbox.app.sampler.VoxKits.byId(id)?.let { state.loadVox(it) } }   // CI: a VOX kit
        if (i?.getBooleanExtra("dice", false) == true) {                                    // fill every track with a pattern
            for (t in 0 until com.thorbox.model.TRACK_COUNT) if (state.trackKind(t) != com.thorbox.model.TrackKind.EMPTY) state.groove.diceNotes(t)
        }
        i?.getStringExtra("synth")?.let { n ->
            val name = n.replace('_', ' ')
            if (name == "INIT") state.loadSynthPreset(com.thorbox.model.SynthPreset("INIT", com.thorbox.model.SynthCategory.KEYS, com.thorbox.model.SynthPatch()))
            else state.presets.allSynth().firstOrNull { it.name == name }?.let(state::loadSynthPreset)
        }
        i?.getStringExtra("kit")?.let { n -> state.presets.allKits().firstOrNull { it.name == n.replace('_', ' ') }?.let(state.drums::loadKit) }
        if (i?.hasExtra("drumpage") == true) state.drums.page.intValue = i.getIntExtra("drumpage", 0).coerceIn(0, 2)
        if (i?.hasExtra("latch") == true) i.getIntExtra("latch", -1).let { id -> if (id in 0 until com.thorbox.engine.NativeEngine.Fx.COUNT) state.groove.toggleLatch(id, 0.3f, 0.7f) }
        if (i?.getBooleanExtra("dry", false) == true) state.groove.stopAll()
        // recorder test hooks: open the sheet + start / stop a take (the mic permission must already be granted)
        if (i?.getBooleanExtra("recstart", false) == true) { state.showMic.value = true; if (!state.mic.recording.value) state.toggleMicRecording() }
        if (i?.getBooleanExtra("recstop", false) == true && state.mic.recording.value) state.toggleMicRecording()
        i?.getStringExtra("levels")?.let { m -> com.thorbox.app.levels.LevelMode.entries.firstOrNull { it.name == m }?.let(state::setLevels) }
        if (i?.hasExtra("fxxy") == true) state.groove.fxXyMode.value = i.getBooleanExtra("fxxy", false)
        // CI: a synth page (OSC … WIDE) and a factory sound by name
        i?.getStringExtra("synthpage")?.let { n -> com.thorbox.app.synth.SynthPage.entries.firstOrNull { it.name == n }?.let { state.synthPage.value = it } }
        i?.getStringExtra("arm")?.let { n -> com.thorbox.model.ModSource.entries.firstOrNull { it.name == n }?.let { state.synthDesk.armed.value = it.takeIf { s -> s != com.thorbox.model.ModSource.OFF } } }   // CI: ASSIGN armed
        i?.getStringExtra("macro")?.split(',')?.forEach { m -> val (k, x) = m.split(':').mapNotNull(String::toFloatOrNull).takeIf { it.size == 2 } ?: return@forEach
            state.setKnob(com.thorbox.app.synth.SynthPage.MACRO, k.toInt(), x) }                                                              // CI: turn macros, "0:0.9,2:0.2"
        i?.getStringExtra("scope")?.let { n -> com.thorbox.app.ui.ScopeView.entries.firstOrNull { it.name == n }?.let(state.telemetry.wave::show) }   // the synth display's picture
        i?.getStringExtra("synthpreset")?.let { n -> com.thorbox.model.FactoryPresets.synth.firstOrNull { it.name == n.replace('_', ' ') }?.let(state::loadSynthPreset) }
        // CI: the SOUNDS browser. soundfav stars sounds (comma-separated), soundshelf picks a shelf (ALL, FAVS, RECENT, a family, YOURS),
        // soundfind types into FIND, soundtry tries a sound (it plays), `--ez sounds true|false` opens it / goes BACK
        i?.getStringExtra("soundfav")?.let { l -> l.split(',').map { it.trim().replace('_', ' ') }.filter { it.isNotEmpty() }.forEach { state.sounds.setFavorite(it, true) } }
        if (i?.getBooleanExtra("sounds", false) == true) state.sounds.show()
        if (i?.hasExtra("sounds") == true && !i.getBooleanExtra("sounds", false) && state.sounds.open.value) state.sounds.cancel()
        i?.getStringExtra("soundshelf")?.let { s -> com.thorbox.model.Shelf.parse(s)?.let(state.sounds::pickShelf) }
        i?.getStringExtra("soundfind")?.let { q -> state.sounds.query.value = q.replace('_', ' ').trim().uppercase(); state.sounds.initial.value = null }
        i?.getStringExtra("soundtry")?.let { n -> state.presets.allSynth().firstOrNull { it.name == n.replace('_', ' ') }?.let(state.sounds::tryOn) }
        // CI: the KEYS deck's CHORDS layout; chordkey = hold that key (0..11, −1 lets go), chordtype / chordext = buttons
        if (i?.hasExtra("chords") == true) state.chords.layoutChords.value = i.getBooleanExtra("chords", false)
        if (i?.hasExtra("chordtype") == true) i.getIntExtra("chordtype", -1).let { t -> state.chords.setTypes(com.thorbox.app.groove.ChordType.entries.getOrNull(t)?.let { listOf(it) } ?: emptyList()) }
        if (i?.hasExtra("chordext") == true) i.getIntExtra("chordext", -1).let { e -> state.chords.setExts(com.thorbox.app.groove.ChordExt.entries.getOrNull(e)?.let { setOf(it) } ?: emptySet()) }
        if (i?.hasExtra("chordstyle") == true) com.thorbox.app.groove.PlayStyle.entries.getOrNull(i.getIntExtra("chordstyle", 0))?.let(state.chords::setStyle)
        if (i?.hasExtra("chordkey") == true) i.getIntExtra("chordkey", -1).let { k -> if (k in 0..11) state.chords.press(k, 0.85f) else state.chords.stop() }
        if (i?.hasExtra("turntable") == true) state.groove.scratchMode.value = i.getBooleanExtra("turntable", false)   // CI: the SCRATCH deck
        i?.getStringExtra("stageart")?.let { state.scenesOn.value = it != "PETS" }                                    // CI: SCENES / PETS (not saved)
        i?.getStringExtra("scene")?.let { id -> state.setSceneChoice(state.synthTrack.intValue, if (id == "AUTO") null else com.thorbox.model.SceneChoice(id, "", true)) }   // CI: a synth scene by id
        if (i?.hasExtra("meters") == true) state.setMiniMeters(i.getBooleanExtra("meters", false))
        if (i?.hasExtra("controlmap") == true) state.showControllerMap.value = i.getBooleanExtra("controlmap", false)
        if (i?.hasExtra("wifimidi") == true) state.midi.net.setOn(i.getBooleanExtra("wifimidi", false))                  // CI: SET → MIDI with WI-FI MIDI on
        if (i?.hasExtra("padedit") == true) i.getIntExtra("padedit", -1).let { pg -> state.showPadEdit.value = pg >= 0; if (pg >= 0) state.padEditPage.intValue = pg.coerceIn(0, 4) }
        // CI: SAMPLE's scopes. `--ei padedit 0..4` = the PAD scope on TUNE, LOOP, SHAPE, FILTER, MUTE (-1 = SAMPLE); sampletab CHOP / PITCH / SEQ;
        // choosemethod opens the PITCH methods; padsel picks a pad; infinite finds its loop; padhold holds it (-1 lets go); samplekeys opens KEYS on it;
        // padtool COPY / SWAP / MUTE
        i?.getStringExtra("sampletab")?.let { n -> com.thorbox.app.ui.SampleTab.entries.firstOrNull { it.name == n }?.let { state.showPadEdit.value = false; com.thorbox.app.ui.sampleTab.value = it } }
        if (i?.hasExtra("choosemethod") == true) com.thorbox.app.ui.sampleChooser.value =
            if (i.getBooleanExtra("choosemethod", false)) com.thorbox.app.ui.Choosing.METHOD else com.thorbox.app.ui.Choosing.NOTHING
        // CI: PITCH + TIME. `--ei samplekey 9` says the sample is in A minor (the demo break has no key), pitchshift moves it, stretchspeed is percent,
        // pitchface 0 / 1 = the key / the tempo where only one fits, pitchmore its MORE key, pitchreset puts it all back
        if (i?.hasExtra("samplekey") == true) state.pretendKey(i.getIntExtra("samplekey", -1))
        if (i?.hasExtra("pitchshift") == true) state.sampler.setShift(i.getIntExtra("pitchshift", 0))
        if (i?.hasExtra("stretchspeed") == true) state.sampler.setSpeed(i.getIntExtra("stretchspeed", 100) / 100f)
        if (i?.hasExtra("pitchface") == true) com.thorbox.app.ui.pitchTimeFace.value = i.getIntExtra("pitchface", 0)
        if (i?.hasExtra("pitchmore") == true) com.thorbox.app.ui.pitchTimeMore.value = i.getBooleanExtra("pitchmore", false)
        if (i?.getBooleanExtra("pitchreset", false) == true) state.sampler.resetPitchTime()
        if (i?.hasExtra("padsel") == true) state.sampler.selected.intValue = i.getIntExtra("padsel", 0).coerceIn(0, 15)
        if (i?.getBooleanExtra("infinite", false) == true) state.sampler.findLoop(state.sampler.selected.intValue) { sc -> android.util.Log.i("ClamshellSmoke", "infinite: score $sc") }
        if (i?.hasExtra("padhold") == true) i.getIntExtra("padhold", -1).let { p -> if (p in 0..15) state.padDown(p, 0.9f) else for (k in 0..15) state.padUp(k) }
        if (i?.hasExtra("samplekeys") == true) { if (i.getBooleanExtra("samplekeys", false)) state.sampleKeys.open(state.sampler.selected.intValue) else state.sampleKeys.off() }
        i?.getStringExtra("padtool")?.let { n -> state.padTools.clear(); com.thorbox.app.sampler.PadTool.entries.firstOrNull { it.name == n && it != com.thorbox.app.sampler.PadTool.NONE }?.let(state.padTools::toggle) }
        if (i?.hasExtra("mic") == true) state.showMic.value = i.getBooleanExtra("mic", false)
        // `--ez duckdemo true`: DUCK keyed off the drum track's kick, the sampler + synth dipping (BOOM BAP POCKET)
        if (i?.getBooleanExtra("duckdemo", false) == true) state.groove.setDuck {
            com.thorbox.model.DuckSettings(source = state.drumTrack.intValue, sourceSlot = 0,
                targets = (1 shl state.samplerTrack.intValue) or (1 shl state.synthTrack.intValue)).withPreset(com.thorbox.model.DuckPresets.all[0])
        }
        i?.getStringExtra("duckpreset")?.let { n -> com.thorbox.model.DuckPresets.all.firstOrNull { it.name == n.replace('_', ' ') }?.let { p -> state.groove.setDuck { it.withPreset(p) } } }
        // `--ez songdemo true`: patterns 2 and 3 copied from 1, a 4-step song (1 ×2 · 2 · 3) · `--ez keylock true|false`
        if (i?.getBooleanExtra("songdemo", false) == true) {
            val g = state.groove
            g.copyPattern(0, 1); g.copyPattern(0, 2)
            g.song.value = emptyList(); g.addSongStep(0); g.setRepeats(0, 2); g.addSongStep(1); g.addSongStep(2); g.addSongStep(0)
            g.setSongMode(true)
        }
        if (i?.getBooleanExtra("stepdemo", false) == true) {                                // the STEP deck mid-edit, for the screenshots
            val g = state.groove
            state.selectTrackForSteps(g.synthT)
            g.clear(g.synthT)
            g.writeStep(0, intArrayOf(60, 64, 67), 0.9f); g.holdStep(0); g.holdStep(3); g.releaseStep(3, false); g.releaseStep(0, false)
            g.writeStep(4, intArrayOf(62), 0.8f); g.writeStep(6, intArrayOf(65), 0.8f)
            if (!g.stepRec.value) g.toggleStepRec()
            g.stepRecPos.intValue = 8
        }
        // CI: STEPS' two views (`--ez stepsall`), EDIT (`--ei stepsedit <page>`, -1 closes), WHOLE, a pinned step, and patterns of different lengths
        if (i?.hasExtra("stepsall") == true) state.groove.stepsAll.value = i.getBooleanExtra("stepsall", false)
        if (i?.hasExtra("stepswhole") == true) state.groove.stepsWhole.value = i.getBooleanExtra("stepswhole", false)
        if (i?.hasExtra("stepsedit") == true) i.getIntExtra("stepsedit", -1).let { p -> state.groove.stepsEdit.value = p >= 0; if (p >= 0) state.groove.stepsEditPage.intValue = p.coerceIn(0, 4) }
        if (i?.hasExtra("steppin") == true) i.getIntExtra("steppin", -1).let { st -> if (st >= 0) state.groove.pinStep(st) else state.groove.closeStep() }
        if (i?.hasExtra("samplerkeys") == true) state.groove.samplerKeys.value = i.getBooleanExtra("samplerkeys", false)
        if (i?.hasExtra("trackpick") == true) i.getIntExtra("trackpick", 0).let { t -> if (t in state.groove.usedTracks()) state.selectTrackForSteps(t) }
        if (i?.hasExtra("mixpick") == true) state.groove.mixSelected.intValue = i.getIntExtra("mixpick", 0).coerceIn(0, com.thorbox.app.ui.MASTER_STRIP)
        if (i?.hasExtra("polylen") == true) {                                               // lengths that don't match: 12 steps, 2 bars, 1 bar, n bars …
            val n = i.getIntExtra("polylen", 2)
            state.groove.usedTracks().forEachIndexed { k, t -> state.groove.setLength(t, when (k % 4) { 0 -> 12; 1 -> 32; 2 -> 16; else -> n * 16 }) }
            state.groove.usedTracks().forEach { state.groove.diceNotes(it) }
            state.renameTrack(state.groove.usedTracks().last(), "DUSTY RHODES")          // 12 characters, the longest a name gets
        }
        if (i?.hasExtra("eqdemo") == true) {                                                // the EQ page mid-mix, for the screenshots
            val t = i.getIntExtra("eqdemo", -1)
            if (t >= 0 && state.trackKind(t) != com.thorbox.model.TrackKind.EMPTY) {
                state.groove.setEq(t) { com.thorbox.app.groove.TrackEq.classic(hpHz = 70f, hp24 = true, lowDb = 2.5f, lowHz = 110f, midDb = -4f, midHz = 420f, midQ = 1.4f,
                    highDb = 3f, highHz = 9000f, lpHz = 15000f).band(4) { com.thorbox.app.groove.EqBand(true, shape = com.thorbox.app.groove.EqShape.BELL,
                    hz = 2800f, db = -3f, q = 3f, dynDb = -6f, threshDb = -30f) } }
                state.selectTop(TopView.MIX)
            }
            state.mixEq.intValue = t
        }
        i?.getStringExtra("masterpreset")?.let { n -> com.thorbox.app.groove.MasterBus.PRESETS.firstOrNull { it.first == n.replace('_', ' ') }?.let { state.groove.setMasterBus(it.second) } }
        if (i?.getBooleanExtra("demosong", false) == true) state.projects.openDemo(quiet = true)               // CI: the demo song open
        com.thorbox.app.project.ProjectHooks.run(state, i)                                                    // CI: saves (see there)
        if (i?.getBooleanExtra("demobench", false) == true) state.runDemoBench { r ->                          // DEMO BENCH, result to the log
            android.util.Log.i("ClamshellSmoke", String.format(java.util.Locale.US, "demobench: %s, 8 tracks, %.1f s: avg %.1f %% p95 %.1f %% worst block %.1f %% dropouts %d",
                com.thorbox.model.DemoSong.NAME, r.seconds, r.avg * 100f, r.peak * 100f, r.worst * 100f, r.dropouts))
        }
        if (i?.getBooleanExtra("loadtest", false) == true) {                                 // LOAD TEST, result to the log
            state.runLoadTest()
            Thread {
                while (state.loadTest.value == -2f) Thread.sleep(100)
                android.util.Log.i("ClamshellSmoke", "loadtest: heavy 8-track scene = ${(state.loadTest.value * 100f).toInt()} % of one core")
            }.start()
        }
        if (i?.getBooleanExtra("filltracks", false) == true) {                               // every free slot gets a track: synth, drums, sampler, FM in turn
            val kinds = listOf(com.thorbox.model.TrackKind.SYNTH, com.thorbox.model.TrackKind.DRUMS, com.thorbox.model.TrackKind.SAMPLER)
            var k = 0
            while (state.tracks.value.any { it.kind == com.thorbox.model.TrackKind.EMPTY }) {
                val added = if (k % 4 == 3) state.addFmTrack() else state.addTrack(kinds[k % 4 % 3])
                if (added < 0) break
                k++
            }
            state.selectTop(TopView.MIX)
            android.util.Log.i("ClamshellSmoke", "filltracks: ${state.tracks.value.count { it.kind != com.thorbox.model.TrackKind.EMPTY }} tracks")
        }
        // CI: the track bar. track selects one (the screen stays), opentrack opens its sound (B comes back), tracktap is a tap on
        // its tile, mutetrack a hold; flowlog writes down where both screens are
        if (i?.hasExtra("track") == true) state.pickTrack(i.getIntExtra("track", 0))
        if (i?.hasExtra("opentrack") == true) state.selectTrack(i.getIntExtra("opentrack", 0))
        if (i?.hasExtra("tracktap") == true) state.tapTrack(i.getIntExtra("tracktap", 0))
        if (i?.hasExtra("mutetrack") == true) state.toggleTrackMute(i.getIntExtra("mutetrack", 0))
        if (i?.getBooleanExtra("flowlog", false) == true)
            android.util.Log.i("ClamshellSmoke", "flow: ${state.topView.value} ${state.deck.value} ${state.selectedTrack}")
        i?.getStringExtra("layout")?.let { if (it in listOf("AUTO", "PAGES", "SPLIT")) state.singleLayout.value = it }   // not saved
        if (i?.hasExtra("page") == true) state.singlePage.value = i.getIntExtra("page", 0).coerceIn(0, 1)
        if (i?.hasExtra("instpicker") == true) {                                             // PHOSPHOR's instrument picker (-2 closes it)
            state.instrumentPicker.intValue = i.getIntExtra("instpicker", PICKER_CLOSED)
            if (state.instrumentPicker.intValue != PICKER_CLOSED) state.selectTop(TopView.MIX)
            android.util.Log.i("ClamshellSmoke", "instpicker -> ${state.instrumentPicker.intValue}, view ${state.topView.value}")
        }
        if (i?.hasExtra("stems") == true) {                                                  // STEMS sheet for a track (-1 closes it)
            val t = i.getIntExtra("stems", -1)
            if (t >= 0) { state.selectTop(TopView.SAMPLER); state.stems.open(t) } else state.stems.close()
        }
        if (i?.getBooleanExtra("stemsgo", false) == true) state.stems.split(state.stems.sheet.intValue.takeIf { it >= 0 } ?: state.samplerTrack.intValue)
        if (i?.getBooleanExtra("stemstracks", false) == true) state.stems.sheet.intValue.takeIf { it >= 0 }?.let { state.stems.toTracks(it) }
        if (i?.hasExtra("master") == true) { state.showMaster.value = i.getBooleanExtra("master", false); if (state.showMaster.value) state.selectTop(TopView.MIX) }
        if (i?.hasExtra("resample") == true) state.exporter.showResample.value = i.getBooleanExtra("resample", false)
        if (i?.getBooleanExtra("resamplego", false) == true) {                                  // RESAMPLE with the sheet's choices
            state.exporter.showResample.value = false
            state.exporter.startResample(state.exporter.resample.value)?.let { android.util.Log.w("Thorbox", "resample refused: $it") }
        }
        if (i?.hasExtra("keylock") == true) state.setLockAll(i.getBooleanExtra("keylock", false))
        if (i?.hasExtra("keysheet") == true) state.showKeySheet.value = i.getBooleanExtra("keysheet", false)
        if (i?.hasExtra("exportsheet") == true) state.exporter.showSheet.value = i.getBooleanExtra("exportsheet", false)
        // `--es exportnow pattern|song[-flac][-stems][-fx][-midi]`: start an export right away (CI checks the files)
        i?.getStringExtra("exportnow")?.let { k ->
            val o = com.thorbox.app.export.Exporter.Options(
                what = if (k.contains("song")) com.thorbox.app.export.Exporter.What.SONG else com.thorbox.app.export.Exporter.What.PATTERN, loops = 2,
                format = if (k.contains("flac")) com.thorbox.app.export.Exporter.Format.FLAC else com.thorbox.app.export.Exporter.Format.WAV,
                stems = k.contains("stems"), fxOnStems = k.contains("fx"), midi = k.contains("midi"))
            state.exporter.start(o)?.let { android.util.Log.w("Thorbox", "export: not started: $it") }
        }
        // LIVE: `--ez live true|false`, its page, a pattern queued on the next line, DROP / FILL held, a BUILD, a ROLL, tracks muted now, a stored mix
        if (i?.hasExtra("live") == true) { if (i.getBooleanExtra("live", false)) state.stage.enter() else state.stage.exit() }
        i?.getStringExtra("livepage")?.let { n -> com.thorbox.app.live.LivePage.entries.firstOrNull { it.name == n }?.let { if (it != state.stage.page.value) state.stage.show(it) } }
        i?.getStringExtra("livequant")?.let { n -> state.stage.patternQuant.value = com.thorbox.app.live.Quant.parse(n, com.thorbox.app.live.Quant.END) }
        if (i?.hasExtra("livequeue") == true) i.getIntExtra("livequeue", 0).let { p -> if (p in 0 until 16) state.stage.padDown(p) }
        if (i?.hasExtra("livemute") == true) i.getIntExtra("livemute", 0).let { t -> if (t in 0 until com.thorbox.model.TRACK_COUNT) state.stage.trackDown(t) }
        if (i?.hasExtra("jam") == true && state.live.jam.value != i.getBooleanExtra("jam", false)) state.live.toggleJam()       // REC JAM
        if (i?.hasExtra("livedrop") == true) state.stage.drop(i.getBooleanExtra("livedrop", false))
        if (i?.hasExtra("livefill") == true) state.stage.fill(i.getBooleanExtra("livefill", false))
        if (i?.getBooleanExtra("livebuild", false) == true) state.stage.build()
        if (i?.hasExtra("liveroll") == true) state.stage.rollOnly(i.getIntExtra("liveroll", 0))
        if (i?.hasExtra("livestore") == true) i.getIntExtra("livestore", 0).let { m -> if (m in 0 until com.thorbox.app.live.LiveController.MIXES) state.stage.store(m) }
        com.thorbox.app.live.StageHooks.run(state, i, resources.configuration.smallestScreenWidthDp < 600)       // CI: a hand on the record, VIEW, MAKE A BEAT (see there)
        if (i?.hasExtra("toponly") == true) topOnly.value = i.getBooleanExtra("toponly", false)
        if (i?.hasExtra("deckonly") == true) deckOnly.value = i.getBooleanExtra("deckonly", false)
        if (i?.getBooleanExtra("play", false) == true && !state.groove.playing.value) state.groove.togglePlay()
        if (i?.hasExtra("play") == true && !i.getBooleanExtra("play", true) && state.groove.playing.value) state.groove.togglePlay()
    }

    override fun onStart() {
        super.onStart()
        state.startEngine()
        screens.start()
    }

    // Another app or the power key may be next, and after that the system may close the app: save now, without waiting
    override fun onPause() { state.projects.flush(wait = false); super.onPause() }

    override fun onStop() {
        screens.stop()
        state.stopEngine()   // M4 (transport) moves the engine into a foreground Service so audio survives this
        super.onStop()
    }

    // androidx.core marks ComponentActivity.dispatchKeyEvent @RestrictTo, so lint flags the plain
    // super call. It's a known false positive: we only forward to the framework implementation.
    @android.annotation.SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        state.input.onKey(event) || super.dispatchKeyEvent(event)

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean { state.stir(); return super.dispatchTouchEvent(ev) }

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean =
        state.input.onGenericMotion(ev) || super.dispatchGenericMotionEvent(ev)
}

/** Full-screen: hide status + navigation bars (swipe to peek). Call after setContent/setContentView. */
fun android.app.Activity.hideSystemBars() {
    window.decorView   // forces the DecorView to exist, so the controller below is never null-backed
    window.insetsController?.let {
        it.hide(WindowInsets.Type.systemBars())
        it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }
}
