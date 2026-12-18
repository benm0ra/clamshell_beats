// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.AppState
import java.util.Locale
import androidx.compose.runtime.getValue

private val defaultsRev = androidx.compose.runtime.mutableIntStateOf(0)

/**
 * SETTINGS (the rail's SET button): everything that isn't music, in seven pages.
 *   PROJECTS  the current project (save, save as new, new) and every saved one (open, rename, copy, delete)
 *   LOOK      glass, the meters strip, hints, 120 Hz, SWAP SCREENS
 *   DEFAULTS  the tempo / swing / key / click a fresh launch starts with
 *   AUDIO     output / input device, the metronome (sound, level, accent, count-in)
 *   MIDI      controllers in, SYNC IN, the device the app plays, CLOCK OUT, track channels
 *   CONTROLS  the NAV cursor, tilt, the controller map, the welcome tour
 *   SYSTEM    audio engine status, diagnostics + logs, version, UPDATES (the app updates itself from GitHub)
 * Every row is a big button or a plain read-out: no nested menus, nothing hidden behind a long-press.
 */
@Composable
fun SettingsSheet(state: AppState, modifier: Modifier = Modifier) {
    val tab = state.settingsTab.intValue
    Column(modifier.sheet { state.showSettings.value = false }.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val ph = Tb.palette.phosphor
        Row(Modifier.fillMaxWidth().height(if (ph) 44.dp else 40.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (ph) 4.dp else 6.dp)) {
            // one look: the SET key in the top bar already says where you are, so the title makes room for the tabs
            if (LocalWide.current && !ph) Text("SETTINGS", style = Type.title, modifier = Modifier.padding(end = 6.dp))
            // tabs share the row by their names' length (one look: 12 sp is the floor, so long names get more room)
            listOf("PROJECTS", "LOOK", "DEFAULTS", "AUDIO", "MIDI", "CONTROLS", "SYSTEM").forEachIndexed { i, name ->
                HwButton(name, Modifier.weight(if (ph) name.length.coerceAtLeast(4).toFloat() else 1f).fillMaxHeight(), minHeight = if (ph) 44.dp else 38.dp,
                    fontSize = if (ph) 13 else 12, hPad = if (ph) 2.dp else 4.dp, active = tab == i, accent = Tb.Key) { state.settingsTab.intValue = i }
            }
            HwButton("✕", Modifier.width(48.dp).fillMaxHeight(), minHeight = if (ph) 44.dp else 38.dp, fontSize = 14) { state.showSettings.value = false }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (tab) {
                0 -> ProjectsPage(state)
                1 -> LookPage(state)
                2 -> DefaultsPage(state)
                3 -> AudioPage(state)
                4 -> MidiPage(state)
                5 -> ControlsPage(state)
                else -> SystemPage(state)
            }
        }
    }
}

@Composable
private fun SettingRow(title: String, detail: String, content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().height(52.dp).background(Tb.Panel, RoundedCornerShape(10.dp)).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Tb.Text, fontWeight = FontWeight.Black, fontSize = 13.sp, letterSpacing = 1.sp)
            Text(detail, color = Tb.Muted, fontSize = 11.sp, maxLines = 1)
        }
        content()
    }
}

@Composable
private fun OnOff(on: Boolean, label: String = if (on) "ON" else "OFF", onToggle: () -> Unit) =
    HwButton(label, Modifier.width(96.dp), minHeight = 38.dp, fontSize = 12, active = on, accent = Tb.Good, onClick = onToggle)

