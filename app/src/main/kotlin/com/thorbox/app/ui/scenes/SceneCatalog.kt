// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui.scenes

import com.thorbox.model.SceneChoice
import com.thorbox.model.TrackKind

/**
 * Every scene, and which one a sound gets. A sound's scene and machine come from its NAME, so the same sound always
 * brings the same machine, on every device and in every project. A track can override that (tap: another scene for this
 * sound; hold: keep this one whatever the sound). Pure Kotlin, unit-tested.
 */
object SceneCatalog {
    /** A scene to show: what, which machine, and whether the track keeps it. */
    class Pick(val spec: SceneSpec, val seed: Int, val pinned: Boolean)

    fun list(kind: TrackKind): List<SceneSpec> = when (kind) {
        TrackKind.SYNTH -> SYNTH_SCENES
        TrackKind.DRUMS -> DRUM_SCENES
        TrackKind.SAMPLER -> SAMPLER_SCENES
        else -> emptyList()
    }

    /** The name a sound is known by: an edited sound ("WARM PAD*") keeps its scene. */
    fun soundKey(name: String) = name.trim().trimEnd('*').trim().uppercase()

    /** The same number for the same text everywhere (FNV-1a, then mixed so near names land far apart). Never 0. */
    fun seedOf(sound: String): Int {
        var h = 0x811C9DC5.toInt()
        for (ch in soundKey(sound)) h = (h xor ch.code) * 0x01000193
        h = (h xor (h ushr 15)) * 0x2C1B3C6D
        h = h xor (h ushr 13)
        return if (h == 0) 1 else h
    }

    /** What [sound] shows on a track whose saved choice is [choice]. [fits]: scene ids that suit it (empty: any). Null: no scenes. */
    fun choose(all: List<SceneSpec>, fits: List<String>, sound: String, choice: SceneChoice?): Pick? {
        if (all.isEmpty()) return null
        val key = soundKey(sound)
        if (choice != null && (choice.pinned || choice.sound == key)) {
            val spec = all.firstOrNull { it.id == choice.id }
            if (spec != null) return Pick(spec, seedOf(choice.sound), choice.pinned)
        }
        val seed = seedOf(key)
        val pool = order(all, fits)
        val n = pool.count { it.id in fits }.let { if (it == 0) pool.size else it }
        return Pick(pool[Math.floorMod(seed ushr 3, n)], seed, false)
    }

    /** Tap: the next scene for this sound (the ones that suit it first). A pinned track stays pinned, on the next scene. */
    fun next(all: List<SceneSpec>, fits: List<String>, sound: String, choice: SceneChoice?): SceneChoice? {
        val now = choose(all, fits, sound, choice) ?: return null
        val pool = order(all, fits)
        val i = pool.indexOfFirst { it.id == now.spec.id }
        return SceneChoice(pool[(i + 1) % pool.size].id, if (now.pinned) choice!!.sound else soundKey(sound), now.pinned)
    }

    /** Hold: keep exactly this machine on the track whatever sound it plays, or let it follow the sound again. */
    fun togglePin(all: List<SceneSpec>, fits: List<String>, sound: String, choice: SceneChoice?): SceneChoice? {
        val now = choose(all, fits, sound, choice) ?: return null
        return if (now.pinned) null else SceneChoice(now.spec.id, soundKey(sound), true)
    }

    private fun order(all: List<SceneSpec>, fits: List<String>): List<SceneSpec> =
        fits.mapNotNull { id -> all.firstOrNull { it.id == id } } + all.filter { it.id !in fits }
}

/** The grid for a window: how many dots across and down. Scenes lay themselves out from it. */
object SceneGrid {
    const val STAGE_ROWS = 40
    const val TILE_ROWS = 24

    /** Packed as cols shl 16 | rows. A [tile] is a mixer strip's small window. */
    fun of(w: Float, h: Float, tile: Boolean): Int {
        if (!(w > 0f) || !(h > 0f)) return 0
        val a = w / h
        val cols: Int; val rows: Int
        if (tile) { rows = TILE_ROWS; cols = (TILE_ROWS * a).toInt().coerceIn(28, 44) }
        else if (a >= 1.6f) { rows = STAGE_ROWS; cols = (STAGE_ROWS * a).toInt().coerceIn(64, 112) }
        else { cols = 64; rows = (64 / a).toInt().coerceIn(40, 56) }
        return ((cols and 1.inv()) shl 16) or (rows and 1.inv())
    }
}

/**
 * How often a scene draws. Full rate while the sound plays, calmer when it's quiet, and not at all once the picture has
 * settled and nothing plays. [due] only decides from its arguments and the last frame it let through, so asking twice
 * about one frame gives the same answer.
 */
class ScenePace {
    private var last = Long.MIN_VALUE
    var calm = false
    /** Set after each draw: the picture is still changing. */
    var moving = true
    /** When something last sounded or was turned. */
    private var busyAt = Long.MIN_VALUE

    /** The frame to show at [now] (ns): a new one if it's time, else the last again. */
    fun due(now: Long, busy: Boolean): Long {
        if (last == Long.MIN_VALUE || now < last) { last = now; busyAt = now; return now }
        if (busy) busyAt = now
        val quiet = now - busyAt
        val every = when {
            quiet > SETTLE && (calm || !moving) -> Long.MAX_VALUE      // settled: wait for the next note or knob
            calm -> 32_000_000L
            quiet > SETTLE -> 24_000_000L                              // idling: about 40 a second is plenty
            else -> 0L
        }
        if (every != Long.MAX_VALUE && now - last >= every) last = now
        return last
    }
    companion object { const val SETTLE = 6_000_000_000L }
}
