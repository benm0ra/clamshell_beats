// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.library

import java.util.Locale

/**
 * The library list's words, kept free of Android so they're unit-tested: how a file name is shown, the
 * muted second line under it, the folder breadcrumb, the order (pinned, then A–Z or recent first), and
 * the small stores the library keeps in its prefs (recently loaded, what a file turned out to be).
 */
object LibraryText {
    private const val ZWSP = '\u200B'

    /** The name without its audio extension ("Kick_808 01.wav" → "Kick_808 01"); other names stay whole. */
    fun displayName(name: String): String {
        val ext = name.substringAfterLast('.', "")
        return if (ext.isNotEmpty() && ext.lowercase() in SampleLibrary.AUDIO_EXT && name.length > ext.length + 1)
            name.dropLast(ext.length + 1) else name
    }

    /**
     * The same text with invisible break points after _ - . and / so a long sample name wraps between its
     * parts ("Kick_Hard_808_" / "Long_01") instead of mid-word. It looks exactly the same.
     */
    fun breakable(s: String): String {
        val sb = StringBuilder(s.length + 8)
        for ((i, c) in s.withIndex()) {
            sb.append(c)
            if ((c == '_' || c == '-' || c == '.' || c == '/') && i < s.length - 1) sb.append(ZWSP)
        }
        return sb.toString()
    }

    /**
     * [s] cut to [keep] characters by taking out its middle ("Kick_Hard_808_Long_01" → "Kick_Ha…Long_01").
     * The end is kept longer than usual: sample packs number their files at the end (_01, _02, …).
     */
    fun middleEllipsis(s: String, keep: Int): String {
        if (s.length <= keep) return s
        if (keep <= 1) return "…"
        val room = keep - 1
        val tail = (room / 2).coerceAtLeast(minOf(6, room - 1)).coerceAtMost(room)
        val head = room - tail
        return s.take(head).trimEnd() + "…" + s.takeLast(tail).trimStart()
    }

    /** "WAV · 4.1 MB": what we know about a file before it's ever been loaded. */
    fun fileLine(name: String, sizeBytes: Long): String {
        val ext = name.substringAfterLast('.', "").uppercase(Locale.US)
        val size = sizeLabel(sizeBytes)
        return listOf(ext, size).filter { it.isNotEmpty() }.joinToString(" · ")
    }

    fun sizeLabel(bytes: Long): String = when {
        bytes <= 0L -> ""
        bytes < 1024L * 1024L -> "${(bytes + 1023L) / 1024L} KB"
        else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    }

    /** "2.41 s · 90 BPM · C MIN": what loading the file found out (any part may be missing). */
    fun metaLine(seconds: Double, bpm: Float?, key: String?): String {
        val parts = ArrayList<String>(3)
        parts += if (seconds >= 10.0) String.format(Locale.US, "%.0f s", seconds) else String.format(Locale.US, "%.2f s", seconds)
        if (bpm != null && bpm > 0f) parts += (if (bpm % 1f == 0f) "${bpm.toInt()}" else String.format(Locale.US, "%.1f", bpm)) + " BPM"
        if (!key.isNullOrBlank()) parts += key.uppercase(Locale.US)
        return parts.joinToString(" · ")
    }

    /** A folder path as a breadcrumb: "Drums/Kicks/808" → "Drums › Kicks › 808". */
    fun breadcrumb(folder: String): String = folder.split('/').filter { it.isNotBlank() }.joinToString(" › ")

    /**
     * The list in order: starred files first, then the rest. [byRecent]: the files you loaded most recently
     * come first (in that order), then the others as they were (by folder, then name).
     * [pinnedOnly] (with at least one star): just the starred ones.
     */
    fun <T> order(items: List<T>, key: (T) -> String, stars: Set<String>, recent: List<String>,
                  byRecent: Boolean, pinnedOnly: Boolean): List<T> {
        val (pins, rest) = items.partition { key(it) in stars }
        if (pinnedOnly && pins.isNotEmpty()) return if (byRecent) recentFirst(pins, key, recent) else pins
        return if (byRecent) recentFirst(pins, key, recent) + recentFirst(rest, key, recent) else pins + rest
    }

    private fun <T> recentFirst(items: List<T>, key: (T) -> String, recent: List<String>): List<T> {
        if (recent.isEmpty()) return items
        val rank = HashMap<String, Int>(recent.size * 2).also { m -> recent.forEachIndexed { i, k -> m.putIfAbsent(k, i) } }
        val (seen, never) = items.partition { key(it) in rank }
        return seen.sortedBy { rank.getValue(key(it)) } + never
    }

    /** [k] moved to the front of the recent list, at most [cap] long. */
    fun pushRecent(list: List<String>, k: String, cap: Int = 100): List<String> = (listOf(k) + list.filter { it != k }).take(cap)

    fun encodeRecent(list: List<String>): String = list.joinToString("\n")
    fun decodeRecent(s: String?): List<String> = s.orEmpty().split('\n').filter { it.isNotBlank() }

    /** The "what it turned out to be" store: one "uri<TAB>line" per line, oldest first. */
    fun encodeMeta(m: Map<String, String>): String =
        m.entries.joinToString("\n") { (k, v) -> k.replace('\t', ' ').replace('\n', ' ') + "\t" + v.replace('\t', ' ').replace('\n', ' ') }

    fun decodeMeta(s: String?): LinkedHashMap<String, String> {
        val out = LinkedHashMap<String, String>()
        for (line in s.orEmpty().split('\n')) {
            val tab = line.indexOf('\t')
            if (tab > 0 && tab < line.length - 1) out[line.substring(0, tab)] = line.substring(tab + 1)
        }
        return out
    }

    /** [m] with [k] → [v] as the newest entry, the oldest dropped past [cap]. */
    fun putMeta(m: Map<String, String>, k: String, v: String, cap: Int = 400): LinkedHashMap<String, String> {
        val out = LinkedHashMap<String, String>(m)
        out.remove(k)
        out[k] = v
        while (out.size > cap) out.remove(out.keys.first())
        return out
    }
}