@Composable
private fun LookPage(state: AppState) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // one look now (the dotted-out PHOSPHOR), so no theme picker
        androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
        // four compact tiles (title over its button): side-by-side rows squeezed the titles to nothing on narrow screens
        Row(Modifier.fillMaxWidth().height(70.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LookTile("METERS", "Master peak · RMS · spectrum · wave · scope, across the top", Modifier.weight(1f)) {
                OnOffFill(state.miniMeters.value) { state.setMiniMeters(!state.miniMeters.value) }
            }
            LookTile("HINTS", "The strip that explains what you just touched", Modifier.weight(1f)) {
                OnOffFill(Info.enabled.value) { state.setHints(!Info.enabled.value) }
            }
            LookTile("GLASS", "Frosted panels + the aurora behind them: FULL · SUBTLE · OFF", Modifier.weight(1f)) {
                HwButton(state.glass.value.name, Modifier.fillMaxWidth(), minHeight = 36.dp, fontSize = 12, active = true, accent = Tb.EncBlue) { state.cycleGlass() }
            }
            LookTile("120 HZ", "Animate at the screen's full rate. Off: 60 fps, easier on the battery", Modifier.weight(1f)) {
                OnOffFill(state.fullRateAnim.value) { state.setFullRateAnim(!state.fullRateAnim.value) }
            }
            LookTile("LAYOUT", "One screen (a phone): PAGES gives SHAPE and PLAY a full screen each; SPLIT shows both; AUTO picks PAGES on phones. Now: ${state.singleLayout.value}", Modifier.weight(1f)) {
                HwButton(state.singleLayout.value, Modifier.fillMaxWidth(), minHeight = 36.dp, fontSize = 12) {
                    state.setSingleLayout(when (state.singleLayout.value) { "AUTO" -> "PAGES"; "PAGES" -> "SPLIT"; else -> "AUTO" })
                }
            }
            LookTile("SWAP SCREENS", "Pads and keys on the other screen. For two same-size screens (a Retroid Pocket with the Dual Screen Add-On): the one in your hands should be the one you play", Modifier.weight(1f)) {
                OnOffFill(state.swapScreens.value) { state.setSwapScreens(!state.swapScreens.value) }
            }
        }
    }
}

/** A LOOK setting: its name over its control; the long explanation goes to the hint strip when you touch it. */
@Composable
private fun LookTile(title: String, detail: String, modifier: Modifier, content: @Composable () -> Unit) {
    Column(modifier.fillMaxHeight().background(Tb.Panel, RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FitText(title, androidx.compose.ui.text.TextStyle(color = Tb.Text, fontWeight = FontWeight.Black, fontSize = 12.sp, letterSpacing = 1.sp), minSize = 8f)
        Box(Modifier.fillMaxWidth().pointerInput(detail) {
            awaitPointerEventScope { while (true) { val e = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial); if (e.changes.any { it.pressed && !it.previousPressed }) Info.toast(title, detail) } }
        }) { content() }
    }
}

@Composable
private fun OnOffFill(on: Boolean, onToggle: () -> Unit) =
    HwButton(if (on) "ON" else "OFF", Modifier.fillMaxWidth(), minHeight = 36.dp, fontSize = 12, active = on, accent = Tb.Good, onClick = onToggle)

@Composable
private fun DefaultsPage(state: AppState) {
    val g = state.groove.groove.value
    val k = state.groove.scale.value
    defaultsRev.intValue                                   // re-read after SAVE / CLEAR
    val saved = state.startDefaults()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("What a fresh launch starts with. Set the tempo, swing, key and click the way you like them, then save.",
            color = Tb.Muted, fontSize = 12.sp)
        SettingRow("NOW", String.format(Locale.US, "%.1f BPM · swing %d%% · %s %s%s · click %s", g.bpm, (g.swing * 100).toInt(),
            k.root.name.replace("s", "#"), k.mode.name.lowercase(), if (k.followSample) " (follows samples)" else "", if (g.metronome) "on" else "off")) {
            HwButton("SAVE AS DEFAULT", minHeight = 38.dp, fontSize = 12, active = true, accent = Tb.Good) { state.saveStartDefaults(); defaultsRev.intValue++ }
        }
        SettingRow("SAVED", saved?.let {
            String.format(Locale.US, "%.1f BPM · swing %d%% · %s %s%s · click %s", it.bpm, (it.swing * 100).toInt(),
                it.root.name.replace("s", "#"), it.mode.name.lowercase(), if (it.follow) " (follows samples)" else "", if (it.click) "on" else "off")
        } ?: "Nothing saved: starts at 90 BPM, straight, C minor") {
            HwButton("CLEAR", minHeight = 38.dp, fontSize = 12, enabled = saved != null) { state.clearStartDefaults(); defaultsRev.intValue++ }
        }
    }
}

