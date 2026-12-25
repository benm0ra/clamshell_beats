// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.take

/**
 * The set recordings that aren't finished yet. One is on this list from the moment its file exists until it has been put
 * with the others or is really gone, so whatever stops the app or the storage, the next launch knows about it.
 * [load] and [save] keep the list between launches.
 */
class OpenSets(private val load: () -> Set<String>, private val save: (Set<String>) -> Unit) {
    /** [tries]: how often finishing it has failed. */
    data class Entry(val uri: String, val rate: Int, val tries: Int = 0) {
        fun line() = "$tries $rate $uri"
        companion object {
            fun parse(line: String): Entry? {
                val p = line.split(' ', limit = 3)
                return if (p.size == 3 && p[2].isNotEmpty()) Entry(p[2], p[1].toIntOrNull() ?: WavStream.USUAL_RATE, p[0].toIntOrNull() ?: 0) else null
            }
        }
    }

    sealed interface Outcome {
        class Saved(val seconds: Double) : Outcome
        /** The file is gone, or there was no sound in it. */
        data object Nothing : Outcome
        data object Failed : Outcome
    }

    /** [failed]: failed for the first time (after that it's tried again without a word). [givenUp]: failed too often, and off the list. */
    data class Report(val seconds: Double, val failed: Int, val givenUp: Int)

    private val busy = HashSet<String>()                              // being written, or being rescued, right now

    private fun entries() = load().mapNotNull(Entry::parse)
    private fun change(uri: String, to: Entry?) = save((entries().filter { it.uri != uri } + listOfNotNull(to)).mapTo(LinkedHashSet()) { it.line() })

    /** A new file that's being written from now on: no rescue touches it before [remove] or [leave]. */
    @Synchronized fun add(uri: String, rate: Int) { busy += uri; change(uri, Entry(uri, rate)) }

    /** It's with the others, or gone. */
    @Synchronized fun remove(uri: String) { busy -= uri; change(uri, null) }

    /** It couldn't be finished, and you've been told: a later rescue may have it. */
    @Synchronized fun leave(uri: String) { busy -= uri; entries().firstOrNull { it.uri == uri }?.let { change(uri, it.copy(tries = maxOf(1, it.tries))) } }

    @Synchronized private fun claim(): List<Entry> = entries().filter { busy.add(it.uri) }
    @Synchronized private fun failed(e: Entry): Entry? {
        busy -= e.uri
        return e.copy(tries = e.tries + 1).takeIf { it.tries < MAX_TRIES }.also { change(e.uri, it) }
    }

    /** Tries [one] on every recording that nothing is writing. */
    fun rescue(one: (Entry) -> Outcome): Report {
        var seconds = 0.0; var failed = 0; var givenUp = 0
        for (e in claim()) when (val o = try { one(e) } catch (x: Exception) { Outcome.Failed }) {
            is Outcome.Saved -> { seconds += o.seconds; remove(e.uri) }
            Outcome.Nothing -> remove(e.uri)
            Outcome.Failed -> if (failed(e) == null) givenUp++ else if (e.tries == 0) failed++
        }
        return Report(seconds, failed, givenUp)
    }

    companion object {
        /** Broken for good: after this many tries it isn't tried again. */
        const val MAX_TRIES = 12
    }
}

/** What REC JAM says about its files. */
object SetWords {
    /** Recording stops when no more than this is free: the rest of the device needs some too. */
    const val RESERVE = 200L * 1024 * 1024

    /** How many seconds of recording fit in [free] bytes before it stops by itself. */
    fun secondsIn(free: Long, rate: Int): Long = (free - RESERVE).coerceAtLeast(0) / (rate.toLong() * WavStream.FRAME)

    fun lasting(seconds: Long): String = when {
        seconds < 60 -> "less than a minute"
        seconds < 120 -> "1 minute"
        seconds < 3600 -> "${seconds / 60} minutes"
        else -> "${seconds / 3600} h ${seconds / 60 % 60} min"
    }

    /**
     * How a set ended, as (title, text, is it a problem?). [saved]: the length of what's finished, or null. [unfinished]: files
     * that are written but couldn't be put with the others yet. [gone]: files somebody deleted on the way.
     */
    fun ended(saved: String?, why: String?, unfinished: Int, gone: Int, left: Boolean): Triple<String, String, Boolean> {
        val got = saved?.let { "$it saved in Music/Clamshell Beats/Sets." }
        val rest = when {
            unfinished > 0 -> (if (saved == null) "The set" else "The rest") + " is written but not finished: the app tries again when it starts, and at your next REC JAM."
            gone > 0 -> "A file of this set was deleted while it recorded."
            else -> null
        }
        val title = if (saved != null) "SET ENDED" else if (unfinished > 0) "SET NOT FINISHED" else "NO SET"
        return when {
            why != null || rest != null -> Triple(title, listOfNotNull(why, got, rest).joinToString(" "), true)
            got == null -> Triple("NO SET", "Nothing was recorded. Let the engine play before you press KEEP.", true)
            left -> Triple("SET ENDED", "Leaving the app stopped the sound and the recording. $got", false)
            else -> Triple("SET SAVED", got, false)
        }
    }
}
