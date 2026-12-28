// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui.phosphor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.AppState
import com.thorbox.app.input.navClickable
import com.thorbox.app.ui.HwButton
import com.thorbox.app.ui.Info
import com.thorbox.app.ui.scenes.DemoMachine
import com.thorbox.app.ui.scenes.synthFits
import com.thorbox.app.ui.scenes.SceneCatalog
import com.thorbox.app.ui.sheet
import com.thorbox.model.FactoryPresets
import com.thorbox.model.SynthCategory
import com.thorbox.model.TRACK_COUNT
import com.thorbox.model.TrackKind
import com.thorbox.model.guessCategory

/** What a track's character wears right now: its sound family, kit or sample source. */
fun accessoryFor(state: AppState, t: Int): Pair<Accessory, Array<IntArray>?> = when (state.trackKind(t)) {
    TrackKind.SYNTH -> Accessory.of(guessCategory(state.synthPatchFor(t))) to null
    TrackKind.DRUMS -> {
        val name = state.drumsFor(t).kit.value.name
        Accessory.KIT to Accessory.kitBadge(FactoryPresets.kits.indexOfFirst { it.name == name })
    }
    TrackKind.SAMPLER -> when (state.sampleSource.getOrNull(t)) { 1 -> Accessory.MIC; 2 -> Accessory.LOOP; else -> Accessory.CRATE } to null
    TrackKind.EMPTY -> Accessory.NONE to null
}

/**
 * A track's character in its display window (a black well), moving with the track: [track] = -1 is the
 * MASTER (THE GOAT, who reports clipping). Redrawn every frame in the draw phase only; nothing recomposes.
 */
@Composable
fun CharacterWindow(state: AppState, track: Int, selected: Boolean, modifier: Modifier, onClick: (() -> Unit)?) {
    val g = state.groove
    val tel = state.telemetry
    val kind = if (track < 0) TrackKind.EMPTY else state.trackKind(track)
    // a synth track in FM mode is Pollo Asada's
    val ch = if (track < 0) Character.GOAT
        else if (kind == TrackKind.SYNTH) engineCharacter(engineOf(state.synthPatchFor(track))) else Character.of(kind)
    val field = remember(ch) { DotField(Character.W, Character.H, tauMs = 62f).apply { crewPalette(ch) } }
    val paints = remember(ch) { DotPaints(0.74f) }
    val pose = remember { Pose() }
    val clock = remember(ch) { floatArrayOf(0f, -1f) }                         // [last frame time, last clip time]
    val (acc, badge) = if (track < 0) Accessory.NONE to null else accessoryFor(state, track)
    val label = if (track < 0) "master" else "${state.tracks.value.getOrNull(track)?.name ?: ""}: ${ch.instrument}, pick an instrument"
    Canvas(
        modifier.clip(RoundedCornerShape(10.dp)).background(Ph.Void)
            .then(if (onClick != null) Modifier.navClickable(label = label) { Info.show(if (track < 0) "MASTER" else "INSTRUMENT"); onClick() } else Modifier)
    ) {
        tel.frame.longValue                                        // redraw each frame
        val now = tel.timeSec
        val dt = ((now - clock[0]) * 1000f).coerceIn(0f, 100f); clock[0] = now
        val chan = if (track >= 0) g.channels.value.getOrNull(track) else null
        val mi = if (track < 0) 2 * TRACK_COUNT else 2 * track
        val level = maxOf(g.meters.getOrElse(mi) { 0f }, g.meters.getOrElse(mi + 1) { 0f })
        if (level >= 0.999f) clock[1] = now
        val clipping = now - clock[1] < 0.6f
        val muted = chan?.mute == true
        val empty = track >= 0 && kind == TrackKind.EMPTY
        val playing = g.playing.value
        val live = playing && !muted && !empty && (track < 0 || level > 0.003f)
        val beats = g.loopTick / com.thorbox.model.PPQN
        Moves.pose(pose, ch, beats, live, now, (track + 2) * 1.3f)
        val eyes = when { muted -> Eyes.CLOSED; clipping -> Eyes.RECORD; empty -> Eyes.DIM; chan?.solo == true -> Eyes.ACCENT; else -> Eyes.NORMAL }
        val k = when { empty -> 0.5f; muted -> 0.3f; selected || track < 0 -> 1f; else -> 0.86f }
        field.clear()
        Moves.paint(field, ch, acc, badge, pose, eyes, k)
        field.step(dt)
        val pitch = minOf(size.width / (Character.W + 2), size.height / (Character.H + 2))   // a dot of margin
        val ox = (size.width - pitch * Character.W) / 2f; val oy = (size.height - pitch * Character.H) / 2f
        field.draw(this, Offset(ox, oy), pitch, paints)
    }
}

