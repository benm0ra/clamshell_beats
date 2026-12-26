// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.project

import android.content.Intent
import android.util.Log
import com.thorbox.app.AppState
import com.thorbox.app.ui.ProjectsUi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/**
 * The smoke test's way into saving (debug builds only: MainActivity checks). Extras:
 *   saveedit true     change something a save has to hold (tempo, a mute, a latched effect, a pattern)
 *   savekill true     change something, let autosave catch it, print the fingerprint and die by SIGKILL
 *   saveprint true    log a fingerprint of the session: the same before a kill and after reopening
 *   keepversion true  KEEP VERSION
 *   projectsdemo true fill PROJECTS with a few beats, for the screenshots
 *   projectspane X    LIST, NEW, VERSIONS or DELETED
 *   projectspick N    select the N-th project in the list
 *   shareproject true make the .clamshell.zip of the current project, then import it again
 *   backuptest true   back everything up, delete one project for good, import the backup twice: it's back once
 */
internal object ProjectHooks {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private const val TAG = "ClamshellSmoke"

    private fun edit(state: AppState) {
        val g = state.groove
        g.nudgeBpm(7f); g.setChannel(1) { it.copy(mute = !it.mute, pan = 0.25f) }
        g.toggleLatch(com.thorbox.engine.NativeEngine.Fx.REVERB, 0.3f, 0.7f)
        g.copyPattern(0, 3)
    }

    fun run(state: AppState, i: Intent?) {
        i ?: return
        val pm = state.projects
        if (i.getBooleanExtra("saveedit", false)) edit(state)
        // An intent pauses and resumes the activity, and pausing saves. So this one waits until it's running again, changes
        // things, leaves it to autosave, and dies by SIGKILL: no onPause, no onStop, nothing flushed on the way out.
        if (i.getBooleanExtra("savekill", false)) scope.launch {
            delay(3000)
            edit(state)
            val at = pm.savedAt.longValue
            delay(ProjectManager.AUTOSAVE_QUIET_MS + 6000)
            Log.i(TAG, "savekill: autosaved=${pm.savedAt.longValue > at} pid=${android.os.Process.myPid()}")
            Log.i(TAG, "saveprint: ${pm.fingerprint()}")
            delay(500)                                                        // let logcat have it
            android.os.Process.killProcess(android.os.Process.myPid())
        }
        if (i.getBooleanExtra("keepversion", false)) pm.keepVersion()
        if (i.getBooleanExtra("saveprint", false)) Log.i(TAG, "saveprint: ${pm.fingerprint()}")
        if (i.getBooleanExtra("projectsdemo", false)) scope.launch {
            // different tempos and starting points, so the list has something to tell apart
            val dir = File(state.appContext.filesDir, "projects")
            val store = ProjectStore(dir, File(state.appContext.filesDir, "projects-deleted"))
            val demo = com.thorbox.model.DemoSong.project()
            val names = listOf("Night bus", "Sunday crates", "A very long working title for a beat", "Rooftop 2", "808 idea", "Tape hiss")
            names.forEachIndexed { k, n ->
                val keep = (0 until 8).filter { t -> (k * 3 + t) % (k + 2) != 1 }
                val p = demo.copy(name = n, savedAt = System.currentTimeMillis() - (k * k + 1) * 7_300_000L, samplers = emptyMap(),
                    transport = demo.transport.copy(bpm = 78f + k * 13f),
                    clips = demo.clips.mapIndexed { t, c -> if (t in keep) c.copy(notes = c.notes.filterIndexed { x, _ -> x % (1 + k % 3) == 0 }) else c.copy(notes = emptyList()) })
                val id = store.create(p) {}
                if (k == 1 || k == 3) store.star(id, true)
            }
            pm.refreshList()
        }
        i.getStringExtra("projectspane")?.let { p -> ProjectsUi.Pane.entries.firstOrNull { it.name == p }?.let { ProjectsUi.pane.value = it } }
        if (i.hasExtra("projectspick")) ProjectsUi.shown(pm.list.value.orEmpty()).getOrNull(i.getIntExtra("projectspick", 0))?.let { ProjectsUi.picked.value = it.meta.id }
        if (i.getBooleanExtra("backuptest", false)) scope.launch {
            suspend fun idle() { delay(400); var n = 0; while (pm.busy.value != null && n++ < 300) delay(200); delay(600) }
            pm.quietShare = true; pm.lastUri = null
            pm.backUp(); idle()
            val made = pm.lastUri; val b = pm.lastBackup
            Log.i(TAG, "backuptest: made ${pm.lastFile.value} projects=${b?.projects} left=${b?.left?.size}")
            val before = pm.list.value.orEmpty().size
            val gone = pm.list.value.orEmpty().firstOrNull { it.meta.id != pm.currentId.value } ?: return@launch
            pm.delete(gone.meta.id); delay(1500); pm.purge(gone.meta.id); delay(1500)
            val without = pm.list.value.orEmpty().size
            made?.let { pm.import(it); idle() }
            val first = pm.lastBackup; val after = pm.list.value.orEmpty().size
            made?.let { pm.import(it); idle() }
            Log.i(TAG, "backuptest: list $before -> $without -> $after -> ${pm.list.value.orEmpty().size}, back=${first?.projects} already=${first?.already}, same=${pm.list.value.orEmpty().any { it.meta.name == gone.meta.name && it.meta.savedAt == gone.meta.savedAt }}")
            pm.lastFile.value = null; pm.notice.value = null
        }
        if (i.getBooleanExtra("shareproject", false)) scope.launch {
            pm.quietShare = true
            val id = pm.currentId.value
            if (id == null) { Log.i(TAG, "shareproject: nothing saved yet"); return@launch }
            pm.share(id)
            var n = 0
            while (pm.lastFile.value == null && n++ < 150) delay(200)
            Log.i(TAG, "shareproject: made ${pm.lastFile.value}")
            val before = pm.list.value.orEmpty().size
            pm.lastUri?.let { pm.import(it); delay(500); n = 0; while ((pm.busy.value != null || pm.list.value.orEmpty().size == before) && n++ < 150) delay(200) }
            pm.lastFile.value = null
            Log.i(TAG, "shareproject: list $before -> ${pm.list.value.orEmpty().size}")
        }
    }
}
