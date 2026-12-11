// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.stems

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import com.thorbox.engine.NativeEngine
import java.io.FileInputStream
import java.nio.FloatBuffer
import java.nio.channels.FileChannel

/** What tools/models/stems-model.sh put in the APK (assets/models/htdemucs.json). */
data class StemModelInfo(
    val file: String, val sampleRate: Int, val segment: Int, val stems: List<String>,
    val input: String, val output: String, val bytes: Long,
) {
    companion object {
        private const val DIR = "models"
        /** Null when this build has no model (a local build without tools/models/stems-model.sh). */
        fun load(ctx: Context): StemModelInfo? = runCatching {
            val j = ctx.assets.open("$DIR/htdemucs.json").use { org.json.JSONObject(it.reader().readText()) }
            val st = j.getJSONArray("stems")
            StemModelInfo("$DIR/" + j.getString("file"), j.getInt("sampleRate"), j.getInt("segment"),
                List(st.length()) { st.getString(it) }, j.getString("input"), j.getString("output"), j.optLong("bytes"))
        }.getOrNull()
    }
}

/**
 * HT-Demucs on ONNX Runtime, on the CPU. The model is stored uncompressed in the APK and mapped straight
 * from it (no copy on disk). Opening takes a few seconds and around a gigabyte of memory, so a session
 * lives for one split and is closed after it; the arena is off so memory goes back as each step finishes. Worker threads sleep rather than spin between runs, which
 * leaves the cores to the audio thread.
 */
class OrtSeparator private constructor(
    private val env: OrtEnvironment, private val session: OrtSession, private val info: StemModelInfo,
) : Separator, AutoCloseable {
    override val segment get() = info.segment
    override val sampleRate get() = info.sampleRate
    override val stems get() = info.stems
    private val shape = longArrayOf(1, 2, info.segment.toLong())

    override fun run(mix: FloatArray, out: FloatArray) {
        OnnxTensor.createTensor(env, FloatBuffer.wrap(mix), shape).use { t ->
            session.run(mapOf(info.input to t)).use { r ->
                val o = r.get(0) as OnnxTensor
                val fb = o.floatBuffer
                fb.rewind()
                fb.get(out, 0, minOf(out.size, fb.remaining()))
            }
        }
    }

    override fun close() = session.close()

    companion object {
        fun open(ctx: Context, info: StemModelInfo, threads: Int): OrtSeparator {
            val env = OrtEnvironment.getEnvironment()
            val opts = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(threads)
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.EXTENDED_OPT)
                addConfigEntry("session.intra_op.allow_spinning", "0")
                // memory over speed: no arena holding the peak forever, no pre-planned activation blocks
                setCPUArenaAllocator(false)
                setMemoryPatternOptimization(false)
            }
            val buf = ctx.assets.openFd(info.file).use { fd ->
                FileInputStream(fd.fileDescriptor).use { s -> s.channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.length) }
            }
            return OrtSeparator(env, env.createSession(buf, opts), info)
        }
    }
}

/** A loaded sample in the engine, read as a [Pcm] (its own rate; mono reads as both sides). */
class EnginePcm(private val sampleId: Int, override val frames: Long) : Pcm {
    private var tmp = FloatArray(0)
    override fun read(from: Long, n: Int, l: FloatArray, r: FloatArray, off: Int) {
        var i = 0
        while (i < n) {
            val t = from + i
            if (t < 0 || t >= frames) { l[off + i] = 0f; r[off + i] = 0f; i++; continue }
            val c = minOf(n - i, (frames - t).toInt().coerceAtMost(MAX))
            if (tmp.size < 2 * c) tmp = FloatArray(2 * c)
            val buf = if (tmp.size == 2 * c) tmp else FloatArray(2 * c)
            val got = NativeEngine.readStereo(sampleId, t, buf).toInt()
            if (got <= 0) { for (k in i until n) { l[off + k] = 0f; r[off + k] = 0f }; return }
            for (k in 0 until got) { l[off + i + k] = buf[2 * k]; r[off + i + k] = buf[2 * k + 1] }
            i += got
        }
    }
    private companion object { const val MAX = 262144 }
}