/** A character outside any track (the picker): idles, or plays its move when [moving]. */
@Composable
fun CharacterArt(state: AppState, ch: Character, acc: Accessory, badge: Array<IntArray>?, moving: Boolean, k: Float, modifier: Modifier, seed: Float = 0f) {
    val tel = state.telemetry
    val field = remember(ch) { DotField(Character.W, Character.H, tauMs = 62f).apply { crewPalette(ch) } }
    val paints = remember(ch) { DotPaints(0.74f) }
    val pose = remember { Pose() }
    val clock = remember { FloatArray(1) }
    Canvas(modifier) {
        tel.frame.longValue
        val now = tel.timeSec
        val dt = ((now - clock[0]) * 1000f).coerceIn(0f, 100f); clock[0] = now
        val bpm = state.groove.groove.value.bpm
        Moves.pose(pose, ch, (now * bpm / 60.0), moving, now, seed)
        field.clear()
        Moves.paint(field, ch, acc, badge, pose, Eyes.NORMAL, k)
        field.step(dt)
        val pitch = minOf(size.width / (Character.W + 2), size.height / (Character.H + 2))   // a dot of margin
        field.draw(this, Offset((size.width - pitch * Character.W) / 2f, (size.height - pitch * Character.H) / 2f), pitch, paints)
    }
}

/** One instrument's starting points in the picker. */
private data class Start(
    val name: String, val acc: Accessory, val badge: Array<IntArray>? = null,
    /** What HEAR plays (null: nothing to hear before choosing, e.g. the mic). */
    val synth: ((AppState) -> com.thorbox.model.SynthPatch?)? = null, val kit: com.thorbox.model.DrumKit? = null,
    val apply: (AppState, Int) -> Unit,
)

/** Pollo Asada's starting points: the FM sounds (a synth track in FM mode). */
private fun fmStarts(state: AppState): List<Start> = categoryStarts(state, SynthCategory.FM)

private fun categoryStarts(state: AppState, c: SynthCategory): List<Start> =
    state.presets.allSynth().filter { it.category == c }.take(9).map { p ->
        Start(p.name.lowercase(), Accessory.NONE, synth = { _ -> p.patch }) { s, _ -> s.loadSynthPreset(p) }
    }

/** A synth track's engine as the picker sees it: 0 analog (Cool Cat), 1 FM (Pollo Asada), 2 KEYS (Velvet Capy). */
internal fun engineOf(p: com.thorbox.model.SynthPatch) = if (p.keys.on) 2 else if (p.fm.on) 1 else 0
internal fun engineCharacter(eng: Int) = when (eng) { 1 -> Character.ROOSTER; 2 -> Character.CAPYBARA; else -> Character.CAT }
private fun engineStarts(state: AppState, eng: Int) = when (eng) { 1 -> fmStarts(state); 2 -> categoryStarts(state, SynthCategory.ELECTRIC); else -> startsFor(TrackKind.SYNTH) }
/** The plain name of a card, and the machine that stands for it, when SCENES is picked in SET → LOOK. */
private fun plainName(kind: TrackKind, eng: Int) = if (kind != TrackKind.SYNTH) kind.label.uppercase() else when (eng) { 1 -> "FM"; 2 -> "KEYS"; else -> "ANALOG" }
private fun cardScene(kind: TrackKind, eng: Int) = when (kind) {
    TrackKind.SYNTH -> when (eng) { 1 -> "spiro"; 2 -> "divers"; else -> "rope" }
    TrackKind.DRUMS -> "neighbours"
    else -> "splicer"
}
private fun engineName(eng: Int) = when (eng) { 1 -> "fm synth"; 2 -> "keys synth"; else -> "analog synth" }

