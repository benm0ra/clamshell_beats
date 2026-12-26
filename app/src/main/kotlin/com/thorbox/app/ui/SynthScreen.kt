// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.unit.dp
import com.thorbox.app.AppState
import com.thorbox.app.groove.Automation
import com.thorbox.app.input.navClickable
import com.thorbox.app.synth.FILTER_TYPES
import com.thorbox.app.synth.Knob
import com.thorbox.app.synth.Macros
import com.thorbox.app.synth.ModLive
import com.thorbox.app.synth.SynthPage
import com.thorbox.app.synth.SynthParams
import com.thorbox.app.synth.SynthStage
import com.thorbox.app.synth.destLabel
import com.thorbox.app.synth.engineLabel
import com.thorbox.app.synth.slot
import com.thorbox.app.synth.sourceLabel
import com.thorbox.app.ui.dots.Dot
import com.thorbox.app.ui.dots.DotKey
import com.thorbox.app.ui.dots.dotKeyFace
import com.thorbox.model.ModSource
import com.thorbox.model.SynthPatch

/** The rows of the SYNTH screen, in dp. Tight inside a group (4), generous between groups (10). */
private val GAP = 10.dp
private val TIGHT = 4.dp

/**
 * SYNTH: pick a sound, hear and see it, bend it with four macros, or walk the signal path and shape one stage of it.
 *
 *   the sound     <  WARM PAD  >   DICE MUTATE UNDO A/B SAVE
 *   the path      PLAY   ··~~··SOURCE··~~··FILTER··/\··AMP··~··MOTION··<··SPACE      one dotted line, drawn live
 *   the picture   the sound itself (SynthDisplay), the character small beside it
 *   the hands     PLAY: four macros, then the track's recorded moves. A stage: its pages' keys, then its knobs
 *
 * Nothing is hidden: every page is a stage press and at most one page press away. With room (the Thor's top screen) two
 * pages of a stage sit side by side; a narrow one shows the page you're on. The four sticks always turn the lit page.
 */
