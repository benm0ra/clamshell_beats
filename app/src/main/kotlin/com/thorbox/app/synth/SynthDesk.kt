// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.synth

import androidx.compose.runtime.mutableStateOf
import com.thorbox.app.AppState
import com.thorbox.app.ui.Info
import com.thorbox.engine.NativeEngine
import com.thorbox.model.MOD_SLOTS
import com.thorbox.model.ModDest
import com.thorbox.model.ModSlot
import com.thorbox.model.ModSource
import com.thorbox.model.SynthPatch

/**
 * What the SYNTH screen does beyond turning knobs. Everything goes through [AppState]'s own patch calls, so undo,
 * automation, MIDI LEARN and saving treat it like any other edit. Main thread.
 *
 * Assigning modulation: [arm] a source (ASSIGN on its page), then turn the knob you want it to move, on any page. The
 * turn sets how far. Touch, the NAV cursor and PLAY mode's sticks all turn knobs through [AppState.nudgeKnob], which
 * asks [assign] first, so it works the same from all of them.
 */
class SynthDesk(private val app: AppState) {
    /** The source waiting for a knob, or null. */
    val armed = mutableStateOf<ModSource?>(null)

    fun arm(s: ModSource?) {
        armed.value = if (s == null || s == ModSource.OFF || armed.value == s) null else s
        armed.value?.let { Info.toast("${sourceLabel(it)} ARMED", "Now turn the knob you want it to move, on any page. DONE when you're finished.") }
    }

    /** The slot that already carries [s] → [d], else a free one, else -1. */
    private fun slotFor(p: SynthPatch, s: ModSource, d: ModDest): Int {
        for (k in 0 until MOD_SLOTS) if (p.slot(k).let { it.source == s && it.dest == d }) return k
        for (k in 0 until MOD_SLOTS) if (p.slot(k).source == ModSource.OFF) return k
        for (k in 0 until MOD_SLOTS) if (p.slot(k).depth == 0f) return k
        return -1
    }

    /** A knob turned while a source is armed. True: the turn went to the modulation, not to the knob. */
    fun assign(page: SynthPage, i: Int, delta: Float): Boolean {
        val s = armed.value ?: return false
        val p = app.patch.value
        val d = modDestOf(page, i, p) ?: return false
        val k = slotFor(p, s, d)
        if (k < 0) { Info.toast("4 OF 4 IN USE", "Set one of the four to OFF on MOTION → MATRIX first."); return true }
        if (p.slot(k).let { it.source != s || it.dest != d }) change(p.withSlot(k, ModSlot(s, d, 0f)))
        app.nudgeKnob(SynthPage.MOD, k, delta)
        return true
    }

    /** How far the armed source moves knob [i] of [page] (0 = not yet), or null if nothing is armed or it can't. */
    fun span(page: SynthPage, i: Int, p: SynthPatch): Float? {
        val s = armed.value ?: return null
        val d = modDestOf(page, i, p) ?: return null
        return p.mods.firstOrNull { it.source == s && it.dest == d }?.depth ?: 0f
    }

    /** Double-tap: a knob back to its default, or, with a source armed, the armed source off this knob. */
    fun reset(page: SynthPage, i: Int) {
        val p = app.patch.value; val s = armed.value; val d = modDestOf(page, i, p)
        if (s != null && d != null) {
            val k = p.mods.indexOfFirst { it.source == s && it.dest == d }
            if (k >= 0) change(p.withSlot(k, ModSlot()))
        } else SynthParams.knobs(page, p).getOrNull(i)?.let { app.setKnob(page, i, it.get(SynthPatch())) }
    }

    /** The matrix's keys: the next source (OFF clears the line) or destination for line [k]. */
    fun nextSource(k: Int) {
        val p = app.patch.value; val m = p.slot(k)
        val s = ModSource.entries[(m.source.ordinal + 1) % ModSource.entries.size]
        change(p.withSlot(k, if (s == ModSource.OFF) ModSlot() else m.copy(source = s, depth = if (m.depth == 0f) START_DEPTH else m.depth)))
    }
    fun nextDest(k: Int) {
        val p = app.patch.value; val m = p.slot(k)
        change(p.withSlot(k, m.copy(dest = ModDest.entries[(m.dest.ordinal + 1) % ModDest.entries.size])))
    }

    /** LFO [n] (1 or 2): locked to the tempo, or free again, at the nearest speed to where it was. */
    fun toggleSync(n: Int) {
        val p = app.patch.value; val bpm = app.groove.groove.value.bpm
        change(if (n == 2) p.copy(lfo2 = if (p.lfo2.sync > 0) p.lfo2.copy(sync = 0, rateHz = hzFromSync(p.lfo2.sync, bpm)) else p.lfo2.copy(sync = syncFromHz(p.lfo2.rateHz, bpm)))
        else p.copy(lfo = if (p.lfo.sync > 0) p.lfo.copy(sync = 0, rateHz = hzFromSync(p.lfo.sync, bpm)) else p.lfo.copy(sync = syncFromHz(p.lfo.rateHz, bpm))))
    }

    /** One undoable edit. */
    private fun change(p: SynthPatch) {
        val was = app.patch.value
        app.restoreSynthPatch(p)
        app.markSynthUndo(was)
    }

    // ---------------------------------------------------------------- A/B

    /** True while the track plays the saved sound instead of your edit. The edit stays on the knobs, and is what gets saved. */
    val comparing = mutableStateOf(false)
    private var compareTrack = -1

    /** The saved sound this patch came from (same name), or null (a diced one has none). */
    fun saved(p: SynthPatch): SynthPatch? = p.name.removeSuffix("*").let { n -> app.presets.allSynth().firstOrNull { it.name == n }?.patch }
    /** True if [p] no longer sounds like [saved]. */
    fun edited(p: SynthPatch, saved: SynthPatch?) = saved != null && saved.copy(id = p.id, name = p.name) != p

    fun toggleCompare() {
        if (comparing.value) { endCompare(); return }
        val p = app.patch.value
        val s = saved(p)?.takeIf { edited(p, it) } ?: return
        compareTrack = app.synthTrack.intValue
        app.playPatch(compareTrack, s)
        comparing.value = true
    }
    /** Back to your edit (also when you leave the screen or the track). */
    fun endCompare() {
        if (!comparing.value) return
        comparing.value = false
        app.playPatch(compareTrack, app.synthPatchFor(compareTrack))
    }

    // ---------------------------------------------------------------- the mod wheel

    fun usesWheel(t: Int) = app.synthPatchFor(t).mods.any { it.source == ModSource.WHEEL && it.depth != 0f }
    /** A keyboard's mod wheel (or TILT) on track [t]. False if its sound has nothing on WHEEL. */
    fun wheel(t: Int, x: Float): Boolean {
        if (app.trackKind(t) != com.thorbox.model.TrackKind.SYNTH || !usesWheel(t)) return false
        NativeEngine.synthParam(t, SynthId.WHEEL, x.coerceIn(0f, 1f))
        return true
    }

    companion object { const val START_DEPTH = 0.25f }
}
