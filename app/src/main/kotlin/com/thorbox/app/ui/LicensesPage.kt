// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thorbox.app.Licenses
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/** Where you are in LICENSES: closed, the list, or one text. */
object LicensesUi {
    val open = mutableStateOf(false)
    val doc = mutableStateOf<Licenses.Doc?>(null)

    fun close() { open.value = false; doc.value = null }

    /** One step back (text → list → SYSTEM); false when there's nothing to step out of. */
    fun back(): Boolean {
        if (!open.value) return false
        if (doc.value != null) doc.value = null else open.value = false
        return true
    }

    /** The text from [file], or the list if there's no such text. */
    fun show(file: String) { open.value = true; doc.value = Licenses.docs.firstOrNull { it.file == file } }
}

/** SET → SYSTEM → LICENSES: the app's license, the credits, and the license of everything it's built with. */
@Composable
internal fun LicensesPage() {
    val doc = LicensesUi.doc.value
    if (doc == null) LicenseList() else LicenseText(doc)
}

@Composable
private fun LicenseList() {
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                HwButton("BACK", Modifier.width(96.dp), fontSize = 12) { LicensesUi.back() }
                Text("Clamshell Beats is free software: use it, share it and change it under the GPL. It comes with no warranty. " +
                    "Source code: ${Licenses.SOURCE}", Modifier.weight(1f), color = Tb.Muted, fontSize = 12.sp, lineHeight = 15.sp)
            }
        }
        items(Licenses.docs, key = { it.file }) { d ->
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).background(Tb.Panel, RoundedCornerShape(10.dp)).padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(d.title, color = Tb.Text, fontWeight = FontWeight.Black, fontSize = 13.sp)
                    Text(d.license, color = Tb.Muted, fontSize = 12.sp, lineHeight = 15.sp)
                }
                HwButton("READ", Modifier.width(96.dp), fontSize = 12) { LicensesUi.doc.value = d }
            }
        }
    }
}

@Composable
private fun LicenseText(doc: Licenses.Doc) {
    val assets = LocalContext.current.assets
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    val text by produceState(emptyList<String>(), doc) {
        value = withContext(Dispatchers.IO) {
            try { Licenses.paragraphs(assets.open(doc.asset).use { it.reader().readText() }) }
            catch (e: IOException) { listOf("This text couldn't be opened. It's also at ${Licenses.SOURCE}, in ${doc.file}.") }
        }
    }
    // most of a screenful, so the last lines read are still there after the jump
    fun page(dir: Int) { scope.launch { list.animateScrollBy(dir * 0.85f * list.layoutInfo.viewportSize.height) } }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HwButton("BACK", Modifier.width(96.dp), fontSize = 12) { LicensesUi.back() }
            Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                Text(doc.title, color = Tb.Text, fontWeight = FontWeight.Black, fontSize = 13.sp)
                Text(doc.license, color = Tb.Muted, fontSize = 12.sp, lineHeight = 15.sp)
            }
            // the buttons have no way to drag a text: these page it
            HwButton("UP", Modifier.width(72.dp), fontSize = 12, enabled = list.canScrollBackward) { page(-1) }
            HwButton("DOWN", Modifier.width(72.dp), fontSize = 12, enabled = list.canScrollForward) { page(1) }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f), state = list, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(text) { Text(it, color = Tb.Text, fontSize = 12.sp, lineHeight = 17.sp) }
        }
    }
}