@Composable
fun SynthScreen(state: AppState) {
    val edit by state.patch.collectAsState()
    val desk = state.synthDesk
    val userPresets by state.presets.userSynth.collectAsState()
    val all = remember(userPresets) { state.presets.allSynth() }
    val saved = remember(all, edit.name) { desk.saved(edit) }
    val comparing = desk.comparing.value && saved != null
    // A/B: the knobs show the sound you're hearing
    val patch = if (comparing) saved!!.copy(name = edit.name) else edit
    val page = state.synthPage.value
    val stage = SynthStage.of(page)
    var saving by remember { mutableStateOf(false) }
    val touch = remember { KnobTouch() }
    val track = state.synthTrack.intValue
    DisposableEffect(track) { onDispose { desk.endCompare() } }
    // leaving the screen lets go of an armed source: a knob must never do something you can't see
    DisposableEffect(Unit) { onDispose { desk.armed.value = null } }

    val cat = all.firstOrNull { it.name == edit.name }?.category
    // The sound family drives the cat's scene: the preset's own, else the preset it was edited from, else a guess from the patch.
    val guessed = remember(patch) { com.thorbox.model.guessCategory(patch) }
    val family = cat ?: all.firstOrNull { it.name == edit.name.removeSuffix("*") }?.category ?: guessed

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 640.dp                      // two pages of knobs side by side, one row for the sound
        val split = LocalShortSplit.current                 // a phone with the deck beside it: no height to spare
        val oneRow = maxWidth >= if (split) 430.dp else 480.dp     // the sound's name and its keys side by side (a phone held flat, too)
        val ownUndo = !split || !oneRow || maxWidth >= 480.dp    // else the name has its place
        val slim = maxWidth < 340.dp                       // a phone held upright: rows of three
        val short = maxHeight < 380.dp
        val path = if (short) 48.dp else 54.dp
        val matrix = page == SynthPage.MOD && (!oneRow || split && maxWidth < 560.dp)      // narrow: each line's two keys stand over its knob
        val knobRow = when { stage == SynthStage.PLAY && !short -> 116.dp; matrix -> if (split) 172.dp else 176.dp; short -> 92.dp; else -> 100.dp }
        val head = if (oneRow) 44.dp else if (slim) 140.dp else 92.dp
        val keyRows = if (slim && stage != SynthStage.PLAY) 2 else 1
        val knobs = if (slim) knobRow * 2 + TIGHT else knobRow
        val fixed = head + (if (slim) path * 2 + TIGHT else path) + (Heights.touch + TIGHT) * keyRows + knobs + GAP * 3 + 4.dp
        // below this the picture would be a slit: the screen scrolls instead of cutting something off
        // (the narrow matrix needs the height for its knobs: there the picture only gets what's left)
        // (a small phone's SPLIT, too: whole knobs before a picture too low to read)
        val full = maxOf(maxHeight, fixed + if (matrix || split && !oneRow) 0.dp else if (short) 44.dp else 72.dp)

        Column(Modifier.fillMaxSize().then(if (full > maxHeight) Modifier.verticalScroll(rememberScrollState()) else Modifier)) {
            Column(Modifier.fillMaxWidth().height(full).padding(horizontal = 6.dp, vertical = 2.dp)) {
                SoundRow(state, edit, comparing, desk.edited(edit, saved), oneRow, wide, slim, ownUndo, Modifier.fillMaxWidth().height(head)) { saving = true }
                Spacer(Modifier.height(GAP))
                SignalPath(state, patch, stage, slim, path, Modifier.fillMaxWidth()) { state.synthPage.value = SynthStage.press(it, page) }
                Spacer(Modifier.height(GAP))
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (full - fixed >= 40.dp) Box(Modifier.weight(1f).fillMaxHeight()) {
                        // the CHORDS layout on the KEYS deck: the picture is the chord
                        if (state.deck.value == com.thorbox.model.Deck.KEYS && state.chords.layoutChords.value)
                            ChordView(state, Modifier.fillMaxSize().padding(horizontal = 8.dp))
                        else SynthDisplay(state, Macros.effective(patch), page, Modifier.fillMaxSize())
                        TurnReadout(touch, patch, Modifier.align(Alignment.TopEnd))
                    }
                    if (this@BoxWithConstraints.maxWidth >= 400.dp && full - fixed >= 84.dp)
                        Companion(state, patch, family, Modifier.width(if (wide) 156.dp else 104.dp).fillMaxHeight())
                }
                Spacer(Modifier.height(GAP))
                if (stage == SynthStage.PLAY) {
                    KnobRow(state, touch, SynthPage.MACRO, patch, slim, true, Modifier.fillMaxWidth().height(knobs))
                    Spacer(Modifier.height(TIGHT))
                    Row(Modifier.fillMaxWidth().height(Heights.touch), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (wide) PatternDice(state, state.groove.synthT, height = Heights.touch, fontSize = 11, dots = true)
                        TrackLanes(state, track, Modifier.weight(1f), height = Heights.touch, dots = com.thorbox.app.ui.dots.Hue.ICE)
                    }
                } else {
                    StageKeys(state, patch, stage, page, wide, slim, Modifier.fillMaxWidth().height(Heights.touch * keyRows + TIGHT * (keyRows - 1)))
                    Spacer(Modifier.height(TIGHT))
                    val bank = SynthStage.bankOf(page)
                    when {
                        page == SynthPage.MOD -> Matrix(state, touch, patch, !matrix, Modifier.fillMaxWidth().height(knobs))
                        wide && bank.size == 2 -> Row(Modifier.fillMaxWidth().height(knobs), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                            bank.forEach { pg -> KnobRow(state, touch, pg, patch, false, pg == page, Modifier.weight(1f).fillMaxHeight()) }
                        }
                        else -> KnobRow(state, touch, page, patch, slim, true, Modifier.fillMaxWidth().height(knobs))
                    }
                }
            }
        }
        // SOUNDS: the sound browser (tap the name)
        if (state.sounds.open.value && !saving) SoundBrowserSheet(state, Modifier.padding(4.dp))
        // SAVE: the old preset sheet, in its save form
        if (saving) {
            val cats = com.thorbox.model.SynthCategory.entries
            PresetBrowser(
                title = "SOUNDS", groups = cats.map { PresetGroup(it.label, synthCategoryColor(it)) },
                entries = all.map { PresetItem(it.name, it.category.ordinal, it.user) }, current = edit.name,
                filter = state.synthCategory.value?.ordinal, onFilter = { i -> state.synthCategory.value = i?.let { cats[it] } },
                onPick = { item -> all.firstOrNull { it.name == item.name }?.let(state::loadSynthPreset) },
                onDelete = { state.presets.deleteSynth(it.name) }, onClose = { saving = false },
                saving = saving, saveName = edit.name.removeSuffix("*"), saveGroup = (cat ?: state.synthCategory.value ?: com.thorbox.model.SynthCategory.LEAD).ordinal,
                onSave = { name, g -> state.saveSynthPreset(name, cats[g]); saving = false },
                onCancelSave = { saving = false },
                modifier = Modifier.padding(4.dp),
            )
        }
    }
}

