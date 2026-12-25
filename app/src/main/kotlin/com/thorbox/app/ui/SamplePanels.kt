// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.AppState
import com.thorbox.app.input.navClickable
import com.thorbox.app.input.navModal
import com.thorbox.app.sampler.AlgoInfo
import com.thorbox.app.sampler.ChopMode
import com.thorbox.app.sampler.LoopMath
import com.thorbox.app.sampler.PadSlot
import com.thorbox.app.sampler.PadTool
import com.thorbox.app.sampler.StretchMode
import com.thorbox.app.ui.dots.Dot
import com.thorbox.app.ui.dots.DotDial
import com.thorbox.app.ui.dots.DotKey
import com.thorbox.app.ui.dots.Hue
import com.thorbox.app.ui.dots.dotKeyFace
import com.thorbox.model.LoopDir
import com.thorbox.model.PlayMode
import com.thorbox.model.StretchAlgo
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/*
 * The controls under the SAMPLE screen's tabs. Each panel is a list of cells: values (DotDial) and actions (DotKey). They
 * share one row where they fit and as few even rows as it takes where they don't (PanelFit), with a wider space
 * between groups instead of boxes round them.
 */

/** One control: the narrowest it may be (dp at font scale 1), whether it starts a new group, and how much it wants to grow. */
private class Cell(val min: Float, val group: Boolean = false, val content: @Composable (Modifier) -> Unit)

private const val GAP = 4f
private const val GROUP = 10f
private const val ROW = 48
/** A key's word at 12 sp is set a little tighter than a label's. */
private const val KEY_CHAR = 7.5f

@Composable
private fun Panel(modifier: Modifier = Modifier, cells: List<Cell>) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale
        val mins = cells.map { it.min * scale + if (it.group) GROUP else 0f }
        val rows = PanelFit.rows(mins, maxWidth.value, GAP, cells.map { it.group })
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (r in rows) Row(Modifier.fillMaxWidth().height(ROW.dp), horizontalArrangement = Arrangement.spacedBy(GAP.dp)) {
                for (i in r) cells[i].content(Modifier.weight(mins[i]).fillMaxHeight().padding(start = if (cells[i].group && i != r.first) GROUP.dp else 0.dp))
            }
        }
    }
}

/** An action cell: a dot key wide enough for its word. [info] is its entry in the glossary when the word means other things elsewhere. */
private fun action(name: String, on: Boolean = false, live: Boolean = false, enabled: Boolean = true, group: Boolean = false, info: String = name, onClick: () -> Unit) =
    Cell(maxOf(44f, name.length * KEY_CHAR + 6f), group) { m ->
        DotKey(name, m.semantics { selected = on || live }, selected = on, live = live, enabled = enabled, hue = Hue.AURORA, size = 12.sp, hPad = 2.dp, navLabel = name) { Info.show(info); onClick() }
    }

/** A value cell: as wide as its label or its widest value ([widest] characters at 16 sp, or 12 sp when it's long). */
private fun dial(label: String, value: String, widest: Int = 5, at: Float? = null, centred: Boolean = false, enabled: Boolean = true, group: Boolean = false, info: String = label,
                 ends: Boolean = false, step: ((Int) -> Unit)? = null, onDelta: ((Float) -> Unit)? = null, onReset: () -> Unit) =
    Cell(maxOf(label.length * CHAR, minOf(widest * 10.5f, maxOf(44f, widest * CHAR)) + if (ends) 26f else 0f) + 8f, group) { m ->
        DotDial(label, value, m, at, centred, enabled, ends = ends, info = info, step = step, onDelta = onDelta, onReset = onReset)
    }

private fun signed(v: Int, unit: String) = String.format(Locale.US, "%+d %s", v, unit)
private fun ms(v: Float) = if (v >= 1000f) String.format(Locale.US, "%.1f s", v / 1000f) else "${v.roundToInt()} ms"
private fun cutoffHz(c: Float) = 20f * 1000f.pow(c)
private fun hz(v: Float) = if (v >= 1000f) String.format(Locale.US, "%.1fk", v / 1000f) else "${v.roundToInt()}"

// ================================================================================ SAMPLE scope

