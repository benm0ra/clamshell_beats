// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.AppState
import com.thorbox.app.input.navClickable
import com.thorbox.app.input.navModal
import com.thorbox.app.project.ProjectManager
import com.thorbox.app.project.ProjectStore
import com.thorbox.app.ui.dots.Dot
import com.thorbox.app.ui.dots.IdDots
import com.thorbox.app.ui.dots.dotKeyFace
import com.thorbox.app.ui.dots.hueOf
import com.thorbox.model.BeatRow
import com.thorbox.model.ProjectDigest
import com.thorbox.model.ProjectMeta
import com.thorbox.model.ProjectTemplates
import com.thorbox.model.TrackKind
import java.util.Locale

/** What the PROJECTS page shows. Kept while the app runs, so it opens where you left it. */
object ProjectsUi {
    enum class Pane { LIST, NEW, VERSIONS, DELETED }
    enum class Sort(val label: String) { RECENT("RECENT"), NAME("NAME"), TEMPO("TEMPO") }
    val pane = mutableStateOf(Pane.LIST)
    /** The selected project's id; null = the one that's open. */
    val picked = mutableStateOf<String?>(null)
    val query = mutableStateOf("")
    val sort = mutableStateOf(Sort.RECENT)
    val starred = mutableStateOf(false)

    fun shown(all: List<ProjectStore.Entry>): List<ProjectStore.Entry> = ProjectOrder.shown(all, query.value, sort.value, starred.value)
}

/** Which projects are listed, and in what order. */
object ProjectOrder {
    fun shown(all: List<ProjectStore.Entry>, query: String, sort: ProjectsUi.Sort, starred: Boolean): List<ProjectStore.Entry> {
        val words = query.lowercase().split(' ').filter { it.isNotBlank() }
        return all.filter { e ->
            val hay = "${e.meta.name} ${e.meta.key} ${e.meta.bpm.toInt()}".lowercase()       // "night", "c minor", "90"
            (!starred || e.starred) && words.all { it in hay }
        }.sortedWith(when (sort) {
            ProjectsUi.Sort.RECENT -> compareByDescending<ProjectStore.Entry> { it.meta.savedAt }
            ProjectsUi.Sort.NAME -> compareBy<ProjectStore.Entry>({ it.meta.name.lowercase() }, { -it.meta.savedAt })
            ProjectsUi.Sort.TEMPO -> compareBy<ProjectStore.Entry>({ it.meta.bpm }, { it.meta.name.lowercase() })
        })
    }
}

/**
 * SET → PROJECTS: find a beat, open it. The list leads (a picture of each beat, its name, its key, tempo and length);
 * one project at a time shows what can be done with it. Wide: the list on the left, the selected project on the right.
 * Narrow: the selected project's keys open under its row.
 */
@Composable
fun ProjectsPage(state: AppState) {
    val pm = state.projects
    val ui = ProjectsUi
    LaunchedEffect(Unit) { pm.refreshList() }
    // something just made, imported or brought back: show it
    LaunchedEffect(pm.justMade.value) { pm.justMade.value?.let { ui.picked.value = it; ui.pane.value = ProjectsUi.Pane.LIST; ui.query.value = ""; ui.starred.value = false; pm.justMade.value = null } }
    val all = pm.list.value
    val shown = remember(all, ui.query.value, ui.sort.value, ui.starred.value) { ui.shown(all.orEmpty()) }
    val current = pm.currentId.value
    val picked = ui.picked.value?.takeIf { id -> all.orEmpty().any { it.meta.id == id } } ?: current
    val entry = all.orEmpty().firstOrNull { it.meta.id == picked }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 640.dp
        val side = (maxWidth * 0.42f).coerceIn(280.dp, 380.dp)
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Notices(state)
            val pane = ui.pane.value
            if (wide) Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Finder(state, Modifier.fillMaxWidth())
                    Beats(state, all, shown, picked, false, Modifier.fillMaxWidth().weight(1f))
                }
                Column(Modifier.width(side).fillMaxHeight()) {
                    when (pane) {
                        ProjectsUi.Pane.LIST -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            BeatPicture(entry?.meta?.beat.orEmpty(), Modifier.fillMaxWidth().height(64.dp))
                            Details(state, entry, true)
                        }
                        ProjectsUi.Pane.NEW -> NewPane(state)
                        ProjectsUi.Pane.VERSIONS -> VersionsPane(state, entry)
                        ProjectsUi.Pane.DELETED -> DeletedPane(state)
                    }
                }
            } else when (pane) {
                ProjectsUi.Pane.LIST -> {
                    Finder(state, Modifier.fillMaxWidth())
                    Beats(state, all, shown, picked, true, Modifier.fillMaxWidth().weight(1f))
                }
                ProjectsUi.Pane.NEW -> Box(Modifier.weight(1f)) { NewPane(state) }
                ProjectsUi.Pane.VERSIONS -> Box(Modifier.weight(1f)) { VersionsPane(state, entry) }
                ProjectsUi.Pane.DELETED -> Box(Modifier.weight(1f)) { DeletedPane(state) }
            }
        }
    }
}