/**
 * The picture of the sound, the one place it's drawn: the live wave (SynthScope), and on a stage the picture of what its
 * knobs do beside it. Without room for both, a stage shows its own picture and PLAY the wave. [patch] is what the engine
 * plays, macros included.
 */
@Composable
private fun SynthDisplay(state: AppState, patch: SynthPatch, page: SynthPage, modifier: Modifier) {
    val tel = state.telemetry
    val own = page != SynthPage.MACRO && page != SynthPage.MOD && page != SynthPage.LFO2      // LFO 2 moves nothing by itself: watch the sound
    BoxWithConstraints(modifier.clipToBounds()) {
        val both = maxWidth >= 480.dp
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!own || both) SynthScope(patch, tel, Modifier.weight(1.5f).fillMaxHeight())
            if (own) PagePicture(patch, tel, page, Modifier.weight(1f).fillMaxHeight())
        }
    }
}

@Composable
private fun PagePicture(patch: SynthPatch, tel: com.thorbox.app.SynthTelemetry, page: SynthPage, m: Modifier) = when (page) {
    SynthPage.OSC -> OscViz(patch, tel, m)
    SynthPage.FILTER -> FilterViz(patch, tel, m)
    SynthPage.AMP -> EnvViz(patch, tel, amp = true, m)
    SynthPage.FENV -> EnvViz(patch, tel, amp = false, m)
    SynthPage.LFO -> LfoViz(patch, tel, m)
    SynthPage.PITCH -> PitchViz(patch, tel, m)
    SynthPage.VOICE -> VoiceViz(patch, tel, m)
    SynthPage.WIDE -> WideViz(patch, tel, m)
    SynthPage.TAPE -> TapeViz(patch, tel, m)
    SynthPage.VOX -> VoxViz(patch, tel, m)
    SynthPage.LFO2, SynthPage.MOD, SynthPage.MACRO -> Unit
}

/** The loved ones, small: Cool Cat (ANALOG), Pollo Asada (FM), Velvet Capy (KEYS), reacting to the sound beside its picture. */
@Composable
private fun Companion(state: AppState, patch: SynthPatch, family: com.thorbox.model.SynthCategory, modifier: Modifier) {
    val m = modifier.clipToBounds()
    // SCENES: the sound's little machine; PETS: its character. No caption at this size: the words under a knob say what it does
    com.thorbox.app.ui.scenes.SynthScene(state, patch, m) { pet -> when {
        patch.keys.on -> com.thorbox.app.ui.phosphor.CapyStage(state, patch, "", 0f, pet)
        patch.fm.on -> com.thorbox.app.ui.phosphor.PolloStage(state, patch, "", 0f, pet)
        else -> com.thorbox.app.ui.phosphor.SynthStage(state, family, patch, "", 0f, pet)
    } }
}

// ---------------------------------------------------------------- the sound

/**
 * The sound you're on and what you can do with it: its name (opens SOUNDS) between its two neighbours, then DICE, MUTATE,
 * UNDO, A/B and SAVE. One row with room (from 480 dp), the name on its own row without: every key at full size on every layout.
 * Without [undo] the name has its place: the top bar's UNDO does the same.
 */
