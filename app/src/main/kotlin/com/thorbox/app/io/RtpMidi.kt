// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.io

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.SocketAddress
import java.net.SocketException
import java.net.SocketTimeoutException
import kotlin.random.Random

/**
 * MIDI over Wi-Fi: RTP-MIDI (RFC 6295) with Apple's session protocol, the "Network" MIDI built into
 * macOS (Audio MIDI Setup → MIDI Network Setup) and iOS, and what rtpMIDI speaks on Windows.
 *
 * The app listens; the computer connects. A session has two UDP ports: control (invitations, BYE)
 * and control + 1 (MIDI and clock sync). We accept invitations, answer the clock exchange (CK) so we
 * know how the computer's clock relates to ours, and from then on:
 *  IN   each MIDI message is stamped with when the computer SENT it (its RTP timestamp, moved onto our
 *       clock), not when Wi-Fi delivered it, so SYNC IN's phase-locked loop sees an even clock even when
 *       the air is busy. Until the clock exchange has happened, or if the mapped time looks wrong, the
 *       arrival time is used.
 *  OUT  messages go to every connected computer (no recovery journal: on a home network packets are
 *       rarely lost, and Apple and rtpMIDI accept journal-less streams).
 *
 * Pure JVM (no Android): the codec and a full session over loopback are unit-tested
 * (RtpMidiTest). NetworkMidi.kt adds Bonjour (so computers find us) and the Android glue.
 */
object RtpMidiCodec {
    const val SIG = 0xFFFF
    private fun cmd(a: Char, b: Char) = (a.code shl 8) or b.code
    val IN = cmd('I', 'N'); val OK = cmd('O', 'K'); val NO = cmd('N', 'O'); val BY = cmd('B', 'Y')
    val CK = cmd('C', 'K'); val RS = cmd('R', 'S')
    const val VERSION = 2
    const val PAYLOAD_TYPE = 0x61

    fun u16(p: ByteArray, i: Int) = (p[i].toInt() and 0xFF shl 8) or (p[i + 1].toInt() and 0xFF)
    fun i32(p: ByteArray, i: Int) = (u16(p, i) shl 16) or u16(p, i + 2)
    fun i64(p: ByteArray, i: Int) = (i32(p, i).toLong() shl 32) or (i32(p, i + 4).toLong() and 0xFFFFFFFFL)
    private fun put32(p: ByteArray, i: Int, v: Int) { p[i] = (v ushr 24).toByte(); p[i + 1] = (v ushr 16).toByte(); p[i + 2] = (v ushr 8).toByte(); p[i + 3] = v.toByte() }
    private fun put64(p: ByteArray, i: Int, v: Long) { put32(p, i, (v ushr 32).toInt()); put32(p, i + 4, v.toInt()) }

    fun isSession(p: ByteArray, len: Int) = len >= 4 && u16(p, 0) == SIG
    fun command(p: ByteArray) = u16(p, 2)

    /** IN / OK / NO / BY: signature, command, version, initiator token, SSRC, then the name (not on BY). */
    fun session(command: Int, token: Int, ssrc: Int, name: String?): ByteArray {
        val nb = name?.toByteArray(Charsets.UTF_8)
        val p = ByteArray(16 + (nb?.size?.plus(1) ?: 0))
        p[0] = 0xFF.toByte(); p[1] = 0xFF.toByte(); p[2] = (command shr 8).toByte(); p[3] = command.toByte()
        put32(p, 4, VERSION); put32(p, 8, token); put32(p, 12, ssrc)
        nb?.copyInto(p, 16)                                    // the last byte stays 0: the name's terminator
        return p
    }
    data class Session(val command: Int, val token: Int, val ssrc: Int, val name: String)
    fun parseSession(p: ByteArray, len: Int): Session? {
        if (len < 16) return null
        var end = 16
        while (end < len && p[end] != 0.toByte()) end++
        return Session(command(p), i32(p, 8), i32(p, 12), String(p, 16, end - 16, Charsets.UTF_8))
    }

    /** CK: the three-way clock exchange (count 0, 1, 2), times in 100 µs units. */
    fun clock(ssrc: Int, count: Int, t1: Long, t2: Long, t3: Long): ByteArray {
        val p = ByteArray(36)
        p[0] = 0xFF.toByte(); p[1] = 0xFF.toByte(); p[2] = 'C'.code.toByte(); p[3] = 'K'.code.toByte()
        put32(p, 4, ssrc); p[8] = count.toByte()
        put64(p, 12, t1); put64(p, 20, t2); put64(p, 28, t3)
        return p
    }
    data class Clock(val ssrc: Int, val count: Int, val t1: Long, val t2: Long, val t3: Long)
    fun parseClock(p: ByteArray, len: Int): Clock? =
        if (len < 36) null else Clock(i32(p, 4), p[8].toInt() and 0xFF, i64(p, 12), i64(p, 20), i64(p, 28))

