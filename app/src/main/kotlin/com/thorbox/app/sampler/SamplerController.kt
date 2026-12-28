// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.sampler

import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import com.thorbox.app.AppState
import com.thorbox.engine.NativeEngine
import com.thorbox.model.PlayMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * One of the 16 pads: which slice it plays and how.
 * [warp]: pitch changes keep the slice's length and timing (rendered per pad) instead of speeding it up like a turntable.
 * The PAD EDIT page: [pan] −1…1 · [attackMs] / [decayMs] (0 = hold) / [releaseMs] · low-pass [cutoff] 0…1 (1 = off) and
 * [reso] · [reverse] · [muteGroup] 0 off / 1…16 (pads in a group cut each other: open/closed hat) · [muteA]/[muteB]
 * pads this one cuts (-1 none) · [poly] hits overlap instead of retriggering · [velSens] 0…1 how much velocity sets level.
 * LOOP: [loopStart]/[loopEnd] 0…1 of the slice · [loopXfade] 0…1 of the longest crossfade that fits · [loopDir] ·
 * [latch] a tap starts it and the next tap stops it (it runs on its own) · [loopTail] letting go plays out past the loop.
 * [formant] semitones the voice's character moves, apart from its pitch (always rendered, so it works at pitch 0 too).
 * [mute] the pad doesn't play (from your fingers or the pattern) · [slice] the slice it plays when COPY or SWAP gave
 * it another pad's (-1: its own, the one with its number) · [speed] how fast the slice plays with its pitch kept (0.25 … 4, always rendered).
 */
data class PadSlot(
    val pitch: Int = 0, val fine: Int = 0, val mode: PlayMode = PlayMode.ONE_SHOT, val gainDb: Float = 0f, val warp: Boolean = false,
    val pan: Float = 0f, val attackMs: Float = 0f, val decayMs: Float = 0f, val releaseMs: Float = 15f,
    val cutoff: Float = 1f, val reso: Float = 0f, val reverse: Boolean = false,
    val muteGroup: Int = 0, val muteA: Int = -1, val muteB: Int = -1, val poly: Boolean = false, val velSens: Float = 1f,
    val loopStart: Float = 0f, val loopEnd: Float = 1f, val loopXfade: Float = 0f, val loopDir: com.thorbox.model.LoopDir = com.thorbox.model.LoopDir.FORWARD,
    val latch: Boolean = false, val loopTail: Boolean = false, val formant: Float = 0f,
    val mute: Boolean = false, val slice: Int = -1, val speed: Float = 1f,
)

/**
 * How the whole sample is time-stretched (pitch kept): OFF, SYNC (follow the project tempo),
 * HALF / DOUBLE time, FREE (the tempo you set, whatever the project does), or FIT it to a whole number of bars (works without a detected BPM, e.g. a
 * field recording).
 */
enum class StretchMode(val label: String) { OFF("OFF"), SYNC("SYNC"), HALF("HALF-TIME"), DOUBLE("DOUBLE-TIME"), FIT("FIT"), FREE("FREE") }

enum class ChopMode { AUTO, EQUAL, LAZY, RANDOM }

/**
 * Sampler flow:
 *   load → auto-chop to 16 pads → play. KEY MATCH / BPM SYNC re-render the sample with pitch and
 *   tempo kept independent (always from the original, so quality never degrades), and the
 *   slices follow automatically.
 * Slice positions are stored in ORIGINAL-sample frames and scaled to whichever buffer is playing.
 * Main-thread only.
 */
class SamplerController(private val app: AppState, val track: Int = 0) {
    private fun gp(local: Int) = NativeEngine.pad(track, local)   // global engine pad id
    private val preview get() = gp(NativeEngine.PREVIEW_PAD)
    /** This track's loaded sample (key/BPM analysis) and waveform peaks; the screens show the current track's. */
    var info: com.thorbox.app.LoadedSample? = null
    var peaks: FloatArray? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val pads = mutableStateOf(List(ChopLogic.PADS) { PadSlot() })
    val regions = mutableStateOf<List<Region>>(emptyList())     // ORIGINAL frames
    val selected = mutableIntStateOf(0)
    val chopMode = mutableStateOf(ChopMode.AUTO)
    val sensitivity = mutableFloatStateOf(0.6f)
    val equalCount = mutableIntStateOf(16)
    val keyMatch = mutableStateOf(false)
    val stretch = mutableStateOf(StretchMode.OFF)
    val fitBars = mutableIntStateOf(2)
    /** Your own key change (semitones, length kept) and tuning (cents). KEY MATCH stands in for [shift] while it's on. */
    val shift = mutableIntStateOf(0)
    val detune = mutableIntStateOf(0)
    /** FREE's speed (1 = as recorded), and LINK: the pitch follows the tempo, like a record. */
    val speed = mutableFloatStateOf(1f)
    val link = mutableStateOf(false)
    /** RUN ON: a pad plays from its cut on through the sample instead of stopping at the next cut (not a LOOP or a REVERSE pad). */
    val runOn = mutableStateOf(false)
    /** ONE AT A TIME (default): playing a pad silences the pad before it. Off = pads layer (mute groups still apply). */
    val chokeAll = mutableStateOf(true)
    /** The stretch / pitch algorithm for this track. A new sample gets AUTO; an older project keeps CLASSIC. */
    val algo = mutableStateOf(com.thorbox.model.StretchAlgo.AUTO)
    /** KEYS: the pad played chromatically on this track, or -1 (off). */
    val keysPad = mutableIntStateOf(-1)
    /** TRANSPOSE: semitones added to every pad on this track (on top of each pad's own pitch), −24 … +24. */
    val transpose = mutableIntStateOf(0)
    /** The stick's pitch flick moves the selected pad (false) or every pad (true: while SAMPLE → PITCH + TIME is showing). */
    val pitchAll = mutableStateOf(false)
    /** A pad's pitch as it plays: its own plus the track's transpose. */
    fun playPitch(s: PadSlot) = (s.pitch + transpose.intValue).coerceIn(-36, 36)
    /** Back-compat for projects / callers that think in "BPM SYNC on/off". */
    val bpmSync get() = stretch.value == StretchMode.SYNC
    val lazyRunning = mutableStateOf(false)
    val rendering = mutableStateOf(false)                       // a stretch is in progress
    /** Pads whose own render (KEEP LENGTH, FORMANT) is being made; they keep playing the last one until it lands. */
    val padRenders = mutableStateOf<Set<Int>>(emptySet())
    private val lazyMarkers = ArrayList<Long>()

    /** Where this track's sample came from (a library file, a field recording, the demo, or a project copy). */
    var sourceUri: android.net.Uri? = null