@Composable
private fun SoundRow(state: AppState, patch: SynthPatch, comparing: Boolean, edited: Boolean, oneRow: Boolean, wide: Boolean, slim: Boolean, undo: Boolean, modifier: Modifier, onSave: () -> Unit) {
    val name: @Composable (Modifier) -> Unit = { m ->
        Row(m, horizontalArrangement = Arrangement.spacedBy(TIGHT)) {
            DotKey("<", Modifier.fillMaxHeight(), navLabel = "PREVIOUS SOUND") { state.stepSynthPreset(-1) }
            Box(Modifier.weight(1f).fillMaxHeight().dotKeyFace(selected = true)
                .navClickable(label = "SOUNDS") { state.sounds.show() }.padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                FitText(patch.name.uppercase(), Dot.name(), minSize = 12f)
            }
            DotKey(">", Modifier.fillMaxHeight(), navLabel = "NEXT SOUND") { state.stepSynthPreset(+1) }
        }
    }
    val pad = if (wide || !oneRow) 8.dp else 4.dp
    val keys: List<@Composable (Modifier) -> Unit> = listOf(
        key { m -> DotKey("DICE", m, hPad = pad, navLabel = "DICE SOUND") { state.diceSynth() } },
        key { m -> DotKey("MUTATE", m, hPad = pad) { state.mutateSynth() } },
        key { m -> DotKey("UNDO", m, hPad = pad, enabled = state.canUndoPatch.value, onClick = state::undoPatch) },
        // A = your edit, B = the sound as saved. The key says which one you're hearing
        key { m -> DotKey(if (comparing) "SAVED" else "A/B", m, hPad = pad, selected = comparing, enabled = comparing || edited,
            navLabel = if (comparing) "BACK TO YOUR EDIT" else "HEAR THE SAVED SOUND") { Info.show("A/B"); state.synthDesk.toggleCompare() } },
        key { m -> DotKey("SAVE", m, hPad = pad, navLabel = "SAVE SOUND", onClick = onSave) },
    ).filterIndexed { i, _ -> undo || i != 2 }
    if (oneRow) Row(modifier, horizontalArrangement = Arrangement.spacedBy(if (wide) 6.dp else TIGHT), verticalAlignment = Alignment.CenterVertically) {
        TrackCycle(state, Section.SYNTH)
        name(Modifier.weight(1f).fillMaxHeight())
        Spacer(Modifier.width(TIGHT))
        keys.forEach { it(Modifier.fillMaxHeight()) }
    } else Column(modifier, verticalArrangement = Arrangement.spacedBy(TIGHT)) {
        name(Modifier.fillMaxWidth().weight(1f))
        KeyRows(keys, if (slim) 3 else keys.size, Modifier.fillMaxWidth().weight(if (slim) 2f else 1f))
    }
}

/** One key of a [KeyRows], sized by the row it lands in. */
private fun key(content: @Composable (Modifier) -> Unit): @Composable (Modifier) -> Unit = content

