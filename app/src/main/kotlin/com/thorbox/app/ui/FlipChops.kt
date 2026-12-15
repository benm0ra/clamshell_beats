// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import com.thorbox.model.Clip
import kotlin.random.Random

/** A single random cycle keeps repeated phrases consistent and guarantees no free pad maps to itself. */
internal fun flipChops(clip: Clip, count: Int, held: Int, random: Random = Random.Default): Clip {
    val order = (0 until count).filter { it != held }.shuffled(random)
    if (order.size < 2) return clip
    val next = order.zip(order.drop(1) + order.first()).toMap()
    return clip.copy(notes = clip.notes.map { hit -> next[hit.note]?.let { hit.copy(note = it) } ?: hit })
}
