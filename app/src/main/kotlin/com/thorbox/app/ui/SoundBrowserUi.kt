// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.AppState
import com.thorbox.app.input.navClickable
import com.thorbox.app.ui.dots.Dot
import com.thorbox.app.ui.dots.Hue
import com.thorbox.app.ui.dots.dotKeyFace
import com.thorbox.app.ui.dots.keyInk
import com.thorbox.model.Shelf
import com.thorbox.model.SoundShelf
import com.thorbox.model.SynthPreset

/**
 * SOUNDS: the SYNTH page's sound browser. A rail of shelves (ALL, FAVS, RECENT, every sound family the
 * presets have, YOURS), a grid of sounds (name, then the engine and what you'd hear: "FM · BRIGHT"),
 * a search and a letter key. A on a sound tries it (it plays a short phrase when the transport is
 * stopped), A again or KEEP keeps it, B or BACK goes back to the sound you had. Hold A to star a sound.
 *
 * Three layouts by room: a side rail (the Thor's top screen, a phone's SHAPE page), a rail across the top
 * (narrow), and one row of shelves plus the grid when the page has very little height (a split screen).
 */
@Composable
fun SoundBrowserSheet(state: AppState, modifier: Modifier = Modifier) {
    val sb = state.sounds
    val user by state.presets.userSynth.collectAsState()
    val all = remember(user) { state.presets.allSynth() }
    val patch by state.patch.collectAsState()
    val favs = sb.favorites.value
    val recent = sb.recent.value
    val shelves = remember(all) { SoundShelf.shelves(all) }
    val shelf = sb.shelf.value.takeIf { it in shelves } ?: Shelf.All
    val query = sb.query.value
    val initial = sb.initial.value
    val shelfList = remember(all, shelf, favs, recent) { SoundShelf.onShelf(all, shelf, favs, recent) }
    val searched = remember(shelfList, query) { SoundShelf.list(shelfList, Shelf.All, favs, recent, query) }
    val shown = remember(searched, initial) { if (initial == null) searched else searched.filter { SoundShelf.initialOf(it.name) == initial } }
    val tags = remember(all) { all.associate { it.name to SoundShelf.tags(it.patch) } }
    val counts = remember(all, favs, recent) { shelves.associateWith { SoundShelf.onShelf(all, it, favs, recent).size } }
    val tried = sb.trying.value
    // STAR and DELETE act on the sound you're trying, else the one that's loaded
    val focus = all.firstOrNull { it.name == (tried ?: patch.name) }
    var confirmDelete by remember { mutableStateOf(false) }
    LaunchedEffect(focus?.name) { confirmDelete = false }
    val hue = Section.SYNTH.hue

    val pickShelf: (Shelf) -> Unit = { sb.pickShelf(it) }
    val letterKey: @Composable (Modifier) -> Unit = { m ->
        LetterKey(initial, m, onStep = { sb.initial.value = SoundShelf.stepInitial(searched.map { it.name }, initial) },
            onClear = { sb.initial.value = null })
    }
    val starKey: @Composable (Modifier) -> Unit = { m ->
        val fav = focus?.name?.let { it in favs } == true
        HwButton(if (fav) "UNSTAR" else "STAR", m, enabled = focus != null, minHeight = 44.dp, fontSize = 12, hPad = 10.dp) {
            focus?.let { sb.toggleFavorite(it.name) }
        }
    }
    val backKey: @Composable (Modifier) -> Unit = { m ->
        HwButton("BACK", m, minHeight = 44.dp, fontSize = 12, hPad = 10.dp) { sb.cancel() }
    }
    val keepKey: @Composable (Modifier) -> Unit = { m ->
        HwButton("KEEP", m, active = true, accent = Tb.Good, minHeight = 44.dp, fontSize = 12, hPad = 12.dp) { sb.keep() }
    }
    val grid: @Composable (Modifier) -> Unit = { m ->
        SoundGrid(shown, tags, patch.name, tried, favs, hue, empty = emptyText(shelf, query, initial), modifier = m,
            stateKey = shelf.id + "|" + query + "|" + initial,
            onTry = { sb.tryOn(it) }, onStar = { sb.toggleFavorite(it.name) })
    }
    val header: @Composable (Modifier) -> Unit = { m ->
        Row(m.height(44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Column(Modifier.weight(1f)) {
                Text("SOUNDS", style = Dot.name(Dot.White, 16.sp), maxLines = 1, softWrap = false)
                FitText(if (tried != null) "A AGAIN: KEEP" else "${shown.size} OF ${all.size}", Dot.label(Dot.Low), minSize = 12f)
            }
            FindField(query, Modifier.widthIn(min = 120.dp).weight(1.4f).height(44.dp)) { sb.query.value = it; sb.initial.value = null }
            letterKey(Modifier.width(64.dp).height(44.dp))
        }
    }
    val footer: @Composable (Modifier) -> Unit = { m ->
        Row(m.height(44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            starKey(Modifier.fillMaxHeight())
            val mine = focus?.takeIf { it.user }
            if (mine != null) HwButton(if (confirmDelete) "SURE?" else "DELETE", Modifier.fillMaxHeight(), active = confirmDelete, accent = Tb.Warn,
                minHeight = 44.dp, fontSize = 12, hPad = 10.dp) {
                if (confirmDelete) { sb.deleteUser(mine.name); confirmDelete = false } else confirmDelete = true
            }
            Box(Modifier.weight(1f))
            backKey(Modifier.fillMaxHeight())
            keepKey(Modifier.fillMaxHeight())
        }
    }

    Box(modifier.sheet(Radius.sheet) { sb.cancel() }.fillMaxSize().padding(8.dp)) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val tiny = maxHeight < 280.dp
            val wide = !tiny && maxWidth >= 600.dp
            val railW = if (maxWidth >= 760.dp) 156.dp else 132.dp
            when {
                // the Thor's top screen, a phone: shelves down the side
                wide -> Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LazyColumn(Modifier.width(railW).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        items(shelves, key = { it.id }) { s -> ShelfKey(s, counts[s] ?: 0, s == shelf, Modifier.fillMaxWidth(), fill = true) { pickShelf(s) } }
                    }
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        header(Modifier.fillMaxWidth())
                        grid(Modifier.fillMaxWidth().weight(1f))
                        footer(Modifier.fillMaxWidth())
                    }
                }
                // very little height (both screens squeezed onto one): one row of shelves and the keys, then the sounds
                tiny -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth().height(44.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        LazyRow(Modifier.weight(1f).fillMaxHeight(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            item { letterKey(Modifier.width(56.dp).fillMaxHeight()) }
                            items(shelves, key = { it.id }) { s -> ShelfKey(s, counts[s] ?: 0, s == shelf, Modifier.fillMaxHeight()) { pickShelf(s) } }
                        }
                        starKey(Modifier.fillMaxHeight())
                        backKey(Modifier.fillMaxHeight())
                        keepKey(Modifier.fillMaxHeight())
                    }
                    grid(Modifier.fillMaxWidth().weight(1f))
                }
                // narrow: shelves across the top
                else -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    header(Modifier.fillMaxWidth())
                    LazyRow(Modifier.fillMaxWidth().height(44.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        items(shelves, key = { it.id }) { s -> ShelfKey(s, counts[s] ?: 0, s == shelf, Modifier.fillMaxHeight()) { pickShelf(s) } }
                    }
                    grid(Modifier.fillMaxWidth().weight(1f))
                    footer(Modifier.fillMaxWidth())
                }
            }
        }
    }
}