// ------------------------------------------------------------------ what needs saying, above everything

/** Only ever one line and its keys: work that would be lost, a file being made, an UNDO. Nothing here blocks playing. */
@Composable
private fun Notices(state: AppState) {
    val pm = state.projects
    val b = pm.blocked.value
    val busy = pm.busy.value
    val gone = pm.justDeleted.value
    when {
        b != null -> Notice("${b.name} isn't saved: ${pm.failure.value} Opening ${b.next} now loses what you changed since ${since(pm)}.", Dot.Record, stack = true) {
            HwButton("STAY", minHeight = 44.dp, fontSize = 13, active = true) { pm.stay() }
            HwButton("TRY AGAIN", minHeight = 44.dp, fontSize = 13) { pm.stay(); pm.retry() }
            HwButton("LEAVE ANYWAY", minHeight = 44.dp, fontSize = 13) { b.go() }
        }
        pm.notice.value != null -> Notice(pm.notice.value.orEmpty(), Dot.White) { HwButton("OK", minHeight = 44.dp, fontSize = 13) { pm.notice.value = null } }
        busy != null -> Notice("$busy…", Dot.White) {}
        pm.lastFile.value != null -> Notice("Saved as ${pm.lastFile.value}", Dot.White) { HwButton("OK", minHeight = 44.dp, fontSize = 13) { pm.lastFile.value = null } }
        gone != null -> Notice("${gone.name} is deleted.", Dot.White) {
            HwButton("UNDO", minHeight = 44.dp, fontSize = 13, active = true) { pm.undelete(gone.id) }
            HwButton("OK", minHeight = 44.dp, fontSize = 13) { pm.justDeleted.value = null }
        }
    }
}
private fun since(pm: ProjectManager) = if (pm.savedAt.longValue > 0) ProjectManager.whenSaved(pm.savedAt.longValue) else "you started"

@Composable
private fun Notice(text: String, color: Color, stack: Boolean = false, keys: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 640.dp || !stack) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text, style = Dot.name(color, 14.sp), modifier = Modifier.weight(1f)); keys()
        } else Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(text, style = Dot.name(color, 14.sp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { keys() }
        }
    }
}

// ------------------------------------------------------------------ find

@Composable
private fun Finder(state: AppState, modifier: Modifier) {
    val ui = ProjectsUi
    Row(modifier.height(44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FindField(ui.query.value, Modifier.weight(1f).fillMaxHeight()) { ui.query.value = it }
        HwButton(ui.sort.value.label, Modifier.width(84.dp).fillMaxHeight(), fontSize = 13, hPad = 6.dp) {
            ui.sort.value = ProjectsUi.Sort.entries[(ui.sort.value.ordinal + 1) % ProjectsUi.Sort.entries.size]
        }
        StarKey(ui.starred.value, "ONLY STARRED") { ui.starred.value = !ui.starred.value }
        HwButton("NEW", Modifier.width(64.dp).fillMaxHeight(), fontSize = 13, hPad = 6.dp, active = ui.pane.value == ProjectsUi.Pane.NEW) {
            ui.pane.value = if (ui.pane.value == ProjectsUi.Pane.NEW) ProjectsUi.Pane.LIST else ProjectsUi.Pane.NEW
        }
    }
}

@Composable
private fun StarKey(on: Boolean, label: String, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).dotKeyFace(selected = on).semantics { contentDescription = if (on) "$label, on" else "$label, off" }
        .navClickable(label = label) { Info.show(label); onClick() }, contentAlignment = Alignment.Center) {
        StarDots(if (on) Dot.White else Dot.Dim, Modifier.size(16.dp))
    }
}

