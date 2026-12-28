// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import com.thorbox.app.ui.dots.screenHue
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import com.thorbox.app.ui.dots.switchFade
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.AppState
import com.thorbox.app.input.navClickable
import com.thorbox.app.LoadedSample
import com.thorbox.app.library.LibraryItem
import com.thorbox.app.library.LibraryText
import com.thorbox.app.library.LibWidth
import com.thorbox.app.ui.dots.dotKeyFace
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import com.thorbox.app.TopView
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import java.util.Locale
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember

/**
 * The whole top screen: a slim mode rail plus the contextual view, and the track bar at its right edge.
 * [barOutside]: the layout around it already shows the track bar (SPLIT, PAGES).
 */
@Composable
fun TopScreen(state: AppState, barOutside: Boolean = false) {
    // LIVE takes the whole screen: the keys that stop, record or edit step aside until you leave it
    if (state.stage.on.value) { com.thorbox.app.live.LiveTop(state); return }
    val trackBar = !barOutside
    val view = state.topView.value
    AuroraBackground(state, Modifier) {
    // NAV on: the bottom NAV_BAR is kept free for the status line, so it never covers a control
    val navOn = state.input.navMode.value
    Row(Modifier.fillMaxSize().padding(start = 6.dp, top = 6.dp, end = 6.dp, bottom = if (navOn) 6.dp + NAV_BAR else 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        // The screen keys (DESIGN.md, "Shared controls"): eight dot keys in four groups. The transport,
        // settings, help and the meter live in the top bar now, so every key clears 44 dp on the Thor.
        com.thorbox.app.ui.dots.ScreenKeys(state, Modifier.width(if (LocalShortSplit.current) 56.dp else 72.dp).fillMaxHeight())
        androidx.compose.foundation.layout.Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // the top bar: tempo and key, the transport, the meter, settings and help
        com.thorbox.app.ui.dots.TopBar(state, Modifier.fillMaxWidth())
        if (state.miniMeters.value) MiniMeters(state, Modifier.fillMaxWidth())       // SETTINGS → LOOK → METERS
        // the screen, and the track bar down its right edge (MIXER's strips are the tracks, so not there)
        // It needs room: on a panel so narrow that it would starve the screen, the screens' own track switches stay instead.
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
        val bar = trackBar && com.thorbox.app.Flow.showsTrackBar(view) && maxWidth >= TRACK_BAR_NEEDS
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).fillMaxHeight().clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))) {
          androidx.compose.runtime.CompositionLocalProvider(LocalWide provides (maxWidth >= WIDE), LocalTrackBar provides (bar || barOutside),
              com.thorbox.app.ui.dots.LocalHue provides state.screenHue(view)) {
            val scratching = state.groove.scratchMode.value && state.groove.scratchOnTop.value
            androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().switchFade(if (scratching) "SCRATCH" else view, if (scratching) com.thorbox.app.TopView.entries.size else view.ordinal, down = true)) {
            // SCRATCH takes the top screen while it's open on the FX deck: the record's waveform and the needle
            if (scratching) ScratchTop(state) else
            when (view) {
                TopView.SAMPLER -> ChopScreen(state)
                TopView.SYNTH -> SynthScreen(state)
                TopView.DRUM -> DrumScreen(state)
                TopView.SEQ -> SeqScreen(state)
                TopView.SONG -> SongScreen(state)
                TopView.MIX -> MixScreen(state)
                TopView.DUCK -> DuckScreen(state)
                TopView.VIZ -> VizScreen(state)
            }
            }
            // Holding a step on the STEP deck opens its components here, over any view.
            if (state.groove.heldStep.intValue >= 0)
                StepDetail(state, Modifier.align(androidx.compose.ui.Alignment.Center).fillMaxWidth(0.96f))
          }
        }
        if (bar) TrackBar(state, Modifier.width(TRACK_BAR).fillMaxHeight())
        }
        }
        }
    }
    InfoLine()   // plain-words explanation of whatever you just touched
    NavBadge(state, 0)
    if (state.showWelcome.value) Welcome(state, Modifier.align(androidx.compose.ui.Alignment.Center))
    if (state.showMic.value) MicSheet(state, Modifier.align(androidx.compose.ui.Alignment.Center))
    CountInBadge(state, Modifier.align(androidx.compose.ui.Alignment.Center))
    if (state.showKeySheet.value) KeySheet(state, Modifier.align(androidx.compose.ui.Alignment.Center))
    if (state.exporter.showSheet.value && !state.exporter.active.value) ExportSheet(state, Modifier.align(androidx.compose.ui.Alignment.Center))
    if (state.exporter.showResample.value && !state.exporter.active.value) ResampleSheet(state, Modifier.align(androidx.compose.ui.Alignment.Center))
    if (state.stems.sheet.intValue >= 0) StemsSheet(state, Modifier.align(androidx.compose.ui.Alignment.Center))
    if (state.showDiagnostics.value) DiagnosticsPanel(state, Modifier.align(androidx.compose.ui.Alignment.TopEnd).padding(10.dp))
    if (state.showSettings.value) SettingsSheet(state, Modifier.padding(10.dp))
    ControllerHud(state)   // hold SELECT: map of the physical controls
    }
}