/** CHOP: how the sample is cut onto the pads, and every chop levelled to the same loudness. */
@Composable
internal fun ChopPanel(state: AppState) {
    val sm = state.sampler
    val s by state.sample.collectAsState()
    val on = s != null
    val mode = sm.chopMode.value
    val cells = buildList {
        add(action("AUTO", mode == ChopMode.AUTO, enabled = on, info = "AUTO CHOP") { sm.setChopMode(ChopMode.AUTO) })
        if (mode == ChopMode.AUTO) add(dial("DETECT", "${(sm.sensitivity.floatValue * 100).roundToInt()}%", 4, sm.sensitivity.floatValue, enabled = on,
            onDelta = { sm.setSensitivity(sm.sensitivity.floatValue + it) }) { sm.setSensitivity(0.6f) })
        add(action("RANDOM", mode == ChopMode.RANDOM, enabled = on) { sm.randomChop(); Info.toast("RANDOM CHOP", "New slices, cut on the hits. Press again for another flip.") })
        add(action("TAP-CHOP", mode == ChopMode.LAZY && !sm.lazyRunning.value, live = sm.lazyRunning.value, enabled = on) { sm.setChopMode(if (mode == ChopMode.LAZY) ChopMode.AUTO else ChopMode.LAZY) })
        for (n in intArrayOf(4, 8, 16)) add(action("÷$n", mode == ChopMode.EQUAL && sm.equalCount.intValue == n, enabled = on, group = n == 4) { sm.setEqualCount(n) })
        add(action("NORMALIZE", sm.normalized.value, enabled = on, group = true) { state.lastInput.value = sm.toggleNormalize(); Info.toast("NORMALIZE", state.lastInput.value) })
    }
    Panel(cells = cells)
}

/** What the PITCH tab's own place is showing: its controls, the methods, or the STRETCH choices. */
internal enum class Choosing { NOTHING, METHOD, STRETCH }

/** PITCH: the whole sample's method, key, time and transpose. The method and STRETCH open their choices right here. */
@Composable
internal fun PitchPanel(state: AppState, choosing: Choosing, choose: (Choosing) -> Unit) {
    val sm = state.sampler
    val s by state.sample.collectAsState()
    when (choosing) {
        Choosing.METHOD -> MethodChoices(state) { choose(Choosing.NOTHING) }
        Choosing.STRETCH -> StretchChoices(state) { choose(Choosing.NOTHING) }
        Choosing.NOTHING -> {
            val algo = sm.algo.value
            val tr = sm.transpose.intValue
            Panel(cells = listOf(
                Cell(116f) { m -> MethodKey(algo, m, false, "METHOD") { Info.show("METHOD"); choose(Choosing.METHOD) } },
                action("KEY MATCH", sm.keyMatch.value, enabled = s?.key != null, group = true) { sm.toggleKeyMatch() },
                Cell(100f) { m -> StretchKey(state, m, s != null) { Info.show("STRETCH"); choose(Choosing.STRETCH) } },
                dial("ALL PADS", signed(tr, "st"), 6, (tr + 24) / 48f, centred = true, enabled = s != null, group = true, info = "TRANSPOSE",
                    step = { sm.setTranspose(sm.transpose.intValue + it) }) { sm.setTranspose(0) },
                action("USE KEY+BPM", enabled = s != null, group = true, info = "USE SAMPLE KEY+BPM") { state.setProjectFromSample() },
            ))
        }
    }
}

/** STRETCH, saying what it's doing ("SYNC 93→90"). */
@Composable
private fun StretchKey(state: AppState, modifier: Modifier, enabled: Boolean, onClick: () -> Unit) {
    val sm = state.sampler
    val on = sm.stretch.value != StretchMode.OFF
    Box(modifier.dotKeyFace(selected = on, enabled = enabled).semantics { role = Role.Button; selected = on }
        .navClickable(enabled = enabled, label = "STRETCH", onClick = onClick).padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            val ink = if (enabled) Dot.White else Dot.Dim
            FitText("STRETCH", Dot.label(ink), minSize = 12f)
            if (on) FitText(sm.stretchLabel().removeSuffix("-TIME"), Dot.label(Dot.Mid).copy(letterSpacing = 0.sp), minSize = 12f)
        }
    }
}