// ------------------------------------------------------------------ the list

@Composable
private fun Beats(state: AppState, all: List<ProjectStore.Entry>?, shown: List<ProjectStore.Entry>, picked: String?, expand: Boolean, modifier: Modifier) {
    val pm = state.projects
    val ui = ProjectsUi
    val scroll = androidx.compose.foundation.lazy.rememberLazyListState()
    // narrow: the selected one's keys open under it, so bring it to the top
    LaunchedEffect(picked, expand) {
        val at = shown.indexOfFirst { it.meta.id == picked }
        if (expand && at >= 0 && ui.picked.value != null) scroll.animateScrollToItem(at + if (pm.currentId.value == null) 1 else 0)
    }
    LazyColumn(modifier, state = scroll, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        // a session that isn't a project yet comes first: it's what you're playing
        if (pm.currentId.value == null) item(key = "session") {
            Column {
                BeatLine(ProjectMeta("", pm.currentName.value, 0, 0, 0f), "Playing now, not saved yet", emptyList(), picked == null, open = true, starred = false) { ui.picked.value = null; ui.pane.value = ProjectsUi.Pane.LIST }
                if (expand && picked == null) Box(Modifier.padding(8.dp)) { Details(state, null, false) }
            }
        }
        items(shown, key = { it.meta.id }) { e ->
            val on = e.meta.id == picked
            val open = e.meta.id == pm.currentId.value
            Column {
                BeatLine(e.meta, detail(e, open), e.meta.beat, on, open, e.starred) {
                    // a second press on the selected one opens it
                    if (on && !open && !e.newer && ui.pane.value == ProjectsUi.Pane.LIST) { pm.open(e.meta.id); state.showSettings.value = false }
                    ui.picked.value = e.meta.id; ui.pane.value = ProjectsUi.Pane.LIST
                }
                if (expand && on) Box(Modifier.padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 16.dp)) { Details(state, e, false) }
            }
        }
        if (all == null) item(key = "reading") { Note("Reading your projects…") }
        else if (shown.isEmpty()) item(key = "none") {
            Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when {
                    ui.query.value.isNotBlank() -> { Note("No project matches \"${ui.query.value.trim()}\". You can search by name, key or tempo."); HwButton("SHOW ALL", minHeight = 44.dp, fontSize = 13) { ui.query.value = ""; ui.starred.value = false } }
                    ui.starred.value -> { Note("No stars yet. Select a project and press its star to keep it handy here."); HwButton("SHOW ALL", minHeight = 44.dp, fontSize = 13) { ui.starred.value = false } }
                    else -> { Note("Your beats show up here. Play something and it saves itself, or press NEW to start from a tempo, a kit and sounds that fit.") }
                }
            }
        }
        // under the list: it's about all of them
        if (shown.isNotEmpty() && ui.query.value.isBlank() && !ui.starred.value) item(key = "backup") {
            Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                HwButton("BACK UP EVERYTHING", minHeight = 44.dp, fontSize = 13, enabled = pm.busy.value == null) { pm.backUp() }
                Note("One file with every project, template and sound of yours. Uninstalling the app deletes them; this brings them back.")
            }
        }
        if (pm.deleted.value.isNotEmpty() && ui.query.value.isBlank() && !ui.starred.value) item(key = "deleted") {
            Text("Deleted, ${pm.deleted.value.size} to bring back", style = Dot.label(Dot.Mid), modifier = Modifier.padding(top = 12.dp).heightIn(min = 44.dp)
                .navClickable(label = "DELETED PROJECTS") { ui.pane.value = ProjectsUi.Pane.DELETED }.padding(12.dp))
        }
    }
}