    /** Saved chop/pad state to apply when a project's sample finishes loading (instead of auto-chopping). */
    class Restore(val regions: List<Region>, val pads: List<PadSlot>, val chopMode: ChopMode, val sensitivity: Float,
                  val equalCount: Int, val keyMatch: Boolean, val stretch: StretchMode, val fitBars: Int,
                  val chokeAll: Boolean = true, val transpose: Int = 0,
                  val algo: com.thorbox.model.StretchAlgo = com.thorbox.model.StretchAlgo.CLASSIC, val keysPad: Int = -1,
                  val keyMatchByLock: Boolean = false,
                  /** NORMALIZE was on, and the levels from before it (a VOX kit or a project's sample: off). */
                  val normalized: Boolean = false, val preNormalize: List<PadSlot>? = null,
                  val shift: Int = 0, val detune: Int = 0, val speed: Float = 1f, val link: Boolean = false, val runOn: Boolean = false)
    var pendingRestore: Restore? = null
    var restoring: com.thorbox.model.SamplerDto? = null
    /** This track's chops, pads and settings as they are now: put back after a sample swap (STEMS). */
    fun snapshot() = Restore(regions.value, pads.value, if (chopMode.value == ChopMode.LAZY) ChopMode.AUTO else chopMode.value,
        sensitivity.floatValue, equalCount.intValue, keyMatch.value, stretch.value, fitBars.intValue, chokeAll.value, transpose.intValue, algo.value, keysPad.intValue, keyMatchByLock,
        normalized.value, preNormalize, shift.intValue, detune.intValue, speed.floatValue, link.value, runOn.value)
    fun onRestoreFailed() { pendingRestore = null }

    /** Forget the sample (new / opened project): pads go silent, the engine buffer is released. */
    fun clearSample() {
        stopChop(); projectJob?.cancel(); stopLazy(); releaseStretched(); history.clear(); loopJoin.value = emptyMap()
        if (originalId != 0) NativeEngine.unloadSample(originalId)
        originalId = 0; originalFrames = 0; playingId = 0; playingFrames = 0
        info = null; peaks = null; sourceUri = null; pendingRestore = null; restoring = null
        regions.value = emptyList(); pads.value = List(ChopLogic.PADS) { PadSlot() }
        chopMode.value = ChopMode.AUTO; sensitivity.floatValue = 0.6f; equalCount.intValue = 16
        keyMatch.value = false; stretch.value = StretchMode.OFF; fitBars.intValue = 2; chokeAll.value = true; transpose.intValue = 0
        algo.value = com.thorbox.model.StretchAlgo.AUTO; applyKeysPad(-1); keyMatchByLock = false
        normalized.value = false; preNormalize = null; plainPitchTime(); runOn.value = false
        assignAll()
    }

    var originalId = 0; private set
    var originalFrames = 0L; private set
    var playingId = 0; private set                               // what the pads point at now
    var playingFrames = 0L; private set
    private var pendingStretch = -1
    // Stretch request ids: per track, so a render always goes back to the track that asked (loads use small ids).
    private var nextReq = 1_000_000 + track * 100_000
    private val warpPending = HashMap<Int, Int>()                // request id → pad
    private val warpIds = IntArray(ChopLogic.PADS)               // per-pad rendered slice (0 = none)
    private val warpFrames = LongArray(ChopLogic.PADS)
    /** True for render results this track asked for (whole-sample stretch or a pad's WARP slice). */
    fun ownsRequest(id: Int) = id == pendingStretch || warpPending.containsKey(id)

    // ================= loading =================

    /** A freshly decoded sample: it becomes the source, gets auto-chopped and lands on all 16 pads. */
    fun onOriginalLoaded(sampleId: Int, frames: Long) {
        stopChop(); stopLazy(); releaseStretched(); history.clear(); loopJoin.value = emptyMap()
        val oldOriginal = originalId
        originalId = sampleId; originalFrames = frames
        playingId = sampleId; playingFrames = frames
        keyMatch.value = false; stretch.value = StretchMode.OFF; plainPitchTime()
        val r = pendingRestore; pendingRestore = null; restoring = null
        if (r == null) {
            // A new sample: per-pad levels were set for the old chops. Pads keep their play mode, pitch
            // and WARP (re-rendered below), but start at 0 dB: NORMALIZE gains of up to +24 dB must not carry over.
            normalized.value = false; preNormalize = null
            pads.value = pads.value.map { it.copy(gainDb = 0f, slice = -1, loopStart = 0f, loopEnd = 1f) }
            algo.value = com.thorbox.model.StretchAlgo.AUTO      // (CLASSIC is only for what an older project was made with)
        }
        if (r != null) {
            // Opening a project: put back its slices, pads and settings instead of auto-chopping.
            pads.value = List(ChopLogic.PADS) { r.pads.getOrElse(it) { PadSlot() } }
            runOn.value = r.runOn; chokeAll.value = r.chokeAll; transpose.intValue = r.transpose.coerceIn(-24, 24)
            algo.value = r.algo; applyKeysPad(r.keysPad)
            normalized.value = r.normalized; preNormalize = r.preNormalize       // (NORMALIZE belongs to the levels it set, not to the track)
            chopMode.value = if (r.chopMode == ChopMode.LAZY) ChopMode.AUTO else r.chopMode
            sensitivity.floatValue = r.sensitivity; equalCount.intValue = r.equalCount
            regions.value = r.regions.filter { it.start in 0 until frames && it.end in 1..frames && it.end > it.start }
            android.util.Log.i("ThorboxSampler", "restore: kept ${regions.value.size} of ${r.regions.size} regions (frames=$frames)")
        }
        // to be chopped: equal slices until the hits are found, not the last sample's (and if you move a slice before that, yours stay)
        val chop = r == null || regions.value.isEmpty()
        if (chop) regions.value = ChopLogic.equal(frames, ChopLogic.PADS)
        assignAll()
        app.groove.resendClip(track)                          // the pattern leaves muted pads out, and which are muted may just have changed
        if (oldOriginal != 0 && oldOriginal != sampleId) NativeEngine.unloadSample(oldOriginal)
        if (chop) rechop()
        // KEY LOCK: a new sample lands already in the project key
        // (not for a RESAMPLE: that's the project's own audio, already in its key and tempo)
        val bounced = resampleNext; resampleNext = false
        if (r == null && !bounced && app.lockAll.value && info?.key != null) { keyMatch.value = true; keyMatchByLock = true; rerender(); return }
        if (r != null) { shift.intValue = clampShift(r.shift); detune.intValue = r.detune.coerceIn(-100, 100); speed.floatValue = PitchTime.speed(r.speed); link.value = r.link }
        if (r != null && (r.keyMatch || r.stretch != StretchMode.OFF || r.shift != 0 || r.detune != 0)) {
            keyMatch.value = r.keyMatch; keyMatchByLock = r.keyMatch && r.keyMatchByLock; stretch.value = r.stretch; fitBars.intValue = r.fitBars.coerceIn(1, 16); rerender()
        } else renderWarps()
    }

    /** Something this track's sound still waits for: chops being found, a stretch or a pad's render asked for or on its way. */
    fun settling() = chopJob?.isActive == true || projectJob?.isActive == true || pendingStretch >= 0 ||
        warpPending.isNotEmpty() || warpJob?.isActive == true || padJobs.any { it?.isActive == true }