/** A method's key: its dot picture and its name. */
@Composable
private fun MethodKey(a: StretchAlgo, modifier: Modifier, on: Boolean, label: String = a.name, onClick: () -> Unit) {
    Row(modifier.dotKeyFace(selected = on).semantics { role = Role.Button; selected = on; contentDescription = if (label == a.name) "${a.name}. ${AlgoInfo.line(a)}" else "$label ${a.name}" }
        .navClickable(label = label, onClick = onClick).padding(horizontal = 5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
        val tall = AlgoInfo.picture(a)
        Canvas(Modifier.width(34.dp).height(22.dp)) {
            val px = size.width / AlgoInfo.COLS; val py = size.height / AlgoInfo.ROWS; val r = minOf(px, py) * 0.38f
            for (x in tall.indices) for (y in 0 until AlgoInfo.ROWS) {
                val lit = y < tall[x]
                drawCircle(if (lit) Hue.AURORA.at(0.35f + 0.6f * y / AlgoInfo.ROWS) else Dot.Off, r, Offset((x + 0.5f) * px, size.height - (y + 0.5f) * py))
            }
        }
        val ink = if (on) Dot.White else com.thorbox.app.ui.dots.keyInk(false, false, false)
        if (label == a.name) Text(a.name, style = Dot.name(ink, 12.sp), maxLines = 1, softWrap = false)
        else Column {                                                       // closed: what it is, over which one
            Text(label, style = Dot.label(Dot.White), maxLines = 1, softWrap = false)
            Text(a.name, style = Dot.label().copy(letterSpacing = 0.sp), maxLines = 1, softWrap = false)
        }
    }
}

/**
 * The pitch / time methods, in the panel's own place: pick one and hear it (what's playing goes on until the new render is
 * ready), and a plain line says what it's for. DONE (or B) closes.
 */
@Composable
private fun MethodChoices(state: AppState, close: () -> Unit) {
    val sm = state.sampler
    val cur = sm.algo.value
    Column(Modifier.navModal(close).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(AlgoInfo.line(cur) + if (sm.usesAlgo()) "" else " " + AlgoInfo.IDLE, style = Dot.label(Dot.White), maxLines = 3, modifier = Modifier.weight(1f))
            DotKey("DONE", size = 12.sp, hPad = 8.dp, onClick = close)
        }
        Panel(cells = AlgoInfo.choices(cur).map { a ->
            Cell(a.name.length * CHAR + 52f) { m -> MethodKey(a, m, a == cur) { sm.setAlgo(a) } }
        })
    }
}

/**
 * How the sample is time-stretched (pitch always kept), one press each: OFF · SYNC to the project tempo (needs a detected
 * BPM) · half time · double time · FIT to 1 / 2 / 4 / 8 bars (whatever its length: good for field recordings with no clean tempo).
 */
@Composable
private fun StretchChoices(state: AppState, close: () -> Unit) {
    val sm = state.sampler
    val cur = sm.stretch.value
    val hasBpm = state.sample.collectAsState().value?.bpm != null
    fun pick(m: StretchMode, bars: Int = sm.fitBars.intValue) { sm.setStretch(m, bars); close() }
    Panel(Modifier.navModal(close), buildList {
        add(action("OFF", cur == StretchMode.OFF, info = "STRETCH") { pick(StretchMode.OFF) })
        add(action("SYNC", cur == StretchMode.SYNC, enabled = hasBpm, info = "BPM SYNC") { pick(StretchMode.SYNC) })
        add(action("HALF", cur == StretchMode.HALF, info = "STRETCH") { pick(StretchMode.HALF) })
        add(action("DOUBLE", cur == StretchMode.DOUBLE, info = "STRETCH") { pick(StretchMode.DOUBLE) })
        for (b in intArrayOf(1, 2, 4, 8)) add(action("FIT $b", cur == StretchMode.FIT && sm.fitBars.intValue == b, group = b == 1, info = "FIT") { pick(StretchMode.FIT, b) })
        add(action("BACK", group = true, info = "") { close() })
    })
}