private fun detail(e: ProjectStore.Entry, open: Boolean): String = when {
    e.newer -> "Needs a newer version of the app"
    e.damaged -> "Last save damaged. An older one opens"
    else -> listOf(if (open) "Playing now" else ProjectManager.whenSaved(e.meta.savedAt), facts(e.meta)).filter { it.isNotEmpty() }.joinToString("  ")
}
private fun facts(m: ProjectMeta) = listOf(if (m.bpm > 0) "${bpm(m.bpm)} BPM" else "", m.key).filter { it.isNotEmpty() }.joinToString("  ")
private fun bpm(v: Float) = if (v == v.toInt().toFloat()) "${v.toInt()}" else String.format(Locale.US, "%.1f", v)

/** One beat: its picture, its name, one line about it. No box of its own: only the selected one gets an outline. */
@Composable
private fun BeatLine(m: ProjectMeta, detail: String, beat: List<BeatRow>, on: Boolean, open: Boolean, starred: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).then(if (on) Modifier.dotKeyFace(selected = true, soft = true) else Modifier)
        .semantics { contentDescription = "${m.name}. $detail${if (starred) ". Starred" else ""}${if (on) ". Selected" else ""}" }
        .navClickable(label = m.name, onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        BeatPicture(beat, Modifier.width(112.dp).height(32.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(m.name, style = Dot.name(if (on || open) Dot.White else Color(0xFFC4CDD6), 16.sp), maxLines = 2)
            Text(detail, style = Dot.label(if (open) Dot.White else Dot.Mid).copy(letterSpacing = 0.sp), maxLines = 2)
        }
        if (starred) StarDots(Dot.White, Modifier.size(12.dp))
    }
}

/** The beat in dots: a row per track in its instrument's colour, 32 steps wide, louder hits bigger. */
@Composable
internal fun BeatPicture(beat: List<BeatRow>, modifier: Modifier) {
    val rows = remember(beat) { beat.map { r -> hueOf(TrackKind.entries.firstOrNull { it.name == r.kind }) to IntArray(ProjectDigest.COLS) { i -> r.cells.getOrNull(i)?.digitToIntOrNull() ?: 0 } } }
    Canvas(modifier) {
        val n = maxOf(rows.size, 4)
        val pitch = minOf(size.width / ProjectDigest.COLS, size.height / n)
        val stepX = size.width / ProjectDigest.COLS
        val stepY = minOf(size.height / n, stepX * 1.6f)
        val top = (size.height - stepY * n) / 2f
        for (y in 0 until n) for (x in 0 until ProjectDigest.COLS) {
            val v = rows.getOrNull(y)?.second?.get(x) ?: 0
            val at = Offset(stepX * (x + 0.5f), top + stepY * (y + 0.5f))
            if (v == 0) drawCircle(Dot.Off, pitch * 0.2f, at)
            else drawCircle(rows[y].first.at(0.25f + 0.06f * v), pitch * (0.26f + 0.02f * v), at)
        }
    }
}

@Composable
private fun Note(text: String) = Text(text, style = Dot.name(Dot.Mid, 14.sp).copy(lineHeight = 20.sp))

// ------------------------------------------------------------------ the selected project

/** Name, what it is, and what you can do with it. [e] null: the session you're playing, before its first save. */
@Composable
private fun Details(state: AppState, e: ProjectStore.Entry?, full: Boolean) {
    val pm = state.projects
    val ui = ProjectsUi
    val open = e == null || e.meta.id == pm.currentId.value
    var naming by remember(e?.meta?.id) { mutableStateOf<String?>(null) }           // "RENAME" or "SAVE AS"
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val verb = naming
        if (verb != null) NameEntry(if (verb == "SAVE AS") pm.currentName.value + " 2" else e?.meta?.name ?: pm.currentName.value, verb, onCancel = { naming = null }) { n ->
            when { verb == "SAVE AS" -> pm.saveAs(n); e == null -> pm.renameCurrent(n); else -> pm.rename(e.meta.id, n) }
            naming = null
        } else if (full) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (open) pm.currentName.value else e!!.meta.name, style = Dot.value(), modifier = Modifier.weight(1f))
            if (e != null) StarKey(e.starred, "STAR") { pm.star(e.meta.id, !e.starred) }
        }
        if (full) About(state, e, open, true)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (open) HwButton("KEEP VERSION", Modifier.weight(1f), minHeight = 52.dp, fontSize = 17, active = true) { pm.keepVersion() }
            else HwButton("OPEN", Modifier.weight(1f), minHeight = 52.dp, fontSize = 17, active = !e!!.newer, enabled = !e.newer) { pm.open(e.meta.id); state.showSettings.value = false }
            if (!full && e != null) StarKey(e.starred, "STAR") { pm.star(e.meta.id, !e.starred) }
        }
        if (e == null) Keys("RENAME" to { naming = "RENAME" })
        else {
            Keys("VERSIONS" to { ui.picked.value = e.meta.id; ui.pane.value = ProjectsUi.Pane.VERSIONS }, "SHARE" to { pm.share(e.meta.id) }, "COPY" to { pm.duplicate(e.meta.id) }, enabled = !e.newer)
            if (open) Keys("RENAME" to { naming = "RENAME" }, "SAVE AS" to { naming = "SAVE AS" }, "TEMPLATE" to { pm.saveAsTemplate(e.meta.id) })
            else Keys("RENAME" to { naming = "RENAME" }, "TEMPLATE" to { pm.saveAsTemplate(e.meta.id) }, "DELETE" to { ui.picked.value = null; pm.delete(e.meta.id) }, enabled = !e.newer)
        }
        if (!full) About(state, e, open, false)
    }
}