private fun emptyText(shelf: Shelf, query: String, initial: Char?): String = when {
    query.isNotBlank() -> "NOTHING MATCHES \"${query.trim()}\""
    initial != null -> "NO SOUNDS ON $initial"
    shelf == Shelf.Favorites -> "NO STARS YET. HOLD A (OR PRESS AND HOLD) ON A SOUND TO STAR IT"
    shelf == Shelf.Recent -> "SOUNDS YOU KEEP SHOW UP HERE"
    shelf == Shelf.User -> "SAVE A SOUND AND IT SHOWS UP HERE"
    else -> "NO SOUNDS HERE"
}

/** One shelf in the rail: its name, a family's colour dots, and how many sounds it holds. */
@Composable
private fun ShelfKey(s: Shelf, count: Int, on: Boolean, modifier: Modifier, fill: Boolean = false, onClick: () -> Unit) {
    val ink = keyInk(on, false, false)
    Row(modifier.height(44.dp).dotKeyFace(selected = on).navClickable(label = "${s.label} · $count", onClick = onClick)
        .padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        when (s) {
            is Shelf.Family -> FamilyDots(synthCategoryColor(s.category))
            Shelf.Favorites -> StarDots(if (on) Dot.White else Dot.Mid, Modifier.size(10.dp))
            else -> Unit
        }
        Text(s.label, style = Dot.name(ink, 13.sp), maxLines = 1, softWrap = false)
        if (fill) Box(Modifier.weight(1f))
        Text("$count", style = Dot.label(if (on) Dot.Mid else Dot.Low), maxLines = 1, softWrap = false)
    }
}