    /** RS: receiver feedback (the last sequence number we got, in the upper 16 bits). */
    fun feedback(ssrc: Int, seq: Int): ByteArray {
        val p = ByteArray(12)
        p[0] = 0xFF.toByte(); p[1] = 0xFF.toByte(); p[2] = 'R'.code.toByte(); p[3] = 'S'.code.toByte()
        put32(p, 4, ssrc); put32(p, 8, (seq and 0xFFFF) shl 16)
        return p
    }

    /**
     * An RTP-MIDI packet with one MIDI list and no journal: the RTP header, then the command section's
     * header (short form up to 15 bytes, long form up to 4095), then the list. [midi] holds complete
     * messages back to back; they all play at the packet's time, so the first has no delta time
     * (Z = 0) and each one after it gets a delta of 0, as RFC 6295 requires. Sysex and stray data bytes
     * are dropped.
     */
    fun data(seq: Int, timestamp: Int, ssrc: Int, midi: ByteArray, off: Int, len: Int): ByteArray {
        val list = java.io.ByteArrayOutputStream(len + len / 2 + 2)
        var i = off
        val end = off + len
        while (i < end) {
            val st = midi[i].toInt() and 0xFF
            if (st < 0x80 || st == 0xF0 || st == 0xF7) { i++; continue }
            val n = 1 + dataLen(st)
            if (i + n > end || list.size() + n + 1 > 4095) break
            if (list.size() > 0) list.write(0)
            list.write(midi, i, n)
            i += n
        }
        val body = list.toByteArray()
        val n = body.size
        val head = if (n <= 15) 1 else 2
        val p = ByteArray(12 + head + n)
        p[0] = 0x80.toByte(); p[1] = PAYLOAD_TYPE.toByte(); p[2] = (seq shr 8).toByte(); p[3] = seq.toByte()
        put32(p, 4, timestamp); put32(p, 8, ssrc)
        if (head == 1) p[12] = n.toByte() else { p[12] = (0x80 or (n shr 8)).toByte(); p[13] = n.toByte() }
        body.copyInto(p, 12 + head)
        return p
    }

    fun isData(p: ByteArray, len: Int) = len >= 13 && (p[0].toInt() and 0xC0) == 0x80 && (p[1].toInt() and 0x7F) == PAYLOAD_TYPE
    fun dataSeq(p: ByteArray) = u16(p, 2)
    fun dataTimestamp(p: ByteArray) = i32(p, 4)
    fun dataSsrc(p: ByteArray) = i32(p, 8)

    /** Data bytes after a status byte (channel and system common; sysex is handled apart). */
    private fun dataLen(status: Int) = when {
        status < 0xF0 -> if ((status and 0xF0) == 0xC0 || (status and 0xF0) == 0xD0) 1 else 2
        status == 0xF1 || status == 0xF3 -> 1
        status == 0xF2 -> 2
        else -> 0
    }

    /**
     * The MIDI list of a data packet, message by message: [out] gets each complete message (with its
     * status byte, running status filled in) and its delta time from the packet's timestamp, in the
     * session's clock ticks. Sysex is skipped; the recovery journal after the list is ignored.
     * Returns false for a malformed packet (whatever parsed before the fault was delivered).
     */
    fun parseMidi(p: ByteArray, len: Int, out: (msg: ByteArray, n: Int, delta: Long) -> Unit): Boolean {
        if (!isData(p, len)) return false
        var i = 12 + 4 * (p[0].toInt() and 0x0F)                      // skip any CSRCs
        if (i >= len) return false
        val flags = p[i].toInt() and 0xFF
        var n = flags and 0x0F
        if (flags and 0x80 != 0) { if (i + 1 >= len) return false; n = (n shl 8) or (p[i + 1].toInt() and 0xFF); i += 2 } else i += 1
        val end = i + n
        if (end > len) return false
        val z = flags and 0x20 != 0
        val msg = ByteArray(3)
        var running = 0
        var delta = 0L
        var first = true
        while (i < end) {
            if (!first || z) {                                            // delta time: 1–4 bytes, 7 bits each
                var d = 0L; var k = 0
                while (true) {
                    if (i >= end || k == 4) return false
                    val b = p[i++].toInt() and 0xFF
                    d = (d shl 7) or (b and 0x7F).toLong(); k++
                    if (b and 0x80 == 0) break
                }
                delta += d
                if (i >= end) return false
            }
            first = false
            val b = p[i].toInt() and 0xFF
            val status: Int
            if (b >= 0x80) {
                i++
                if (b == 0xF0 || b == 0xF7 || b == 0xF4) {                  // a sysex (or a segment of one): skip it
                    while (i < end) { val c = p[i++].toInt() and 0xFF; if (c == 0xF7 || c == 0xF0 || c == 0xF4) break }
                    running = 0; continue
                }
                status = b
                if (b < 0xF0) running = b else if (b < 0xF8) running = 0  // system common cancels running status; real-time doesn't
            } else {
                if (running == 0) return false
                status = running
            }
            val dl = dataLen(status)
            if (i + dl > end) return false
            msg[0] = status.toByte()
            for (k in 0 until dl) { val d = p[i + k].toInt() and 0xFF; if (d >= 0x80) return false; msg[1 + k] = d.toByte() }
            i += dl
            if (status != 0xF4 && status != 0xF5 && status != 0xF9 && status != 0xFD) out(msg, 1 + dl, delta)
        }
        return true
    }
}