/** What it is: key, tempo, length, its tracks' instruments; and whether it's saved, or what's wrong with it. */
@Composable
private fun About(state: AppState, e: ProjectStore.Entry?, open: Boolean, full: Boolean) {
    if (e != null && !e.newer) Text(listOf(if (full) facts(e.meta) else "", length(e.meta)).filter { it.isNotEmpty() }.joinToString("  "),
        style = Dot.label(Dot.Mid).copy(letterSpacing = 0.sp))
    if (e != null) Row(Modifier.semantics { contentDescription = "${e.meta.tracks} tracks" }.padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        e.meta.kinds.mapNotNull { k -> TrackKind.entries.firstOrNull { it.name == k && it != TrackKind.EMPTY } }.forEach { IdDots(hueOf(it), true) }
    }
    if (open) SaveLine(state)
    else if (e != null && (e.newer || e.damaged)) Text(
        if (e.newer) "A newer version of the app saved this. Update the app to open it. It's safe as it is."
        else "The last save of this was damaged. Opening it brings back the newest one that wasn't.",
        style = Dot.label(Dot.White).copy(letterSpacing = 0.sp, lineHeight = 17.sp))
}

private fun length(m: ProjectMeta): String {
    if (m.bars <= 0) return ""
    val s = m.seconds.toInt()
    return "${m.bars} bar${if (m.bars == 1) "" else "s"}  ${s / 60}:${"%02d".format(Locale.US, s % 60)}"
}

@Composable
private fun Keys(vararg keys: Pair<String, () -> Unit>, enabled: Boolean = true) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((name, act) in keys) HwButton(name, Modifier.weight(1f), minHeight = 44.dp, fontSize = 13, hPad = 4.dp, enabled = enabled, onClick = act)
    }
}

/** Is it saved? One quiet line that is always true; red, with the reason and a way out, when it isn't going to be. */
@Composable
private fun SaveLine(state: AppState) {
    val pm = state.projects
    val s = pm.saveState.value
    val at = pm.savedAt.longValue
    if (s == ProjectManager.Save.FAILED) {
        Text("Not saved. ${pm.failure.value} It keeps trying while you play.", style = Dot.name(Dot.Record, 14.sp).copy(lineHeight = 19.sp))
        HwButton("TRY AGAIN", minHeight = 44.dp, fontSize = 13) { pm.retry() }
        return
    }
    Text(when (s) {
        ProjectManager.Save.NEW -> "Saves itself as soon as you make something."
        ProjectManager.Save.OFF -> "Demo tour. Nothing here is saved."
        ProjectManager.Save.SAVING -> "Saving"
        ProjectManager.Save.UNSAVED -> if (at > 0) "Changed since ${ProjectManager.whenSaved(at)}. Saving in a moment." else "Saving in a moment."
        else -> "Saved ${if (at > 0) ProjectManager.whenSaved(at) else ""}".trim()
    }, style = Dot.label(Dot.Mid).copy(letterSpacing = 0.sp, lineHeight = 17.sp))
}

