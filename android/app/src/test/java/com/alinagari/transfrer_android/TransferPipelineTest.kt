package com.alinagari.transfrer_android

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger
import java.security.MessageDigest
import java.util.zip.Deflater
import kotlin.random.Random

/** The protocol: fountain code, compression and agreement with the Python side. */
class TransferPipelineTest {

    private fun hex(data: ByteArray) = data.joinToString("") { "%02x".format(it) }

    private fun bytes(hex: String) =
        ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    private fun randomFile(size: Int) = FrameCodec.packFile("a.bin", Random(5).nextBytes(size))

    /** Feeds frames until complete; returns the number used. */
    private fun transfer(encoder: Encoder, sequences: Sequence<Int>, into: Assembler): Int {
        var used = 0
        for (sequence in sequences) {
            into.add(encoder.frame(sequence))
            used++
            if (into.data != null) break
        }
        return used
    }

    /** The same values are asserted in test_protocol.py. */
    @Test
    fun matchesPythonByteForByte() {
        val message = byteArrayOf(0, 0) + ByteArray(200) { it.toByte() }
        val encoder = Encoder(message, 40)
        assertEquals(9, encoder.total)
        assertEquals(
            "f4c4c8e7d2000000ca000000022c2d2e2f303132333435363738393a3b3c3d3e3f404142e96e53a6",
            hex(encoder.frame(2))
        )
        assertEquals(
            "f4c4c8e7d2000000ca000000142c2c242d363708011a1b6c555e5f50a9a2a37c740c0c14c849e0a7",
            hex(encoder.frame(20))
        )
        val digest = MessageDigest.getInstance("SHA-256")
        for (sequence in 0 until 40) digest.update(encoder.frame(sequence))
        assertEquals(
            "04d77a6a01f12f8df58a5231df95b910f73428ebe13c47ffb83b0d9da8fd752a",
            hex(digest.digest())
        )

        var mask = BigInteger.ZERO
        FrameCodec.blockMask(0xDEADBEEF.toInt(), 1000, 200).forEachBit { mask = mask.setBit(it) }
        assertEquals(BigInteger("2d36fa7b8d15c7b6ca160d70c60beaf1364f7d3d1ded7c2712", 16), mask)
    }

    @Test
    fun readsMessagesPackedByPython() {
        val file = FrameCodec.unpack(bytes("01789c63e4c8cb2f49d52ba928494c4a862085a1cd0200c4c04ab6"))
        assertEquals("note.txt", file.name)
        assertEquals("abcabcabc ".repeat(20), String(file.data))
        val text = FrameCodec.unpack(bytes("00006869"))
        assertNull(text.name)
        assertEquals("hi", String(text.data))
    }

    @Test
    fun lossesAndLateStartCostOnlyTheFramesLost() {
        val message = randomFile(60_000)
        val encoder = Encoder(message)
        val random = Random(1)
        val extra = List(20) {
            val start = random.nextInt(2 * encoder.total)
            val heard = (start until start + 20 * encoder.total).asSequence()
                .filter { random.nextDouble() > 0.4 }
            val assembler = Assembler()
            val used = transfer(encoder, heard, assembler)
            assertArrayEquals(message, assembler.data)
            used - encoder.total
        }
        assertTrue("extra frames: $extra", extra.max() <= 12)
    }

    @Test
    fun largestFileInTheSmallestCodes() {
        val data = Random(3).nextBytes(FrameCodec.MAX_CONTENT_BYTES)
        val encoder = Encoder(FrameCodec.packFile("big", data), FrameCodec.FRAME_SMALL)
        val assembler = Assembler()
        // Joining late means every frame is a mix: the slowest case to solve.
        val started = System.currentTimeMillis()
        transfer(encoder, generateSequence(encoder.total) { it + 1 }, assembler)
        println("1 MB from ${encoder.total} mixed blocks solved in ${System.currentTimeMillis() - started} ms")
        assertArrayEquals(data, FrameCodec.unpack(assembler.data!!).data)
        assertThrows(IllegalArgumentException::class.java) {
            FrameCodec.packFile("big", ByteArray(FrameCodec.MAX_CONTENT_BYTES + 1))
        }
    }

    @Test
    fun corruptForeignAndForgedFramesAreRejected() {
        val frame = Encoder(FrameCodec.packText("hello")).frame(0)
        frame[14] = (frame[14].toInt() xor 1).toByte()
        assertFalse(Assembler().add(frame))
        assertNull(FrameCodec.parse("https://example.com/some-other-qr-code".toByteArray()))
        // A header claiming 2 GB must not be believed.
        val forged = FrameCodec.buildFrame(0, Int.MAX_VALUE, 0, longArrayOf(0), 1)
        assertNull(FrameCodec.parse(forged))
    }

    @Test
    fun newMessageReplacesAPartialOne() {
        val assembler = Assembler()
        assembler.add(Encoder(randomFile(3_000)).frame(0))
        assembler.add(Encoder(FrameCodec.packText("second")).frame(0))
        assertEquals("second", String(FrameCodec.unpack(assembler.data!!).data))
    }

    @Test
    fun compressibleDataShrinksAndBombsAreRefused() {
        val text = "the same line again\n".repeat(500)
        assertTrue(FrameCodec.packText(text).size < 200)
        assertEquals(text, String(FrameCodec.unpack(FrameCodec.packText(text)).data))

        val deflater = Deflater()
        deflater.setInput(ByteArray(20 * FrameCodec.MAX_CONTENT_BYTES))
        deflater.finish()
        val packed = ByteArray(100_000)
        val size = deflater.deflate(packed)
        assertThrows(IllegalArgumentException::class.java) {
            FrameCodec.unpack(byteArrayOf(1) + packed.copyOf(size))
        }
        assertThrows(IllegalArgumentException::class.java) {
            FrameCodec.unpack(byteArrayOf(1) + "not zlib".toByteArray())
        }
    }

    @Test
    fun hostileFileNamesAreNeutralised() {
        assertEquals("evil.exe", FrameCodec.safeName("..\\..\\Windows\\evil.exe"))
        assertEquals("passwd", FrameCodec.safeName("/etc/passwd"))
        assertEquals("_con.txt", FrameCodec.safeName("con.txt"))
        assertEquals("agpj.exe", FrameCodec.safeName("a\u202egpj.exe"))
        assertEquals("received.bin", FrameCodec.safeName(".."))
        assertTrue(FrameCodec.safeName("x".repeat(500) + ".zip").toByteArray().size <= 200)
    }
}
