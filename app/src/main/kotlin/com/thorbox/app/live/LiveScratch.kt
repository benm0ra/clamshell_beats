// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.live

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.AppState

/** DROP, wherever LIVE shows it: hold it and the mix is gone, let go and it's back on the one. [button]: the one that does it too, on this page. */
@Composable
internal fun DropKey(state: AppState, button: String, modifier: Modifier, size: TextUnit) {
    val stage = state.stage
    val beats by remember(state) { derivedStateOf { state.telemetry.frame.longValue; beatsLeft(stage.toReturn()) } }
    val held = stage.dropHeld.value; val cut = stage.dropped.value
    MoveKey(state, "DROP", button, modifier, lit = cut, size = size,
        note = if (held) "LET GO" else if (cut && beats > 0) "IN $beats" else "HOLD") { stage.drop(it) }
}

/** BUILD, wherever LIVE shows it: a tap starts it or calls it off; it fills as it climbs. */
@Composable
internal fun BuildKey(state: AppState, button: String, modifier: Modifier, size: TextUnit) {
    val stage = state.stage
    val drop by remember(state) { derivedStateOf { state.telemetry.frame.longValue; stage.toDrop().let { if (it < 0) "" else waitWords(it) } } }
    val building = stage.building.value
    MoveKey(state, "BUILD", button, modifier, lit = building, size = size,
        note = if (building) drop else "${stage.buildBars.intValue} BAR" + if (stage.buildBars.intValue > 1) "S" else "",
        fill = { stage.buildAmount }) { if (it) stage.build() }
}

/** The two on the SCRATCH page, in the room the record leaves ([MovesRoom]): one over the other at its side, or side by side under it. */
@Composable
internal fun ScratchMoves(state: AppState, column: Boolean, modifier: Modifier) {
    if (column) BoxWithConstraints(modifier) {
        val big = maxWidth >= 110.dp
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            DropKey(state, "", Modifier.weight(1.4f).fillMaxWidth(), if (big) 30.sp else 20.sp)
            BuildKey(state, "", Modifier.weight(1f).fillMaxWidth(), if (big) 20.sp else 15.sp)
        }
    } else Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        DropKey(state, "", Modifier.weight(1f).fillMaxHeight(), 18.sp)
        BuildKey(state, "", Modifier.weight(1f).fillMaxHeight(), 16.sp)
    }
}