private fun startsFor(kind: TrackKind): List<Start> = when (kind) {
    TrackKind.SYNTH -> listOf(SynthCategory.KEYS, SynthCategory.PAD, SynthCategory.BASS, SynthCategory.LEAD, SynthCategory.PLUCK,
        SynthCategory.SUB808, SynthCategory.WEIRD).map { c ->
        Start(c.label.lowercase(), Accessory.of(c), synth = { s -> s.presets.allSynth().firstOrNull { it.category == c }?.patch }) { s, _ ->
            s.presets.allSynth().firstOrNull { it.category == c }?.let { s.loadSynthPreset(it) }
        }
    } + Start("random", Accessory.WEIRD) { s, _ -> s.diceSynth() }
    TrackKind.DRUMS -> FactoryPresets.kits.take(8).mapIndexed { i, k ->
        Start(k.name.lowercase(), Accessory.KIT, Accessory.kitBadge(i), kit = k.kit) { s, t -> s.drumsFor(t).loadKit(k) }
    }
    TrackKind.SAMPLER -> listOf(
        Start("library", Accessory.CRATE) { s, _ -> s.selectTop(com.thorbox.app.TopView.SAMPLER) },
        Start("mic", Accessory.MIC) { s, _ -> s.openMic() },
        Start("resample", Accessory.LOOP) { s, t ->
            s.exporter.resample.value = s.exporter.resample.value.copy(target = t); s.exporter.showResample.value = true
        },
    )
    TrackKind.EMPTY -> emptyList()
}

private fun blurb(kind: TrackKind) = when (kind) {
    TrackKind.SAMPLER -> "one sample, chopped across 16 pads"
    TrackKind.SYNTH -> "two oscillators, filter, lfo: keys to 808s"
    TrackKind.DRUMS -> "16-voice drum synth with a dusty bus"
    TrackKind.EMPTY -> "an empty track, ready for later"
}

/**
 * The instrument picker: a character-select screen for track [t] (-1 = a new track in the first empty
 * slot). Highlight a character to see its starting sounds; USE switches the instrument (one undo step)
 * and applies the starting sound. Switching between SAMPLER and DRUMS keeps the pattern (both are 16
 * pads); to or from SYNTH asks KEEP NOTES or CLEAR.
 */
