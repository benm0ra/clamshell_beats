// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import androidx.compose.ui.draw.drawBehind
import com.thorbox.app.ui.dots.dottedOutline
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.thorbox.app.AppState
import com.thorbox.app.TopView
import com.thorbox.app.input.navClickable
import com.thorbox.app.input.navModal
import com.thorbox.app.input.navTarget
import androidx.compose.ui.focus.focusRequester
import com.thorbox.model.Deck
import com.thorbox.model.TrackKind
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue

/*
 * Design tokens: the one place sizes, corners, type and section colours come from, so every
 * screen reads as panels of the same instrument. New UI should use these instead of literals.
 */

/**
 * True when the top screen's content area is wide (the Thor's 6" panel); false in the narrow
 * single-screen fallback. Headers drop their name tag and other extras when it's false.
 */
val LocalWide = androidx.compose.runtime.compositionLocalOf { true }
val WIDE = 520.dp

/**
 * A text field the NAV cursor can reach: A focuses it, which brings up the on-screen keyboard
 * (the keyboard itself is driven with the D-pad like any Android keyboard).
 */
fun Modifier.navTextField(label: String): Modifier = composed {
    val fr = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
    focusRequester(fr).navTarget(label, action = { runCatching { fr.requestFocus() } })
}

/** Spacing steps. */
object Space { val xs = 4.dp; val s = 6.dp; val m = 8.dp; val l = 12.dp; val xl = 16.dp }

/** Corner radii by role. */
object Radius {
    // PHOSPHOR is tighter: the dots carry the softness, the frames stay crisp
    val control get() = if (Tb.palette.phosphor) 5.dp else 6.dp      // buttons, value chips, tabs
    val pad get() = if (Tb.palette.phosphor) 7.dp else 10.dp         // pads, keys, FX tiles
    val panel get() = if (Tb.palette.phosphor) 10.dp else 14.dp      // bezels, glass panels, strips
    val sheet get() = if (Tb.palette.phosphor) 12.dp else 18.dp      // sheets and dialogs
}

/** Control heights by role. */
object Heights {
    val touch = 44.dp       // anything a thumb hits on its own
    val header = 40.dp      // a screen's header row
    val compact = 36.dp     // dense strips (16 LEVELS, groove)
    val rail = 28.dp        // the top screen's view rail
}

/** Type roles. Labels are bold caps with tracking; values are mono. */
/**
 * Type roles. PHOSPHOR has three sizes and fixed faces:
 *   live numbers (meters, BPM, position): the 5 × 7 dot font, drawn in dots
 *   values and labels: JetBrains Mono (values medium 13 / 16 sp, labels caps 11 sp, mid grey)
 *   names, titles and sentences: Inter (titles semibold 16 sp, body 12 sp)
 */
object Type {
    private val ph get() = Tb.palette.phosphor
    private val P get() = com.thorbox.app.ui.phosphor.Ph
    val label get() = if (ph) TextStyle(color = P.TextMid, fontFamily = P.Mono, fontWeight = FontWeight.Black, fontSize = 12.sp, letterSpacing = 1.sp) else Tb.Label
    val title get() = if (ph) TextStyle(color = P.TextHigh, fontFamily = P.Inter, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, letterSpacing = 0.2.sp) else TextStyle(color = Tb.Text, fontFamily = Tb.Display, fontWeight = if (Tb.palette.monoUi) FontWeight.Black else FontWeight.Normal,
        fontSize = 16.sp, letterSpacing = 1.sp, lineHeight = 1.15.em, lineHeightStyle = Tb.DisplayLines,
        // the hard block under a header; on paper (light themes) dark-on-dark doubles up, so it's left off there
        shadow = if (Tb.palette.light) null else androidx.compose.ui.graphics.Shadow(Tb.BlockShadow, androidx.compose.ui.geometry.Offset(2.5f, 2.5f), 0f))
    val body get() = if (ph) TextStyle(color = P.TextMid, fontFamily = P.Inter, fontSize = 12.sp, lineHeight = 16.sp) else TextStyle(color = Tb.Text, fontSize = 12.sp)
    val value get() = TextStyle(color = Tb.Text, fontFamily = Tb.Mono, fontWeight = if (ph) FontWeight.Medium else FontWeight.Black, fontSize = 13.sp)
    val valueLg get() = TextStyle(color = Tb.Text, fontFamily = Tb.Mono, fontWeight = if (ph) FontWeight.Medium else FontWeight.Black, fontSize = if (ph) 16.sp else 15.sp)
    val readout get() = Tb.Readout
}

