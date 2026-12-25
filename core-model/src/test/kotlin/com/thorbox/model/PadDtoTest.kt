// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.model

import kotlin.test.Test
import kotlin.test.assertEquals

class PadDtoTest {
    @Test fun aPadFromAnOlderProjectIsUnmutedOnItsOwnSlice() {
        val p = ProjectCodec.decode("""{"name":"Old","samplers":{"0":{"pads":[{"pitch":3}]}}}""")!!.samplers.getValue(0)
        assertEquals(PadDto(pitch = 3), p.pads.single())
        assertEquals(false, p.pads.single().mute); assertEquals(-1, p.pads.single().slice)
        assertEquals("CLASSIC", p.algo); assertEquals(-1, p.keysPad)
    }

    @Test fun muteAndACopiedSliceAreSaved() {
        val p = ProjectFile(name = "New", samplers = mapOf(0 to SamplerDto(pads = listOf(PadDto(mute = true, slice = 7)), algo = "VOCAL", keysPad = 4)))
        assertEquals(p, ProjectCodec.decode(ProjectCodec.encode(p)))
    }
}