    fun onStretchLoaded(requestId: Int, sampleId: Int, frames: Long) {
        warpPending.remove(requestId)?.let { pad -> onWarpLoaded(pad, sampleId, frames); return }
        if (requestId != pendingStretch) { NativeEngine.unloadSample(sampleId); return }   // superseded
        pendingStretch = -1; rendering.value = false
        val old = playingId
        playingId = sampleId; playingFrames = frames
        assignAll()
        if (old != originalId && old != 0) NativeEngine.unloadSample(old)
        renderWarps()                                        // slices come from the new render
    }

    fun onStretchFailed(requestId: Int) {
        warpPending.remove(requestId)?.let { showPadRenders(); return }
        if (requestId == pendingStretch) { pendingStretch = -1; rendering.value = false }
    }

    // ================= per-pad WARP =================

    /** Turn WARP (KEEP LENGTH) on/off for pad [i]: on, its pitch no longer changes its length. */
    fun toggleWarp(i: Int) { updatePad(i) { it.copy(warp = !it.warp) } }

    /** A pad that plays a render of its own: pitched without changing length, at its own speed, or with its formants moved. */
    private fun needsRender(s: PadSlot) = (s.warp && (playPitch(s) != 0 || s.fine != 0)) || s.formant != 0f || s.speed != 1f

    /** (Re)render every pad that needs it, from whatever the pads currently play. */
    private var warpJob: kotlinx.coroutines.Job? = null
    private fun renderWarps() {
        if (pads.value.none(::needsRender) && warpIds.all { it == 0 } && warpPending.isEmpty()) return
        warpJob?.cancel()                                     // marker drags call this every frame: render once they settle
        warpJob = scope.launch { kotlinx.coroutines.delay(150); for (p in 0 until ChopLogic.PADS) renderWarp(p) }
    }
    /** The same for one pad: a knob being dragged asks many times a second, and only where it stops is worth rendering. */
    private val padJobs = arrayOfNulls<kotlinx.coroutines.Job>(ChopLogic.PADS)
    private fun renderSoon(p: Int) {
        padJobs[p]?.cancel()
        if (!needsRender(pads.value[p])) { renderWarp(p); return }
        padJobs[p] = scope.launch { kotlinx.coroutines.delay(120); renderWarp(p) }
    }
    private fun showPadRenders() { padRenders.value = warpPending.values.toSet() }

    private fun renderWarp(p: Int) {
        val slot = pads.value[p]
        warpPending.entries.removeAll { it.value == p }          // only the newest render per pad counts
        val range = if (needsRender(slot) && playingId != 0) frameRange(renderRegion(p)) else null
        if (range == null || range.second - range.first < 256) { dropWarp(p); assignPad(p); showPadRenders(); return }
        val id = nextReq++
        warpPending[id] = p; showPadRenders()
        // KEEP LENGTH bakes the pitch in (the engine renders ±24 st); without it only the formants are, and the pitch stays turntable-style
        val semis = if (slot.warp) (playPitch(slot) + slot.fine / 100.0).coerceIn(-24.0, 24.0) else 0.0
        NativeEngine.stretchSample(playingId, slot.speed.toDouble(), semis, id, range.first, range.second, algo.value.ordinal, slot.formant)
    }

    /** A stretch of the original in frames of the buffer the pads share now, or null when there's nothing in it. */
    private fun frameRange(reg: Region?): Pair<Long, Long>? {
        if (reg == null) return null
        val scale = if (originalFrames > 0) playingFrames.toDouble() / originalFrames else 1.0
        val a = (reg.start * scale).toLong(); val b = (reg.end * scale).toLong().coerceAtMost(playingFrames)
        return if (b > a) a to b else null
    }

    private fun onWarpLoaded(p: Int, sampleId: Int, frames: Long) {
        val slot = pads.value[p]
        showPadRenders()
        if (!needsRender(slot)) { NativeEngine.unloadSample(sampleId); return }
        val old = warpIds[p]
        warpIds[p] = sampleId; warpFrames[p] = frames
        assignPad(p)
        if (old != 0) NativeEngine.unloadSample(old)
    }

    private fun dropWarp(p: Int) {
        if (warpIds[p] != 0) NativeEngine.unloadSample(warpIds[p])
        warpIds[p] = 0; warpFrames[p] = 0
    }