/** The instrument's sections. Each has one colour, used by the rail, the deck tabs, the mixer and headers. */
enum class Section(val title: String) { SAMPLE("SAMPLE"), SYNTH("SYNTH"), DRUMS("DRUMS"), STEPS("STEPS"), MIXER("MIXER"), FX("FX"), VISUAL("VISUAL") }

/** The section's colour in the current theme (chosen per theme to stay apart from each other and from the key accent). */
val Section.color: Color get() = Tb.palette.sections.getOrNull(ordinal) ?: Tb.Pads[ordinal % Tb.Pads.size]

val TopView.section: Section get() = when (this) {
    TopView.SAMPLER -> Section.SAMPLE; TopView.SYNTH -> Section.SYNTH; TopView.DRUM -> Section.DRUMS
    TopView.SEQ, TopView.SONG -> Section.STEPS; TopView.MIX, TopView.DUCK -> Section.MIXER; TopView.VIZ -> Section.VISUAL
}
val Deck.section: Section get() = when (this) {
    Deck.PADS -> Section.SAMPLE; Deck.KEYS, Deck.STRUM -> Section.SYNTH; Deck.DRUMS -> Section.DRUMS
    Deck.STEP -> Section.STEPS; Deck.FX -> Section.FX
}
val TrackKind.section: Section? get() = when (this) {
    TrackKind.SAMPLER -> Section.SAMPLE; TrackKind.SYNTH -> Section.SYNTH; TrackKind.DRUMS -> Section.DRUMS; TrackKind.EMPTY -> null
}

/**
 * The instrument's "screen": a dark inset with a hard edge, like the display window in a hardware
 * panel. Waveforms, grids, the synth's scope and the drummer all sit in one.
 */
fun Modifier.bezel(corner: Dp = Radius.panel): Modifier =
    if (Tb.palette.phosphor) clip(RoundedCornerShape(corner)).background(com.thorbox.app.ui.phosphor.Ph.Void).border(1.dp, com.thorbox.app.ui.phosphor.Ph.Hairline, RoundedCornerShape(corner))
    else graffFrame(corner, block = 4.dp).clip(RoundedCornerShape(corner)).background(Tb.Void.copy(alpha = 0.82f))

/**
 * NIGHT LINE '79 chrome (docs/ART_STYLE.md): a hard [block] down-right behind the element, a keyline round
 * it, and, when [active], a white shine tick in its top-left corner. Put it BEFORE the element's clip, so
 * the block can sit outside the bounds. [pressed] drops the element onto its block.
 */
