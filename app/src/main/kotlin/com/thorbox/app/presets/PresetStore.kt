// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.presets

import android.content.Context
import com.thorbox.model.BackupMatch
import com.thorbox.model.FactoryPresets
import com.thorbox.model.KitPreset
import com.thorbox.model.PresetCodec
import com.thorbox.model.SynthPreset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * User presets (synth patches and drum kits) in the app's private storage, as JSON. Factory
 * presets live in code and are never written. Files are replaced whole ([com.thorbox.app.project.SafeFiles]) and the
 * save before is kept as .bak, so a crash can't corrupt the bank and a harmed one isn't lost. Main-thread API; file IO runs on Dispatchers.IO.
 */
class PresetStore(context: Context, private val scope: CoroutineScope) {
    private val dir = File(context.filesDir, "presets").apply { mkdirs() }
    private val synthFile = File(dir, "synth.json")
    private val kitFile = File(dir, "kits.json")

    private val _userSynth = MutableStateFlow<List<SynthPreset>>(emptyList())
    val userSynth = _userSynth.asStateFlow()
    private val _userKits = MutableStateFlow<List<KitPreset>>(emptyList())
    val userKits = _userKits.asStateFlow()

    val factorySynth: List<SynthPreset> get() = FactoryPresets.synth
    val factoryKits: List<KitPreset> get() = FactoryPresets.kits

    /** Every synth preset in browse order: factory first, then yours. */
    fun allSynth(): List<SynthPreset> = factorySynth + _userSynth.value
    fun allKits(): List<KitPreset> = factoryKits + _userKits.value

    private val files = com.thorbox.app.project.SafeFiles()
    private var loaded = false

    init {
        scope.launch {
            val r = withContext(Dispatchers.IO) { read() }
            // a sound saved in the moment before this finished has loaded them already
            if (!loaded) take(r)
        }
    }

    private fun take(r: Pair<List<SynthPreset>, List<KitPreset>>) {
        loaded = true
        _userSynth.value = r.first.map { it.copy(user = true) }
        _userKits.value = r.second.map { it.copy(user = true) }
    }
    /** Never write the bank before it has been read: that would replace every saved sound with one. */
    private fun ready() { if (!loaded) take(read()) }

    private fun read() = bank(synthFile, PresetCodec::decodeSynth) to bank(kitFile, PresetCodec::decodeKits)

    /** The bank in [f]; if it's harmed, the copy from the save before, and the harmed one is kept aside instead of overwritten. */
    private fun <T> bank(f: File, decode: (String) -> List<T>): List<T> {
        fun of(x: File): List<T>? = if (!x.isFile || x.length() >= MAX_FILE) null else runCatching { decode(x.readText()) }.getOrNull()
            ?.takeIf { it.isNotEmpty() || x.length() < 8 }                  // "[]" is an empty bank; anything longer that reads as empty is harmed
        if (!f.exists() && !File(dir, f.name + ".bak").exists()) return emptyList()
        of(f)?.let { return it }
        if (f.exists()) runCatching { f.copyTo(File(dir, f.nameWithoutExtension + ".damaged.json"), overwrite = true) }
        return of(File(dir, f.name + ".bak")) ?: emptyList()
    }

    /** Saves (or overwrites a user preset with the same name). Returns the stored name. */
    fun saveSynth(p: SynthPreset): String {
        ready()
        val name = uniqueName(p.name, factorySynth.map { it.name })
        val list = _userSynth.value.filterNot { it.name == name } + p.copy(name = name, user = true, patch = p.patch.copy(name = name))
        _userSynth.value = list
        write(synthFile, PresetCodec.encodeSynth(list))
        return name
    }
    fun deleteSynth(name: String) {
        ready()
        val list = _userSynth.value.filterNot { it.name == name }
        _userSynth.value = list; write(synthFile, PresetCodec.encodeSynth(list))
    }
    fun saveKit(k: KitPreset): String {
        ready()
        val name = uniqueName(k.name, factoryKits.map { it.name })
        val list = _userKits.value.filterNot { it.name == name } + k.copy(name = name, user = true, kit = k.kit.copy(name = name))
        _userKits.value = list
        write(kitFile, PresetCodec.encodeKits(list))
        return name
    }
    fun deleteKit(name: String) {
        ready()
        val list = _userKits.value.filterNot { it.name == name }
        _userKits.value = list; write(kitFile, PresetCodec.encodeKits(list))
    }

    /** Imported sounds: ones you already have (under any name) are left alone, a different one under a name you use gets a number. Returns how many were added. */
    fun addAll(synths: List<SynthPreset>, kits: List<KitPreset>): Int {
        ready()
        val s = BackupMatch.newSynths(_userSynth.value, synths); val k = BackupMatch.newKits(_userKits.value, kits)
        for (p in s) saveSynth(p.copy(name = uniqueName(p.name, allSynth().map { it.name })))
        for (p in k) saveKit(p.copy(name = uniqueName(p.name, allKits().map { it.name })))
        return s.size + k.size
    }

    /** Factory names are reserved: saving "808" makes "808 2". Names are trimmed and capped. */
    private fun uniqueName(raw: String, reserved: List<String>): String {
        val base = raw.trim().uppercase().take(24).ifEmpty { "MY SOUND" }
        if (base !in reserved) return base
        var i = 2
        while ("$base $i" in reserved) i++
        return "$base $i"
    }

    // Saves can overlap (IO runs in parallel): a per-file version number makes sure only the newest
    // text is written, whatever order the jobs actually run in.
    /** A bank couldn't be written (storage full): the sound is still here until the app closes. */
    val failed = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val lock = kotlinx.coroutines.sync.Mutex()
    private val versions = HashMap<String, Int>()

    private companion object { const val MAX_FILE = 4L * 1024 * 1024 }   // thousands of presets; anything bigger is corrupt

    private fun write(f: File, text: String) {
        val v = synchronized(versions) { ((versions[f.name] ?: 0) + 1).also { versions[f.name] = it } }
        scope.launch(Dispatchers.IO) {
            lock.lock()
            try {
                if (synchronized(versions) { versions[f.name] } != v) return@launch
                runCatching {
                    val before = if (f.isFile) f.readText() else null
                    if (before != null && before.length >= 2) files.write(File(f.parentFile, f.name + ".bak"), before)
                    files.write(f, text)
                }.onFailure { android.util.Log.e("ClamshellPresets", "saving ${f.name} failed", it); failed.tryEmit(Unit) }
            } finally { lock.unlock() }
        }
    }
}