/**
 * One listening session: binds control and data ports, answers invitations from up to [maxPeers]
 * computers, delivers their MIDI to [listener] and sends ours to all of them. Threads: one per port.
 */
class RtpMidiSession(
    val name: String,
    private val listener: Listener,
    private val clock: () -> Long = System::nanoTime,
    private val maxPeers: Int = 4,
) {
    interface Listener {
        /** A complete MIDI message (on the data thread); [timeNs] is on [clock]'s timeline. */
        fun onMidi(msg: ByteArray, len: Int, timeNs: Long)
        /** The connected computers changed (on a session thread). */
        fun onPeers(names: List<String>) {}
    }

    class Peer(val ssrc: Int, @Volatile var name: String, val control: SocketAddress) {
        @Volatile var data: SocketAddress? = null
        /** Their clock minus ours, in 100 µs ticks, once the clock exchange has completed. */
        @Volatile var offset: Long? = null
        @Volatile var lastHeard = 0L
        @Volatile var lastSeq = -1
        var lastFeedback = 0L
    }

    val ssrc = Random.nextInt()
    private val peers = java.util.concurrent.CopyOnWriteArrayList<Peer>()
    private var ctrl: DatagramSocket? = null
    private var dataSock: DatagramSocket? = null
    @Volatile private var running = false
    private var seq = Random.nextInt(0x10000)
    private val threads = ArrayList<Thread>()

    /** The control port we listen on (data is one above it); 0 while stopped. */
    @Volatile var port = 0; private set
    val peerNames: List<String> get() = peers.filter { it.data != null }.map { it.name }

    private fun now100() = clock() / 100_000L

    /**
     * Bind a free pair of ports from [preferred] (5004 is the usual) upward and start listening.
     * Returns the control port.
     */
    @Synchronized fun start(preferred: Int = 5004): Int {
        if (running) return port
        var p = preferred
        while (p < preferred + 64) {
            val c = runCatching { DatagramSocket(p) }.getOrNull()
            if (c != null) {
                val d = runCatching { DatagramSocket(p + 1) }.getOrNull()
                if (d != null) { ctrl = c; dataSock = d; break }
                c.close()
            }
            p += 2
        }
        val c = ctrl ?: throw SocketException("no free port pair from $preferred")
        val d = dataSock!!
        port = p; running = true
        threads += Thread({ loop(c, false) }, "NetMidiCtrl").apply { isDaemon = true; start() }
        threads += Thread({ loop(d, true) }, "NetMidiData").apply {
            isDaemon = true; priority = Thread.MAX_PRIORITY; start()
        }
        return p
    }

    /** Say goodbye to everyone and close. */
    @Synchronized fun stop() {
        if (!running) return
        running = false
        for (peer in peers) runCatching { send(ctrl, peer.control, RtpMidiCodec.session(RtpMidiCodec.BY, 0, ssrc, null)) }
        peers.clear()
        ctrl?.close(); dataSock?.close(); ctrl = null; dataSock = null; port = 0
        threads.forEach { runCatching { it.join(1500) } }; threads.clear()
        listener.onPeers(emptyList())
    }

    /** Send complete MIDI messages to every connected computer (any thread). */
    fun send(midi: ByteArray, off: Int, len: Int) {
        val d = dataSock ?: return
        if (len <= 0 || peers.isEmpty()) return
        val s: Int
        synchronized(this) { s = seq; seq = (seq + 1) and 0xFFFF }
        val pkt = RtpMidiCodec.data(s, now100().toInt(), ssrc, midi, off, len)
        for (peer in peers) peer.data?.let { runCatching { send(d, it, pkt) } }
    }

    private fun send(sock: DatagramSocket?, to: SocketAddress, p: ByteArray) {
        sock?.send(DatagramPacket(p, p.size, to))
    }

    private fun loop(sock: DatagramSocket, isData: Boolean) {
        val buf = ByteArray(2048)
        val pkt = DatagramPacket(buf, buf.size)
        runCatching { sock.soTimeout = 1000 }
        var lastPrune = clock()
        while (running) {
            pkt.setLength(buf.size)
            val got = try { sock.receive(pkt); true } catch (_: SocketTimeoutException) { false } catch (_: Exception) { break }
            if (isData && clock() - lastPrune > 5_000_000_000L) { lastPrune = clock(); prune() }
            if (!got) continue
            val arrived = clock()
            val from = pkt.socketAddress
            val len = pkt.length
            try {
                if (RtpMidiCodec.isSession(buf, len)) session(sock, isData, buf, len, from)
                else if (isData && RtpMidiCodec.isData(buf, len)) midi(buf, len, arrived)
            } catch (_: RuntimeException) { /* a malformed packet: ignore it */ }
        }
    }

    private fun peer(ssrc: Int) = peers.firstOrNull { it.ssrc == ssrc }

    private fun session(sock: DatagramSocket, isData: Boolean, p: ByteArray, len: Int, from: SocketAddress) {
        when (RtpMidiCodec.command(p)) {
            RtpMidiCodec.IN -> {
                val s = RtpMidiCodec.parseSession(p, len) ?: return
                var peer = peer(s.ssrc)
                if (!isData) {
                    if (peer == null) {
                        if (peers.size >= maxPeers) { send(sock, from, RtpMidiCodec.session(RtpMidiCodec.NO, s.token, ssrc, name)); return }
                        peer = Peer(s.ssrc, s.name.ifEmpty { "Computer" }, from).also { peers += it }
                    }
                } else {
                    if (peer == null) {                                            // a data invite with no control one: accept it anyway
                        if (peers.size >= maxPeers) { send(sock, from, RtpMidiCodec.session(RtpMidiCodec.NO, s.token, ssrc, name)); return }
                        peer = Peer(s.ssrc, s.name.ifEmpty { "Computer" }, from).also { peers += it }
                    }
                    peer.data = from
                }
                peer.lastHeard = clock()
                send(sock, from, RtpMidiCodec.session(RtpMidiCodec.OK, s.token, ssrc, name))
                if (isData) listener.onPeers(peerNames)
            }
            RtpMidiCodec.BY -> {
                val s = RtpMidiCodec.parseSession(p, len) ?: return
                peers.removeAll { it.ssrc == s.ssrc }
                listener.onPeers(peerNames)
            }
            RtpMidiCodec.CK -> {
                val c = RtpMidiCodec.parseClock(p, len) ?: return
                val peer = peer(c.ssrc)
                peer?.lastHeard = clock()
                when (c.count) {
                    0 -> send(sock, from, RtpMidiCodec.clock(ssrc, 1, c.t1, now100(), 0))
                    // they started it: t1 and t3 are theirs, t2 ours, so their clock − ours ≈ (t1 + t3) / 2 − t2
                    2 -> peer?.offset = (c.t1 + c.t3) / 2 - c.t2
                }
            }
            else -> Unit                                                           // OK / NO / RS: we never invite
        }
    }

    private fun midi(p: ByteArray, len: Int, arrived: Long) {
        val peer = peer(RtpMidiCodec.dataSsrc(p))
        peer?.let {
            it.lastHeard = arrived
            it.lastSeq = RtpMidiCodec.dataSeq(p)
            // receiver feedback now and then, so the sender can trim its recovery journal
            if (arrived - it.lastFeedback > 1_000_000_000L) {
                it.lastFeedback = arrived
                runCatching { send(ctrl, it.control, RtpMidiCodec.feedback(ssrc, it.lastSeq)) }
            }
        }
        val ts = RtpMidiCodec.dataTimestamp(p)
        val offset = peer?.offset
        RtpMidiCodec.parseMidi(p, len) { msg, n, delta ->
            listener.onMidi(msg, n, eventTime(ts, delta, offset, arrived))
        }
    }

    /**
     * When the computer sent a message, on our clock: its RTP timestamp (32 bits of its clock, 100 µs
     * ticks) plus the delta, minus the clock offset. Falls back to [arrived] without an offset, or when
     * the answer is implausible (later than the arrival, or more than half a second before it).
     */
    internal fun eventTime(ts: Int, delta: Long, offset: Long?, arrived: Long): Long {
        if (offset == null) return arrived
        val theirNow = arrived / 100_000L + offset
        val ago = (theirNow.toInt() - ts).toLong()                       // wrap-safe 32-bit difference
        val ns = (theirNow - ago + delta - offset) * 100_000L
        return if (ns > arrived + 2_000_000L || ns < arrived - 500_000_000L) arrived else minOf(ns, arrived)
    }

    /** Forget computers that have gone quiet for a minute (they CK every few seconds while connected). */
    private fun prune() {
        val now = clock()
        if (peers.removeAll { now - it.lastHeard > 60_000_000_000L }) listener.onPeers(peerNames)
    }
}