fun Modifier.graffFrame(corner: Dp, active: Boolean = false, pressed: Boolean = false, block: Dp = 3.dp, line: Dp = 1.5.dp): Modifier =
    this.drawWithContent {
        if (Tb.palette.phosphor) {
            // PHOSPHOR: no block, no shine: a hairline round the element, that's all
            drawContent()
            val hl = 1.dp.toPx()
            drawRoundRect(com.thorbox.app.ui.phosphor.Ph.Hairline, androidx.compose.ui.geometry.Offset(hl / 2f, hl / 2f),
                androidx.compose.ui.geometry.Size(size.width - hl, size.height - hl), androidx.compose.ui.geometry.CornerRadius((corner.toPx() - hl / 2f).coerceAtLeast(0f)),
                style = androidx.compose.ui.graphics.drawscope.Stroke(hl))
            return@drawWithContent
        }
        val r = androidx.compose.ui.geometry.CornerRadius(corner.toPx())
        val b = block.toPx(); val lw = line.toPx()
        if (!pressed && b > 0f) drawRoundRect(Tb.BlockShadow, androidx.compose.ui.geometry.Offset(b, b), size, r)
        val d = if (pressed) b * 0.8f else 0f
        translate(d, d) {
            this@drawWithContent.drawContent()
            drawRoundRect(Tb.Keyline, androidx.compose.ui.geometry.Offset(lw / 2f, lw / 2f),
                androidx.compose.ui.geometry.Size(size.width - lw, size.height - lw),
                androidx.compose.ui.geometry.CornerRadius((corner.toPx() - lw / 2f).coerceAtLeast(0f)),
                style = androidx.compose.ui.graphics.drawscope.Stroke(lw))
            if (active && size.minDimension > 20.dp.toPx()) {
                val x = 7.dp.toPx(); val y = 9.dp.toPx(); val l = 6.dp.toPx()
                drawLine(Color.White.copy(alpha = 0.9f), androidx.compose.ui.geometry.Offset(x, y),
                    androidx.compose.ui.geometry.Offset(x + l * 0.77f, y - l * 0.64f), 2.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
            }
        }
    }

/** A sheet / dialog panel: same backing, corner and edge everywhere, and B closes it ([onClose]). */
fun Modifier.sheet(corner: Dp = Radius.sheet, onClose: (() -> Unit)?): Modifier =
    if (Tb.palette.phosphor) navModal(onClose).clip(RoundedCornerShape(corner)).background(com.thorbox.app.ui.phosphor.Ph.S1)
        // one look: a sheet is a dot card, black inside a dotted outline
        .drawBehind { sheetEdge(corner) }
    else navModal(onClose).clip(RoundedCornerShape(corner))
        .background(Tb.Bg.copy(alpha = 0.97f))
        .border(1.dp, Tb.Line, RoundedCornerShape(corner))

/**
 * A screen's name tag, first thing in its header row: a bar in the section colour and the name,
 * plus a REC light while recording, so every screen says where you are the same way.
 */
@Composable
fun SectionTag(state: AppState, section: Section, modifier: Modifier = Modifier) {
    Row(modifier.padding(end = Space.xs), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s)) {
        // one look: the section's identity dots, in its instrument's colour
        if (Tb.palette.phosphor) com.thorbox.app.ui.dots.IdDots(section.hue, true)
        else Box(Modifier.width(4.dp).height(18.dp).clip(RoundedCornerShape(2.dp)).background(section.color))
        // two or more tracks of this instrument: the title names the one shown (SAMPLER 2 · 2/3 ▸); tap it for the next
        val kind = when (section) {
            Section.SAMPLE -> com.thorbox.model.TrackKind.SAMPLER; Section.SYNTH -> com.thorbox.model.TrackKind.SYNTH
            Section.DRUMS -> com.thorbox.model.TrackKind.DRUMS; else -> null
        }
        val of = kind?.let { state.tracksOf(it) } ?: emptyList()
        if (of.size >= 2 && LocalTrackBar.current) {
            // the track bar beside it picks the track: the title only names it
            Text((state.tracks.value.getOrNull(state.currentTrackOf(kind!!))?.name ?: section.title).uppercase(), style = Type.title, maxLines = 1)
        } else if (of.size >= 2) {
            val cur = state.currentTrackOf(kind!!)
            val name = state.tracks.value.getOrNull(cur)?.name ?: section.title
            Row(Modifier.navClickable(label = "NEXT ${section.title} TRACK") { state.nextTrackOf(kind) },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                Text(name.uppercase(), style = Type.title, maxLines = 1)
                Text("${of.indexOf(cur) + 1}/${of.size} ▸", style = Type.label.copy(color = Tb.Muted), maxLines = 1)
            }
        } else Text(section.title, style = Type.title, maxLines = 1)
        if (state.groove.recording.value) Box(Modifier.size(8.dp).clip(CircleShape).background(Tb.Warn))
    }
}

