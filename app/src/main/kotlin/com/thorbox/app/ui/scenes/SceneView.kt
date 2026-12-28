// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui.scenes

import android.content.Context
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.thorbox.app.AppState
import com.thorbox.app.input.navClickable
import com.thorbox.app.ui.GlassLevel
import com.thorbox.app.ui.Info
import com.thorbox.app.ui.dots.Dot
import com.thorbox.app.ui.dots.Hue
import com.thorbox.app.ui.phosphor.CharacterWindow
import com.thorbox.app.ui.phosphor.DotField
import com.thorbox.app.ui.phosphor.DotPaints
import com.thorbox.app.ui.phosphor.Ph
import com.thorbox.model.SynthPatch
import com.thorbox.model.TrackKind
import kotlinx.coroutines.delay
import kotlin.math.min

/** A [DotField] as the canvas scenes draw on. */
internal class FieldCanvas(private val field: DotField) : SceneCanvas {
    override val cols get() = field.cols
    override val rows get() = field.rows
    override fun dot(c: Int, r: Int, v: Float, slot: Int) = field.lift(c, r, lamp(v), slot)
    override fun point(x: Float, y: Float, v: Float, slot: Int) = field.splat(x, y, lamp(v), slot)
    // small dots on black look dimmer than their number says: lift the middle, leave dark dark and full full
    private fun lamp(v: Float) = if (v <= 0f) 0f else if (v >= 1f) 1f else v * (1.75f - 0.75f * v)
}

/** A scene's colours: white for the actor, then the instrument's colour, deep to hot. The deepest is still visible on black. */
internal fun DotField.sceneColors(hue: Hue) {
    colors[0] = Dot.White
    for (i in 1..4) colors[i] = hue.at(0.16f + 0.84f * (i - 1) / 3f)
}

/** One scene on one grid. Everything is made when the scene or its window's shape changes; a frame allocates nothing. */
private class SceneHost(val spec: SceneSpec, val seed: Int, private val hue: Hue) {
    val paints = DotPaints(0.74f)
    val input = SceneInput()
    val pace = ScenePace()
    private var dots: DotField? = null
    private var canvas: FieldCanvas? = null
    private var scene: Scene? = null
    private var grid = 0
    private var clock = -1f
    private val posed = FloatArray(4) { -1f }

    fun fit(w: Float, h: Float, tile: Boolean): DotField? {
        val g = SceneGrid.of(w, h, tile)
        if (g == 0) return null
        if (g != grid || dots == null) {
            grid = g
            val f = DotField(g ushr 16, g and 0xFFFF, tauMs = 60f)
            f.sceneColors(hue)
            for (i in 1..4) f.bloom[i] = i == 4
            dots = f; canvas = FieldCanvas(f)
            restart()
        }
        return dots
    }
    private fun restart() {
        val f = dots ?: return
        scene = spec.make(f.cols, f.rows, seed)
        input.time = 0f; clock = -1f; posed.fill(-1f)
    }

    /** The scene at the clock's [now], moved by what [feed] hears. */
    fun run(now: Float, feed: SceneFeed) {
        val f = dots ?: return
        val o = canvas ?: return
        hear(now, feed)
        f.clear(); scene?.frame(input, o)
        f.step(input.dt * 1000f)
    }
    private fun hear(now: Float, feed: SceneFeed) {
        val dt = if (clock < 0f || now < clock) 1f / 60f else min(now - clock, 0.05f)
        clock = now
        input.dt = dt; input.time += dt; input.hits = 0
        feed.fill(input)
    }

    /** Remove animations: one settled moment, posed again only when a control has been turned. */
    fun pose(now: Float, feed: SceneFeed) {
        val f = dots ?: return
        val o = canvas ?: return
        hear(now, feed)
        var same = true
        for (i in 0 until 4) if (posed[i] != input.knob[i]) same = false
        if (same) return
        val level = input.level
        restart()
        clock = now
        for (i in 0 until 4) posed[i] = input.knob[i]
        val s = scene ?: return
        input.level = 0f; input.held = 0; input.hits = 0; input.playing = false; input.dt = 1f / 30f
        for (i in 0 until 60) { input.time += input.dt; f.clear(); s.frame(input, o) }
        input.level = level
        f.snap()
    }
}