// ================================================================================ PAD scope

/** The selected pad and how to change it; null (and disabled controls) while it's empty. */
private class PadHand(val state: AppState) {
    val sm = state.sampler
    val i = sm.selected.intValue
    val p = sm.pads.value[i]
    val on = sm.regionOf(i) != null
    fun edit(f: (PadSlot) -> PadSlot) = sm.updatePad(i, f = f)
}

/** TUNE: the pad's pitch, whether its length stays put, its formants, and KEYS to play it as an instrument. */
@Composable
internal fun TunePanel(state: AppState) {
    val h = PadHand(state); val p = h.p; val sm = h.sm
    val keys = sm.keysPad.intValue == h.i
    Panel(cells = listOf(
        dial("PITCH", signed(p.pitch, "st"), 6, (p.pitch + 24) / 48f, centred = true, enabled = h.on, info = "PAD PITCH", ends = true,
            step = { state.setPitch(sm.pads.value[h.i].pitch + it) }) { state.setPitch(0) },
        dial("FINE", signed(p.fine, "ct"), 7, (p.fine + 100) / 200f, centred = true, enabled = h.on, step = { n -> h.edit { it.copy(fine = it.fine + n) } }) { h.edit { it.copy(fine = 0) } },
        action("KEEP LENGTH", p.warp, enabled = h.on, group = true) { sm.toggleWarp(h.i) },
        dial("FORMANT", if (p.formant == 0f) "0" else String.format(Locale.US, "%+.0f st", p.formant), 6, (p.formant + 12f) / 24f, centred = true, enabled = h.on,
            step = { n -> h.edit { it.copy(formant = it.formant + n) } }) { h.edit { it.copy(formant = 0f) } },
        action("KEYS", keys, enabled = h.on, group = true, info = "PAD KEYS") { if (keys) state.sampleKeys.off() else state.sampleKeys.open(h.i) },
    ))
}

/** LOOP: INFINITE first (it does the whole job), how the pad plays, and, for a LOOP, its direction, crossfade and tail. */
@Composable
internal fun LoopPanel(state: AppState) {
    val h = PadHand(state); val p = h.p; val sm = h.sm
    val loop = p.mode == PlayMode.LOOP
    Panel(cells = buildList {
        add(Cell(84f) { m -> InfiniteKey(state, h.i, h.on, m) })
        for (md in PlayMode.entries) add(action(com.thorbox.app.sampler.PadOps.modeName(md), p.mode == md, enabled = h.on, group = md == PlayMode.ONE_SHOT,
            info = when (md) { PlayMode.ONE_SHOT -> "ONE-SHOT"; PlayMode.GATE -> "HOLD"; PlayMode.LOOP -> "LOOP" }) { sm.setMode(h.i, md) })
        if (loop) {
            add(action(when (p.loopDir) { LoopDir.FORWARD -> "FWD"; LoopDir.PINGPONG -> "PING"; LoopDir.REVERSE -> "BACK" }, enabled = h.on, group = true, info = "LOOP DIRECTION") {
                h.edit { it.copy(loopDir = LoopDir.entries[(it.loopDir.ordinal + 1) % LoopDir.entries.size]) }
            })
            add(dial("XFADE", "${(p.loopXfade * 100).roundToInt()}%", 4, p.loopXfade, enabled = h.on, onDelta = { d -> h.edit { it.copy(loopXfade = it.loopXfade + d) } }) {
                h.edit { it.copy(loopXfade = LoopMath.DEFAULT_XFADE) }
            })
            add(action("TAIL", p.loopTail, enabled = h.on, info = "LOOP TAIL") { h.edit { it.copy(loopTail = !it.loopTail) } })
        }
        add(action("LATCH", p.latch, enabled = h.on, group = !loop, info = "PAD LATCH") { h.edit { it.copy(latch = !it.latch) } })
    })
}