/** Keys sharing rows of [per], equal widths; a short last row keeps its keys the same width as the ones above. */
@Composable
private fun KeyRows(keys: List<@Composable (Modifier) -> Unit>, per: Int, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(TIGHT)) {
        keys.chunked(per).forEach { row ->
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(TIGHT)) {
                row.forEach { it(Modifier.weight(1f).fillMaxHeight()) }
                repeat(per - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

// ---------------------------------------------------------------- a stage's pages

/**
 * The keys over a stage's knobs: one per page (the lit one is what the sticks turn), and what else those pages can do
 * (the engine, the filter's kind, SYNC, ASSIGN). With two pages side by side, each page's keys sit over its own knobs.
 * While a source is armed the row says so instead, wherever you go, until DONE.
 */
@Composable
private fun StageKeys(state: AppState, patch: SynthPatch, stage: SynthStage, page: SynthPage, wide: Boolean, slim: Boolean, modifier: Modifier) {
    val desk = state.synthDesk
    val armed = desk.armed.value
    val pageKey: @Composable (SynthPage, Modifier) -> Unit = { pg, m ->
        DotKey(SynthParams.pageLabel(pg, patch), m, selected = pg == page, hPad = 8.dp) { Info.show(SynthParams.pageLabel(pg, patch)); state.synthPage.value = pg }
    }
    if (armed != null) {
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(TIGHT), verticalAlignment = Alignment.CenterVertically) {
            stage.pages.forEach { pageKey(it, Modifier.fillMaxHeight()) }
            Box(Modifier.weight(1f).padding(horizontal = 6.dp), contentAlignment = Alignment.CenterStart) {
                FitText(if (wide) "${sourceLabel(armed)} MOVES THE KNOB YOU TURN" else "${sourceLabel(armed)}: TURN", Dot.label(Dot.White), minSize = 12f)
            }
            DotKey("DONE", Modifier.fillMaxHeight(), selected = true, hPad = 10.dp, navLabel = "DONE ASSIGNING") { desk.arm(null) }
        }
        return
    }
    val bank = SynthStage.bankOf(page)
    if (wide && bank.size == 2) {
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            bank.forEachIndexed { i, pg ->
                Row(Modifier.weight(1f).fillMaxHeight(), horizontalArrangement = Arrangement.spacedBy(TIGHT)) {
                    pageKey(pg, Modifier.fillMaxHeight())
                    Spacer(Modifier.width(6.dp))
                    options(state, patch, pg, true).forEach { it(Modifier.fillMaxHeight()) }
                    if (i == bank.size - 1) {
                        Spacer(Modifier.weight(1f))
                        stage.pages.filter { it !in bank }.forEach { pageKey(it, Modifier.fillMaxHeight()) }
                    }
                }
            }
        }
        return
    }
    val pages: List<@Composable (Modifier) -> Unit> = stage.pages.map { pg -> key { m -> pageKey(pg, m) } }
    val opts = options(state, patch, page, wide)
    if (wide) Row(modifier, horizontalArrangement = Arrangement.spacedBy(TIGHT)) {
        pages.forEach { it(Modifier.fillMaxHeight()) }
        Spacer(Modifier.weight(1f))
        opts.forEach { it(Modifier.fillMaxHeight()) }
    } else KeyRows(pages + opts, if (slim) 3 else (pages.size + opts.size), modifier)
}

/** What a page can do besides its knobs. */
private fun options(state: AppState, patch: SynthPatch, page: SynthPage, wide: Boolean): List<@Composable (Modifier) -> Unit> {
    val desk = state.synthDesk
    fun assign(s: ModSource) = key { m ->
        DotKey("ASSIGN", m, hPad = 8.dp, navLabel = "ASSIGN ${sourceLabel(s)} TO A KNOB") { Info.show("ASSIGN"); desk.arm(s) }
    }
    return when (page) {
        SynthPage.OSC -> if (wide) listOf("ANALOG", "FM", "KEYS").mapIndexed { i, n ->
            key { m -> DotKey(n, m, selected = engineLabel(patch) == n, hPad = 8.dp, navLabel = "$n ENGINE") { state.setEngine(i) } }
        } else listOf(key { m -> DotKey(engineLabel(patch), m, hPad = 4.dp, navLabel = "NEXT ENGINE") { state.cycleEngine() } })
        SynthPage.FILTER -> listOf(key { m -> DotKey(FILTER_TYPES[patch.voice.filterType.coerceIn(0, 4)], m, hPad = 8.dp, navLabel = "NEXT FILTER KIND") { state.cycleFilterType() } })
        SynthPage.FENV -> listOf(assign(ModSource.FILTER_ENV))
        SynthPage.LFO -> listOf(key { m -> DotKey("SYNC", m, selected = patch.lfo.sync > 0, hPad = 8.dp, navLabel = "LFO 1 TEMPO SYNC") { Info.show("LFO SYNC"); desk.toggleSync(1) } }, assign(ModSource.LFO1))
        SynthPage.LFO2 -> listOf(key { m -> DotKey("SYNC", m, selected = patch.lfo2.sync > 0, hPad = 8.dp, navLabel = "LFO 2 TEMPO SYNC") { Info.show("LFO SYNC"); desk.toggleSync(2) } }, assign(ModSource.LFO2))
        SynthPage.MOD -> if (wide) listOf(ModSource.VELOCITY, ModSource.WHEEL).map { s ->
            key { m -> DotKey("ASSIGN ${sourceLabel(s)}", m, hPad = 8.dp) { Info.show(sourceLabel(s)); desk.arm(s) } }
        } else emptyList()
        else -> emptyList()
    }
}

// ---------------------------------------------------------------- knobs

/** Which knob is under a finger (or was last), for the readout over the picture. */
private class KnobTouch {
    var page by mutableStateOf(SynthPage.MACRO)
    val index = mutableIntStateOf(-1)                      // the one being turned, -1 = none
    var last by mutableIntStateOf(0)
    fun start(pg: SynthPage, i: Int) { page = pg; last = i; index.intValue = i }
    fun end(i: Int) { if (index.intValue == i) index.intValue = -1 }
}

/** The knob being turned, big, over the picture: 100 ms in, gone in a third of a second. */
@Composable
private fun TurnReadout(touch: KnobTouch, patch: SynthPatch, modifier: Modifier) {
    val on = touch.index.intValue >= 0
    val a by animateFloatAsState(if (on) 1f else 0f, tween(if (on) 100 else 300), label = "readout")
    if (a <= 0.01f) return
    val k = SynthParams.knobs(touch.page, patch).getOrNull(touch.last) ?: return
    Column(modifier.alpha(a).background(Dot.Black, RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 4.dp), horizontalAlignment = Alignment.End) {
        Text(k.label, style = Dot.label(), maxLines = 1, softWrap = false)
        Text(k.format(patch), style = Dot.value(), maxLines = 1, softWrap = false)
    }
}

/** One knob of [page]: its ring shows its value, a white dot where the sound really is (macros, LFOs, envelopes). */
@Composable
private fun SynthKnob(state: AppState, touch: KnobTouch, page: SynthPage, i: Int, knob: Knob, patch: SynthPatch, modifier: Modifier) {
    val desk = state.synthDesk
    val eff = remember(patch) { Macros.effective(patch) }
    val value = knob.get(patch)
    val bent = if (page == SynthPage.MACRO) value else knob.get(eff)
    val live = page != SynthPage.MACRO && (ModLive.moves(page, i, eff) || kotlin.math.abs(bent - value) > 0.004f)
    val tel = state.telemetry
    val ring: (() -> Float)? = if (live) ({ tel.frame.longValue; ModLive.position(page, i, eff, bent, tel.v) }) else null
    Encoder(
        label = knob.label, display = knob.format(patch), value = value, color = Tb.enc(knob.color),
        active = touch.index.intValue == i && touch.page == page,
        onDragStart = { touch.start(page, i) },
        onDelta = { d -> state.nudgeKnob(page, i, d) },
        onDragEnd = { touch.end(i) },
        onReset = { desk.reset(page, i) },
        modifier = modifier.alpha(if (desk.armed.value != null && com.thorbox.app.synth.modDestOf(page, i, patch) == null) 0.35f else 1f),
        mid = knob.mid, live = ring, span = desk.span(page, i, patch),
        moves = Automation.synthKey(state.synthTrack.intValue, page.ordinal, i) in state.groove.auto.lanes.value,
    )
}

/** A page's four knobs. [lit]: the page the sticks turn; its neighbour steps back a little. */
@Composable
private fun KnobRow(state: AppState, touch: KnobTouch, page: SynthPage, patch: SynthPatch, slim: Boolean, lit: Boolean, modifier: Modifier) {
    val list = SynthParams.knobs(page, patch)
    Column(modifier.alpha(if (lit) 1f else 0.75f), verticalArrangement = Arrangement.spacedBy(TIGHT)) {
        list.indices.chunked(if (slim) 2 else 4).forEach { row ->
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(TIGHT)) {
                row.forEach { i -> SynthKnob(state, touch, page, i, list[i], patch, Modifier.weight(1f).fillMaxHeight()) }
            }
        }
    }
}