/** The system's Remove animations (or a developer's animator scale of 0). */
private fun motionRemoved(context: Context) =
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

/**
 * Shows one scene. It runs in the draw phase only (nothing recomposes), at the display's rate while its sound plays,
 * calmer when idle, not at all once it has settled, and never when it's off screen (nothing draws it). GLASS on SUBTLE
 * or OFF halves its rate; Remove animations (or [posed]) leaves a still pose whose light follows the level.
 */
@Composable
fun SceneView(state: AppState, spec: SceneSpec, seed: Int, hue: Hue, feed: SceneFeed, modifier: Modifier,
              tile: Boolean = false, dim: Float = 1f, pinned: Boolean = false, posed: Boolean = false) {
    val host = remember(spec, seed, hue, posed) { SceneHost(spec, seed, hue) }
    val context = LocalContext.current
    val still = posed || remember(spec, seed) { motionRemoved(context) }
    val tel = state.telemetry
    val calm = state.glass.value != GlassLevel.FULL
    // a new value only when a frame is due, so the canvas isn't redrawn in between
    val tick = remember(host, feed) { derivedStateOf { host.pace.due(tel.frame.longValue, feed.busy()) } }
    Canvas(modifier) {
        tick.value
        host.pace.calm = calm
        val field = host.fit(size.width, size.height, tile) ?: return@Canvas
        if (still) { host.pose(tel.timeSec, feed); host.pace.moving = false } else {
            host.run(tel.timeSec, feed)
            host.pace.moving = field.animating
        }
        val cols = field.cols; val rows = field.rows
        val pitch = min(size.width / cols, size.height / rows)
        val at = Offset((size.width - cols * pitch) / 2f, (size.height - rows * pitch) / 2f)
        val light = if (still) 0.7f + 0.3f * host.input.level else 1f
        field.draw(this, at, pitch, host.paints, alpha = dim * light, ghost = false)
        if (pinned) {                                                    // a pin in the corner: this machine stays
            val r = pitch * 0.4f; val x = at.x + (cols - 3) * pitch; val y = at.y + 2f * pitch
            for (i in -1..1) drawCircle(Dot.Mid, r, Offset(x + i * pitch, y))
            for (i in 1..2) drawCircle(Dot.Mid, r, Offset(x, y + i * pitch))
        }
    }
}