@Composable
private fun NameEntry(start: String, verb: String, onCancel: () -> Unit, onDone: (String) -> Unit) {
    var text by remember { mutableStateOf(start) }
    Column(Modifier.navModal(onCancel).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BasicTextField(text, { text = it.take(40) }, singleLine = true, textStyle = Dot.name(Dot.White, 16.sp), cursorBrush = SolidColor(Dot.White),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onDone(text) }),
            modifier = Modifier.fillMaxWidth().dotKeyFace(selected = true, soft = true).navTextField("NAME (A: keyboard)").padding(horizontal = 12.dp, vertical = 13.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HwButton(verb, Modifier.weight(1.3f), minHeight = 44.dp, fontSize = 13, hPad = 4.dp, active = true, enabled = text.isNotBlank()) { onDone(text) }
            // no keyboard needed: roll a name with the buttons
            HwButton("ROLL A NAME", Modifier.weight(1.6f), minHeight = 44.dp, fontSize = 13, hPad = 4.dp) {
                text = com.thorbox.model.PatchDice.name(kotlin.random.Random(System.nanoTime())).split(' ').joinToString(" ") { w -> w.lowercase().replaceFirstChar { it.uppercase() } }
            }
            HwButton("CANCEL", Modifier.weight(1f), minHeight = 44.dp, fontSize = 13, hPad = 4.dp, onClick = onCancel)
        }
    }
}

// ------------------------------------------------------------------ the other panes

@Composable
private fun PaneHead(title: String) {
    Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = Dot.value(), modifier = Modifier.weight(1f), maxLines = 1)
        HwButton("BACK", minHeight = 44.dp, fontSize = 13) { ProjectsUi.pane.value = ProjectsUi.Pane.LIST }
    }
}
private val toList = { ProjectsUi.pane.value = ProjectsUi.Pane.LIST }

/** A line of a pane: a name and what it is. */
@Composable
private fun Choice(name: String, blurb: String, modifier: Modifier = Modifier, on: Boolean = false, onClick: () -> Unit) {
    Column(modifier.fillMaxWidth().heightIn(min = 48.dp).then(if (on) Modifier.dotKeyFace(selected = true, soft = true) else Modifier)
        .navClickable(label = name, onClick = onClick).padding(horizontal = 10.dp, vertical = 7.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(name, style = Dot.name(Dot.White, 16.sp))
        if (blurb.isNotEmpty()) Text(blurb, style = Dot.label(Dot.Mid).copy(letterSpacing = 0.sp))
    }
}

/** NEW: blank, a starting point, one of your templates, or a file. One press and you're in it; the project before it is saved first. */
@Composable
private fun NewPane(state: AppState) {
    val pm = state.projects
    fun go(f: () -> Unit) { f(); ProjectsUi.picked.value = null; toList(); state.showSettings.value = false }
    var sure by remember { mutableStateOf<String?>(null) }
    Column(Modifier.navModal(toList).fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        PaneHead("New")
        LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
            item { Choice("Blank", "Your start-up tempo and key") { go { pm.newProject() } } }
            items(ProjectTemplates.all, key = { it.name }) { t ->
                Choice(t.name.lowercase().replaceFirstChar { it.uppercase() }, t.blurb) { go { pm.newFrom(t) } }
            }
            items(pm.myTemplates.value, key = { "mine" + it.id }) { t ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Choice(t.name, "Your template. ${facts(t)}", Modifier.weight(1f)) { go { pm.newFromMine(t.id) } }
                    HwButton(if (sure == t.id) "SURE?" else "DELETE", minHeight = 44.dp, fontSize = 13, hPad = 8.dp, active = sure == t.id, accent = Tb.Warn) {
                        if (sure == t.id) { pm.deleteTemplate(t.id); sure = null } else sure = t.id
                    }
                }
            }
            item { Choice(com.thorbox.model.DemoSong.NAME, "The demo song, 8 tracks to take apart") { go { pm.openDemo() } } }
            item { Spacer(Modifier.height(16.dp)); Choice("Import a file", "A .clamshell.zip someone shared, or a backup of yours") { pm.requestImport() } }
            item { Choice("Share my sounds", "Every synth sound and kit you saved, in one file") { pm.shareSounds() } }
        }
    }
}

