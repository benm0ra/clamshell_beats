// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.take

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.StatFs
import android.provider.MediaStore
import android.util.Log
import com.thorbox.engine.NativeEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.FileOutputStream

/**
 * REC JAM's audio: everything you hear, written to Music/Clamshell Beats/Sets as you play, for as long as you play. The
 * audio thread isn't involved: this reads the ring of recent audio the engine keeps anyway ([TapeReader]).
 *
 * If the output changes to a device with another sample rate, or a file is full, the set goes on in a second file.
 * [ended] is called on the main thread with the files made and, if it stopped by itself, why.
 */
class SetRecorder(private val ctx: Context, scope: CoroutineScope, private val from: Long, private var rate: Int, private val title: String,
                  private val ended: (files: List<File>, why: String?) -> Unit) {
    class File(val uri: Uri, val name: String, val seconds: Double)
    private class Open(val uri: Uri, val name: String, val fd: ParcelFileDescriptor, val wav: WavStream)

    private val lock = Any()
    private var open: Open? = null
    private val done = ArrayList<File>()
    private var before = 0.0                                          // seconds in the files already finished
    @Volatile private var stopAt = -1L
    @Volatile var seconds = 0.0; private set
    private val tape = TapeReader(from, NativeEngine::liveCursor, { end, into -> NativeEngine.liveCopy(end, rate, into) }) { pcm -> written += pcm.remaining() / WavStream.FRAME; open!!.wav.append(pcm) }

    init {
        scope.launch {
            val why = withContext(Dispatchers.IO) { runCatching { run() }.getOrElse { Log.e(TAG, "the recording failed", it); "The storage gave an error, so the recording stopped." } }
            withContext(Dispatchers.IO) { runCatching { synchronized(lock) { finish() } }.onFailure { Log.e(TAG, "couldn't finish the file", it) } }
            if (stopAt >= 0) Log.i("ClamshellSmoke", "set recorded: ${tally()}")
            ended(done, why)
        }
    }

    /** For the log: did all of it get into the files? */
    private fun tally() = "wrote ${written} of ${(stopAt - from) - tape.breaks * TapeReader.RING} frames played, breaks=${tape.breaks}, lost=${tape.lost}"
    private var written = 0L

    /** Main thread. What has played so far is safely handed over when this returns, so the engine may stop right after. */
    fun stop() {
        if (stopAt >= 0) return
        stopAt = NativeEngine.liveCursor()
        synchronized(lock) { if (open != null) runCatching { tape.drain(stopAt) } }
    }

    private suspend fun run(): String? {
        synchronized(lock) { open = make(1) }
        var looks = 0
        while (true) {
            val last = stopAt
            val ok = synchronized(lock) { tape.drain(if (last >= 0) last else NativeEngine.liveCursor()).also { seconds = before + open!!.wav.frames.toDouble() / rate } }
            if (last >= 0) return null
            // closed for a moment, or another device: carry on in a new file when it runs at another rate
            val now = if (ok) rate else withContext(Dispatchers.Main) { NativeEngine.stats()?.sampleRate ?: rate }
            if ((now != rate && now > 0) || open!!.wav.full) synchronized(lock) { finish(); rate = now; open = make(done.size + 1) }
            if (looks++ % 16 == 0 && room() < MIN_FREE) return "The storage is nearly full, so the recording stopped."
            delay(LOOK_MS)
        }
    }

    private fun make(part: Int): Open {
        val name = if (part == 1) title else "$title part $part"
        val v = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, "$name.wav"); put(MediaStore.Audio.Media.MIME_TYPE, "audio/wav")
            put(MediaStore.Audio.Media.RELATIVE_PATH, FOLDER); put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val uri = ctx.contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, v) ?: throw java.io.IOException("can't make a file")
        prefs(ctx).edit().putString(KEY, uri.toString()).apply()
        val fd = ctx.contentResolver.openFileDescriptor(uri, "rw") ?: throw java.io.IOException("can't write the file")
        return Open(uri, name, fd, WavStream(FileOutputStream(fd.fileDescriptor).channel, rate))
    }

    private fun finish() {
        val o = open ?: return
        open = null
        val secs = o.wav.frames.toDouble() / o.wav.rate
        try { o.wav.close() } finally { runCatching { o.fd.close() } }
        if (secs < 0.5) { runCatching { ctx.contentResolver.delete(o.uri, null, null) } }
        else { publish(ctx, o.uri); done += File(o.uri, o.name, secs); before += secs }
        prefs(ctx).edit().remove(KEY).apply()
    }

    companion object {
        private const val TAG = "SetRecorder"
        private const val KEY = "open"
        private const val LOOK_MS = 250L
        private const val MIN_FREE = 200L * 1024 * 1024
        val FOLDER = Environment.DIRECTORY_MUSIC + "/Clamshell Beats/Sets"
        private fun prefs(ctx: Context) = ctx.getSharedPreferences("sets", Context.MODE_PRIVATE)
        private fun publish(ctx: Context, uri: Uri) { ctx.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null) }
        /** Bytes free where recordings go. */
        fun room(): Long = runCatching { StatFs(Environment.getExternalStorageDirectory().path).availableBytes }.getOrDefault(Long.MAX_VALUE)

        /** The app was closed or killed while it recorded: the file is made whole and put with the others. Its length in seconds, or 0. */
        fun rescue(ctx: Context): Double {
            val s = prefs(ctx).getString(KEY, null) ?: return 0.0
            val uri = Uri.parse(s)
            val secs = runCatching {
                ctx.contentResolver.openFileDescriptor(uri, "rw")!!.use { fd ->
                    val rate = java.io.FileInputStream(fd.fileDescriptor).channel.let { c ->
                        val b = java.nio.ByteBuffer.allocate(4).order(java.nio.ByteOrder.LITTLE_ENDIAN); c.read(b, 24L); b.flip(); if (b.remaining() == 4) b.int else 0 }
                    val frames = WavStream.repair(FileOutputStream(fd.fileDescriptor).channel)
                    if (rate > 0) frames.toDouble() / rate else 0.0
                }.also { if (it >= 0.5) publish(ctx, uri) else ctx.contentResolver.delete(uri, null, null) }
            }.onFailure { Log.w(TAG, "a cut-off recording couldn't be rescued", it) }.getOrDefault(0.0)
            if (prefs(ctx).getString(KEY, null) == s) prefs(ctx).edit().remove(KEY).apply()
            return secs
        }
    }
}
