// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.take

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.StatFs
import android.provider.MediaStore
import android.util.Log
import com.thorbox.engine.NativeEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException

/**
 * REC JAM's audio: everything you hear, written to Music/Clamshell Beats/Sets as you play, for as long as you play. The
 * audio thread isn't involved: this reads the ring of recent audio the engine keeps anyway ([TapeReader]).
 *
 * If the output changes to a device with another sample rate, or a file is full, the set goes on in a second file.
 * [ended] is called on the main thread. A file that couldn't be finished stays on the list of [OpenSets] for [rescue].
 */
class SetRecorder(private val ctx: Context, scope: CoroutineScope, private val from: Long, private var rate: Int, private val title: String,
                  private val ended: (End) -> Unit) {
    class File(val uri: Uri, val name: String, val seconds: Double)
    /** [why]: why it stopped by itself. [unfinished]: files that are written but couldn't be put with the others. [gone]: files deleted on the way. */
    class End(val files: List<File>, val why: String?, val unfinished: Int, val gone: Int)
    private class Open(val uri: Uri, val name: String, val fd: ParcelFileDescriptor, val wav: WavStream) {
        val seconds get() = wav.frames.toDouble() / wav.rate
    }

    private val lock = Any()
    @Volatile private var open: Open? = null
    private val done = ArrayList<File>()
    private var parts = 0
    private var unfinished = 0
    private var gone = 0
    private var before = 0.0                                          // seconds in the files already full
    private var written = 0L
    @Volatile private var stopAt = -1L
    @Volatile var seconds = 0.0; private set
    private val tape = TapeReader(from, NativeEngine::liveCursor, { end, into -> NativeEngine.liveCopy(end, rate, into) }) { pcm ->
        val frames = pcm.remaining() / WavStream.FRAME
        open!!.wav.append(pcm); written += frames
    }

    init {
        scope.launch {
            // forcing it to the disk can take long: on its own, without the lock, so neither the drain nor KEEP waits for it
            val syncer = launch(Dispatchers.IO) {
                while (isActive) { delay(SYNC_MS); runCatching { open?.wav?.sync() }.onFailure { Log.w(TAG, "couldn't force the recording to the disk", it) } }
            }
            val why = withContext(Dispatchers.IO) { runCatching { run() }.getOrElse { Log.e(TAG, "the recording failed", it); "The storage gave an error, so the recording stopped." } }
            syncer.cancelAndJoin()
            withContext(Dispatchers.IO) { synchronized(lock) { open.also { open = null } }?.let(::finish) }
            if (stopAt >= 0) Log.i("ClamshellSmoke", "set recorded: ${tally()}")
            ended(End(done, why, unfinished, gone))
        }
    }

    /** For the log: did all of it get into the files? */
    private fun tally() = "wrote $written of ${(stopAt - from) - tape.breaks * TapeReader.RING} frames played, breaks=${tape.breaks}, lost=${tape.lost}"

    /** Main thread. What has played so far is safely handed over when this returns, so the engine may stop right after. */
    fun stop() {
        if (stopAt >= 0) return
        stopAt = NativeEngine.liveCursor()
        synchronized(lock) { if (open != null) runCatching { tape.drain(stopAt) } }
    }

    private suspend fun run(): String? {
        val first = make(rate)
        synchronized(lock) { open = first }
        var looks = 0
        while (true) {
            val last = stopAt
            val ok = synchronized(lock) { tape.drain(if (last >= 0) last else NativeEngine.liveCursor()).also { seconds = before + open!!.seconds } }
            if (last >= 0) return null
            // closed for a moment, or another device: carry on in a new file when it runs at another rate
            val now = (if (ok) rate else withContext(Dispatchers.Main) { NativeEngine.stats()?.sampleRate ?: 0 }).takeIf { it > 0 } ?: rate
            if (now != rate || open!!.wav.full) {
                // making and finishing files takes a while: without the lock, which KEEP needs
                val next = make(now)
                val old = open!!
                synchronized(lock) { open = next; rate = now; before += old.seconds }
                finish(old)
            }
            if (looks++ % 16 == 0 && room() < SetWords.RESERVE) return "The storage is nearly full, so the recording stopped."
            delay(LOOK_MS)
        }
    }

    private fun make(rate: Int): Open {
        val name = if (++parts == 1) title else "$title part $parts"
        val v = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, "$name.wav"); put(MediaStore.Audio.Media.MIME_TYPE, "audio/wav")
            put(MediaStore.Audio.Media.RELATIVE_PATH, FOLDER); put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val uri = ctx.contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, v) ?: throw IOException("can't make a file")
        sets(ctx).add(uri.toString(), rate)
        var fd: ParcelFileDescriptor? = null
        try {
            fd = ctx.contentResolver.openFileDescriptor(uri, "rw") ?: throw IOException("can't write the file")
            return Open(uri, name, fd, WavStream(FileOutputStream(fd.fileDescriptor).channel, rate))
        } catch (e: Exception) {                                      // nothing is in it yet
            runCatching { fd?.close() }
            if (runCatching { ctx.contentResolver.delete(uri, null, null) }.isSuccess) sets(ctx).remove(uri.toString()) else sets(ctx).leave(uri.toString())
            throw e
        }
    }

    /** Never throws: what can't be finished now is left for [rescue]. */
    private fun finish(o: Open) {
        val id = o.uri.toString()
        val secs = o.seconds
        try {
            try { o.wav.close() } finally { runCatching { o.fd.close() } }
            if (secs < SHORTEST) ctx.contentResolver.delete(o.uri, null, null)
            else if (publish(ctx, o.uri)) done += File(o.uri, o.name, secs)
            else if (isGone(ctx, o.uri)) gone++
            else throw IOException("Android didn't take the finished file")
            sets(ctx).remove(id)
        } catch (e: Exception) {
            Log.e(TAG, "couldn't finish the file", e)
            if (secs >= SHORTEST) unfinished++
            sets(ctx).leave(id)
        }
    }

    companion object {
        private const val TAG = "SetRecorder"
        private const val LIST = "unfinished"
        private const val OLD_KEY = "open"                            // builds that remembered one file only
        private const val LOOK_MS = 250L
        private const val SYNC_MS = 1000L                             // (it only does something once the header has changed: every 5 s)
        private const val SHORTEST = 0.5
        val FOLDER = Environment.DIRECTORY_MUSIC + "/Clamshell Beats/Sets"

        private var list: OpenSets? = null
        /** One for the whole app: it also knows which files are being written now. Its writes go to disk at once ([commit][android.content.SharedPreferences.Editor.commit]). */
        @Synchronized private fun sets(ctx: Context): OpenSets = list ?: run {
            val prefs = ctx.applicationContext.getSharedPreferences("sets", Context.MODE_PRIVATE)
            OpenSets(
                load = { prefs.getStringSet(LIST, null).orEmpty() + listOfNotNull(prefs.getString(OLD_KEY, null)?.let { OpenSets.Entry(it, WavStream.USUAL_RATE).line() }) },
                save = { if (!prefs.edit().putStringSet(LIST, it).remove(OLD_KEY).commit()) Log.w(TAG, "couldn't write the list of open recordings") })
        }.also { list = it }

        private fun publish(ctx: Context, uri: Uri) = ctx.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null) > 0

        /** Really gone, not just out of reach for now. */
        private fun isGone(ctx: Context, uri: Uri): Boolean = runCatching {
            val all = Bundle().apply { putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE); putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE) }
            Environment.getExternalStorageState() == Environment.MEDIA_MOUNTED &&
                ctx.contentResolver.query(uri, arrayOf(MediaStore.Audio.Media._ID), all, null)?.use { it.count == 0 } == true
        }.getOrDefault(false)

        /** Bytes free where recordings go. */
        fun room(): Long = runCatching { StatFs(Environment.getExternalStorageDirectory().path).availableBytes }.getOrDefault(Long.MAX_VALUE)

        /**
         * Recordings that were cut off (the app was closed or killed) or couldn't be finished: each is made whole and put with
         * the others. One that fails stays on the list. Not for the main thread.
         */
        fun rescue(ctx: Context): OpenSets.Report = sets(ctx).rescue { e ->
            val uri = Uri.parse(e.uri)
            try {
                val r = (ctx.contentResolver.openFileDescriptor(uri, "rw") ?: throw IOException("can't open the file")).use { fd ->
                    WavStream.repair(FileInputStream(fd.fileDescriptor).channel, FileOutputStream(fd.fileDescriptor).channel, e.rate) }
                when {
                    r.seconds < SHORTEST -> { ctx.contentResolver.delete(uri, null, null); OpenSets.Outcome.Nothing }
                    publish(ctx, uri) -> OpenSets.Outcome.Saved(r.seconds)
                    else -> throw IOException("Android didn't take the finished file")
                }
            } catch (x: Exception) {
                Log.w(TAG, "a cut-off recording couldn't be rescued (try ${e.tries + 1})", x)
                if (isGone(ctx, uri)) OpenSets.Outcome.Nothing
                else {
                    // Android deletes an unfinished file after about a week, counted from when it was last marked so: mark it again
                    runCatching { ctx.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 1) }, null, null) }
                    OpenSets.Outcome.Failed
                }
            }
        }

        /**
         * The first [minutes] of a recording as a file of its own in the cache, and how long the whole is in seconds; null: it isn't
         * longer than that. (A sampler takes no more, and refuses files over 1 GB; and a project keeps a copy of what it loads.)
         */
        fun firstMinutes(ctx: Context, uri: Uri, minutes: Int): Pair<Uri, Double>? {
            val dir = java.io.File(ctx.cacheDir, "chops").apply { mkdirs() }
            // the ones before are in their projects by now
            dir.listFiles()?.forEach { if (System.currentTimeMillis() - it.lastModified() > 24 * 3600_000L) it.delete() }
            val out = java.io.File(dir, "first-${System.nanoTime()}.wav")
            try {
                val whole = (ctx.contentResolver.openFileDescriptor(uri, "r") ?: throw IOException("can't open the recording")).use { fd ->
                    WavStream.firstPart(FileInputStream(fd.fileDescriptor).channel, minutes * 60) { FileOutputStream(out).channel } }
                return if (whole > 0) Uri.fromFile(out) to whole else null
            } catch (e: Exception) { out.delete(); throw e }
        }
    }
}