@Composable
private fun ControlsPage(state: AppState) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingRow("NAV CURSOR", "SELECT + A. D-pad moves a cursor over every control on both screens · A press (hold = hold) · A on a knob grabs it, on a pad grid enters it · B back") {
            OnOff(state.input.navMode.value) { state.input.setNav(!state.input.navMode.value) }
        }
        SettingRow("START IN NAV", "On: the buttons drive the screens when the app opens. Off: they start in PLAY (the instrument)") {
            OnOff(state.navDefault.value) { state.setNavDefault(!state.navDefault.value) }
        }
        SettingRow("TILT", "Lean the Thor to steer the effect you hold; shake to roll the dice") {
            OnOff(state.tilt.enabled.value) { state.tilt.setEnabled(!state.tilt.enabled.value) }
        }
        if (state.tilt.available) SettingRow("TILT RANGE", "How far you lean to sweep an effect half the pad either way: 15° (small moves), 30° or 45°") {
            HwButton("${state.tilt.rangeDeg.intValue}°", Modifier.width(96.dp), minHeight = 38.dp, fontSize = 12, active = true) { state.tilt.cycleRange() }
        }
        if (com.thorbox.app.io.Haptics.available) SettingRow("HAPTICS", "A tap under your finger on pads and keys, steps, and a fader passing 0 dB. LIGHT or STRONG") {
            val h = com.thorbox.app.io.Haptics.level.value
            HwButton(h.name, Modifier.width(96.dp), minHeight = 38.dp, fontSize = 12, active = h != com.thorbox.app.io.Haptics.Level.OFF) { com.thorbox.app.io.Haptics.cycle() }
        }
        SettingRow("CONTROLLER MAP", "Hold SELECT anywhere to see what every button does right now") {
            OnOff(state.showControllerMap.value, if (state.showControllerMap.value) "SHOWN" else "SHOW") {
                state.showControllerMap.value = !state.showControllerMap.value
                if (state.showControllerMap.value) state.showSettings.value = false
            }
        }
        SettingRow("WELCOME TOUR", "The intro from the first launch") {
            HwButton("OPEN", Modifier.width(96.dp), minHeight = 38.dp, fontSize = 12) { state.showSettings.value = false; state.showWelcome.value = true }
        }
    }
}

@Composable
private fun SystemPage(state: AppState) {
    val stats by state.stats.collectAsState()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingRow("AUDIO", stats?.let {
            val bufMs = it.bufferFrames * 1000.0 / it.sampleRate.coerceAtLeast(1)
            String.format(Locale.US, "%d Hz · buffer %d frames (%.1f ms) · %s · %d dropouts%s", it.sampleRate, it.bufferFrames, bufMs,
                if (it.exclusive) "exclusive (fast path)" else "shared", it.xruns,
                if (it.latencyMs > 0) String.format(Locale.US, " · %.0f ms out", it.latencyMs) else "")
        } ?: "engine not running") {}
        val (avg, peak) = state.dspLoad.value
        SettingRow("DSP LOAD", String.format(Locale.US, "%.0f %% now · %.0f %% peak (of the time each audio block may take; dropouts start near 100 %%)", avg * 100f, peak * 100f)) {}
        val lt = state.loadTest.value
        SettingRow("LOAD TEST", when {
            lt == -2f -> "Rendering a heavy 8-track scene (FM and VA pads in unison, bass, drums, reverb, echo)…"
            lt < 0f -> "How much this device copes with: a heavy 8-track scene, rendered quietly in the background. Your project isn't touched."
            else -> String.format(Locale.US, "Heavy 8-track scene: %.0f %% of one core. %s", lt * 100f, when {
                lt < 0.35f -> "Plenty of headroom."
                lt < 0.65f -> "Fine; very busy songs may get close."
                else -> "Tight: go easy on UNISON, chords and effects."
            })
        }) {
            HwButton(if (lt == -2f) "…" else "RUN", Modifier.width(96.dp), minHeight = 38.dp, fontSize = 12, enabled = lt != -2f) { state.runLoadTest() }
        }
        val db = state.demoBench.value
        SettingRow("DEMO BENCH", when {
            state.demoBenchRunning.value -> "Playing the demo song for 8 bars and watching the load…"
            db == null -> "The demo song's real cost here: opens it (your project is saved first), plays 8 bars and measures the audio engine live."
            else -> String.format(Locale.US, "${com.thorbox.model.DemoSong.NAME}: %.0f %% average, %.0f %% at its busiest, %s. %s", db.avg * 100f, db.peak * 100f,
                if (db.dropouts == 0) "no dropouts" else "${db.dropouts} dropout" + (if (db.dropouts > 1) "s" else ""),
                when { db.dropouts > 0 || db.peak > 0.9f -> "At the limit: lower UNISON or effects."; db.peak > 0.6f -> "Fine, with some headroom."; else -> "Plenty of headroom." })
        }) {
            HwButton(if (state.demoBenchRunning.value) "…" else "RUN", Modifier.width(96.dp), minHeight = 38.dp, fontSize = 12,
                enabled = !state.demoBenchRunning.value) { state.runDemoBench() }
        }
        SettingRow("DEMO SONG", "${com.thorbox.model.DemoSong.NAME}: 8 tracks of boom bap (break, two kits, keys, bass, organ, vibes, strings). Opens as a new project; yours is saved first.") {
            HwButton("OPEN", Modifier.width(96.dp), minHeight = 38.dp, fontSize = 12) { state.projects.openDemo() }
        }
        SettingRow("DIAGNOSTICS", "Live engine, input and sensor read-outs, with SAVE LOG / SHARE LOG") {
            OnOff(state.showDiagnostics.value, if (state.showDiagnostics.value) "SHOWN" else "SHOW") {
                state.showDiagnostics.value = !state.showDiagnostics.value
                if (state.showDiagnostics.value) state.showSettings.value = false
            }
        }
        SettingRow("VERSION", "${com.thorbox.app.BuildConfig.VERSION_NAME}${if (com.thorbox.app.BuildConfig.DEBUG) " · debug build" else ""}") {}
        if (com.thorbox.app.BuildConfig.SELF_UPDATE) UpdateRows(state)            // the Play build has none: Play updates it
    }
}