/**
 * MATRIX: four lines, each "this moves that, by so much": the source and the destination are keys (tap for the next one),
 * the knob is how far. An empty line only offers its source.
 */
@Composable
private fun Matrix(state: AppState, touch: KnobTouch, patch: SynthPatch, wide: Boolean, modifier: Modifier) {
    val desk = state.synthDesk
    val knobs = SynthParams.knobs(SynthPage.MOD, patch)
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(if (wide) 16.dp else 6.dp)) {
        knobs.forEachIndexed { k, knob ->
            val m = patch.slot(k)
            val on = m.source != ModSource.OFF
            val source: @Composable (Modifier) -> Unit = { mod ->
                DotKey(if (on) sourceLabel(m.source) else "OFF", mod, hPad = 4.dp, navLabel = "LINE ${k + 1} SOURCE") { Info.show("MATRIX"); desk.nextSource(k) }
            }
            val dest: @Composable (Modifier) -> Unit = { mod ->
                DotKey(if (on) destLabel(m.dest, patch) else "", mod, hPad = 4.dp, enabled = on, navLabel = "LINE ${k + 1} DESTINATION") { desk.nextDest(k) }
            }
            if (wide) Row(Modifier.weight(1f).fillMaxHeight(), horizontalArrangement = Arrangement.spacedBy(TIGHT)) {
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(TIGHT)) {
                    source(Modifier.fillMaxWidth().weight(1f)); dest(Modifier.fillMaxWidth().weight(1f))
                }
                SynthKnob(state, touch, SynthPage.MOD, k, knob, patch, Modifier.weight(1f).fillMaxHeight())
            } else Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(TIGHT)) {
                source(Modifier.fillMaxWidth().height(Heights.touch)); dest(Modifier.fillMaxWidth().height(Heights.touch))
                SynthKnob(state, touch, SynthPage.MOD, k, knob, patch, Modifier.fillMaxWidth().weight(1f))
            }
        }
    }
}

