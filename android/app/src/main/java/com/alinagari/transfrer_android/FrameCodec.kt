package com.alinagari.transfrer_android

import java.util.zip.CRC32

/**
 * Transferer protocol v2, identical to `windows/core/protocol.py`.
 *
 * A message is split into numbered chunks and every picture on screen is one
 * self-contained frame: `[ID] [INDEX] [TOTAL] [LENGTH] [PAYLOAD x16] [CRC32]`.
 * The sender loops, so the receiver may start at any time, miss frames and see them
 * in any order.
 */
object FrameCodec {

    /** Data cells per side. */
    const val GRID = 14

    /** Cells per side including the black border ring. */
    const val TOTAL = GRID + 2

    const val PAYLOAD_SIZE = 16
    const val FRAME_BYTES = 4 + PAYLOAD_SIZE + 4
    const val MAX_CHUNKS = 255
    const val MAX_MESSAGE_BYTES = MAX_CHUNKS * PAYLOAD_SIZE

    /** Fixed LFSR pattern that keeps frames from being mostly one colour. */
    private val mask = IntArray(GRID * GRID).also { out ->
        var state = 0xACE1
        for (i in out.indices) {
            val bit = state and 1
            state = state ushr 1
            if (bit == 1) state = state xor 0xB400
            out[i] = bit
        }
    }

    fun crc32(data: ByteArray, length: Int = data.size): Int =
        CRC32().apply { update(data, 0, length) }.value.toInt()

    fun encodeFrames(data: ByteArray): List<ByteArray> {
        require(data.isNotEmpty()) { "Message is empty" }
        require(data.size <= MAX_MESSAGE_BYTES) {
            "Message is ${data.size} bytes; the limit is $MAX_MESSAGE_BYTES"
        }

        val id = crc32(data).toByte()
        val total = (data.size + PAYLOAD_SIZE - 1) / PAYLOAD_SIZE
        return List(total) { index ->
            val start = index * PAYLOAD_SIZE
            val length = minOf(PAYLOAD_SIZE, data.size - start)
            val frame = ByteArray(FRAME_BYTES)
            frame[0] = id
            frame[1] = index.toByte()
            frame[2] = total.toByte()
            frame[3] = length.toByte()
            data.copyInto(frame, 4, start, start + length)
            val crc = crc32(frame, FRAME_BYTES - 4)
            for (i in 0 until 4) frame[FRAME_BYTES - 4 + i] = (crc ushr (24 - 8 * i)).toByte()
            frame
        }
    }

    fun isValidFrame(frame: ByteArray): Boolean {
        if (frame.size != FRAME_BYTES) return false
        val index = frame[1].toInt() and 0xFF
        val total = frame[2].toInt() and 0xFF
        val length = frame[3].toInt() and 0xFF
        if (total < 1 || index >= total || length !in 1..PAYLOAD_SIZE) return false
        var crc = 0
        for (i in FRAME_BYTES - 4 until FRAME_BYTES) crc = (crc shl 8) or (frame[i].toInt() and 0xFF)
        return crc == crc32(frame, FRAME_BYTES - 4)
    }

    /** Row-major cell colours of the data area: true = black. */
    fun frameToCells(frame: ByteArray): BooleanArray = BooleanArray(GRID * GRID) { i ->
        val bit = if (i < frame.size * 8) (frame[i / 8].toInt() shr (7 - i % 8)) and 1 else 0
        (bit xor mask[i]) == 1
    }

    fun cellsToFrame(cells: BooleanArray): ByteArray {
        val frame = ByteArray(FRAME_BYTES)
        for (i in 0 until FRAME_BYTES * 8) {
            val bit = (if (cells[i]) 1 else 0) xor mask[i]
            if (bit == 1) frame[i / 8] = (frame[i / 8].toInt() or (0x80 shr (i % 8))).toByte()
        }
        return frame
    }
}

/** Collects frames in any order until the message is whole. Thread safe. */
class Assembler {

    private val chunks = HashMap<Int, ByteArray>()
    private var messageId = -1

    @get:Synchronized
    var total = 0
        private set

    /** The finished message, or null while chunks are missing. */
    @get:Synchronized
    var data: ByteArray? = null
        private set

    @get:Synchronized
    val received: Int
        get() = chunks.size

    @Synchronized
    fun reset() {
        chunks.clear()
        messageId = -1
        total = 0
        data = null
    }

    /** Returns true when the frame contributed a new chunk. */
    @Synchronized
    fun add(frame: ByteArray): Boolean {
        if (data != null || !FrameCodec.isValidFrame(frame)) return false

        val id = frame[0].toInt() and 0xFF
        val index = frame[1].toInt() and 0xFF
        val count = frame[2].toInt() and 0xFF
        val chunk = frame.copyOfRange(4, 4 + (frame[3].toInt() and 0xFF))

        val known = chunks[index]
        if (id != messageId || count != total || (known != null && !known.contentEquals(chunk))) {
            reset() // the sender switched to a different message
            messageId = id
            total = count
        }
        if (index in chunks) return false

        chunks[index] = chunk
        if (chunks.size == total) {
            var message = ByteArray(0)
            for (i in 0 until total) message += chunks.getValue(i)
            if (FrameCodec.crc32(message) and 0xFF == messageId) data = message else reset()
        }
        return true
    }
}