/** Vertical output meter, drawn in the draw phase so 120 Hz updates never recompose. */
@Composable
fun LevelMeter(level: androidx.compose.runtime.FloatState, modifier: Modifier) {
    androidx.compose.foundation.Canvas(modifier) {
        val l = level.floatValue.coerceIn(0f, 1f)
        val w = size.width * 0.35f
        val x = (size.width - w) / 2f
        drawRoundRect(Tb.Raised, androidx.compose.ui.geometry.Offset(x, 0f), androidx.compose.ui.geometry.Size(w, size.height),
            androidx.compose.ui.geometry.CornerRadius(w / 2))
        val h = size.height * l
        drawRoundRect(if (l > 0.98f) Tb.Warn else Tb.Good, androidx.compose.ui.geometry.Offset(x, size.height - h),
            androidx.compose.ui.geometry.Size(w, h), androidx.compose.ui.geometry.CornerRadius(w / 2))
    }
}

/** One line of the library's list: a folder header, a hint, a built-in VOX kit, or a file. */
private sealed interface LibEntry { val key: String }
private class LibHeader(val text: String, override val key: String) : LibEntry
private class LibHint(val text: String) : LibEntry { override val key get() = "hint" }
private class LibVox(val kit: com.thorbox.app.sampler.VoxKit) : LibEntry { override val key get() = "vox:" + kit.id }
/** [withFolder]: the row isn't under its folder's header (starred, or RECENT order), so its second line names the folder. */
private class LibFile(val item: LibraryItem, val withFolder: Boolean) : LibEntry { override val key get() = item.uri.toString() }

/**
 * The sample library: the column left of the waveform on the SAMPLE page. ‹ › change how much room it
 * takes (hidden · a column · OPEN, wide enough for long names), remembered across launches. Names wrap
 * onto two lines and lose their middle (not their end) only when they still don't fit; the second line
 * says what the file is (its length, tempo and key once it's been loaded). Long-press a sound to star it.
 */
