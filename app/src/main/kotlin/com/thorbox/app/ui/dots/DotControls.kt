// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui.dots

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.input.Nav
import com.thorbox.app.input.navAdjustable
import com.thorbox.app.input.navClickable
import com.thorbox.app.input.navTarget
import com.thorbox.app.ui.FitText
import com.thorbox.app.ui.Info
import kotlin.math.abs
import kotlin.math.roundToInt

/*
 * Three shared controls that keep a panel from being a row of equal boxes (DESIGN.md, "Values, tabs and actions"):
 * a VALUE has no outline (its number is the bright thing), a TAB has one only when it's the one showing, and an ACTION
 * is a dot key, as everywhere.
 */

/**
 * A value: its label in grey, the value in white, and a row of dots lit up to where it sits. No outline, so values and
 * buttons can't be mistaken for each other. Drag sideways or up to change it, double-tap to reset; with [step] (whole
 * steps: semitones, a group number) a tap on the left half is one less and on the right half one more. The gamepad grabs it
 * like any knob. [at] 0 … 1 is where the lit dots reach; [centred] lights them from the middle.
 */
@Composable
fun DotDial(label: String, value: String, modifier: Modifier = Modifier, at: Float? = null, centred: Boolean = false, enabled: Boolean = true,
            hue: Hue = LocalHue.current, ends: Boolean = false, info: String = label, step: ((Int) -> Unit)? = null, onDelta: ((Float) -> Unit)? = null,
            onReset: () -> Unit) {
    val doStep by rememberUpdatedState(step)
    val doDelta by rememberUpdatedState(onDelta)
    val reset by rememberUpdatedState(onReset)
    val acc = remember { floatArrayOf(0f) }
    fun turn(steps: Float) {
        acc[0] += steps
        while (acc[0] >= 1f) { acc[0] -= 1f; doStep?.invoke(1) }
        while (acc[0] <= -1f) { acc[0] += 1f; doStep?.invoke(-1) }
    }
    val input = if (!enabled) Modifier else Modifier
        .pointerInput(Unit) {
            val perStep = 12.dp.toPx(); val sweep = 160.dp.toPx()
            detectDragGestures(onDragStart = { acc[0] = 0f; Info.show(info) }) { change, drag ->
                change.consume()
                val d = drag.x - drag.y
                if (doStep != null) turn(d / perStep) else doDelta?.invoke(d / sweep)
            }
        }
        .pointerInput(Unit) {
            detectTapGestures(onDoubleTap = { reset() }, onTap = { o -> Info.show(info); doStep?.invoke(if (o.x < size.width / 2f) -1 else 1) })
        }
        .navAdjustable(label, onReset = { reset() }) { d -> if (doStep != null) turn(d / Nav.FINE) else doDelta?.invoke(d) }
    Column(
        modifier.heightIn(min = 44.dp).then(input).clearAndSetSemantics {
            contentDescription = label
            stateDescription = value
            if (enabled) customActions = listOf(
                CustomAccessibilityAction("More") { if (doStep != null) doStep?.invoke(1) else doDelta?.invoke(0.05f); true },
                CustomAccessibilityAction("Less") { if (doStep != null) doStep?.invoke(-1) else doDelta?.invoke(-0.05f); true },
                CustomAccessibilityAction("Reset") { reset(); true })
        }.padding(horizontal = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(1.dp, Alignment.CenterVertically),
    ) {
        val ink = if (enabled) Dot.White else Dot.Dim
        FitText(label, Dot.label(if (enabled) Dot.Mid else Dot.Dim), minSize = 12f)
        if (ends) Row(Modifier.widthIn(max = 128.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("−", style = Dot.name(Dot.Mid), maxLines = 1)
            FitText(value, Dot.name(ink), Modifier.weight(1f), minSize = 12f)
            Text("+", style = Dot.name(Dot.Mid), maxLines = 1)
        } else FitText(value, Dot.name(ink), minSize = 12f)
        if (at != null) Canvas(Modifier.widthIn(max = 72.dp).fillMaxWidth().height(5.dp)) {
            val n = 9
            val p = size.width / n; val r = 1.4.dp.toPx()
            val upTo = (at.coerceIn(0f, 1f) * (n - 1)).roundToInt(); val mid = n / 2
            for (i in 0 until n) {
                val lit = enabled && if (centred) (i in minOf(mid, upTo)..maxOf(mid, upTo)) else i <= upTo
                drawCircle(if (lit) hue.at(0.3f + 0.6f * (if (centred) abs(i - mid) / mid.toFloat() else i / (n - 1f))) else Dot.Off, r, Offset((i + 0.5f) * p, size.height / 2f))
            }
        }
    }
}

/** Tabs: plain words, the one showing in a lit dot key. [infos]: their glossary entries, where the word alone means something else. */
@Composable
fun DotTabs(names: List<String>, current: Int, modifier: Modifier = Modifier, enabled: Boolean = true, infos: List<String> = names, onPick: (Int) -> Unit) {
    BoxWithConstraints(modifier.height(44.dp)) {
    // big text on a narrow screen: the tabs keep whole words and slide sideways
    val scale = LocalDensity.current.fontScale
    val slide = maxWidth.value < names.sumOf { it.length * 7.8 * scale + 6 } + 2 * (names.size - 1)
    Row(if (slide) Modifier.fillMaxHeight().horizontalScroll(rememberScrollState()) else Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        names.forEachIndexed { i, name ->
            val on = i == current
            Box(
                (if (slide) Modifier.padding(horizontal = 2.dp) else Modifier.weight(name.length + 2f)).fillMaxHeight()
                    .then(if (on && enabled) Modifier.dotKeyFace(selected = true, soft = true) else Modifier)
                    .semantics { role = Role.Tab; selected = on }
                    .navClickable(enabled = enabled, label = name) { Info.show(infos.getOrElse(i) { name }); onPick(i) }
                    .padding(horizontal = if (slide) 8.dp else 0.dp),
                contentAlignment = Alignment.Center,
            ) { FitText(name, Dot.name(if (!enabled) Dot.Dim else if (on) Dot.White else Dot.Mid, 13.sp), minSize = 12f) }
        }
    }
    }
}

/** A dot key with an icon for its face (PLAY, STOP, REC …); [label] is what NAV and TalkBack call it. */
@Composable
fun DotIconKey(glyph: DotGlyph, label: String, modifier: Modifier = Modifier, live: Boolean = false, record: Boolean = false, enabled: Boolean = true,
               hue: Hue = LocalHue.current, onClick: () -> Unit) {
    Box(modifier.size(44.dp).dotKeyFace(live = live, record = record, hue = hue, enabled = enabled)
        .semantics { contentDescription = label; role = Role.Button }
        .navClickable(enabled = enabled, label = label) { Info.show(label); onClick() }, contentAlignment = Alignment.Center) {
        DotIcon(glyph, if (!enabled) Dot.Dim else if (live || record) Dot.White else Dot.Mid, Modifier.size(20.dp))
    }
}

/** The same, for a key that acts while it's held: from the touch (or A) going down until it comes up. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun DotIconHoldKey(glyph: DotGlyph, label: String, held: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true, hue: Hue = LocalHue.current, onHold: (Boolean) -> Unit) {
    val cb by rememberUpdatedState(onHold)
    Box(modifier.size(44.dp).dotKeyFace(live = held, hue = hue, enabled = enabled)
        .semantics { contentDescription = label; role = Role.Button }
        .navTarget(label, enabled = enabled, action = { cb(true) }, release = { cb(false) })
        .pointerInteropFilter { ev ->
            if (enabled) when (ev.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> { Info.show(label); cb(true) }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> cb(false)
            }
            enabled
        }, contentAlignment = Alignment.Center) {
        DotIcon(glyph, if (!enabled) Dot.Dim else if (held) Dot.White else Dot.Mid, Modifier.size(20.dp))
    }
}
