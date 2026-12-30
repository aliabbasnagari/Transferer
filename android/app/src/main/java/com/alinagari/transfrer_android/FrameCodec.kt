package com.alinagari.transfrer_android

import java.io.ByteArrayOutputStream
import java.util.zip.CRC32

/**
 * Transferer protocol v3, identical to `windows/core/protocol.py`.
 *
 * A message (text or a file) is split into numbered chunks and every picture on screen
 * is one self-contained frame: `[ID x2] [INDEX x2] [TOTAL x2] [LENGTH] [PAYLOAD] [CRC32]`.
 * The sender loops, so the receiver may start at any time, miss frames and see them
 * in any order.
 *
 * The message is `[0] [utf-8 text]` or `[1] [NAME LENGTH] [NAME] [file bytes]`.
 */
object FrameCodec {

    /** Data cells per side: most tolerant. */
    const val STANDARD = 14

    /** About 8x the payload, for files. */
    const val DENSE = 30

    val GRIDS = intArrayOf(STANDARD, DENSE)

    const val MAX_CONTENT_BYTES = 1024 * 1024
    private const val HEADER = 7
    private const val OVERHEAD = HEADER + 4
    private const val MAX_CHUNKS = 0xFFFF

    /** A decoded message; [name] is null for text. */
    class Content(val name: String?, val data: ByteArray)

    fun frameBytes(grid: Int) = grid * grid / 8

    fun payloadSize(grid: Int) = frameBytes(grid) - OVERHEAD

    fun gridOf(frame: ByteArray): Int = GRIDS.first { frameBytes(it) == frame.size }

    /** Fixed LFSR pattern that keeps frames from being mostly one colour. */
    private val mask = IntArray(DENSE * DENSE).also { out ->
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

    /** A received file name is untrusted: keep only a harmless base name. */
    fun safeName(name: String): String {
        val kept = StringBuilder()
        val base = name.replace('\\', '/').substringAfterLast('/')
        var i = 0
        while (i < base.length) {
            val code = base.codePointAt(i)
            i += Character.charCount(code)
            val hidden = when (Character.getType(code).toByte()) {
                Character.CONTROL, Character.FORMAT, Character.SURROGATE,
                Character.PRIVATE_USE, Character.UNASSIGNED -> true
                else -> false
            }
            if (!hidden && (code > 0xFFFF || code.toChar() !in "<>:\"|?*")) kept.appendCodePoint(code)
        }
        var clean = kept.toString().trim('.', ' ')
        if (RESERVED.matches(clean.substringBefore('.').trim())) clean = "_$clean"

        var stem = clean
        var suffix = ""
        val dot = clean.lastIndexOf('.')
        if (dot >= 0 && clean.substring(dot + 1).toByteArray().size <= 20) {
            stem = clean.substring(0, dot)
            suffix = clean.substring(dot)
        }
        while ((stem + suffix).toByteArray().size > 200) {
            stem = stem.substring(0, stem.offsetByCodePoints(stem.length, -1))
        }
        return (stem + suffix).ifEmpty { "received.bin" }
    }

    private val RESERVED = Regex("(?i)CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9]")

    fun packText(text: String): ByteArray = byteArrayOf(0) + text.toByteArray()

    fun packFile(name: String, data: ByteArray): ByteArray {
        require(data.size <= MAX_CONTENT_BYTES) { "File is larger than $MAX_CONTENT_BYTES bytes" }
        val encoded = safeName(name).toByteArray()
        return byteArrayOf(1, encoded.size.toByte()) + encoded + data
    }

    fun unpack(message: ByteArray): Content {
        if (message.size >= 2 && message[0] == 1.toByte()) {
            val end = 2 + (message[1].toInt() and 0xFF)
            if (message.size >= end) {
                val name = safeName(String(message, 2, end - 2, Charsets.UTF_8))
                return Content(name, message.copyOfRange(end, message.size))
            }
        }
        return Content(null, message.copyOfRange(minOf(1, message.size), message.size))
    }

    private fun ByteArray.short(at: Int) =
        ((this[at].toInt() and 0xFF) shl 8) or (this[at + 1].toInt() and 0xFF)

    private fun ByteArray.putShort(at: Int, value: Int) {
        this[at] = (value ushr 8).toByte()
        this[at + 1] = value.toByte()
    }

    fun encodeFrames(message: ByteArray, grid: Int = STANDARD): List<ByteArray> {
        val size = payloadSize(grid)
        require(message.size >= 2) { "Nothing to send" }
        val total = (message.size + size - 1) / size
        require(total <= MAX_CHUNKS && message.size <= MAX_CONTENT_BYTES + 257) {
            "Too large to send; try the dense grid or a smaller file"
        }

        val id = crc32(message) and 0xFFFF
        return List(total) { index ->
            val start = index * size
            val length = minOf(size, message.size - start)
            val frame = ByteArray(frameBytes(grid))
            frame.putShort(0, id)
            frame.putShort(2, index)
            frame.putShort(4, total)
            frame[6] = length.toByte()
            message.copyInto(frame, HEADER, start, start + length)
            val crc = crc32(frame, frame.size - 4)
            for (i in 0 until 4) frame[frame.size - 4 + i] = (crc ushr (24 - 8 * i)).toByte()
            frame
        }
    }

    fun isValidFrame(frame: ByteArray): Boolean {
        if (GRIDS.none { frameBytes(it) == frame.size }) return false
        val length = frame[6].toInt() and 0xFF
        if (frame.short(2) >= frame.short(4) || length !in 1..frame.size - OVERHEAD) return false
        var crc = 0
        for (i in frame.size - 4 until frame.size) crc = (crc shl 8) or (frame[i].toInt() and 0xFF)
        return crc == crc32(frame, frame.size - 4)
    }

    /** Header fields of a valid frame. */
    fun messageId(frame: ByteArray) = frame.short(0)
    fun index(frame: ByteArray) = frame.short(2)
    fun total(frame: ByteArray) = frame.short(4)
    fun chunk(frame: ByteArray): ByteArray =
        frame.copyOfRange(HEADER, HEADER + (frame[6].toInt() and 0xFF))

    /** Row-major cell colours of the data area: true = black. */
    fun frameToCells(frame: ByteArray): BooleanArray {
        val grid = gridOf(frame)
        return BooleanArray(grid * grid) { i ->
            val bit = if (i < frame.size * 8) (frame[i / 8].toInt() shr (7 - i % 8)) and 1 else 0
            (bit xor mask[i]) == 1
        }
    }

    fun cellsToFrame(cells: BooleanArray, grid: Int): ByteArray {
        val frame = ByteArray(frameBytes(grid))
        for (i in 0 until frame.size * 8) {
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
    private var frameSize = 0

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

        val id = FrameCodec.messageId(frame)
        val index = FrameCodec.index(frame)
        val count = FrameCodec.total(frame)
        val chunk = FrameCodec.chunk(frame)

        val known = chunks[index]
        if (id != messageId || count != total || frame.size != frameSize ||
            (known != null && !known.contentEquals(chunk))
        ) {
            reset() // the sender switched to a different message
            messageId = id
            total = count
            frameSize = frame.size
        }
        if (index in chunks) return false

        chunks[index] = chunk
        if (chunks.size == total) {
            val joined = ByteArrayOutputStream()
            for (i in 0 until total) joined.write(chunks.getValue(i))
            val message = joined.toByteArray()
            if (FrameCodec.crc32(message) and 0xFFFF == messageId) data = message else reset()
        }
        return true
    }
}
