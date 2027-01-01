package com.alinagari.transfrer_android

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.zip.CRC32
import java.util.zip.DataFormatException
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * Transferer protocol v4, identical to `windows/core/protocol.py`.
 *
 * A message (text or a file) is cut into K equal blocks and sent as an endless stream of
 * QR codes using a fountain code: frames 0..K-1 carry the blocks themselves and every
 * later frame carries the XOR of a pseudo-random half of them. Any K frames, plus usually
 * one or two more, rebuild the message, whichever frames they are.
 *
 * Each QR code holds
 * `[0xF4] [MESSAGE CRC32] [MESSAGE LENGTH] [SEQUENCE] [BLOCK] [FRAME CRC32]`.
 * The message is `[0] [body]` or `[1] [zlib-compressed body]`, and the body is
 * `[0] [utf-8 text]` or `[1] [NAME LENGTH] [NAME] [file bytes]`.
 */
object FrameCodec {

    /** Bytes per QR code, chosen to fit QR versions 10, 20 and 25 at error level L. */
    const val FRAME_SMALL = 250
    const val FRAME_MEDIUM = 850
    const val FRAME_LARGE = 1260

    const val MAX_CONTENT_BYTES = 1024 * 1024
    private const val MAX_BODY = MAX_CONTENT_BYTES + 2 + 255
    const val MAX_MESSAGE_BYTES = 1 + MAX_BODY

    /** Bounds the receiver's work for a forged header. */
    const val MAX_BLOCKS = 5000

    private const val MAGIC = 0xF4.toByte()
    private const val HEADER = 13
    const val OVERHEAD = HEADER + 4

    /** A decoded message; [name] is null for text. */
    class Content(val name: String?, val data: ByteArray)

    /** [crc] and [length] describe the whole message. */
    class Frame(val crc: Int, val length: Int, val sequence: Int, val block: ByteArray)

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

    private fun compress(body: ByteArray): ByteArray {
        val deflater = Deflater()
        deflater.setInput(body)
        deflater.finish()
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (!deflater.finished()) out.write(buffer, 0, deflater.deflate(buffer))
        deflater.end()
        return if (out.size() < body.size) byteArrayOf(1) + out.toByteArray()
        else byteArrayOf(0) + body
    }

    private fun decompress(data: ByteArray, offset: Int): ByteArray {
        val inflater = Inflater()
        try {
            inflater.setInput(data, offset, data.size - offset)
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (!inflater.finished()) {
                val count = inflater.inflate(buffer)
                require(count > 0 || inflater.finished()) { "Damaged data" }
                out.write(buffer, 0, count)
                require(out.size() <= MAX_BODY) { "Oversized data" }
            }
            return out.toByteArray()
        } catch (e: DataFormatException) {
            throw IllegalArgumentException("Damaged data", e)
        } finally {
            inflater.end()
        }
    }

    fun packText(text: String): ByteArray {
        val data = text.toByteArray()
        require(data.size <= MAX_CONTENT_BYTES) { "Text is longer than $MAX_CONTENT_BYTES bytes" }
        return compress(byteArrayOf(0) + data)
    }

    fun packFile(name: String, data: ByteArray): ByteArray {
        require(data.size <= MAX_CONTENT_BYTES) { "File is larger than $MAX_CONTENT_BYTES bytes" }
        val encoded = safeName(name).toByteArray()
        return compress(byteArrayOf(1, encoded.size.toByte()) + encoded + data)
    }

    /** Throws [IllegalArgumentException] for a damaged or oversized message. */
    fun unpack(message: ByteArray): Content {
        require(message.isNotEmpty()) { "Empty message" }
        val body = if (message[0] == 1.toByte()) decompress(message, 1)
        else message.copyOfRange(1, message.size)
        if (body.size >= 2 && body[0] == 1.toByte()) {
            val end = 2 + (body[1].toInt() and 0xFF)
            if (body.size >= end) {
                val name = safeName(String(body, 2, end - 2, Charsets.UTF_8))
                return Content(name, body.copyOfRange(end, body.size))
            }
        }
        return Content(null, body.copyOfRange(minOf(1, body.size), body.size))
    }

    /** Which blocks a frame XORs together: bit i of word i / 64 means block i. */
    fun blockMask(crc: Int, sequence: Int, total: Int): LongArray {
        val mask = LongArray((total + 63) / 64)
        val index = sequence.toLong() and 0xFFFFFFFFL
        if (index < total) {
            mask[sequence / 64] = 1L shl (sequence % 64)
            return mask
        }
        var state = (crc.toLong() shl 32) or index
        for (word in mask.indices) { // splitmix64
            state += 0x9E3779B97F4A7C15uL.toLong()
            var z = (state xor (state ushr 30)) * 0xBF58476D1CE4E5B9uL.toLong()
            z = (z xor (z ushr 27)) * 0x94D049BB133111EBuL.toLong()
            mask[word] = z xor (z ushr 31)
        }
        if (total % 64 != 0) mask[mask.size - 1] = mask.last() and ((1L shl (total % 64)) - 1)
        if (mask.all { it == 0L }) {
            val only = (index % total).toInt()
            mask[only / 64] = 1L shl (only % 64)
        }
        return mask
    }

    /** The parts of a Transferer frame, or null for anything else. */
    fun parse(frame: ByteArray): Frame? {
        val size = frame.size - OVERHEAD
        if (size < 1 || frame[0] != MAGIC) return null
        val buffer = ByteBuffer.wrap(frame)
        if (buffer.getInt(frame.size - 4) != crc32(frame, frame.size - 4)) return null
        val length = buffer.getInt(5)
        if (length !in 1..MAX_MESSAGE_BYTES || (length + size - 1) / size > MAX_BLOCKS) return null
        return Frame(
            buffer.getInt(1), length, buffer.getInt(9),
            frame.copyOfRange(HEADER, frame.size - 4)
        )
    }