/**
 * UPDATES: this build, the newest dev build, and one key that does the next step: CHECK → GET (downloads with
 * progress, checked) → INSTALL (saves the project, then Android's installer replaces the app, keeping your
 * projects). AUTO CHECK looks once each launch.
 */
@Composable
private fun UpdateRows(state: AppState) {
    val u = state.updater
    val ph = u.phase.value
    val result = com.thorbox.app.update.Updater.lastResult.value
    val detail = when {
        result.isNotEmpty() && ph == com.thorbox.app.update.Updater.Phase.INSTALLING -> result
        ph == com.thorbox.app.update.Updater.Phase.DOWNLOADING -> "Downloading… ${(u.progress.floatValue * 100).toInt()}%"
        u.message.value.isNotEmpty() -> u.message.value
        else -> "This build ${u.current}" + (if (u.latest.value.isNotEmpty()) " · newest ${u.latest.value}" else "")
    }
    SettingRow("UPDATES", detail) {
        val (label, act) = when (ph) {
            com.thorbox.app.update.Updater.Phase.AVAILABLE -> "GET" to { u.download() }
            com.thorbox.app.update.Updater.Phase.DOWNLOADING -> "${(u.progress.floatValue * 100).toInt()}%" to {}
            com.thorbox.app.update.Updater.Phase.READY -> "INSTALL" to { u.install { state.projects.save() } }
            com.thorbox.app.update.Updater.Phase.CHECKING, com.thorbox.app.update.Updater.Phase.INSTALLING -> "…" to {}
            else -> "CHECK" to { u.check() }
        }
        HwButton(label, Modifier.width(110.dp).fillMaxHeight(), minHeight = 40.dp, fontSize = 13, active = ph == com.thorbox.app.update.Updater.Phase.AVAILABLE || ph == com.thorbox.app.update.Updater.Phase.READY,
            accent = Tb.Key) { act() }
    }
    SettingRow("CHANNEL", if (u.beta.value) "BETA: tagged releases only (for testers)" else "DEV: every build that passes CI (newest, least tested)") {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            HwButton("BETA", Modifier.width(72.dp).fillMaxHeight(), minHeight = 40.dp, fontSize = 12, active = u.beta.value, accent = Tb.Key) { if (!u.beta.value) u.setBeta(true) }
            HwButton("DEV", Modifier.width(72.dp).fillMaxHeight(), minHeight = 40.dp, fontSize = 12, active = !u.beta.value, accent = Tb.Warn) { if (u.beta.value) u.setBeta(false) }
        }
    }
    SettingRow("AUTO CHECK", "Look for a newer build once each launch (only reads github.com)") {
        OnOff(u.autoCheck.value) { u.setAuto(!u.autoCheck.value) }
    }
}