/** The instrument's scene in its big window: tap for another, hold to keep this one. */
@Composable
private fun SceneStage(state: AppState, track: Int, sound: String, fits: List<String>, hue: Hue, pick: SceneCatalog.Pick, modifier: Modifier) {
    val all = SceneCatalog.list(state.trackKind(track))
    val feed = remember(track) { TrackFeed(state, track) }
    var said by remember { mutableStateOf("") }
    val saidAt = remember { mutableIntStateOf(0) }
    LaunchedEffect(saidAt.intValue) { if (said.isNotEmpty()) { delay(1600); said = "" } }
    fun say(s: String) { said = s; saidAt.intValue++ }
    Box(modifier.clip(RoundedCornerShape(10.dp)).background(Ph.Void)
        .navClickable(label = "SCENE: ${pick.spec.title}, ${pick.spec.blurb.trimEnd('.')}. Tap for another, hold to ${if (pick.pinned) "unpin" else "pin"}",
            onLongClick = {
                Info.show("LITTLE MACHINE")
                val c = SceneCatalog.togglePin(all, fits, sound, state.sceneChoice(track))
                state.setSceneChoice(track, c)
                say(if (c != null) "PINNED TO THIS TRACK" else "FOLLOWS THE SOUND")
            }) {
            Info.show("LITTLE MACHINE")
            SceneCatalog.next(all, fits, sound, state.sceneChoice(track))?.let { c ->
                state.setSceneChoice(track, c)
                say(all.firstOrNull { it.id == c.id }?.title ?: "")
            }
        }) {
        SceneView(state, pick.spec, pick.seed, hue, feed, Modifier.fillMaxSize().padding(6.dp), pinned = pick.pinned)
        if (said.isNotEmpty()) Text(said, style = Dot.label(Dot.White), maxLines = 1, softWrap = false,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp)
                .background(Dot.Black, RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
    }
}

/** The synth's window: its scene, or [pets] (the characters) when SCENES is off in SET → LOOK. */
@Composable
fun SynthScene(state: AppState, patch: SynthPatch, modifier: Modifier, pets: @Composable (Modifier) -> Unit) {
    val t = state.synthTrack.intValue
    val fits = synthFits(patch)
    val pick = if (state.scenesOn.value) SceneCatalog.choose(SYNTH_SCENES, fits, patch.name, state.sceneChoice(t)) else null
    if (pick == null) pets(modifier) else SceneStage(state, t, patch.name, fits, Hue.ICE, pick, modifier)
}

/** The drum machine's window: its scene, or [pets] (Big Dawg) when SCENES is off or there are none. */
@Composable
fun DrumScene(state: AppState, modifier: Modifier, pets: @Composable (Modifier) -> Unit) {
    val t = state.drumTrack.intValue
    val sound = state.drums.kit.value.name
    val pick = if (state.scenesOn.value) SceneCatalog.choose(DRUM_SCENES, emptyList(), sound, state.sceneChoice(t)) else null
    if (pick == null) pets(modifier) else SceneStage(state, t, sound, emptyList(), Hue.FIRE, pick, modifier)
}

/** The machine a track's sound brings, or null: PETS is picked in SET → LOOK, or the track is empty. */
internal fun trackPick(state: AppState, track: Int): SceneCatalog.Pick? {
    if (!state.scenesOn.value) return null
    val kind = state.trackKind(track)
    var fits = emptyList<String>()
    val sound = when (kind) {
        TrackKind.SYNTH -> state.synthPatchFor(track).also { fits = synthFits(it) }.name
        TrackKind.DRUMS -> state.drumsFor(track).kit.value.name
        TrackKind.SAMPLER -> { val sm = state.samplerFor(track); sm.regions.value; sm.info?.name ?: "" }   // the chops are state: a new sample is noticed
        TrackKind.EMPTY -> ""
    }
    return SceneCatalog.choose(SceneCatalog.list(kind), fits, sound, state.sceneChoice(track))
}

/** The colour an instrument's machine is drawn in. */
internal fun sceneHue(kind: TrackKind) = when (kind) { TrackKind.DRUMS -> Hue.FIRE; TrackKind.SAMPLER -> Hue.AURORA; else -> Hue.ICE }

/** A track's machine at any size, moved by the track (VISUAL → BAND, the mixer). */
@Composable
internal fun TrackMachine(state: AppState, track: Int, pick: SceneCatalog.Pick, tile: Boolean, dim: Float, modifier: Modifier) {
    val kind = state.trackKind(track)
    val feed = remember(track, kind) { TrackFeed(state, track) }
    SceneView(state, pick.spec, pick.seed, sceneHue(kind), feed, modifier, tile = tile, dim = dim)
}

/** A mixer strip's window: the same machine its track shows on its own screen, small. Tap picks the instrument, as before. */
@Composable
fun TrackWindow(state: AppState, track: Int, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val kind = state.trackKind(track)
    val pick = trackPick(state, track)
    if (pick == null) { CharacterWindow(state, track, selected, modifier, onClick); return }
    val muted = state.groove.channels.value.getOrNull(track)?.mute == true
    val name = state.tracks.value.getOrNull(track)?.name ?: ""
    TrackMachine(state, track, pick, true, if (muted) 0.3f else if (selected) 1f else 0.86f,
        modifier.clip(RoundedCornerShape(10.dp)).background(Ph.Void)
            .navClickable(label = "$name: ${kind.label.lowercase()}, pick an instrument") { Info.show("INSTRUMENT"); onClick() })
}

/** An instrument's machine outside any track (the picker's cards): plays a little phrase when [moving], else holds still. */
@Composable
internal fun DemoMachine(state: AppState, kind: TrackKind, scene: String, sound: String, moving: Boolean, dim: Float, modifier: Modifier) {
    val spec = remember(kind, scene) { SceneCatalog.list(kind).let { all -> all.firstOrNull { it.id == scene } ?: all.first() } }
    val seed = remember(sound) { SceneCatalog.seedOf(sound) }
    val feed = remember(kind) { DemoFeed(kind) { state.groove.groove.value.bpm } }
    SceneView(state, spec, seed, sceneHue(kind), feed, modifier, tile = true, dim = dim, posed = !moving)
}
