// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.presets

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import com.thorbox.app.AppState
import com.thorbox.model.Shelf
import com.thorbox.model.SoundShelf
import com.thorbox.model.SynthPatch
import com.thorbox.model.SynthPreset

/**
 * The SYNTH page's sound browser (SOUNDS): which shelf is open, the search, your stars and the recent
 * list (kept in the app's preferences), and the try-on session.
 *
 * Trying a sound puts it on the synth track straight away (so the keys, the pattern and the deck play
 * it) and, with the transport stopped, plays a short phrase. KEEP closes and leaves one undo step back
 * to the sound you came from; BACK (or B) puts that sound back. Main thread only, like [AppState].
 */
class SoundBrowser(private val app: AppState, context: Context) {
    private val prefs = context.getSharedPreferences("sounds", Context.MODE_PRIVATE)

    val open = mutableStateOf(false)
    val shelf = mutableStateOf<Shelf>(Shelf.All)
    val query = mutableStateOf("")
    /** The letter key: only names starting with this letter ('#' = a digit), null = all. */
    val initial = mutableStateOf<Char?>(null)
    val favorites = mutableStateOf(SoundShelf.decode(prefs.getString(KEY_FAV, null)).toSet())
    val recent = mutableStateOf(SoundShelf.decode(prefs.getString(KEY_RECENT, null)))
    /** The sound being tried (its name); null until the first one. */
    val trying = mutableStateOf<String?>(null)
    /** The name of the sound you had when the browser opened (what BACK goes back to). */
    val beforeName = mutableStateOf("")

    private var before: SynthPatch? = null
    private var track = -1

    /** A try-on is audible, but belongs in a saved project only after KEEP. */
    fun patchBeforePreview(t: Int): SynthPatch? =
        if (t == track && trying.value != null) before else null

    fun show() {
        if (open.value) return
        before = app.patch.value; beforeName.value = app.patch.value.name
        track = app.synthTrack.intValue
        trying.value = null
        open.value = true
    }

    fun pickShelf(s: Shelf) {
        shelf.value = s
        initial.value = null
        // prev / next and DICE follow the family you're browsing, as the old chips did
        if (s is Shelf.Family) app.synthCategory.value = s.category else if (s == Shelf.All) app.synthCategory.value = null
    }

    /** A on a sound: try it (and hear it); A again on the same sound keeps it. */
    fun tryOn(p: SynthPreset) {
        if (!open.value) show()
        if (app.synthTrack.intValue != track) {
            // another synth track came up while browsing: start the session again from its sound
            before = app.patch.value; beforeName.value = app.patch.value.name; track = app.synthTrack.intValue
        }
        if (trying.value == p.name && app.patch.value.name == p.name) { keep(); return }
        trying.value = p.name
        app.tryOnSynthPreset(p)
        if (!app.groove.playing.value) app.audition(track, app.patch.value)
    }

    /** KEEP: close with the sound you're on; UNDO goes back to the one you came from. */
    fun keep() {
        val b = before
        if (b != null && app.synthTrack.intValue == track) app.markSynthUndo(b)
        trying.value?.let { n -> if (app.patch.value.name == n) addRecent(n) }
        close()
    }

    /** BACK (B): the sound you had before browsing comes back. */
    fun cancel() {
        app.auditionStop()
        val b = before
        if (b != null && trying.value != null && app.synthTrack.intValue == track) app.restoreSynthPatch(b)
        close()
    }

    private fun close() { open.value = false; before = null; trying.value = null }

    fun isFavorite(name: String) = name in favorites.value
    fun toggleFavorite(name: String) {
        favorites.value = SoundShelf.toggle(favorites.value, name)
        prefs.edit().putString(KEY_FAV, SoundShelf.encode(favorites.value)).apply()
    }
    /** For tests and CI: star [name] (no toggle). */
    fun setFavorite(name: String, on: Boolean) { if (isFavorite(name) != on) toggleFavorite(name) }

    fun addRecent(name: String) {
        recent.value = SoundShelf.pushRecent(recent.value, name)
        prefs.edit().putString(KEY_RECENT, SoundShelf.encode(recent.value)).apply()
    }

    /** Delete one of YOUR sounds (factory ones can't be): it leaves the stars and the recent list too. Being tried, it leaves the track. */
    fun deleteUser(name: String) {
        if (app.presets.userSynth.value.none { it.name == name }) return
        app.presets.deleteSynth(name)
        if (trying.value == name) {
            // the sound you were trying is gone: back to the one you came with, which is also what gets saved
            app.auditionStop()
            before?.let { if (app.synthTrack.intValue == track) app.restoreSynthPatch(it) }
            trying.value = null
        }
        favorites.value = favorites.value - name
        recent.value = SoundShelf.forget(recent.value, name)
        prefs.edit().putString(KEY_FAV, SoundShelf.encode(favorites.value)).putString(KEY_RECENT, SoundShelf.encode(recent.value)).apply()
    }

    private companion object {
        const val KEY_FAV = "favorites"
        const val KEY_RECENT = "recent"
    }
}
