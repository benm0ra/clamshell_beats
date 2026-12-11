// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui.phosphor

import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import com.thorbox.app.ui.Tb

/**
 * A stroke for the line drawings (FX icons, EQ and master curves, the analyser, VISUAL): in PHOSPHOR it
 * is a run of round dots, one about every two widths (at least 3 px apart); in the other looks it's the
 * solid stroke asked for. Hairlines under 1.5 px stay solid either way.
 */
fun phStroke(width: Float = 0f, cap: StrokeCap = StrokeCap.Butt, join: StrokeJoin = StrokeJoin.Miter): Stroke =
    if (Tb.palette.phosphor && width >= 1.5f)
        Stroke(width, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.01f, maxOf(width * 1.9f, 3f))))
    else Stroke(width, cap = cap, join = join)