/**
 * The compact form of SectionTag's track switch, for layouts without the title (the Thor's top screen):
 * nothing with one track of this instrument; with two or more, the shown track's name and "2/3 ▸", tap for the next.
 */
@Composable
fun TrackCycle(state: AppState, section: Section, modifier: Modifier = Modifier) {
    val kind = when (section) {
        Section.SAMPLE -> com.thorbox.model.TrackKind.SAMPLER; Section.SYNTH -> com.thorbox.model.TrackKind.SYNTH
        Section.DRUMS -> com.thorbox.model.TrackKind.DRUMS; else -> return
    }
    val of = state.tracksOf(kind)
    if (of.size < 2 || LocalTrackBar.current) return           // the track bar shows it, and picks it
    val cur = state.currentTrackOf(kind)
    val name = state.tracks.value.getOrNull(cur)?.name ?: section.title
    Row(modifier.navClickable(label = "NEXT ${section.title} TRACK") { state.nextTrackOf(kind) }.padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(name.uppercase(), style = Type.label, maxLines = 1, modifier = Modifier.widthIn(max = 110.dp))
        Text("${of.indexOf(cur) + 1}/${of.size} ▸", style = Type.label.copy(color = Tb.Muted), maxLines = 1, softWrap = false)
    }
}

/**
 * One line of text that shrinks (down to [minSize]) instead of being cut off when its box is too
 * narrow, so "DRUMS" never turns into "DRU". It measures once per size change, not per frame.
 */
@Composable
fun FitText(text: String, style: TextStyle, modifier: Modifier = Modifier, minSize: Float = 8f, short: String? = null) {
    // Measures the text against the width it's given and picks the biggest size that fits, in one pass
    // (the old shrink-a-point-per-frame loop could leave a label hidden in the display face).
    val tm = androidx.compose.ui.text.rememberTextMeasurer(cacheSize = 4)
    androidx.compose.foundation.layout.BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val maxW = constraints.maxWidth
        val (shown, fitted) = remember(text, short, style, maxW) {
            var s = style.fontSize.value
            fun wide(st: TextStyle) = tm.measure(text, st, maxLines = 1, softWrap = false).size.width > maxW
            if (maxW in 1 until androidx.compose.ui.unit.Constraints.Infinity) {
                while (s > minSize && wide(style.copy(fontSize = s.sp))) s = (s - 0.5f).coerceAtLeast(minSize)
                // at its smallest and still too wide: the space between the letters goes before a letter is cut
                if (wide(style.copy(fontSize = s.sp))) {
                    val tight = style.copy(fontSize = s.sp, letterSpacing = 0.sp)
                    // still too wide: the [short] wording, whole, rather than half of the long one
                    return@remember (if (short != null && wide(tight)) short else text) to tight
                }
            }
            text to style.copy(fontSize = s.sp)
        }
        Text(shown, style = fitted, maxLines = 1, softWrap = false)
    }
}


private fun androidx.compose.ui.graphics.drawscope.DrawScope.sheetEdge(corner: Dp) =
    dottedOutline(com.thorbox.app.ui.dots.CardLine, corner, dot = 1.5.dp, pitch = 5.dp)

/** A section's colour family in one look (the identity dots on its tag). */
val Section.hue: com.thorbox.app.ui.dots.Hue get() = when (this) {
    Section.SAMPLE -> com.thorbox.app.ui.dots.Hue.AURORA; Section.SYNTH -> com.thorbox.app.ui.dots.Hue.ICE
    Section.DRUMS -> com.thorbox.app.ui.dots.Hue.FIRE; else -> com.thorbox.app.ui.dots.Hue.NEON
}