/** The sounds. Columns fit the width (at least ~170 dp each), and each tile's tag line takes as many words as fit. */
@Composable
private fun SoundGrid(
    shown: List<SynthPreset>, tags: Map<String, List<String>>, loaded: String, tried: String?, favs: Set<String>, hue: Hue,
    empty: String, stateKey: String, modifier: Modifier, onTry: (SynthPreset) -> Unit, onStar: (SynthPreset) -> Unit,
) {
    val tm = rememberTextMeasurer(cacheSize = 2)
    val density = LocalDensity.current
    val labelStyle = Dot.label(Dot.Mid)
    // the width of one character of the tag line, measured once (Doto is near-monospaced)
    val charW: Dp = remember(density, labelStyle) {
        val probe = "ANALOG · RESONANT"
        with(density) { (tm.measure(probe, labelStyle, maxLines = 1, softWrap = false).size.width / probe.length.toFloat()).toDp() }
    }
    // start where the loaded sound is, so a long shelf opens on it
    val gridState = remember(stateKey) { LazyGridState(firstVisibleItemIndex = shown.indexOfFirst { it.name == loaded }.coerceAtLeast(0)) }
    BoxWithConstraints(modifier) {
        if (shown.isEmpty()) {
            Text(empty, style = Dot.label(Dot.Low), modifier = Modifier.align(Alignment.Center).padding(16.dp))
            return@BoxWithConstraints
        }
        val gap = 6.dp
        val cols = maxOf(1, ((maxWidth + gap) / (170.dp + gap)).toInt())
        val cellW = (maxWidth - gap * (cols - 1)) / cols
        val maxChars = maxOf(4, ((cellW - 40.dp) / charW).toInt())     // padding, the family dots, a little air
        LazyVerticalGrid(GridCells.Fixed(cols), Modifier.fillMaxSize(), state = gridState,
            horizontalArrangement = Arrangement.spacedBy(gap), verticalArrangement = Arrangement.spacedBy(gap)) {
            // keyed by position too: two presets may share a name (a factory bank and yours never do, but be safe)
            itemsIndexed(shown, key = { i, p -> "$i/${p.name}/${p.user}" }) { _, p ->
                SoundTile(p, SoundShelf.tagLine(tags[p.name] ?: emptyList(), maxChars), loaded = p.name == loaded, tried = p.name == tried,
                    fav = p.name in favs, hue = hue, onTry = { onTry(p) }, onStar = { onStar(p) })
            }
        }
    }
}