    /** Bytes as longs, zero padded, so blocks can be XORed eight bytes at a time. */
    fun toWords(data: ByteArray, from: Int, length: Int, words: Int): LongArray {
        val padded = ByteArray(words * 8)
        data.copyInto(padded, 0, from, minOf(data.size, from + length))
        val buffer = ByteBuffer.wrap(padded)
        return LongArray(words) { buffer.getLong(it * 8) }
    }

    fun buildFrame(crc: Int, length: Int, sequence: Int, block: LongArray, blockSize: Int): ByteArray {
        val bytes = ByteBuffer.allocate(block.size * 8)
        for (word in block) bytes.putLong(word)
        val frame = ByteBuffer.allocate(blockSize + OVERHEAD)
        frame.put(MAGIC).putInt(crc).putInt(length).putInt(sequence).put(bytes.array(), 0, blockSize)
        frame.putInt(crc32(frame.array(), frame.position()))
        return frame.array()
    }
}

internal fun LongArray.xorWith(other: LongArray) {
    for (i in indices) this[i] = this[i] xor other[i]
}

/** Calls [action] with the position of every set bit, lowest first. */
internal inline fun LongArray.forEachBit(action: (Int) -> Unit) {
    for (word in indices) {
        var bits = this[word]
        while (bits != 0L) {
            action(word * 64 + java.lang.Long.numberOfTrailingZeros(bits))
            bits = bits and (bits - 1)
        }
    }
}

/** Makes any frame of one message on demand. */
class Encoder(message: ByteArray, frameSize: Int = FrameCodec.FRAME_MEDIUM) {

    init {
        require(message.isNotEmpty()) { "Nothing to send" }
        require(message.size <= FrameCodec.MAX_MESSAGE_BYTES) { "Too large to send" }
    }

    /** A message that fits one code gets a code no bigger than it needs. */
    val blockSize = minOf(frameSize - FrameCodec.OVERHEAD, message.size)

    /** Blocks the receiver needs. */
    val total = (message.size + blockSize - 1) / blockSize

    private val length = message.size
    private val crc = FrameCodec.crc32(message)
    private val words = (blockSize + 7) / 8
    private val blocks: List<LongArray>

    init {
        require(total <= FrameCodec.MAX_BLOCKS) { "Too large for this code size; pick a bigger one" }
        blocks = List(total) { FrameCodec.toWords(message, it * blockSize, blockSize, words) }
    }

    fun frame(sequence: Int): ByteArray {
        val value = LongArray(words)
        FrameCodec.blockMask(crc, sequence, total).forEachBit { value.xorWith(blocks[it]) }
        return FrameCodec.buildFrame(crc, length, sequence, value, blockSize)
    }
}

/** Collects frames until they determine the message (Gaussian elimination). Thread safe. */
class Assembler {

    private var crc = 0
    private var length = 0
    private var masks = arrayOfNulls<LongArray>(0)  // indexed by lowest set bit
    private var values = arrayOfNulls<LongArray>(0)

    /** Blocks needed. */
    @get:Synchronized
    var total = 0
        private set

    @get:Synchronized
    var blockSize = 0
        private set

    /** Independent blocks collected so far. */
    @get:Synchronized
    var received = 0
        private set

    /** The finished message, or null while blocks are missing. */
    @get:Synchronized
    var data: ByteArray? = null
        private set

    @Synchronized
    fun reset() {
        masks = arrayOfNulls(0)
        values = arrayOfNulls(0)
        total = 0
        blockSize = 0
        received = 0
        data = null
    }

    /** Returns true when the frame told us something new. */
    @Synchronized
    fun add(frame: ByteArray): Boolean {
        if (data != null) return false
        val parsed = FrameCodec.parse(frame) ?: return false

        if (total == 0 || parsed.crc != crc || parsed.length != length ||
            parsed.block.size != blockSize
        ) {
            reset() // the sender switched to a different message
            crc = parsed.crc
            length = parsed.length
            blockSize = parsed.block.size
            total = (length + blockSize - 1) / blockSize
            masks = arrayOfNulls(total)
            values = arrayOfNulls(total)
        }

        val mask = FrameCodec.blockMask(crc, parsed.sequence, total)
        val value = FrameCodec.toWords(parsed.block, 0, blockSize, (blockSize + 7) / 8)
        var word = 0
        while (word < mask.size) {
            if (mask[word] == 0L) {
                word++
                continue
            }
            val pivot = word * 64 + java.lang.Long.numberOfTrailingZeros(mask[word])
            val known = masks[pivot]
            if (known == null) {
                masks[pivot] = mask
                values[pivot] = value
                received++
                if (received == total) solve()
                return true
            }
            mask.xorWith(known)
            value.xorWith(values[pivot]!!)
        }
        return false
    }

    private fun solve() {
        for (pivot in total - 1 downTo 0) {
            val value = values[pivot]!!
            // The other bits are higher blocks, which are already solved.
            masks[pivot]!!.forEachBit { if (it != pivot) value.xorWith(values[it]!!) }
        }
        val out = ByteBuffer.allocate(total * blockSize)
        for (pivot in 0 until total) {
            val bytes = ByteBuffer.allocate((blockSize + 7) / 8 * 8)
            for (word in values[pivot]!!) bytes.putLong(word)
            out.put(bytes.array(), 0, blockSize)
        }
        val message = out.array().copyOf(length)
        if (FrameCodec.crc32(message) == crc) data = message else reset()
    }
}
