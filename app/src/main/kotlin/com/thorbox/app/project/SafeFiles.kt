// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.project

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption

/**
 * Writing files so that a crash, a kill or a flat battery at any moment leaves either the old file or the new one,
 * whole: write beside it, force it to the disk, swap it in with one rename, then force the folder's own entry out.
 *
 * [step] is called before each of those moves; the tests make it throw, to stop a save anywhere.
 */
class SafeFiles(private val step: (String) -> Unit = {}) {
    fun write(f: File, text: String) = write(f) { it.write(text.toByteArray()) }

    fun write(f: File, fill: (java.io.OutputStream) -> Unit) {
        val dir = f.parentFile ?: throw IOException("no folder for ${f.name}")
        dir.mkdirs()
        val tmp = File(dir, f.name + TMP)
        try {
            step("write ${f.name}")
            tmp.outputStream().use { o -> fill(o); o.flush(); step("sync ${f.name}"); o.fd.sync() }
            step("swap ${f.name}")
            Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (e: IOException) { tmp.delete(); throw e }
        step("sync folder of ${f.name}")
        syncDir(dir)
    }

    fun copy(from: InputStream, to: File) = write(to) { from.copyTo(it, 1 shl 16) }

    /** The same bytes under another name: shared when the disk allows it (samples never change once written), else copied. */
    fun share(from: File, to: File) {
        to.parentFile?.mkdirs()
        if (to.exists()) return
        if (runCatching { Files.createLink(to.toPath(), from.toPath()) }.isSuccess) return
        from.inputStream().use { copy(it, to) }
    }

    fun move(from: File, to: File) {
        step("move ${from.name}")
        to.parentFile?.mkdirs()
        Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE)
        to.parentFile?.let(::syncDir)
    }

    fun delete(f: File) { step("delete ${f.name}"); f.delete() }

    private fun syncDir(d: File) { runCatching { FileChannel.open(d.toPath(), StandardOpenOption.READ).use { it.force(true) } } }

    companion object { const val TMP = ".tmp" }
}