@Composable
private fun VersionsPane(state: AppState, e: ProjectStore.Entry?) {
    val pm = state.projects
    var list by remember(e?.meta?.id) { mutableStateOf<List<ProjectStore.Version>?>(null) }
    var picked by remember(e?.meta?.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(e?.meta?.id, e?.meta?.savedAt, e?.kept) { e?.let { x -> pm.versions(x.meta.id) { list = it } } }
    Column(Modifier.navModal(toList).fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        PaneHead("Versions")
        if (e != null) Note(e.meta.name)
        val l = list
        if (e == null || (l != null && l.isEmpty())) Note("None yet. KEEP VERSION saves one for good. While you work, the app also keeps one every few minutes.")
        else if (l == null) Note("Reading the versions…")
        else LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            items(l, key = { it.file }) { v ->
                val on = v.file == picked
                Column {
                    val name = if (v.number > 0) "v${v.number}" else ProjectManager.whenSaved(v.time)
                    val detail = when { v.meta == null -> "Can't be read"; v.number > 0 -> "Kept ${ProjectManager.whenSaved(v.time)}  ${bpm(v.meta.bpm)} BPM"; else -> "Automatic  ${bpm(v.meta.bpm)} BPM" }
                    BeatLine(ProjectMeta(v.file, name, v.time, 0, 0f), detail, v.meta?.beat.orEmpty(), on, open = false, starred = false) { picked = if (on) null else v.file }
                    if (on && v.meta != null) Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        HwButton("GO BACK TO THIS", Modifier.fillMaxWidth(), minHeight = 48.dp, fontSize = 14, active = true) { pm.restoreVersion(e.meta.id, v.file); toList(); state.showSettings.value = false }
                        HwButton("OPEN AS A NEW PROJECT", Modifier.fillMaxWidth(), minHeight = 44.dp, fontSize = 13) { pm.versionToProject(e.meta.id, v.file) }
                        Text("Going back keeps the project as it is now, as a version too.", style = Dot.label(Dot.Mid).copy(letterSpacing = 0.sp, lineHeight = 17.sp))
                    }
                }
            }
        }
    }
}

@Composable
private fun DeletedPane(state: AppState) {
    val pm = state.projects
    var picked by remember { mutableStateOf<String?>(null) }
    var sure by remember { mutableStateOf(false) }
    Column(Modifier.navModal(toList).fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        PaneHead("Deleted")
        Note(if (pm.deleted.value.isEmpty()) "Nothing here. A project you delete waits here for ${ProjectStore.TRASH_DAYS} days." else "Each one is kept for ${ProjectStore.TRASH_DAYS} days, samples and versions too.")
        LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            items(pm.deleted.value, key = { it.meta.id }) { e ->
                val on = e.meta.id == picked
                Column {
                    BeatLine(e.meta, "Deleted ${ProjectManager.whenSaved(e.deletedAt)}  ${facts(e.meta)}", e.meta.beat, on, open = false, starred = false) { picked = if (on) null else e.meta.id; sure = false }
                    if (on) Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        HwButton("BRING BACK", Modifier.weight(1f), minHeight = 48.dp, fontSize = 13, hPad = 4.dp, active = true) { pm.undelete(e.meta.id) }
                        HwButton(if (sure) "SURE?" else "DELETE NOW", Modifier.weight(1f), minHeight = 48.dp, fontSize = 13, hPad = 4.dp, active = sure, accent = Tb.Warn) {
                            if (sure) { pm.purge(e.meta.id); sure = false } else sure = true
                        }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ the save light

/**
 * On the SET key: is everything you hear on disk? Nothing when it is. A white dot while it isn't yet, red when it can't
 * be (storage full). It reads the state while drawing, so it costs nothing in between.
 */
internal fun Modifier.saveLight(state: () -> ProjectManager.Save): Modifier = drawWithContent {
    drawContent()
    val c = when (state()) {
        ProjectManager.Save.UNSAVED, ProjectManager.Save.SAVING -> Dot.White
        ProjectManager.Save.FAILED -> Dot.Record
        else -> return@drawWithContent
    }
    drawCircle(c, 2.6.dp.toPx(), Offset(size.width - 8.dp.toPx(), 8.dp.toPx()))
}
