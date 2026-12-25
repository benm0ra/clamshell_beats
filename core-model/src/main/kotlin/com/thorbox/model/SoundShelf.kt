// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.model

/**
 * A shelf in the sound browser's rail: everything, your stars, what you kept lately, one sound family,
 * or the sounds you saved. Families come from the presets themselves (whatever [SynthCategory] values
 * have at least one sound), so new families show up on their own.
 */
sealed class Shelf(val id: String, val label: String) {
    data object All : Shelf("ALL", "ALL")
    data object Favorites : Shelf("FAVS", "FAVS")
    data object Recent : Shelf("RECENT", "RECENT")
    data class Family(val category: SynthCategory) : Shelf("CAT:" + category.name, category.label)
    data object User : Shelf("USER", "YOURS")

    companion object {
        /** A shelf by its [id], its label or a family's enum name ("FM", "SUB808", "808"); null if unknown. */
        fun parse(s: String): Shelf? {
            val k = s.trim().uppercase()
            return when (k) {
                "ALL" -> All
                "FAVS", "FAV", "FAVORITES", "FAVOURITES" -> Favorites
                "RECENT" -> Recent
                "USER", "YOURS" -> User
                else -> SynthCategory.entries.firstOrNull { it.name == k.removePrefix("CAT:") || it.label == k }?.let { Family(it) }
            }
        }
    }
}

/** The sound browser's pure logic: shelves, filtering, the character tags, favourites and the recent list. */
object SoundShelf {
    /** How many sounds the RECENT shelf remembers. */
    const val RECENT_MAX = 16

    /** The rail, in order: ALL, FAVS, RECENT, every family that has a sound (enum order), then YOURS if you saved any. */
    fun shelves(all: List<SynthPreset>): List<Shelf> {
        val families = all.map { it.category }.distinct().sortedBy { it.ordinal }.map { Shelf.Family(it) }
        return listOf(Shelf.All, Shelf.Favorites, Shelf.Recent) + families + (if (all.any { it.user }) listOf(Shelf.User) else emptyList())
    }

    /** The sounds on [shelf] (RECENT newest first), before any search. */
    fun onShelf(all: List<SynthPreset>, shelf: Shelf, favorites: Set<String>, recent: List<String>): List<SynthPreset> = when (shelf) {
        Shelf.All -> all
        Shelf.Favorites -> all.filter { it.name in favorites }
        Shelf.Recent -> recent.mapNotNull { n -> all.firstOrNull { it.name == n } }
        is Shelf.Family -> all.filter { it.category == shelf.category }
        Shelf.User -> all.filter { it.user }
    }

    /**
     * What the grid shows: the shelf, narrowed by [query] (every word must start a word of the name, or be
     * one of the sound's tags or its family: "FM", "BRIGHT", "PAD") and by [initial] (the first letter; '#'
     * for names that start with a digit or symbol).
     */
    fun list(
        all: List<SynthPreset>, shelf: Shelf, favorites: Set<String>, recent: List<String>,
        query: String = "", initial: Char? = null,
    ): List<SynthPreset> {
        val words = query.uppercase().split(' ', '-', '_').filter { it.isNotBlank() }
        return onShelf(all, shelf, favorites, recent).filter { p ->
            (initial == null || initialOf(p.name) == initial) && (words.isEmpty() || matches(p, words))
        }
    }

    private fun matches(p: SynthPreset, words: List<String>): Boolean {
        val name = p.name.uppercase()
        val nameWords = name.split(' ', '-', '_').filter { it.isNotEmpty() }
        val tags = tags(p.patch) + p.category.label + p.category.name
        return words.all { w -> nameWords.any { it.startsWith(w) } || name.startsWith(w) || tags.any { it.startsWith(w) } }
    }

    /** The letter a name files under: A..Z, or '#' for a digit or symbol ("808 CLASSIC", "8-BIT"). */
    fun initialOf(name: String): Char {
        val c = name.trim().firstOrNull()?.uppercaseChar() ?: return '#'
        return if (c in 'A'..'Z') c else '#'
    }

    /** The letters that start at least one of [names], in order ('#' first). */
    fun initials(names: List<String>): List<Char> = names.map(::initialOf).distinct().sortedBy { if (it == '#') ' ' else it }