/** INFINITE: finds the loop. While it looks it says so; once found it stays lit with how well the ends join, until you move them. */
@Composable
private fun InfiniteKey(state: AppState, pad: Int, enabled: Boolean, modifier: Modifier) {
    val sm = state.sampler
    val finding = sm.findingLoop.intValue >= 0
    val join = sm.loopJoin.value[pad]
    val on = enabled && !finding
    Box(modifier.dotKeyFace(selected = join != null, live = finding, hue = Hue.AURORA, enabled = enabled)
        .semantics { role = Role.Button; selected = join != null }
        .navClickable(enabled = on, label = "INFINITE") {
            Info.show("INFINITE")
            sm.findLoop(pad) { score ->
                if (score >= 0f) Info.toast("${LoopMath.joinWord(score)} LOOP · PAD ${pad + 1}", LoopMath.joinLine(score))
                else Info.toast("LOOPED WHOLE", "No steady part to loop in this slice, so all of it loops, faded across the join.")
            }
        }, contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            FitText("INFINITE", Dot.name(if (enabled) Dot.White else Dot.Dim, 14.sp), minSize = 12f)
            if (enabled) FitText(if (finding) "FINDING…" else if (join != null) "${(join * 100).toInt()}% ${LoopMath.joinWord(join)}" else "FIND A LOOP", Dot.label().copy(letterSpacing = 0.sp), minSize = 12f)
        }
    }
}

private val ATTACKS = floatArrayOf(0f, 1f, 2f, 5f, 10f, 20f, 30f, 50f, 75f, 100f, 150f, 200f, 300f, 500f, 750f, 1000f, 1500f, 2000f, 3000f, 5000f)
private val DECAYS = floatArrayOf(0f, 20f, 40f, 60f, 80f, 100f, 150f, 200f, 300f, 400f, 500f, 750f, 1000f, 1500f, 2000f, 3000f, 5000f, 10000f, 20000f)
private val RELEASES = floatArrayOf(1f, 5f, 10f, 15f, 20f, 30f, 50f, 75f, 100f, 150f, 200f, 300f, 500f, 750f, 1000f, 1500f, 2000f, 3000f, 5000f)
private fun nearest(table: FloatArray, v: Float) = table.indices.minByOrNull { abs(table[it] - v) } ?: 0
private fun along(table: FloatArray, v: Float, n: Int) = table[(nearest(table, v) + n).coerceIn(0, table.size - 1)]
private fun place(table: FloatArray, v: Float) = nearest(table, v) / (table.size - 1f)

/** SHAPE: how loud, where, and how it starts and ends (drawn over the waveform), and which way it plays. */
@Composable
internal fun ShapePanel(state: AppState) {
    val h = PadHand(state); val p = h.p
    Panel(cells = listOf(
        dial("LEVEL", String.format(Locale.US, "%+.1f", p.gainDb), 5, (p.gainDb + 24f) / 48f, centred = true, enabled = h.on, info = "PAD LEVEL",
            step = { n -> h.edit { it.copy(gainDb = it.gainDb + n * 0.5f) } }) { h.edit { it.copy(gainDb = 0f) } },
        dial("PAN", (p.pan * 100).roundToInt().let { if (it == 0) "C" else if (it < 0) "L${-it}" else "R$it" }, 4, (p.pan + 1f) / 2f, centred = true, enabled = h.on,
            step = { n -> h.edit { it.copy(pan = ((it.pan * 50).roundToInt() + n) / 50f) } }) { h.edit { it.copy(pan = 0f) } },
        dial("ATTACK", ms(p.attackMs), 6, place(ATTACKS, p.attackMs), enabled = h.on, group = true, step = { n -> h.edit { it.copy(attackMs = along(ATTACKS, it.attackMs, n)) } }) { h.edit { it.copy(attackMs = 0f) } },
        dial("DECAY", if (p.decayMs <= 0f) "HOLD" else ms(p.decayMs), 6, if (p.decayMs <= 0f) 1f else place(DECAYS, p.decayMs), enabled = h.on, info = "PAD DECAY",
            step = { n -> h.edit { it.copy(decayMs = along(DECAYS, it.decayMs, n)) } }) { h.edit { it.copy(decayMs = 0f) } },
        dial("RELEASE", ms(p.releaseMs), 6, place(RELEASES, p.releaseMs), enabled = h.on, step = { n -> h.edit { it.copy(releaseMs = along(RELEASES, it.releaseMs, n)) } }) { h.edit { it.copy(releaseMs = 15f) } },
        dial("TOUCH", "${(p.velSens * 100).roundToInt()}%", 4, p.velSens, enabled = h.on, group = true, onDelta = { d -> h.edit { it.copy(velSens = it.velSens + d) } }) { h.edit { it.copy(velSens = 1f) } },
        action("REVERSE", p.reverse, enabled = h.on) { h.edit { it.copy(reverse = !it.reverse) } },
    ))
}