    /** Point pad [p] at its WARP render (whole buffer, pitch baked in) or at the shared sample + its slice. */
    private fun assignPad(p: Int) {
        val slot = pads.value[p]
        if (playsRender(p)) {
            NativeEngine.assignSample(gp(p), warpIds[p])
            NativeEngine.setPadRegion(gp(p), 0, warpFrames[p].coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            if (slot.warp) NativeEngine.setPitch(gp(p), 0, 0f) else NativeEngine.setPitch(gp(p), playPitch(slot), slot.fine.toFloat())
        } else {
            NativeEngine.assignSample(gp(p), playingId)
            val reg = playRegion(p)
            val scale = if (originalFrames > 0) playingFrames.toDouble() / originalFrames else 1.0
            if (reg == null) NativeEngine.setPadRegion(gp(p), 0, 1)
            else NativeEngine.setPadRegion(gp(p), (reg.start * scale).toLong().coerceIn(0, Int.MAX_VALUE.toLong()).toInt(),
                (reg.end * scale).toLong().coerceIn(0, Int.MAX_VALUE.toLong()).toInt())
            NativeEngine.setPitch(gp(p), playPitch(slot), slot.fine.toFloat())
        }
    }

    /** Pad [p] is playing a render of its own (its slice alone), not the sample the pads share. */
    fun playsRender(p: Int) = warpIds[p] != 0 && needsRender(pads.value[p])

    /** What pad [p] plays, in ORIGINAL frames: its slice, or with RUN ON from its cut to the end of the sample. */
    private fun playRegion(p: Int): Region? = regionOf(p)?.let { PitchTime.runOn(it, originalFrames, runOn.value, pads.value[p]) }
    /** The same for a pad with a render of its own, which runs on for at most [RUN_ON_S]: sixteen whole songs would never be ready. */
    private fun renderRegion(p: Int): Region? = playRegion(p)?.let { r ->
        val slice = regionOf(p) ?: return null
        val most = RUN_ON_S * (info?.sampleRate ?: 48000)
        r.copy(end = maxOf(slice.end, minOf(r.end, r.start + most)))
    }
    /** Pad [p]'s slice inside the buffer it plays now: that buffer's id, and where in it the slice is. */
    private fun sliceIn(p: Int): Triple<Int, Long, Long>? {
        val slice = regionOf(p) ?: return null
        if (!playsRender(p)) return frameRange(slice)?.let { Triple(playingId, it.first, it.second) }
        val whole = renderRegion(p) ?: return null
        val end = (warpFrames[p].toDouble() * slice.length / whole.length.coerceAtLeast(1L)).toLong().coerceIn(1L, warpFrames[p].coerceAtLeast(1L))
        return Triple(warpIds[p], 0L, end)
    }
    /** Where the playhead ([at], 0 … 1 of what [pad] is playing) is in the original sample, in frames; negative when nothing plays. */
    fun playheadFrame(at: Float, pad: Int): Double = when {
        at < 0f -> -1.0
        pad in 0 until ChopLogic.PADS && playsRender(pad) -> renderRegion(pad)?.let { it.start + at.toDouble() * it.length } ?: -1.0
        else -> at.toDouble() * originalFrames
    }
    /** How long pad [p]'s slice lasts at the tempo and speed it's played at (its turntable pitch aside), or null when it's empty. */
    fun secondsOf(p: Int): Double? = regionOf(p)?.let {
        it.length.toDouble() / (info?.sampleRate ?: 44100).coerceAtLeast(1) / stretchTempo() / pads.value[p].speed
    }
    /** RUN ON for this track's pads. */
    fun setRunOn(on: Boolean) = edit("run on $on") { runOn.value = on; pushRegions() }

    private fun releaseStretched() {
        if (playingId != 0 && playingId != originalId) NativeEngine.unloadSample(playingId)
        pendingStretch = -1; rendering.value = false
        warpJob?.cancel(); padJobs.forEach { it?.cancel() }
        warpPending.clear(); showPadRenders()
        for (p in 0 until ChopLogic.PADS) dropWarp(p)
    }

    // ================= chopping =================

    /**
     * The next sample is a RESAMPLE: bar-aligned audio at the project tempo, so it's cut into 16 equal
     * slices (every slice on the grid) and KEY LOCK leaves it alone.
     */
    fun prepareResample() {
        stopLazy()
        chopMode.value = ChopMode.EQUAL; equalCount.intValue = 16
        resampleNext = true
    }
    private var resampleNext = false

    fun setChopMode(m: ChopMode) = edit("chop") {
        if (m == ChopMode.LAZY) startLazy() else stopLazy()
        chopMode.value = m
        if (m != ChopMode.LAZY) rechop()
    }

    fun setSensitivity(s: Float) = edit("detect") { sensitivity.floatValue = s.coerceIn(0f, 1f); if (chopMode.value == ChopMode.AUTO) rechop() }
    fun setEqualCount(n: Int) = edit("chop $n") { equalCount.intValue = n; chopMode.value = ChopMode.EQUAL; stopLazy(); rechop() }

    /** The chop being worked out (finding the hits takes a moment, off the main thread). Only the newest one lands. */
    private var chopJob: kotlinx.coroutines.Job? = null
    /** Whatever changes the chops from here on is newer than a chop still being worked out, which mustn't land on top of it. */
    private fun stopChop() { chopJob?.cancel(); chopJob = null }

    fun rechop() {
        stopChop()
        if (originalId == 0) return
        when (chopMode.value) {
            ChopMode.EQUAL -> applyRegions(ChopLogic.equal(originalFrames, equalCount.intValue))
            ChopMode.AUTO -> {
                val id = originalId; val sens = sensitivity.floatValue; val frames = originalFrames
                chopJob = scope.launch {
                    val starts = withContext(Dispatchers.Default) {
                        val out = LongArray(ChopLogic.PADS)
                        val n = NativeEngine.transients(id, sens, ChopLogic.PADS, out)
                        out.take(n)
                    }
                    if (id != originalId) return@launch
                    // Too few transients (a pad, a vocal): fall back to equal slices so all 16 pads do something.
                    applyRegions(if (starts.size >= 4) ChopLogic.fromStarts(starts, frames) else ChopLogic.equal(frames, 16))
                }
            }
            ChopMode.RANDOM -> {
                val id = originalId; val frames = originalFrames; val seed = randomSeed
                chopJob = scope.launch {
                    val hits = withContext(Dispatchers.Default) {
                        val out = LongArray(64)
                        val n = NativeEngine.transients(id, 0.85f, 64, out)      // lots of candidates to pick from
                        out.copyOf(n)
                    }
                    if (id != originalId) return@launch
                    applyRegions(ChopLogic.random(frames, hits, seed))
                }
            }
            ChopMode.LAZY -> Unit
        }
    }

    private var randomSeed = System.nanoTime()
    /** RANDOM: a new random chop every tap (cuts snap to hits where it can). */
    fun randomChop() = edit("random $randomSeed") { stopLazy(); randomSeed = System.nanoTime(); chopMode.value = ChopMode.RANDOM; rechop() }

    fun moveMarker(index: Int, originalFrame: Long) = edit("marker $index") { stopChop(); applyRegions(ChopLogic.moveStart(regions.value, index, originalFrame), fresh = false) }

    private fun startLazy() {
        if (originalId == 0) return
        stopChop()
        lazyMarkers.clear()
        applyRegions(listOf(Region(0, originalFrames)))
        lazyRunning.value = true
        NativeEngine.setPadRegion(preview, 0, -1)
        NativeEngine.setPlayMode(preview, NativeEngine.PlayMode.ONE_SHOT)
        NativeEngine.noteOn(preview, 0.9f)
    }

    private fun stopLazy() {
        if (!lazyRunning.value) return
        lazyRunning.value = false
        NativeEngine.noteOff(preview)
    }

    /** Plays the whole sample from the top (a quick listen; tap again to stop). */
    fun togglePreview(playing: Boolean) {
        NativeEngine.setPadRegion(preview, 0, -1)
        NativeEngine.setPlayMode(preview, NativeEngine.PlayMode.GATE)
        if (playing) NativeEngine.noteOn(preview, 0.9f) else NativeEngine.noteOff(preview)
    }

    /** [fresh]: a new set of chops, so every pad goes back to its own slice, looped whole (points set in the old slices mean nothing here). */
    private fun applyRegions(r: List<Region>, fresh: Boolean = true) {
        val was = pads.value
        if (fresh) { pads.value = was.map { it.copy(slice = -1, loopStart = 0f, loopEnd = 1f) }; loopJoin.value = emptyMap() }
        if (r != regions.value && normalized.value) {
            // new slices: NORMALIZE's gains were measured on the old ones; put the levels back first
            val prev = preNormalize
            pads.value = pads.value.mapIndexed { i, p -> p.copy(gainDb = prev?.getOrNull(i)?.gainDb ?: 0f) }
            normalized.value = false; preNormalize = null
        }
        regions.value = r
        pushRegions()
        val now = pads.value
        if (now != was) for (p in now.indices) if (now[p] != was.getOrNull(p)) pushPadModes(p, now[p])
    }

    // ================= KEY MATCH / BPM SYNC =================

    fun keyShift(): Int {
        val s = info?.key ?: return 0
        val p = app.projectKey()
        return ChopLogic.keyMatchSemis(s, p)
    }
    fun tempoRatio(): Double {
        val b = info?.bpm ?: return 1.0
        return ChopLogic.syncRatio(b, app.groove.groove.value.bpm)
    }

    /** KEY MATCH holds the sample in the project's key, so it and LINK (the pitch goes where the tempo takes it) switch each other off. */
    fun toggleKeyMatch() = edit("key match") { keyMatch.value = !keyMatch.value; keyMatchByLock = false; if (keyMatch.value) link.value = false; rerender() }

    // ================= your own key and tempo (the PITCH + TIME page) =================

    private fun clampShift(st: Int) = st.coerceIn(-PitchTime.MAX_SHIFT, PitchTime.MAX_SHIFT)
    private fun plainPitchTime() { shift.intValue = 0; detune.intValue = 0; speed.floatValue = 1f; link.value = false }
    /** The key change in semitones, yours or KEY MATCH's. */
    fun shiftNow() = if (keyMatch.value) keyShift() else shift.intValue
    /** Everything that moves the whole sample's pitch in its render: the key change, the tuning and LINK. */
    fun pitchNow(): Double = (shiftNow() + detune.intValue / 100.0 + if (link.value) PitchTime.turntable(stretchTempo()) else 0.0)
        .coerceIn(-PitchTime.MAX_SHIFT.toDouble(), PitchTime.MAX_SHIFT.toDouble())                // as far as a render goes
    /** The key you hear: the detected one, moved by all of that and by ALL PADS. */
    fun keyNow(): com.thorbox.model.MusicalKey? = info?.key?.let { PitchTime.moved(it, pitchNow().roundToInt() + transpose.intValue) }
    /** The tempo you hear, or null when the sample has none. */
    fun bpmNow(): Float? = info?.bpm?.let { (it * stretchTempo()).toFloat() }

    /** Move the whole sample to [st] semitones from where it was recorded, its length kept. */
    fun setShift(st: Int) = edit("shift") { shift.intValue = clampShift(st); keyMatch.value = false; keyMatchByLock = false; renderSoon() }
    /** An octave up (1) or down (-1), if there's one left: the key never changes. */
    fun octave(d: Int) { val st = shiftNow() + 12 * d; if (st == clampShift(st)) setShift(st) }
    /** Move it the shortest way to where it sounds in [root]. */
    fun shiftTo(root: com.thorbox.model.PitchClass) {
        val from = info?.key?.root ?: return
        val linked = if (link.value) PitchTime.turntable(stretchTempo()) else 0.0
        val others = (detune.intValue / 100.0 + linked).roundToInt() + transpose.intValue
        setShift(PitchTime.nearest(PitchTime.moved(from, others), root))
    }
    fun setDetune(ct: Int) = edit("detune") { detune.intValue = ct.coerceIn(-100, 100); renderSoon() }
    /** A tempo of your own: [v] times as fast as recorded. Back at 1, stretching is off. */
    fun setSpeed(v: Float) = edit("speed") {
        speed.floatValue = PitchTime.speed(v)
        stretch.value = if (kotlin.math.abs(speed.floatValue - 1f) < 1e-4f) StretchMode.OFF else StretchMode.FREE
        renderSoon()
    }
    /** [steps] on from the tempo it has now, however it got there. */
    fun nudgeSpeed(steps: Int) = setSpeed(PitchTime.step(stretchTempo().toFloat(), info?.bpm, steps))
    fun setLink(on: Boolean) = edit("link $on") { link.value = on; if (on) { shift.intValue = shiftNow(); keyMatch.value = false; keyMatchByLock = false }; rerender() }
    /** As recorded: no key change, tuning, stretch or LINK. */
    fun resetPitchTime() = edit("pitch and time off") { plainPitchTime(); keyMatch.value = false; keyMatchByLock = false; stretch.value = StretchMode.OFF; rerender() }
    fun pitchTimeSet() = keyMatch.value || stretch.value != StretchMode.OFF || shift.intValue != 0 || detune.intValue != 0 || link.value

    /** A control being turned asks many times a second: render where it stops. */
    private fun renderSoon() {
        projectJob?.cancel()
        projectJob = scope.launch { kotlinx.coroutines.delay(120); rerender() }
    }

    /** KEY LOCK turned KEY MATCH on for this track (so turning the lock off puts it back). */
    var keyMatchByLock = false; private set
    fun lockToKey(on: Boolean) {
        if (on && !keyMatch.value) { keyMatch.value = true; link.value = false; keyMatchByLock = true; rerender() }
        else if (!on && keyMatchByLock) { keyMatch.value = false; keyMatchByLock = false; rerender() }
    }
    fun setStretch(m: StretchMode, bars: Int = fitBars.intValue) = edit("stretch $m $bars") {
        stretch.value = m; fitBars.intValue = bars.coerceIn(1, 16); rerender()
    }
    /** The pitch / time method. Everything rendered with the old one is made again; it plays on until the new one is ready. */
    fun setAlgo(a: com.thorbox.model.StretchAlgo) {
        if (a == algo.value) return
        edit("method $a") { algo.value = a; if (playingId != originalId || pendingStretch >= 0) rerender() else renderWarps() }
    }
    /** Something on this track is rendered with the method (so changing it can be heard). */
    fun usesAlgo() = playingId != originalId || pendingStretch >= 0 || pads.value.any(::needsRender)
    /** Speed factor for the current stretch mode (>1 = faster / shorter), or 1 when it can't apply. */
    fun stretchTempo(): Double = when (stretch.value) {
        StretchMode.OFF -> 1.0
        StretchMode.SYNC -> tempoRatio()
        StretchMode.HALF -> 0.5
        StretchMode.DOUBLE -> 2.0
        StretchMode.FREE -> speed.floatValue.toDouble()
        StretchMode.FIT -> {
            val sr = info?.sampleRate ?: 0
            if (sr <= 0 || originalFrames <= 0) 1.0 else {
                val seconds = originalFrames.toDouble() / sr
                val target = fitBars.intValue * 4 * 60.0 / app.groove.groove.value.bpm
                (seconds / target).coerceIn(0.25, 4.0)
            }
        }
    }
    /** Short read-out for the STRETCH button: "SYNC 93→90", "FIT 2 BARS ×0.87"… */
    fun stretchLabel(): String = when (stretch.value) {
        StretchMode.OFF -> "OFF"
        StretchMode.SYNC -> info?.bpm?.let { "SYNC " + ChopLogic.syncLabel(it, app.groove.groove.value.bpm) } ?: "SYNC"
        StretchMode.HALF -> "HALF-TIME"
        StretchMode.DOUBLE -> "DOUBLE-TIME"
        StretchMode.FREE -> String.format(java.util.Locale.US, "×%.2f", speed.floatValue)
        StretchMode.FIT -> String.format(java.util.Locale.US, "FIT %d BAR%s ×%.2f", fitBars.intValue, if (fitBars.intValue == 1) "" else "S", stretchTempo())
    }

    /** Call when the project tempo or key changes while a match is on. */
    fun projectChanged() {
        if (!keyMatch.value && stretch.value != StretchMode.SYNC && stretch.value != StretchMode.FIT) return
        renderSoon()                                          // a tempo being dragged: render where it stops, not every step of the way
    }
    private var projectJob: kotlinx.coroutines.Job? = null

    private fun rerender() {
        projectJob?.cancel()                                  // whatever was waiting to render asks for the same
        if (originalId == 0) return
        val semis = pitchNow()
        val tempo = stretchTempo()
        if (kotlin.math.abs(semis) < 1e-3 && kotlin.math.abs(tempo - 1.0) < 1e-3) {   // back to the original
            val old = playingId
            pendingStretch = -1; rendering.value = false
            playingId = originalId; playingFrames = originalFrames
            assignAll()
            if (old != originalId && old != 0) NativeEngine.unloadSample(old)
            renderWarps()
            return
        }
        val id = nextReq++
        pendingStretch = id; rendering.value = true
        NativeEngine.stretchSample(originalId, tempo, semis, id, algo = algo.value.ordinal)
    }

    // ================= pads =================

    private fun assignAll() {
        NativeEngine.assignSample(preview, playingId)
        for (p in 0 until ChopLogic.PADS) { assignPad(p); pushPadModes(p, pads.value[p]) }
    }

    // ================= NORMALIZE =================

    /** On while the pads carry NORMALIZE gains; tapping again puts the previous levels back. */
    val normalized = mutableStateOf(false)
    private var preNormalize: List<PadSlot>? = null

    /**
     * NORMALIZE: every chop to the same loudness (its loudest 50 ms), using per-pad gain (±24 dB),
     * never pushing a pad's peak above −1 dBFS. The common level is the median of what each pad can
     * reach, so one peaky pad can't drag the rest down. Toggle: a second tap restores the old levels.
     * Returns a one-line message for the status bar.
     */
    fun toggleNormalize(): String {
        if (normalized.value) {
            val prev = preNormalize
            edit("normalize off") {
                if (prev != null) for (i in pads.value.indices) updatePad(i) { it.copy(gainDb = prev.getOrNull(i)?.gainDb ?: 0f) }
                normalized.value = false; preNormalize = null
            }
            return "Pad levels back as they were"
        }
        val on = pads.value.indices.filter { regionOf(it) != null }
        val regs = on.mapNotNull(::regionOf)
        if (originalId == 0 || regs.isEmpty()) return "Load a sample first"
        val arr = LongArray(regs.size * 2) { if (it % 2 == 0) regs[it / 2].start else regs[it / 2].end }
        val lv = FloatArray(regs.size * 2)
        if (!NativeEngine.regionLevels(originalId, arr, lv)) return "Couldn't measure the pads"
        val gains = NormalizeMath.gains(FloatArray(regs.size) { lv[2 * it] }, FloatArray(regs.size) { lv[2 * it + 1] })
        edit("normalize on") {
            preNormalize = pads.value
            for (k in on.indices) updatePad(on[k]) { it.copy(gainDb = gains[k]) }
            normalized.value = true
        }
        val moved = gains.count { kotlin.math.abs(it) >= 0.5f }
        return "Normalized: $moved of ${regs.size} pads levelled (peaks kept under −1 dBFS)"
    }

    /** Slices changed (re-chop, marker drag): every pad's region, and warped pads re-render their slice. */
    private fun pushRegions() { for (p in 0 until ChopLogic.PADS) assignPad(p); renderWarps() }

    private fun pushPadModes(i: Int, s: PadSlot) {
        val g = gp(i)
        NativeEngine.setPlayMode(g, NativeEngine.PlayMode.entries[s.mode.ordinal])
        NativeEngine.setPadGain(g, if (s.mute) 0f else 10f.pow(s.gainDb / 20f))
        val P = NativeEngine.PadParam
        NativeEngine.setPadParam(g, P.PAN, s.pan)
        NativeEngine.setPadParam(g, P.ATTACK_MS, s.attackMs.coerceAtLeast(1f))
        NativeEngine.setPadParam(g, P.DECAY_MS, s.decayMs)
        NativeEngine.setPadParam(g, P.RELEASE_MS, s.releaseMs)
        NativeEngine.setPadParam(g, P.CUTOFF, s.cutoff)
        NativeEngine.setPadParam(g, P.RESO, s.reso)
        NativeEngine.setPadParam(g, P.REVERSE, if (s.reverse) 1f else 0f)
        NativeEngine.setPadParam(g, P.MUTE_GROUP, s.muteGroup.toFloat())
        NativeEngine.setPadParam(g, P.MUTE_A, s.muteA.toFloat())
        NativeEngine.setPadParam(g, P.MUTE_B, s.muteB.toFloat())
        NativeEngine.setPadParam(g, P.POLY, if (s.poly) 1f else 0f)
        NativeEngine.setPadParam(g, P.VEL_SENS, s.velSens)
        NativeEngine.setPadParam(g, P.CHOKE_ALL, if (chokeAll.value) 1f else 0f)
        NativeEngine.setPadParam(g, P.LOOP_START, s.loopStart)
        NativeEngine.setPadParam(g, P.LOOP_END, s.loopEnd)
        NativeEngine.setPadParam(g, P.LOOP_XFADE, s.loopXfade)
        NativeEngine.setPadParam(g, P.LOOP_DIR, s.loopDir.ordinal.toFloat())
        NativeEngine.setPadParam(g, P.LATCH, if (s.latch) 1f else 0f)
        NativeEngine.setPadParam(g, P.LOOP_TAIL, if (s.loopTail) 1f else 0f)
        NativeEngine.setPadParam(g, P.KEEP_LENGTH, if (s.warp) 1f else 0f)
    }

    /** KEYS: play pad [p] chromatically from the track's notes 24 and up (-1 = off). One undo step. */
    fun setKeysPad(p: Int) { if (p != keysPad.intValue) edit("keys $p") { applyKeysPad(p) } }
    private fun applyKeysPad(p: Int) {
        keysPad.intValue = if (p in 0 until ChopLogic.PADS) p else -1
        NativeEngine.setKeysPad(track, keysPad.intValue)
    }

    /** TRANSPOSE every pad by [st] semitones (turntable-style; WARP pads re-render, keeping their length). */
    fun setTranspose(st: Int) {
        val v = st.coerceIn(-24, 24)
        if (v == transpose.intValue) return
        edit("transpose") {
            transpose.intValue = v
            for (p in 0 until ChopLogic.PADS) assignPad(p)
            renderWarps()
        }
    }

    /** ONE AT A TIME on/off for this track's 16 pads. */
    fun setChokeAll(on: Boolean) = edit("choke $on") {
        chokeAll.value = on
        pads.value.forEachIndexed { i, s -> pushPadModes(i, s) }
    }

    /**
     * SEQ CHOPS: write this track's pattern so the chops play back in their original order and timing
     * (the loop, rebuilt as pad hits), ready to rearrange step by step. The grid spans the sample:
     * by its BPM (half / double time when stretched that way), or the FIT bars, or one bar when the
     * sample has no tempo. Returns the toast's (title, detail).
     */
    fun sequenceChops(): Pair<String, String> {
        val regs = regions.value
        if (regs.isEmpty() || originalFrames <= 0) return "NOTHING TO SEQUENCE" to "Load a sample and chop it first"
        val sr = (info?.sampleRate ?: 44100).toDouble()
        val secs = originalFrames / sr
        val bpm = info?.bpm?.toDouble()
        val steps16 = when {
            stretch.value == StretchMode.FIT -> fitBars.intValue * 16
            // a tempo of your own: its steps are the project's, over the length it has now
            stretch.value == StretchMode.FREE && bpm != null -> (secs / stretchTempo() * app.groove.groove.value.bpm / 60.0 * 4.0).roundToInt().coerceAtLeast(1)
            bpm != null && bpm > 0 -> {
                val raw = secs * bpm / 60.0 * 4.0 * when (stretch.value) { StretchMode.HALF -> 2.0; StretchMode.DOUBLE -> 0.5; else -> 1.0 }
                raw.roundToInt().coerceAtLeast(1)
            }
            else -> if (regs.size <= 16) 16 else 32
        }
        val lenSteps = (((steps16 + 15) / 16) * 16).coerceIn(16, 64)
        val at = ChopLogic.chopSteps(regs, originalFrames, steps16, lenSteps)
        val placed = at.withIndex().filter { it.value >= 0 }.sortedBy { it.value }
        val st = com.thorbox.app.groove.STEP_TICKS
        val notes = placed.mapIndexedNotNull { k, iv ->
            val next = placed.getOrNull(k + 1)?.value ?: lenSteps
            val pad = padFor(iv.index) ?: return@mapIndexedNotNull null       // COPY took its pad: that chop is on none
            com.thorbox.model.NoteEvent(tick = iv.value * st, lengthTicks = ((next - iv.value).coerceAtLeast(1)) * st, note = pad, velocity = 0.85f)
        }
        app.groove.setPattern(track, lenSteps * st, notes)
        val bars = lenSteps / 16
        val dropped = regs.size - placed.size
        return "SEQUENCED ${notes.size} CHOPS · $bars BAR${if (bars == 1) "" else "S"}" to
            (if (dropped > 0) "$dropped didn't fit in 4 bars. " else "") + "Tap a step to put the selected pad there · long-press to clear it"
    }

    /** Silence this track's pads now (one-shots too), and the chop preview. */
    fun stopAll() {
        if (lazyRunning.value) stopLazy()
        NativeEngine.noteOff(preview)
        NativeEngine.stopPads(track)
    }

    /** Change pad [i]. An undo step (a drag is one), unless it's [undoable] = false: automation playing back. */
    fun updatePad(i: Int, undoable: Boolean = true, f: (PadSlot) -> PadSlot) {
        val list = pads.value.toMutableList()
        val gap = LoopMath.minGap(regionOf(i)?.length ?: 0L)
        val n = f(list[i]).let {
            val (ls, le) = LoopMath.ordered(it.loopStart, it.loopEnd, gap)
            it.copy(pitch = it.pitch.coerceIn(-24, 24), fine = it.fine.coerceIn(-100, 100), gainDb = it.gainDb.coerceIn(-24f, 24f),
                pan = it.pan.coerceIn(-1f, 1f), attackMs = it.attackMs.coerceIn(0f, 5000f), decayMs = it.decayMs.coerceIn(0f, 20000f),
                releaseMs = it.releaseMs.coerceIn(1f, 5000f), cutoff = it.cutoff.coerceIn(0f, 1f), reso = it.reso.coerceIn(0f, 1f),
                muteGroup = it.muteGroup.coerceIn(0, 16), muteA = it.muteA.coerceIn(-1, 15), muteB = it.muteB.coerceIn(-1, 15),
                velSens = it.velSens.coerceIn(0f, 1f), loopStart = ls, loopEnd = le, loopXfade = it.loopXfade.coerceIn(0f, 1f),
                formant = it.formant.coerceIn(-12f, 12f), slice = it.slice.coerceIn(-1, 15), speed = PitchTime.speed(it.speed))
        }
        if (n == list[i]) return
        if (undoable) note("pad $i")
        val old = list[i]
        list[i] = n; pads.value = list
        pushPadModes(i, n)
        if (n.warp != old.warp || n.pitch != old.pitch || n.fine != old.fine || n.formant != old.formant || n.slice != old.slice ||
            n.speed != old.speed || (runOn.value && (n.mode != old.mode || n.reverse != old.reverse))) {
            assignPad(i)                                      // immediate: plain pitch now, its render follows
            renderSoon(i)
        }
        if (n.mute != old.mute) app.groove.resendClip(track)  // the pattern stops (or starts) triggering it
        if (n.loopStart != old.loopStart || n.loopEnd != old.loopEnd || n.slice != old.slice) loopJoin.value = loopJoin.value - i
    }

    // ================= which slice a pad plays =================

    /** The slice pad [p] plays (its own number, unless COPY or SWAP gave it another). */
    fun sliceOf(p: Int) = PadOps.sliceOf(pads.value, p, regions.value.size)
    /** Pad [p]'s stretch of the original sample, or null when it's empty. */
    fun regionOf(p: Int): Region? = regions.value.getOrNull(sliceOf(p))
    /** The pad that plays slice [s] (the one with its number first), or null when none does. */
    fun padFor(s: Int): Int? = if (sliceOf(s) == s) s else pads.value.indices.firstOrNull { sliceOf(it) == s }

    // ================= pad actions: play mode, INFINITE, copy, swap, mute =================

    /** ONE SHOT / NOTE ON / LOOP. A pad switched to LOOP gets a small crossfade, so it doesn't click. */
    fun setMode(i: Int, m: PlayMode) = updatePad(i) { LoopMath.withMode(it, m) }

    /** COPY pad [from] (its slice and every setting) onto pad [to]. False when there's nothing to copy. */
    fun copyPad(from: Int, to: Int): Boolean {
        if (from == to || regionOf(from) == null) return false
        edit("copy $from $to") { stopChop(); replacePads(PadOps.copy(pads.value, from, to, regions.value.size)) }
        return true
    }
    /** SWAP pads [a] and [b]. False when both are empty. */
    fun swapPads(a: Int, b: Int): Boolean {
        if (a == b || (regionOf(a) == null && regionOf(b) == null)) return false
        edit("swap $a $b") { stopChop(); replacePads(PadOps.swap(pads.value, a, b, regions.value.size)) }
        return true
    }
    fun toggleMute(p: Int) = edit("mute $p ${pads.value[p].mute}") { updatePad(p) { it.copy(mute = !it.mute) } }

    /** Put a changed set of pads on the engine: only the ones that differ. */
    private fun replacePads(new: List<PadSlot>) {
        val old = pads.value
        pads.value = new
        for (p in new.indices) if (new[p] != old.getOrNull(p)) {
            dropWarp(p); assignPad(p); pushPadModes(p, new[p]); renderSoon(p)
            loopJoin.value = loopJoin.value - p
        }
        if (new.indices.any { new[it].mute != old.getOrNull(it)?.mute }) app.groove.resendClip(track)
    }

    /** INFINITE is looking for a loop on this pad (-1: not looking). */
    val findingLoop = mutableIntStateOf(-1)
    /** How well the loop INFINITE found joins, 0 … 1, per pad; gone once you move its points. */
    val loopJoin = mutableStateOf<Map<Int, Float>>(emptyMap())

    /**
     * INFINITE: find the most seamless loop in pad [p]'s slice (off the main thread), loop it with a crossfade that
     * suits the join, and call [done] with the score (-1: nothing steady enough, so the whole slice loops, faded).
     */
    fun findLoop(p: Int, done: (Float) -> Unit) {
        if (findingLoop.intValue >= 0) return
        val (id, a, b) = sliceIn(p) ?: return
        val slice = regionOf(p)
        findingLoop.intValue = p
        scope.launch {
            val out = LongArray(2)
            val score = try { withContext(Dispatchers.Default) { NativeEngine.findLoop(id, a, b, out) } } finally { findingLoop.intValue = -1 }
            if (slice == null || regionOf(p) != slice) return@launch           // chopped again meanwhile
            val points = if (score >= 0f) LoopMath.toFractions(out[0], out[1], a, b) else null
            edit("infinite $p") { updatePad(p) { LoopMath.infinite(it, points, score) } }
            if (points != null) loopJoin.value = loopJoin.value + (p to score)
            done(if (points != null) score else -1f)
        }
    }

    /** A loop handle was let go: move it to the nearest zero crossing, where it joins without a step. */
    fun snapLoop(p: Int, start: Boolean) {
        val (id, a, b) = sliceIn(p) ?: return
        val slot = pads.value[p]
        val at = if (start) slot.loopStart else slot.loopEnd
        if (at <= 0f || at >= 1f) return                                       // the slice's own edge: where the chop is
        val frame = a + (at.toDouble() * (b - a)).toLong()
        val from = (frame - SNAP).coerceAtLeast(a); val to = (frame + SNAP).coerceAtMost(b)
        if (to - from < 4) return
        scope.launch {
            val w = withContext(Dispatchers.Default) { NativeEngine.waveRange(id, from, to, (to - from).toInt()) } ?: return@launch
            val z = from + LoopMath.nearestZero(FloatArray(w.size / 3) { w[3 * it] + w[3 * it + 1] }, (frame - from).toInt())
            val f = ((z - a).toDouble() / (b - a)).toFloat()
            if (pads.value[p] == slot) updatePad(p) { if (start) it.copy(loopStart = f) else it.copy(loopEnd = f) }
        }
    }

    // ================= UNDO =================

    /** What UNDO puts back: the chops, the pads and how the sample is rendered. */
    private class Step(val regions: List<Region>, val pads: List<PadSlot>, val transpose: Int, val chokeAll: Boolean, val algo: com.thorbox.model.StretchAlgo,
                       val keyMatch: Boolean, val byLock: Boolean, val stretch: StretchMode, val fitBars: Int, val keysPad: Int, val normalized: Boolean, val preNormalize: List<PadSlot>?,
                       val chopMode: ChopMode, val equalCount: Int, val sensitivity: Float, val join: Map<Int, Float>,
                       val shift: Int, val detune: Int, val speed: Float, val link: Boolean, val runOn: Boolean)
    private val history = EditHistory<Step>()
    private var editing = 0

    private fun now() = Step(regions.value, pads.value, transpose.intValue, chokeAll.value, algo.value, keyMatch.value, keyMatchByLock, stretch.value, fitBars.intValue, keysPad.intValue,
        normalized.value, preNormalize, if (chopMode.value == ChopMode.LAZY) ChopMode.AUTO else chopMode.value, equalCount.intValue, sensitivity.floatValue, loopJoin.value,
        shift.intValue, detune.intValue, speed.floatValue, link.value, runOn.value)

    private fun note(key: String) {
        if (editing > 0 || originalId == 0) return
        if (history.note(key, android.os.SystemClock.uptimeMillis(), ::now)) app.undoLog.note(com.thorbox.app.UndoLog.SAMPLER, track)
    }
    /** One undo step round [change], however many settings it touches. */
    private inline fun edit(key: String, change: () -> Unit) { note(key); editing++; try { change() } finally { editing-- } }

    fun hasUndo() = history.isNotEmpty()
    fun undo() {
        val s = history.pop() ?: return
        stopChop(); stopLazy()
        // KEY LOCK isn't one of these steps: while it's on the match stays (or comes back, if a key of your own replaced it), and one it switched on doesn't come back without it
        val match = if (app.lockAll.value) keyMatch.value || s.keyMatch else s.keyMatch && !s.byLock
        val again = s.algo != algo.value || match != keyMatch.value || s.stretch != stretch.value || s.fitBars != fitBars.intValue ||
            s.shift != shift.intValue || s.detune != detune.intValue || s.speed != speed.floatValue || s.link != link.value
        val mutes = s.pads.indices.any { s.pads[it].mute != pads.value.getOrNull(it)?.mute }
        regions.value = s.regions; pads.value = s.pads; transpose.intValue = s.transpose; chokeAll.value = s.chokeAll; algo.value = s.algo
        keyMatchByLock = app.lockAll.value && match && (keyMatchByLock || s.byLock); keyMatch.value = match
        shift.intValue = s.shift; detune.intValue = s.detune; speed.floatValue = s.speed; link.value = s.link && !match; runOn.value = s.runOn
        stretch.value = s.stretch; fitBars.intValue = s.fitBars
        normalized.value = s.normalized; preNormalize = s.preNormalize
        chopMode.value = s.chopMode; equalCount.intValue = s.equalCount; sensitivity.floatValue = s.sensitivity; loopJoin.value = s.join
        applyKeysPad(s.keysPad)
        assignAll()
        if (again) rerender() else renderWarps()
        if (mutes) app.groove.resendClip(track)
    }

    /** How often each pad was played by hand (the little machine reads it: a pad that's still sounding has no new start to see). */
    val taps = IntArray(ChopLogic.PADS)

    fun padDown(i: Int, velocity: Float) {
        selected.intValue = i
        if (lazyRunning.value) {
            // Lazy chop: this tap drops a marker where the preview is now.
            val frame = (app.playhead.floatValue.coerceIn(0f, 1f) * originalFrames).roundToInt().toLong()
            applyRegions(ChopLogic.lazyDrop(lazyMarkers, frame, originalFrames))
            return
        }
        if (pads.value[i].mute) return                       // muted: it only selects
        taps[i]++
        if (!app.groove.liveDown(track, i, velocity)) NativeEngine.noteOn(gp(i), velocity)
    }

    fun padUp(i: Int) { if (!app.groove.liveUp(track, i)) NativeEngine.noteOff(gp(i)) }

    // ================= 16 LEVELS =================

    /** Pad [k] of 16 LEVELS plays pad [src]: by velocity, or re-tuned −8 … +7 st (turntable-style). */
    fun levelDown(src: Int, k: Int, mode: com.thorbox.app.levels.LevelMode, velocity: Float) {
        val slot = pads.value[src]
        when (mode) {
            com.thorbox.app.levels.LevelMode.TUNE -> {
                // each hit retriggers the (monophonic) pad, so repitching right before the hit is safe
                NativeEngine.setPitch(gp(src), (playPitch(slot) + com.thorbox.app.levels.Levels.tune(k)).coerceIn(-36, 36), slot.fine.toFloat())
                if (!app.groove.liveDown(track, src, velocity)) NativeEngine.noteOn(gp(src), velocity)
            }
            else -> {
                val v = com.thorbox.app.levels.Levels.velocity(k)
                if (!app.groove.liveDown(track, src, v)) NativeEngine.noteOn(gp(src), v)
            }
        }
    }
    fun levelUp(src: Int) { if (!app.groove.liveUp(track, src)) NativeEngine.noteOff(gp(src)) }
    /** Leaving 16 LEVELS: the source pad back to its own pitch (and WARP slice). */
    fun restorePad(src: Int) = assignPad(src)

    private companion object { 
        const val SNAP = 512L                                  // how far a loop handle may move to reach a zero crossing (frames each way)
        const val RUN_ON_S = 20L
    }
}