@Composable
internal fun LibraryPanel(state: AppState, modifier: Modifier, open: Boolean) {
    val root by state.library.root.collectAsState()
    val files by state.library.items.collectAsState()
    val scanning by state.library.scanning.collectAsState()
    val current by state.sample.collectAsState()
    val loading by state.loadingName.collectAsState()
    val stars by state.library.stars.collectAsState()
    val recent by state.library.recent.collectAsState()
    val meta by state.library.meta.collectAsState()
    val byRecent by state.library.byRecent.collectAsState()

    Column(modifier) {
        val tools = remember { androidx.compose.runtime.mutableStateOf(false) }
        val held = remember(state.samplerTrack.intValue, current, state.groove.patternIdx.intValue, tools.value) { androidx.compose.runtime.mutableIntStateOf(-1) }
        val live = state.live
        val bars = remember { androidx.compose.runtime.mutableIntStateOf(4) }
        val key = Modifier.fillMaxWidth().padding(horizontal = 5.dp).height(44.dp)
        val pinnedOnly = remember(root) { androidx.compose.runtime.mutableStateOf(false) }
        val pins = remember(stars, files) { files.count { it.uri.toString() in stars } }
        val filtered = pinnedOnly.value && pins > 0
        val sortKey: @Composable (Modifier) -> Unit = { m ->
            HwButton(if (byRecent) "RECENT" else "A-Z", m, active = byRecent, minHeight = 44.dp, fontSize = 12, hPad = 2.dp) {
                state.library.setByRecent(!byRecent)
            }
        }
        val starKey: @Composable (Modifier) -> Unit = { m ->
            HwButton("★ $pins", m, active = filtered, minHeight = 44.dp, fontSize = 12, hPad = 2.dp, accent = Tb.Tempo) {
                pinnedOnly.value = !pinnedOnly.value
            }
        }
        // the header: TOOLS, and ‹ › for the library's width (open: the order and the star filter too, there's room)
        Row(Modifier.fillMaxWidth().height(44.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            HwButton(if (tools.value) "BACK" else "TOOLS", Modifier.weight(1f).fillMaxHeight(), active = tools.value,
                minHeight = 44.dp, fontSize = 11, hPad = 2.dp, accent = Tb.Good) { tools.value = !tools.value }
            if (open) {
                if (!tools.value && files.isNotEmpty()) sortKey(Modifier.weight(1f).fillMaxHeight())
                if (!tools.value && pins > 0) starKey(Modifier.weight(0.8f).fillMaxHeight())
                LibEdgeKey("‹ NARROW", "NARROW LIBRARY", Modifier.weight(1.2f).fillMaxHeight()) { state.library.setWidth(LibWidth.NORMAL) }
            } else {
                LibEdgeKey("‹", "HIDE LIBRARY", Modifier.width(44.dp).fillMaxHeight()) { state.library.setWidth(LibWidth.HIDDEN) }
                LibEdgeKey("›", "WIDEN LIBRARY", Modifier.width(44.dp).fillMaxHeight()) { state.library.setWidth(LibWidth.OPEN) }
            }
        }
        if (tools.value) {
            LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                item {
                    Text("LAST BARS", style = Tb.Label, modifier = Modifier.padding(6.dp))
                    for (pair in listOf(listOf(1, 2), listOf(4, 8))) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 5.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            for (n in pair) HwButton("$n", Modifier.weight(1f).height(44.dp), active = bars.intValue == n,
                                minHeight = 44.dp, fontSize = 12, hPad = 2.dp) { bars.intValue = n }
                        }
                    }
                }
                item {
                    HwButton(when {
                        live.saving.value -> "SAVING…"
                        live.jam.value -> "REC ${com.thorbox.app.clock(live.seconds.intValue.toDouble())}"
                        else -> "CATCH ${bars.intValue}"
                    },
                        key, enabled = !live.jam.value && !live.saving.value, accent = Tb.Good, minHeight = 44.dp, fontSize = 11, hPad = 2.dp) {
                        live.catchBars(bars.intValue)
                    }
                }
                if (live.set.value.isNotEmpty() && !live.jam.value) item {
                    HwButton("SHARE SET", key, minHeight = 44.dp, fontSize = 11, hPad = 2.dp) { live.shareSet() }
                }
                if (live.last.value != null) item {
                    HwButton("+ CHOP LAST", key, minHeight = 44.dp, fontSize = 11, hPad = 2.dp,
                        enabled = !live.saving.value && loading == null) { live.chopLast() }
                }
                item {
                    val t = state.samplerTrack.intValue
                    val selected = state.sampler.selected.intValue
                    val lock = held.intValue
                    HwButton(if (lock < 0) "LOCK PAD ${selected + 1}" else "UNLOCK ${lock + 1}", key,
                        active = lock >= 0, minHeight = 44.dp, fontSize = 11, hPad = 3.dp) {
                        held.intValue = if (lock < 0) selected else -1
                    }
                    HwButton("FLIP CHOPS", key, enabled = loading == null && state.sampler.regions.value.size >= 2, minHeight = 44.dp, fontSize = 11, hPad = 3.dp, accent = Tb.Tempo) {
                        if (state.trackKind(t) != com.thorbox.model.TrackKind.SAMPLER) return@HwButton
                        val count = state.sampler.regions.value.size.coerceAtMost(16)
                        val clip = state.groove.clips.value[t]
                        val flipped = flipChops(clip, count, lock)
                        if (flipped == clip) Info.toast("FLIP", "Sequence chops first and leave two pads unlocked.")
                        else {
                            state.groove.replaceClip(t, flipped, saveUndo = true)
                            Info.toast("FLIP", "Same rhythm, new chops. Undo with SELECT + B.")
                        }
                    }
                }
            }
            return@Column
        }
        // where sounds come from: the mic, your folder, a bounce of the mix (one row when the library is open)
        if (open) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                HwButton("MIC", Modifier.weight(1f), minHeight = 44.dp, fontSize = 12, hPad = 1.dp, accent = Tb.Warn) { state.openMic() }
                HwButton("FOLDER", Modifier.weight(1.3f), minHeight = 44.dp, fontSize = 12, hPad = 1.dp) { state.requestFolder() }
                HwButton("RESAMPLE", Modifier.weight(1.6f), minHeight = 44.dp, fontSize = 12, hPad = 1.dp, accent = Tb.Good) {
                    state.exporter.showResample.value = true
                }
            }
        } else {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                HwButton("MIC", Modifier.weight(1f), minHeight = 44.dp, fontSize = 12, hPad = 1.dp, accent = Tb.Warn) { state.openMic() }
                HwButton("FOLDER", Modifier.weight(1.4f), minHeight = 44.dp, fontSize = 12, hPad = 1.dp) { state.requestFolder() }
            }
            HwButton("RESAMPLE", Modifier.fillMaxWidth().padding(horizontal = 8.dp), minHeight = if (LocalShortSplit.current) 44.dp else 34.dp, fontSize = 12, accent = Tb.Good) {
                state.exporter.showResample.value = true
            }
            // the column: the order and the star filter on a row of their own
            if (files.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                sortKey(Modifier.weight(1.3f).height(44.dp))
                if (pins > 0) starKey(Modifier.weight(1f).height(44.dp))
            }
        }
        val rootName = remember(root) {
            root?.let { r -> runCatching { android.provider.DocumentsContract.getTreeDocumentId(r) }.getOrNull() }
                ?.substringAfterLast(':')?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "Samples"
        }
        val entries = remember(files, stars, recent, byRecent, filtered, root, scanning, rootName) {
            val out = ArrayList<LibEntry>()
            // BUILT-IN: the VOX kits (vocal lines, already chopped onto the pads)
            if (!filtered) {
                out += LibHeader("BUILT-IN", "h:vox")
                com.thorbox.app.sampler.VoxKits.all.forEach { out += LibVox(it) }
            }
            val ordered = LibraryText.order(files, { it.uri.toString() }, stars, recent, byRecent, filtered)
            val starred = if (filtered) ordered.size else ordered.count { it.uri.toString() in stars }
            if (starred > 0) {
                out += LibHeader("★ STARRED", "h:star")
                ordered.take(starred).forEach { out += LibFile(it, withFolder = true) }
            }
            val rest = ordered.drop(starred)
            if (byRecent) {
                if (rest.isNotEmpty()) out += LibHeader("$rootName · LAST LOADED FIRST", "h:recent")
                rest.forEach { out += LibFile(it, withFolder = true) }
            } else {
                var last: String? = null
                for (f in rest) {
                    if (f.folder != last) {
                        out += LibHeader(if (f.folder.isEmpty()) rootName else rootName + " › " + LibraryText.breadcrumb(f.folder), "d:" + f.folder)
                        last = f.folder
                    }
                    out += LibFile(f, withFolder = false)
                }
            }
            when {
                // The big CHOOSE FOLDER / RECORD lives in the empty sample area; here, just say what will appear.
                root == null && files.isEmpty() -> out += LibHint("Pick a FOLDER to browse your samples. Long-press one to star it.")
                scanning && files.isEmpty() -> out += LibHint("Scanning…")
                files.isEmpty() -> out += LibHint("No audio files in that folder (WAV, AIFF, MP3, FLAC, OGG, M4A)")
            }
            out
        }
        val src = state.sampler.sourceUri
        fun onPads(item: LibraryItem) = current?.name == item.name && (src == null || src == item.uri || src.scheme != "content")
        val listState = androidx.compose.runtime.key(root, filtered, byRecent) { androidx.compose.foundation.lazy.rememberLazyListState() }
        // opening the library (or changing its order): the sound on the pads comes into view
        androidx.compose.runtime.LaunchedEffect(open, root, filtered, byRecent) {
            val i = entries.indexOfFirst { it is LibFile && onPads(it.item) }
            if (i > 1) listState.scrollToItem(i - 1)
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f), state = listState,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 4.dp, end = 4.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            items(entries, key = { it.key }) { e ->
                when (e) {
                    is LibHeader -> NameText(e.text, androidx.compose.ui.text.TextStyle(color = com.thorbox.app.ui.dots.Dot.Mid,
                        fontFamily = com.thorbox.app.ui.dots.Dot.Face, fontWeight = FontWeight.Black, fontSize = 12.sp, letterSpacing = 1.sp),
                        maxLines = 2, modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 6.dp, top = 10.dp, bottom = 2.dp))
                    is LibHint -> Text(e.text, color = Tb.Muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp))
                    is LibVox -> LibRow(e.kit.title, e.kit.blurb, onPads = current?.name == e.kit.title, busy = loading == e.kit.title,
                        open = open, navLabel = e.kit.title, prose = true) { Info.show(e.kit.title); state.loadVox(e.kit) }
                    is LibFile -> {
                        val item = e.item
                        val k = item.uri.toString()
                        val star = k in stars
                        val what = meta[k] ?: LibraryText.fileLine(item.name, item.sizeBytes)
                        val sub = if (e.withFolder && item.folder.isNotEmpty()) LibraryText.breadcrumb(item.folder) + " · " + what else what
                        val toggleStar = {
                            if (star && pins == 1) pinnedOnly.value = false
                            state.library.star(item.uri)
                            Info.toast(if (star) "UNSTARRED" else "★ STARRED", LibraryText.displayName(item.name))
                        }
                        LibRow((if (star) "★ " else "") + LibraryText.displayName(item.name), sub, onPads = onPads(item), busy = loading == item.name,
                            open = open, navLabel = LibraryText.displayName(item.name), onLongClick = toggleStar,
                            star = if (open) star else null, onStar = toggleStar,
                            // this row is loading: a thin progress line under it
                            job = state.loadJob.value?.takeIf { it.name == item.name }, state = state,
                        ) { state.load(item) }       // one tap: load + analyse onto the pads
                    }
                }
            }
        }
    }
}