/** PETS (SET → LOOK): the engine's character, driven by the sound; [label] is the knob last turned, for the caption. */
@Composable
private fun SynthPets(state: AppState, family: com.thorbox.model.SynthCategory, patch: com.thorbox.model.SynthPatch, label: String, overlay: Float, modifier: Modifier) {
    if (patch.fm.on) com.thorbox.app.ui.phosphor.PolloStage(state, patch, polloHint(label, patch), overlay, modifier)
    else if (patch.keys.on) com.thorbox.app.ui.phosphor.CapyStage(state, patch, capyHint(label, patch), overlay, modifier)
    else com.thorbox.app.ui.phosphor.SynthStage(state, family, patch, catHint(label, patch), overlay, modifier)
}

/** One colour per sound family, shared by chips, tiles and the preset bar dot. */
fun synthCategoryColor(c: com.thorbox.model.SynthCategory) = when (c) {
    com.thorbox.model.SynthCategory.BASS -> Ice.blue
    com.thorbox.model.SynthCategory.SUB808 -> Tb.Warn
    com.thorbox.model.SynthCategory.LEAD -> Ice.orange
    com.thorbox.model.SynthCategory.KEYS -> Tb.Key
    com.thorbox.model.SynthCategory.PAD -> Ice.green
    com.thorbox.model.SynthCategory.PLUCK -> Tb.Tempo
    com.thorbox.model.SynthCategory.WEIRD -> Tb.Pads[6]
    com.thorbox.model.SynthCategory.FM -> Tb.Pads[5]
    com.thorbox.model.SynthCategory.ELECTRIC -> Tb.Pads[3]
}

/**
 * SYNTH's four display colours. The classic looks use the four encoder colours; in one look they are four
 * steps along ice (DESIGN.md: an instrument's displays light in its gradient), deep to hot.
 */
object Ice {
    private val ph get() = Tb.palette.phosphor
    private val I = com.thorbox.app.ui.dots.Hue.ICE
    val blue get() = if (ph) I.at(0.35f) else Tb.EncBlue
    val green get() = if (ph) I.at(0.65f) else Tb.EncGreen
    val white get() = if (ph) I.at(1f) else Tb.EncWhite
    val orange get() = if (ph) I.at(0.85f) else Tb.EncOrange
}