@Composable
private fun SoundTile(p: SynthPreset, line: String, loaded: Boolean, tried: Boolean, fav: Boolean, hue: Hue, onTry: () -> Unit, onStar: () -> Unit) {
    val ink = keyInk(loaded, tried, false)
    Column(Modifier.fillMaxWidth().height(66.dp)
        .dotKeyFace(selected = loaded, live = tried, hue = hue, soft = true)
        .navClickable(label = p.name + " · " + line + (if (p.user) " · yours" else "") + (if (fav) " · starred" else "") + " (hold A: star)",
            onLongClick = onStar, onClick = onTry)
        .padding(start = 10.dp, end = 8.dp, top = 7.dp, bottom = 6.dp), verticalArrangement = Arrangement.SpaceBetween) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Text(p.name, style = Dot.name(ink, 14.sp), maxLines = 2, modifier = Modifier.weight(1f))
            if (fav) StarDots(Dot.White, Modifier.padding(start = 4.dp, top = 2.dp).size(10.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FamilyDots(synthCategoryColor(p.category))
            Text(line, style = Dot.label(if (tried || loaded) Dot.White else Dot.Mid), maxLines = 1, softWrap = false)
        }
    }
}

/** A sound family's identity: three small dots in its colour. */
@Composable
private fun FamilyDots(c: Color) {
    Canvas(Modifier.width(14.dp).height(4.dp)) {
        val r = size.height / 2f
        for (i in 0 until 3) drawCircle(c.copy(alpha = 0.45f + 0.275f * i), r, Offset(r + i * (size.width - 2 * r) / 2f, r))
    }
}

/** A star in 5 × 5 dots (Doto has no star, and this stays on the grid). */
@Composable
internal fun StarDots(c: Color, modifier: Modifier) {
    Canvas(modifier) {
        val rows = arrayOf("..#..", "#####", ".###.", ".#.#.", "#...#")
        val step = size.minDimension / 5f
        for ((y, row) in rows.withIndex()) for ((x, ch) in row.withIndex()) if (ch == '#')
            drawCircle(c, step * 0.42f, Offset(step * (x + 0.5f), step * (y + 0.5f)))
    }
}

/** The letter key: A steps to the next letter that has sounds (past Z: all again); hold A clears it. */
@Composable
private fun LetterKey(initial: Char?, modifier: Modifier, onStep: () -> Unit, onClear: () -> Unit) {
    Box(modifier.dotKeyFace(selected = initial != null)
        .navClickable(label = if (initial == null) "LETTER: ALL (A: next letter)" else "LETTER $initial (A: next · hold: all)", onLongClick = onClear, onClick = onStep),
        contentAlignment = Alignment.Center) {
        Text(initial?.toString() ?: "A-Z", style = Dot.name(keyInk(initial != null, false, false), 14.sp), maxLines = 1, softWrap = false)
    }
}

/** FIND: type to narrow the shelf (names, families and tags: "FM", "BRIGHT", "PAD"). A opens the keyboard. */
@Composable
internal fun FindField(query: String, modifier: Modifier, onChange: (String) -> Unit) {
    Row(modifier.dotKeyFace(selected = query.isNotEmpty()).padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(
            value = query, onValueChange = { onChange(it.uppercase().take(16)) }, singleLine = true,
            textStyle = Dot.name(Dot.White, 14.sp), cursorBrush = SolidColor(Dot.White),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Search),
            modifier = Modifier.weight(1f).navTextField("FIND (A: keyboard)"),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) Text("FIND", style = Dot.name(Dot.Low, 14.sp), maxLines = 1, softWrap = false)
                    inner()
                }
            },
        )
        if (query.isNotEmpty()) Box(Modifier.size(40.dp).navClickable(label = "CLEAR FIND") { onChange("") }, contentAlignment = Alignment.Center) {
            Text("×", style = Dot.name(Dot.Mid, 16.sp))
        }
    }
}
