// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.io

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class RtpMidiTest {
    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    /** Build a data packet by hand: RTP header, then a command section with [flags] and [list]. */
    private fun packet(ts: Int, flagsZ: Boolean, list: ByteArray, journal: ByteArray = ByteArray(0)): ByteArray {
        val head = if (list.size <= 15) bytes((if (flagsZ) 0x20 else 0) or list.size) else bytes(0x80 or (list.size shr 8) or (if (flagsZ) 0x20 else 0), list.size and 0xFF)
        val rtp = bytes(0x80, 0x61, 0x12, 0x34, ts ushr 24, ts ushr 16, ts ushr 8, ts, 0xAA, 0xBB, 0xCC, 0xDD)
        return rtp + head + list + journal
    }

    private fun parse(p: ByteArray): Pair<Boolean, List<Pair<List<Int>, Long>>> {
        val got = ArrayList<Pair<List<Int>, Long>>()
        val ok = RtpMidiCodec.parseMidi(p, p.size) { m, n, d -> got += (0 until n).map { m[it].toInt() and 0xFF } to d }
        return ok to got
    }

    @Test fun roundTripsWhatWeSend() {
        val midi = bytes(0x90, 60, 100, 0x80, 60, 0, 0xF8, 0xB3, 74, 127)
        val p = RtpMidiCodec.data(7, 123456, 42, midi, 0, midi.size)
        assertEquals(0x80, p[0].toInt() and 0xFF); assertEquals(0x61, p[1].toInt() and 0xFF)
        assertEquals(7, RtpMidiCodec.dataSeq(p)); assertEquals(123456, RtpMidiCodec.dataTimestamp(p)); assertEquals(42, RtpMidiCodec.dataSsrc(p))
        // the list: no delta before the first message, a 0 delta before each after it
        assertEquals(listOf(13, 0x90, 60, 100, 0, 0x80, 60, 0, 0, 0xF8, 0, 0xB3, 74, 127), (12 until p.size).map { p[it].toInt() and 0xFF })
        val (ok, got) = parse(p)
        assertTrue(ok)
        assertEquals(listOf(listOf(0x90, 60, 100), listOf(0x80, 60, 0), listOf(0xF8), listOf(0xB3, 74, 127)), got.map { it.first })
        assertEquals(listOf(0L, 0L, 0L, 0L), got.map { it.second })
    }

    @Test fun longListUsesTheLongHeader() {
        val midi = ByteArray(300) { if (it % 3 == 0) 0x90.toByte() else 64 }
        val p = RtpMidiCodec.data(0, 0, 1, midi, 0, midi.size)
        val listLen = 300 + 99                                                     // a 0 delta before each message after the first
        assertEquals(0x80 or (listLen shr 8), p[12].toInt() and 0xFF); assertEquals(listLen and 0xFF, p[13].toInt() and 0xFF)
        val (ok, got) = parse(p)
        assertTrue(ok); assertEquals(100, got.size)
    }

    @Test fun deltasRunningStatusAndJournal() {
        // Z set: first command has a delta (5); then running status note-on with delta 0x81 0x00 (= 128); a clock tick (delta 1)
        // in the middle of running status (real-time keeps it); then running status again; a journal follows (ignored)
        val list = bytes(5, 0x92, 64, 90, 0x81, 0x00, 65, 91, 1, 0xF8, 0, 66, 92)
        val (ok, got) = parse(packet(1000, true, list, journal = bytes(0x00, 0x01, 0x02, 0x03)))
        assertTrue(ok)
        assertEquals(listOf(listOf(0x92, 64, 90), listOf(0x92, 65, 91), listOf(0xF8), listOf(0x92, 66, 92)), got.map { it.first })
        assertEquals(listOf(5L, 133L, 134L, 134L), got.map { it.second })
    }

    @Test fun songPositionProgramChangeAndSysexSkipped() {
        val list = bytes(0xF2, 0x10, 0x01, 0, 0xF0, 0x7E, 0x01, 0x02, 0xF7, 0, 0xC1, 5, 0, 0xFA)
        val (ok, got) = parse(packet(0, false, list))
        assertTrue(ok)
        assertEquals(listOf(listOf(0xF2, 0x10, 0x01), listOf(0xC1, 5), listOf(0xFA)), got.map { it.first })
    }

    @Test fun malformedPacketsAreRejectedSafely() {
        assertFalse(parse(packet(0, false, bytes(64, 100))).first)               // data byte with no status
        assertFalse(parse(packet(0, false, bytes(0x90, 60))).first)              // cut short
        val trunc = packet(0, false, bytes(0x90, 60, 100)).copyOf(14)            // list longer than the packet
        assertFalse(RtpMidiCodec.parseMidi(trunc, trunc.size) { _, _, _ -> })
        assertFalse(RtpMidiCodec.parseMidi(ByteArray(5), 5) { _, _, _ -> })
        // random garbage never throws
        val r = java.util.Random(1)
        repeat(5000) {
            val p = ByteArray(r.nextInt(40)); r.nextBytes(p)
            if (p.size > 2) { p[0] = 0x80.toByte(); p[1] = 0x61 }
            RtpMidiCodec.parseMidi(p, p.size) { m, n, _ -> assertTrue(n in 1..3 && (m[0].toInt() and 0x80) != 0) }
        }
    }

    @Test fun sessionPacketsRoundTrip() {
        val p = RtpMidiCodec.session(RtpMidiCodec.IN, 0x01020304, -5, "Ben's Mac")
        assertTrue(RtpMidiCodec.isSession(p, p.size))
        val s = RtpMidiCodec.parseSession(p, p.size)!!
        assertEquals(RtpMidiCodec.IN, s.command); assertEquals(0x01020304, s.token); assertEquals(-5, s.ssrc); assertEquals("Ben's Mac", s.name)
        val c = RtpMidiCodec.parseClock(RtpMidiCodec.clock(9, 2, 1L shl 40, 77, -1), 36)!!
        assertEquals(RtpMidiCodec.Clock(9, 2, 1L shl 40, 77, -1), c)
    }

    @Test fun eventTimeMapsTheSendersClock() {
        val s = RtpMidiSession("t", object : RtpMidiSession.Listener { override fun onMidi(msg: ByteArray, len: Int, timeNs: Long) {} })
        val arrived = 5_000_000_000L                                               // ours: 50 000 ticks
        val offset = 1_000_000L                                                    // theirs = ours + 1e6 ticks
        // sent 3 ms (30 ticks) before it arrived
        val ts = (50_000L + offset - 30).toInt()
        assertEquals(arrived - 3_000_000L, s.eventTime(ts, 0, offset, arrived))
        assertEquals(arrived - 2_000_000L, s.eventTime(ts, 10, offset, arrived))        // + delta
        assertEquals(arrived, s.eventTime(ts, 0, null, arrived))                        // no clock exchange yet
        assertEquals(arrived, s.eventTime(ts + 1_000_000, 0, offset, arrived))          // in the future: implausible
        // across the 32-bit wrap of the RTP timestamp
        val off2 = (1L shl 32) - 50_000L + 10                                          // their now = 2^32 + 10
        val ts2 = (-20).toInt()                                                         // 2^32 − 20 → 30 ticks ago
        assertEquals(arrived - 3_000_000L, s.eventTime(ts2, 0, off2, arrived))
    }

    /** A fake computer: invites us like macOS does, syncs clocks, sends notes, takes ours, says goodbye. */
    @Test fun fullSessionOverLoopback() {
        val got = LinkedBlockingQueue<Pair<List<Int>, Long>>()
        val peersSeen = LinkedBlockingQueue<List<String>>()
        val session = RtpMidiSession("Clamshell Beats", object : RtpMidiSession.Listener {
            override fun onMidi(msg: ByteArray, len: Int, timeNs: Long) { got += (0 until len).map { msg[it].toInt() and 0xFF } to timeNs }
            override fun onPeers(names: List<String>) { peersSeen += names }
        })
        val port = session.start(40000 + java.util.Random().nextInt(10000) * 2)
        try {
            val lo = java.net.InetAddress.getLoopbackAddress()
            val ctrl = DatagramSocket(); val data = DatagramSocket()
            ctrl.soTimeout = 2000; data.soTimeout = 2000
            fun rx(s: DatagramSocket): ByteArray { val b = ByteArray(2048); val p = DatagramPacket(b, b.size); s.receive(p); return b.copyOf(p.length) }
            val mac = 0x5151
            // invitation on control, then on data
            ctrl.send(RtpMidiCodec.session(RtpMidiCodec.IN, 11, mac, "Studio Mac").let { DatagramPacket(it, it.size, InetSocketAddress(lo, port)) })
            val ok1 = rx(ctrl).let { RtpMidiCodec.parseSession(it, it.size)!! }
            assertEquals(RtpMidiCodec.OK, ok1.command); assertEquals(11, ok1.token); assertEquals("Clamshell Beats", ok1.name)
            data.send(RtpMidiCodec.session(RtpMidiCodec.IN, 12, mac, "Studio Mac").let { DatagramPacket(it, it.size, InetSocketAddress(lo, port + 1)) })
            val ok2 = rx(data); assertEquals(RtpMidiCodec.OK, RtpMidiCodec.command(ok2))
            assertEquals(listOf("Studio Mac"), peersSeen.poll(2, TimeUnit.SECONDS))
            assertEquals(listOf("Studio Mac"), session.peerNames)

            // clock exchange: our clock = theirs − 7 777 777 ticks (on the 100 µs grid)
            val theirMinusOurs = 7_777_777L
            fun theirNow() = System.nanoTime() / 100_000L + theirMinusOurs
            val t1 = theirNow()
            data.send(RtpMidiCodec.clock(mac, 0, t1, 0, 0).let { DatagramPacket(it, it.size, InetSocketAddress(lo, port + 1)) })
            val ck1 = RtpMidiCodec.parseClock(rx(data), 36)!!
            assertEquals(1, ck1.count); assertEquals(t1, ck1.t1)
            data.send(RtpMidiCodec.clock(mac, 2, t1, ck1.t2, theirNow()).let { DatagramPacket(it, it.size, InetSocketAddress(lo, port + 1)) })
            Thread.sleep(100)

            // a note-on stamped 20 ms ago on their clock: it arrives with (about) that time on ours
            val sentAt = System.nanoTime() - 20_000_000L
            val note = RtpMidiCodec.data(1, (sentAt / 100_000L + theirMinusOurs).toInt(), mac, bytes(0x90, 48, 100), 0, 3)
            data.send(DatagramPacket(note, note.size, InetSocketAddress(lo, port + 1)))
            val (m, t) = got.poll(2, TimeUnit.SECONDS)!!
            assertEquals(listOf(0x90, 48, 100), m)
            assertTrue(kotlin.math.abs(t - sentAt) < 2_000_000L, "mapped ${(t - sentAt) / 1e6} ms off")

            // we play: the computer gets it on its data port
            session.send(bytes(0x91, 62, 80, 0xF8), 0, 4)
            val back = rx(data)
            val out = ArrayList<List<Int>>()
            assertTrue(RtpMidiCodec.parseMidi(back, back.size) { mm, n, _ -> out += (0 until n).map { mm[it].toInt() and 0xFF } })
            assertEquals(listOf(listOf(0x91, 62, 80), listOf(0xF8)), out)
            assertEquals(session.ssrc, RtpMidiCodec.dataSsrc(back))

            // goodbye
            ctrl.send(RtpMidiCodec.session(RtpMidiCodec.BY, 0, mac, null).let { DatagramPacket(it, it.size, InetSocketAddress(lo, port)) })
            var last: List<String>? = null
            while (true) { val p = peersSeen.poll(2, TimeUnit.SECONDS) ?: break; last = p; if (p.isEmpty()) break }
            assertEquals(emptyList(), last)
            assertNotNull(last)
            ctrl.close(); data.close()
        } finally { session.stop() }
        assertEquals(0, session.port)
    }

    @Test fun refusesBeyondMaxPeers() {
        val session = RtpMidiSession("x", object : RtpMidiSession.Listener { override fun onMidi(msg: ByteArray, len: Int, timeNs: Long) {} }, maxPeers = 1)
        val port = session.start(40000 + java.util.Random().nextInt(10000) * 2)
        try {
            val lo = java.net.InetAddress.getLoopbackAddress()
            val a = DatagramSocket().apply { soTimeout = 2000 }; val b = DatagramSocket().apply { soTimeout = 2000 }
            fun inv(s: DatagramSocket, ssrc: Int): Int {
                s.send(RtpMidiCodec.session(RtpMidiCodec.IN, 1, ssrc, "c").let { DatagramPacket(it, it.size, InetSocketAddress(lo, port)) })
                val buf = ByteArray(64); val p = DatagramPacket(buf, 64); s.receive(p); return RtpMidiCodec.command(buf)
            }
            assertEquals(RtpMidiCodec.OK, inv(a, 1))
            assertEquals(RtpMidiCodec.NO, inv(b, 2))
            a.close(); b.close()
        } finally { session.stop() }
    }
}