/** FILTER: a low-pass on every hit, with its curve beside it. */
@Composable
internal fun FilterPanel(state: AppState) {
    val h = PadHand(state); val p = h.p
    Panel(cells = listOf(
        dial("CUTOFF", if (p.cutoff >= 0.995f) "OFF" else hz(cutoffHz(p.cutoff)), 5, p.cutoff, enabled = h.on, info = "PAD CUTOFF", onDelta = { d -> h.edit { it.copy(cutoff = it.cutoff + d) } }) { h.edit { it.copy(cutoff = 1f) } },
        dial("RESONANCE", "${(p.reso * 100).roundToInt()}%", 4, p.reso, enabled = h.on && p.cutoff < 0.995f, info = "RESO", onDelta = { d -> h.edit { it.copy(reso = it.reso + d) } }) { h.edit { it.copy(reso = 0f) } },
        Cell(110f, group = true) { m -> Canvas(m.semantics { contentDescription = "Filter curve" }) {
            // a 2-pole low-pass on log axes (20 Hz … 20 kHz), resonance bump and all, as a run of dots
            val fc = cutoffHz(p.cutoff); val q = 0.5f + p.reso * 9.5f
            val n = (size.width / 5.dp.toPx()).toInt().coerceAtLeast(8)
            for (i in 0..n) {
                val f = 20f * 1000f.pow(i / n.toFloat()); val x = f / fc
                val g = if (p.cutoff >= 0.995f) 1f else (1f / sqrt((1f - x * x) * (1f - x * x) + (x / q) * (x / q))).coerceAtMost(8f)
                val db = (20f * ln(maxOf(g, 1e-4f)) / ln(10f)).coerceIn(-36f, 18f)
                val y = size.height * (0.38f - db / 54f)
                drawCircle(Dot.Off, 1.2.dp.toPx(), Offset(i * size.width / n, size.height * 0.38f))
                if (y < size.height) drawCircle(if (h.on) Hue.AURORA.at((0.55f + db / 36f).coerceIn(0.2f, 1f)) else Dot.Dim, 1.8.dp.toPx(), Offset(i * size.width / n, y))
            }
        } },
    ))
}

/** MUTE: silence this pad, who cuts whom, and whether its own hits overlap. CUTS is picked on the pads themselves. */
@Composable
internal fun MutePanel(state: AppState) {
    val h = PadHand(state); val p = h.p; val sm = h.sm
    val picking = state.padTools.tool.value == PadTool.CUTS
    val cuts = listOf(p.muteA, p.muteB).filter { it >= 0 }.sorted().joinToString("+") { "${it + 1}" }
    Panel(cells = listOf(
        action("MUTE PAD", p.mute, enabled = h.on, info = "PAD MUTE") { sm.toggleMute(h.i) },
        action("1 AT A TIME", sm.chokeAll.value, group = true) { sm.setChokeAll(!sm.chokeAll.value) },
        dial("GROUP", if (p.muteGroup == 0) "OFF" else "${p.muteGroup}", 3, enabled = h.on, group = true, info = "MUTE GROUP", step = { n -> h.edit { it.copy(muteGroup = it.muteGroup + n) } }) { h.edit { it.copy(muteGroup = 0) } },
        action(if (cuts.isEmpty()) "CUTS PADS" else "CUTS $cuts", cuts.isNotEmpty() && !picking, live = picking, enabled = h.on, info = "CUTS") {
            state.padTools.toggle(PadTool.CUTS)
        },
        action("OVERLAP", p.poly, enabled = h.on, group = true) { h.edit { it.copy(poly = !it.poly) } },
    ))
}