@Composable
fun InstrumentPicker(state: AppState, t: Int, onDone: () -> Unit, modifier: Modifier = Modifier) {
    val current = if (t >= 0) state.trackKind(t) else TrackKind.EMPTY
    val currentEng = if (t >= 0 && current == TrackKind.SYNTH) engineOf(state.synthPatchFor(t)) else 0
    var pick by remember(t) { mutableStateOf(if (current == TrackKind.EMPTY) TrackKind.DRUMS else current) }
    /** Which synth engine is picked (Pollo Asada = FM, Velvet Capy = KEYS); 0 for every other instrument. */
    var eng by remember(t) { mutableStateOf(currentEng) }
    val fm = eng != 0
    val scenes = state.scenesOn.value
    var start by remember(t) { mutableStateOf<String?>(null) }
    var asking by remember(t) { mutableStateOf(false) }
    val trackName = if (t >= 0) state.tracks.value.getOrNull(t)?.name ?: "" else "new track"
    val starts = if (fm) engineStarts(state, eng) else startsFor(pick)
    val pickName = if (fm) engineName(eng) else pick.label.lowercase()
    val chosen = starts.firstOrNull { it.name == start }
    val lockedReason = if (t >= 0 && pick != current && current != TrackKind.EMPTY && !state.canSwitchInstrument(t))
        "the only ${current.label.lowercase()} track: add another ${current.label.lowercase()} first" else null
    val needsAsk = t >= 0 && pick != current && (current == TrackKind.SYNTH) != (pick == TrackKind.SYNTH) &&
        current != TrackKind.EMPTY && state.groove.clips.value.getOrNull(t)?.notes?.isNotEmpty() == true

    // HEAR plays on this track if it's already that kind, else on the first unmuted track that is
    val hearOn = if (t >= 0 && current == pick) t else state.tracks.value.indices.firstOrNull { i ->
        state.trackKind(i) == pick && state.groove.channels.value.getOrNull(i)?.mute != true }
    val canHear = hearOn != null && chosen != null && (chosen.synth != null || chosen.kit != null)
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { state.auditionStop() } }

    fun commit(keep: Boolean) {
        state.auditionStop()
        val target = if (t >= 0) { if (pick != current) state.switchInstrument(t, pick, keep); t } else state.addTrack(pick)
        if (target >= 0) {
            state.selectTrack(target)
            // FM with no sound picked: start on FM PIANO, so the track is in FM mode either way
            // a synth engine with no sound picked: its first starting point, so the track really is on that engine
            val apply = chosen?.apply ?: if (pick == TrackKind.SYNTH && (t < 0 || eng != currentEng || current != TrackKind.SYNTH) && eng != 0) engineStarts(state, eng).firstOrNull()?.apply
                else if (pick == TrackKind.SYNTH && t >= 0 && current == TrackKind.SYNTH && currentEng != 0 && eng == 0) startsFor(TrackKind.SYNTH).firstOrNull()?.apply else null
            apply?.invoke(state, target)
            val engTag = if (eng == 2) "KEYS" else "FM"
            if (fm && t < 0) state.renameTrack(target, engTag)
            Info.show(if (fm) engTag else pick.label)
        }
        onDone()
    }

    // Wide and short, to fit the Thor's top screen: the characters on the left, their starting
    // points (scrolling if there are many) and the add / use button on the right, always on screen.
    Row(modifier.sheet(onClose = onDone).widthIn(max = 960.dp).fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
      Column(Modifier.weight(1.4f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("${trackName.lowercase()} · now ${if (current == TrackKind.EMPTY) "empty" else current.label.lowercase()}", color = Ph.TextMid, fontSize = 11.sp, fontFamily = Ph.Mono)
            Text("pick an instrument", color = Ph.TextHigh, fontSize = 20.sp, fontFamily = Ph.Inter, fontWeight = FontWeight.SemiBold)
        }
        // ---- the roster: five cards in a row, wrapping on narrow sheets ----
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
        val compact = maxWidth < 520.dp
        val roster = listOf(TrackKind.SAMPLER to 0, TrackKind.SYNTH to 0, TrackKind.SYNTH to 1, TrackKind.SYNTH to 2, TrackKind.DRUMS to 0)
        val perRow = when { maxWidth < 264.dp -> 2; compact -> 3; else -> roster.size }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        roster.chunked(perRow).forEach { rowEntries ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            rowEntries.forEach { (kind, e) ->
                val on = pick == kind && eng == e
                val ch = if (kind == TrackKind.SYNTH) engineCharacter(e) else Character.of(kind)
                val isCurrent = t >= 0 && kind == current && e == currentEng
                val title = if (scenes) plainName(kind, e) else ch.displayName
                val label = if (scenes) (if (kind == TrackKind.SYNTH) "synth" else "16 pads") else if (kind == TrackKind.SYNTH) engineName(e) else kind.label.lowercase()
                val sub = if (isCurrent) "$label · current" else label
                val art: @Composable (Modifier) -> Unit = { m ->
                    if (scenes) DemoMachine(state, kind, cardScene(kind, e), title, on, if (on) 1f else 0.72f, m)
                    else CrewPortrait(state, ch, on, m, if (on) 1f else 0.72f)
                }
                val card = Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(Ph.S1)
                    .then(if (on) Modifier.border(2.dp, Ph.Accent, RoundedCornerShape(14.dp)) else Modifier)
                    .navClickable(label = if (scenes) "$title, $label" else "${ch.displayName}: ${label.uppercase()}") { pick = kind; eng = e; start = null; asking = false }
                // compact: picture on top, name under it across the card's full width (the dot font is wide)
                if (compact) Column(card.padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    art(Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(8.dp)).background(Ph.Void))
                    Text(title, color = Ph.TextHigh, fontSize = 11.sp, fontFamily = Ph.Inter, fontWeight = FontWeight.SemiBold, maxLines = 1,
                        softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    // two lines: beside the name of its engine there's no room to say it's the one you have
                    Text(if (isCurrent) "$label\ncurrent" else label, color = if (on) Ph.Accent else Ph.TextMid, fontSize = 10.sp, lineHeight = 12.sp, fontFamily = Ph.Mono, maxLines = 2,
                        softWrap = false, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                } else Column(card.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    art(Modifier.fillMaxWidth().height(84.dp).clip(RoundedCornerShape(10.dp)).background(Ph.Void))
                    Text(title, color = Ph.TextHigh, fontSize = 14.sp, fontFamily = Ph.Inter, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 4.dp))
                    Text(sub, color = if (on) Ph.Accent else Ph.TextMid, fontSize = 11.sp, fontFamily = Ph.Mono, modifier = Modifier.padding(horizontal = 4.dp))
                    Text(when (e) { 1 -> "three sine waves: e-pianos, bells, fm bass"; 2 -> "tine and reed e-pianos, a tonewheel organ"; else -> blurb(kind) }, color = Ph.TextMid, fontSize = 11.sp, lineHeight = 14.sp,
                        fontFamily = Ph.Inter, modifier = Modifier.padding(horizontal = 4.dp))
                }
            }
            repeat(perRow - rowEntries.size) { Spacer(Modifier.weight(1f)) }
        }
        }
        }
        }
        Text(when {
            lockedReason != null -> lockedReason
            t < 0 -> "Adds a $pickName track in the first free slot."
            pick == current -> "Still ${current.label.lowercase()}: a starting point swaps the sound only. The notes stay."
            needsAsk -> "Switching from ${current.label.lowercase()} to $pickName: keep the notes or clear them. Undo brings it all back."
            else -> "Switches to $pickName. The pattern stays (both play 16 pads); undo brings it back."
        }, color = if (lockedReason != null) Ph.Caution else Ph.TextMid, fontSize = 12.sp, lineHeight = 16.sp, fontFamily = Ph.Inter)
      }
      androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f)) {
      val tight = maxWidth < 250.dp                                  // SPLIT: two to a row, so their names fit
      val perStart = if (tight) 2 else 3
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("starting points", color = Ph.TextMid, fontSize = 12.sp, fontFamily = Ph.Mono, maxLines = 1, modifier = Modifier.weight(1f).padding(end = 6.dp))
            HwButton("✕", Modifier.width(44.dp), minHeight = 40.dp, fontSize = 14, onClick = onDone)
        }
        // ---- its starting points ----
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        starts.chunked(perStart).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { s ->
                    val on = s.name == start
                    Column(
                        Modifier.weight(1f).height(66.dp).clip(RoundedCornerShape(12.dp)).background(Ph.S1)
                            .then(if (on) Modifier.border(1.dp, Ph.Accent, RoundedCornerShape(12.dp)) else Modifier)
                            .navClickable(label = s.name) { start = if (on) null else s.name },
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                    ) {
                        val art = Modifier.size(46.dp, 34.dp)
                        // the very machine this sound will bring to the track
                        val patch = if (scenes && s.synth != null) remember(s.name, eng) { s.synth.invoke(state) } else null
                        val sound = patch?.name ?: s.kit?.name
                        if (!scenes) CharacterArt(state, if (pick == TrackKind.SYNTH) engineCharacter(eng) else Character.of(pick), s.acc, s.badge, moving = false, k = if (on) 1f else 0.55f, modifier = art)
                        else if (sound != null) {
                            val m = remember(sound, pick) { SceneCatalog.choose(SceneCatalog.list(pick), patch?.let(::synthFits) ?: emptyList(), sound, null) }
                            if (m != null) DemoMachine(state, pick, m.spec.id, sound, false, if (on) 1f else 0.6f, art)
                        }
                        // the sources (library, mic, resample) and the dice bring no sound of their own yet: just their names
                        if (!scenes || sound != null) Spacer(Modifier.height(4.dp))
                        Text(s.name, color = if (on) Ph.Accent else Ph.TextMid, fontSize = 11.sp, fontFamily = Ph.Mono, maxLines = 1, softWrap = false,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 3.dp))
                    }
                }
                repeat(perStart - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (asking) {
                HwButton("keep notes", Modifier.weight(1f), minHeight = 52.dp, fontSize = 13) { commit(true) }
                HwButton("clear", Modifier.weight(1f), minHeight = 52.dp, fontSize = 13) { commit(false) }
            } else {
                val label = if (tight) (if (t < 0) "add" else "use") else when {
                    t >= 0 && pick == current -> chosen?.let { "use ${it.name}" } ?: "pick a sound"
                    t < 0 -> "add $pickName" + (chosen?.let { " · ${it.name}" } ?: "")
                    else -> "use $pickName" + (chosen?.let { " · ${it.name}" } ?: "")
                }
                val enabled = lockedReason == null && !(t >= 0 && pick == current && chosen == null)
                HwButton("▶ hear", Modifier.width(if (tight) 84.dp else 92.dp), minHeight = 52.dp, fontSize = 13, enabled = canHear) {
                    val c = chosen ?: return@HwButton
                    val on = hearOn ?: return@HwButton
                    state.audition(on, synth = c.synth?.invoke(state), kit = c.kit)
                }
                HwButton(label, Modifier.weight(1f), minHeight = 52.dp, fontSize = 13, active = true, accent = Ph.Accent, enabled = enabled) {
                    if (needsAsk) asking = true else commit(true)
                }
            }
        }
      }
      }
    }
}

/** True when the PHOSPHOR look is on (characters live on the mixer strips). */
val phosphorOn get() = com.thorbox.app.ui.Tb.palette.phosphor

