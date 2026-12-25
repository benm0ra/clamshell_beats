// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.thorbox.app.AppState
import com.thorbox.app.SynthTelemetry
import com.thorbox.app.input.navClickable
import com.thorbox.app.synth.Macros
import com.thorbox.app.synth.PathMath
import com.thorbox.app.synth.SynthStage
import com.thorbox.app.ui.dots.Dot
import com.thorbox.app.ui.dots.DotKey
import com.thorbox.app.ui.dots.Hue
import com.thorbox.model.SynthPatch

/** The five stages of the path (PLAY isn't one: it's the whole sound at once). */
private val PATH = listOf(SynthStage.SOURCE, SynthStage.FILTER, SynthStage.AMP, SynthStage.MOTION, SynthStage.SPACE)

/**
 * The synth's signal path, and the way round its pages. It is one dotted line, left to right, that becomes each stage's
 * picture as it passes through it: the wave at SOURCE, the filter's curve, the volume envelope with the note on it, the
 * LFO sweeping, and at SPACE it opens into left and right. The stage you're in is the bright part. While a note sounds
 * the line lights in time with it, brightest where the sound is, so you see it travel.
 */
@Composable
fun SignalPath(state: AppState, patch: SynthPatch, stage: SynthStage, slim: Boolean, height: Dp, modifier: Modifier, onStage: (SynthStage) -> Unit) {
    val play: @Composable (Modifier) -> Unit = { m ->
        DotKey(SynthStage.PLAY.label, m, selected = stage == SynthStage.PLAY, hPad = 10.dp, navLabel = "PLAY: THE FOUR MACROS") { onStage(SynthStage.PLAY) }
    }
    if (slim) Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        play(Modifier.fillMaxWidth().height(height))
        Line(state, patch, stage, Modifier.fillMaxWidth().height(height), onStage)
    } else Row(modifier.height(height), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        play(Modifier.width(68.dp).fillMaxHeight())
        Line(state, patch, stage, Modifier.weight(1f).fillMaxHeight(), onStage)
    }
}

@Composable
private fun Line(state: AppState, patch: SynthPatch, stage: SynthStage, modifier: Modifier, onStage: (SynthStage) -> Unit) {
    val eff = remember(patch) { Macros.effective(patch) }
    val tel = state.telemetry
    val sel = PATH.indexOf(stage)
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val still = remember { android.provider.Settings.Global.getFloat(ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    Box(modifier) {
        Canvas(Modifier.fillMaxSize().padding(bottom = 18.dp)) { tel.frame.longValue; drawSignal(eff, tel, sel, still) }
        Row(Modifier.fillMaxSize()) {
            PATH.forEach { s ->
                val on = s == stage
                Box(Modifier.weight(1f).fillMaxHeight()
                    .semantics { contentDescription = s.label; role = Role.Tab; selected = on }
                    .navClickable(label = s.label) { Info.show(s.label); onStage(s) }, contentAlignment = Alignment.BottomCenter) {
                    FitText(s.label, Dot.label(if (on) Dot.White else Dot.Mid), minSize = 12f)
                }
            }
        }
    }
}

/** The whole line, one dot every ~4 dp. No allocation: positions come from [PathMath]. */
private fun DrawScope.drawSignal(p: SynthPatch, tel: SynthTelemetry, sel: Int, still: Boolean) {
    val hue = Hue.ICE
    val seg = size.width / PATH.size
    val mid = size.height * 0.52f
    val amp = size.height * 0.44f
    val r = 1.1.dp.toPx()
    if (sel >= 0) drawRoundRect(Dot.White.copy(alpha = 0.09f), Offset(sel * seg + 2.dp.toPx(), 0f), Size(seg - 4.dp.toPx(), size.height), CornerRadius(8.dp.toPx()))
    val level = tel.ampLevel.coerceIn(0f, 1f)
    val n = (size.width / 4.dp.toPx()).toInt().coerceIn(40, 260)
    val cut = if (tel.activeVoices > 0) tel.cutoffHz else p.cutoffHz
    for (i in 0 until n) {
        val x = (i + 0.5f) / n                                             // along the whole line
        val s = (x * PATH.size).toInt().coerceAtMost(PATH.size - 1)
        val u = x * PATH.size - s                                          // along this stage
        // a soft pulse runs down the line while something sounds (the whole line just lights with Remove animations on)
        val run = if (still) level * 0.6f else level * PathMath.pulse(x, tel.timeSec)
        val lit = (if (s == sel) 0.72f else 0.3f) + 0.28f * run
        val c = hue.at(lit).copy(alpha = if (s == sel) 1f else 0.55f + 0.45f * run)
        val w = PathMath.window(u)
        val px = x * size.width
        when (s) {
            0 -> drawCircle(c, r, Offset(px, mid - amp * w * PathMath.source(p, u)))
            1 -> drawCircle(c, r, Offset(px, mid - amp * w * PathMath.filter(p.voice.filterType, p.resonance, cut, u)))
            2 -> drawCircle(c, r, Offset(px, mid + amp * 0.6f - amp * 1.5f * PathMath.env(p.ampEnv, u) - amp * 0.6f * (1f - w)))
            3 -> drawCircle(c, r, Offset(px, mid - amp * w * PathMath.motion(p, u, tel.lfoPhase, tel.v[13])))
            else -> {                                                      // two sides: how far apart is how wide
                val apart = amp * PathMath.width(p) * PathMath.opening(u)
                drawCircle(c, r, Offset(px, mid - apart))
                if (apart > r) drawCircle(c, r, Offset(px, mid + apart))
            }
        }
    }
    // the newest note, on its envelope
    if (level > 0.003f) {
        val u = PathMath.envAt(p.ampEnv, tel.ampStage, level)
        val y = mid + amp * 0.6f - amp * 1.5f * level - amp * 0.6f * (1f - PathMath.window(u))
        drawCircle(Dot.Black, r * 3.2f, Offset((2 + u) * seg, y)); drawCircle(Dot.White, r * 2f, Offset((2 + u) * seg, y))
    }
}