    /** The letter key: the next letter after [current] that has sounds ([dir] +1 / −1); past either end it's null (every letter). */
    fun stepInitial(names: List<String>, current: Char?, dir: Int = 1): Char? {
        val letters = initials(names)
        if (letters.isEmpty()) return null
        if (current == null) return if (dir >= 0) letters.first() else letters.last()
        val i = letters.indexOf(current)
        if (i < 0) return if (dir >= 0) letters.firstOrNull { it > current } else letters.lastOrNull { it < current }
        val n = i + (if (dir >= 0) 1 else -1)
        return letters.getOrNull(n)
    }

    /** The engine, as the tag line names it. */
    fun engine(p: SynthPatch) = when { p.keys.on -> "KEYS"; p.fm.on -> "FM"; else -> "ANALOG" }

    /**
     * The engine, then what you'd hear, read straight off the patch (most telling first). Nothing here
     * is a guess about taste: each word is one or two parameter thresholds.
     */
    fun tags(p: SynthPatch): List<String> {
        val v = p.voice
        val out = mutableListOf(engine(p))
        val lfoOn = p.lfo.depth >= 0.3f && p.lfo.target != LfoTarget.PITCH || p.lfo.depth >= 0.15f && p.lfo.target == LfoTarget.PITCH && p.lfo.rateHz >= 3f ||
            p.mods.any { (it.source == ModSource.LFO1 || it.source == ModSource.LFO2) && kotlin.math.abs(it.depth) >= 0.15f }
        when {
            p.keys.on -> {
                if (p.keys.tone >= 0.65f) out += "BRIGHT" else if (p.keys.tone <= 0.3f) out += "DARK"
                if (p.keys.bark >= 0.6f || v.drive >= 0.5f) out += "GRITTY"
                if (p.keys.trem >= 0.3f || lfoOn) out += "MOVING"
            }
            p.fm.on -> {
                if (p.fm.tone >= 0.6f) out += "BRIGHT" else if (p.fm.tone <= 0.2f) out += "SOFT"
                if (p.fm.bite >= 0.5f || v.drive >= 0.5f) out += "GRITTY"
                if (lfoOn) out += "MOVING"
            }
            else -> {
                val lowPass = v.filterType <= 1
                if (v.filterType == 2) out += "THIN"
                else if (lowPass && p.cutoffHz >= 5000f) out += "BRIGHT"
                else if (lowPass && p.cutoffHz <= 800f && p.filterEnvAmount < 0.4f) out += "DARK"
                if (p.resonance >= 0.6f) out += "RESONANT"
                if (v.drive >= 0.5f || v.noise >= 0.2f) out += "GRITTY"
                if (lfoOn) out += "MOVING"
            }
        }
        if (v.unison >= 3 || v.spread >= 0.5f || v.chorus >= 0.45f) out += "WIDE"
        if (!p.keys.on) {
            if (p.ampEnv.attackMs >= 300f) out += "SLOW"
            else if (p.ampEnv.sustain <= 0.05f && p.ampEnv.decayMs <= 500f) out += "SHORT"
        }
        if (v.glideMs >= 40f) out += "GLIDE"
        if (v.sub >= 0.5f) out += "SUB"
        return out.distinct()
    }

    /** The tags that fit on one line of [maxChars] characters, joined with " · " (the engine always). */
    fun tagLine(tags: List<String>, maxChars: Int): String {
        if (tags.isEmpty()) return ""
        var line = tags.first()
        for (t in tags.drop(1)) {
            val next = "$line · $t"
            if (next.length > maxChars) break
            line = next
        }
        return line
    }

    // ---- favourites and the recent list, as stored in the app's preferences (one name per line) ----

    fun toggle(favorites: Set<String>, name: String): Set<String> = if (name in favorites) favorites - name else favorites + name

    /** [name] to the front of the recent list (moved if it was there), capped at [max]. */
    fun pushRecent(recent: List<String>, name: String, max: Int = RECENT_MAX): List<String> =
        (listOf(name) + recent.filterNot { it == name }).take(max)

    /** A deleted or renamed sound leaves both lists. */
    fun forget(names: List<String>, name: String): List<String> = names.filterNot { it == name }

    fun encode(names: Collection<String>): String = names.filter { it.isNotBlank() }.joinToString("\n")
    fun decode(s: String?): List<String> = s.orEmpty().split('\n').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
}