/** A library key that says what it does in NAV and the info line ("WIDEN LIBRARY"), whatever glyph it shows. */
@Composable
internal fun LibEdgeKey(text: String, label: String, modifier: Modifier, onClick: () -> Unit) {
    androidx.compose.foundation.layout.Box(
        modifier.heightIn(min = 44.dp).widthIn(min = 44.dp)
            .dotKeyFace()
            .navClickable(label = label) { Info.show(label); onClick() }
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        FitText(text, com.thorbox.app.ui.dots.Dot.name(com.thorbox.app.ui.dots.keyInk(false, false, false), 16.sp), minSize = 12f)
    }
}

/**
 * One row of the library: the name (up to two lines) over a muted line saying what it is. The sound on the
 * pads is lit (a selected key's dot field), one that's loading glows; tap loads, long-press is [onLongClick].
 */
@Composable
private fun LibRow(title: String, sub: String?, onPads: Boolean, busy: Boolean, open: Boolean, navLabel: String,
                   onLongClick: (() -> Unit)? = null, star: Boolean? = null, onStar: (() -> Unit)? = null,
                   job: com.thorbox.app.LoadJob? = null, state: AppState? = null, prose: Boolean = false, onClick: () -> Unit) {
    val dots = com.thorbox.app.ui.dots.Dot
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Column(
            Modifier.weight(1f).heightIn(min = 48.dp)
                .then(if (onPads || busy) Modifier.dotKeyFace(selected = onPads && !busy, live = busy,
                    hue = com.thorbox.app.ui.dots.Hue.AURORA, soft = true) else Modifier)
                .navClickable(label = navLabel, onLongClick = onLongClick, onClick = onClick)
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            NameText(title, dots.name(com.thorbox.app.ui.dots.keyInk(onPads, busy, false), if (open) 16.sp else 14.sp), maxLines = 2)
            if (onPads || !sub.isNullOrEmpty()) {
                val line = when {
                    busy -> "LOADING…"
                    onPads -> if (sub.isNullOrEmpty()) "ON THE PADS" else "ON THE PADS · $sub"
                    else -> sub.orEmpty()
                }
                val under = androidx.compose.ui.text.TextStyle(color = if (onPads || busy) com.thorbox.app.ui.dots.Hue.AURORA.at(0.8f) else dots.Mid,
                    fontFamily = dots.Face, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                // a sentence reads to its end or stops there; only a file's line loses its middle
                if (prose) Text(line, style = under, maxLines = if (open) 2 else 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                else NameText(line, under, maxLines = if (open) 1 else 2, modifier = Modifier.padding(top = 2.dp))
            }
            if (job != null && state != null) LoadLine(state, job, Modifier.fillMaxWidth().padding(top = 3.dp).height(3.dp))
        }
        // OPEN: the star as a key of its own (in the column, long-press the row)
        if (star != null && onStar != null) HwButton(if (star) "★" else "☆", Modifier.width(44.dp).height(44.dp), hPad = 1.dp,
            active = star, fontSize = 14, accent = Tb.Tempo, onClick = onStar)
    }
}

/**
 * [text] in at most [maxLines] lines, wrapping between a sample name's parts (_ - . /). If it still doesn't fit,
 * its middle goes ("Kick_Ha…Tail_01"), never its end: packs number their files there.
 */
@Composable
internal fun NameText(text: String, style: androidx.compose.ui.text.TextStyle, maxLines: Int, modifier: Modifier = Modifier) {
    val tm = androidx.compose.ui.text.rememberTextMeasurer(cacheSize = 16)
    androidx.compose.foundation.layout.BoxWithConstraints(modifier) {
        val w = constraints.maxWidth
        val shown = remember(text, style, maxLines, w) {
            val full = LibraryText.breakable(text)
            if (w <= 0 || w == androidx.compose.ui.unit.Constraints.Infinity) full else {
                fun fits(s: String) = !tm.measure(s, style, maxLines = maxLines,
                    constraints = androidx.compose.ui.unit.Constraints(maxWidth = w)).hasVisualOverflow
                if (fits(full)) full else {
                    var lo = 1; var hi = text.length - 1          // the longest cut that fits
                    while (lo < hi) {
                        val mid = (lo + hi + 1) / 2
                        if (fits(LibraryText.breakable(LibraryText.middleEllipsis(text, mid)))) lo = mid else hi = mid - 1
                    }
                    LibraryText.breakable(LibraryText.middleEllipsis(text, lo))
                }
            }
        }
        Text(shown, style = style, maxLines = maxLines, overflow = TextOverflow.Clip)
    }
}

internal fun metaLine(s: LoadedSample) = String.format(
    Locale.US, "%.2f s · %.1f kHz · %s", s.seconds, s.sampleRate / 1000f, if (s.channels == 2) "stereo" else "mono")



/** During a count-in: the beats left, big, so you know when bar 1 lands. */
@Composable
private fun CountInBadge(state: AppState, modifier: Modifier) {
    val beats by remember(state) { androidx.compose.runtime.derivedStateOf {
        state.telemetry.frame.longValue
        val pre = state.groove.transport[20]
        if (pre > 0.0) kotlin.math.ceil(pre / com.thorbox.model.PPQN).toInt() else 0
    } }
    if (beats <= 0) return
    androidx.compose.foundation.layout.Column(modifier.background(Tb.Void.copy(alpha = 0.7f), androidx.compose.foundation.shape.RoundedCornerShape(20.dp))
        .padding(horizontal = 36.dp, vertical = 14.dp), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
        Text("COUNT-IN", color = Tb.Warn, fontWeight = androidx.compose.ui.text.font.FontWeight.Black, fontSize = 14.sp, letterSpacing = 2.sp)
        Text("$beats", color = Tb.Text, fontFamily = Tb.Mono, fontWeight = androidx.compose.ui.text.font.FontWeight.Black, fontSize = 72.sp)
    }
}
