package com.alinagari.transfrer_android

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Renders what the sender draws, "photographs" it badly and decodes it again. */
class TransferPipelineTest {

    private val width = 720
    private val height = 1280

    private class Photo(val luma: IntArray, val frame: ByteArray?)

    @Test
    fun matchesPythonVector() {
        // Printed by windows/core/protocol.py for the same message.
        val hex = FrameCodec.encodeFrames("Transferer v2".toByteArray())[0]
            .joinToString("") { "%02x".format(it) }
        assertEquals("ab00010d5472616e7366657265722076320000002cfd36f8", hex)
    }

    @Test
    fun assemblesOutOfOrderWithDuplicates() {
        val message = ByteArray(700) { it.toByte() }
        val frames = FrameCodec.encodeFrames(message)
        val assembler = Assembler()
        (frames + frames).shuffled(Random(1)).forEach { assembler.add(it) }
        assertArrayEquals(message, assembler.data)
    }

    @Test
    fun rejectsCorruptFrame() {
        val frame = FrameCodec.encodeFrames("hello".toByteArray())[0]
        frame[6] = (frame[6].toInt() xor 1).toByte()
        assertFalse(Assembler().add(frame))
    }

    @Test
    fun readsTiltedRotatedAndMirroredFramesAmongClutter() {
        val random = Random(7)
        val decoder = GridDecoder()
        val attempts = 120
        var read = 0
        repeat(attempts) { i ->
            val sent = FrameCodec.encodeFrames(random.nextBytes(16))[0]
            val photo = photograph(sent, random, mirrored = i % 4 == 0)
            val found = decoder.decode(photo.luma, width, height)?.frame
            if (found != null) {
                assertArrayEquals("accepted a wrong frame", sent, found)
                read++
            }
        }
        println("read $read/$attempts degraded pictures")
        assertTrue("only read $read/$attempts", read >= attempts * 95 / 100)
    }

    @Test
    fun noDataFromClutter() {
        val random = Random(3)
        val decoder = GridDecoder()
        repeat(40) {
            val photo = photograph(null, random, mirrored = false)
            assertNull(decoder.decode(photo.luma, width, height)?.frame)
        }
    }

    private fun photograph(frame: ByteArray?, random: Random, mirrored: Boolean): Photo {
        val background = random.nextInt(40, 200)
        val scene = IntArray(width * height) { background }
        repeat(25) {
            val x0 = random.nextInt(width)
            val y0 = random.nextInt(height)
            val w = random.nextInt(20, 300)
            val h = random.nextInt(20, 400)
            val shade = random.nextInt(256)
            for (y in y0 until minOf(height, y0 + h)) {
                for (x in x0 until minOf(width, x0 + w)) scene[y * width + x] = shade
            }
        }
        if (frame != null) draw(scene, frame, random)

        val dim = 0.7 + random.nextDouble() * 0.5
        val out = IntArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                var sum = 0
                for (dy in -1..1) {
                    for (dx in -1..1) {
                        sum += scene[(y + dy).coerceIn(0, height - 1) * width + (x + dx).coerceIn(0, width - 1)]
                    }
                }
                val value = sum / 9 * (dim + 0.3 * x / width) + random.nextInt(-10, 11)
                out[y * width + if (mirrored) width - 1 - x else x] = value.toInt().coerceIn(0, 255)
            }
        }
        return Photo(out, frame)
    }

    /** Paints the frame and its quiet zone at a random angle with uneven corners. */
    private fun draw(scene: IntArray, frame: ByteArray, random: Random) {
        val cells = FrameCodec.frameToCells(frame)
        val side = FrameCodec.TOTAL + 2
        val half = 170 + random.nextDouble() * 120
        val angle = random.nextDouble() * 2 * Math.PI
        val cx = width / 2.0
        val cy = height / 2.0
        val quad = listOf(-1.0 to -1.0, 1.0 to -1.0, 1.0 to 1.0, -1.0 to 1.0).map { (dx, dy) ->
            val x = dx * half * cos(angle) - dy * half * sin(angle)
            val y = dx * half * sin(angle) + dy * half * cos(angle)
            Pair(
                cx + x + (random.nextDouble() - 0.5) * 0.16 * half,
                cy + y + (random.nextDouble() - 0.5) * 0.16 * half
            )
        }

        // Inverse bilinear lookup by sampling the source densely.
        val steps = side * 48
        for (j in 0 until steps) {
            val v = (j + 0.5) / steps
            for (i in 0 until steps) {
                val u = (i + 0.5) / steps
                val x = (quad[0].first * (1 - u) + quad[1].first * u) * (1 - v) +
                    (quad[3].first * (1 - u) + quad[2].first * u) * v
                val y = (quad[0].second * (1 - u) + quad[1].second * u) * (1 - v) +
                    (quad[3].second * (1 - u) + quad[2].second * u) * v
                val col = (u * side).toInt() - 1
                val row = (v * side).toInt() - 1
                val black = when {
                    row !in 0 until FrameCodec.TOTAL || col !in 0 until FrameCodec.TOTAL -> false
                    row == 0 || col == 0 || row == FrameCodec.TOTAL - 1 || col == FrameCodec.TOTAL - 1 -> true
                    else -> cells[(row - 1) * FrameCodec.GRID + col - 1]
                }
                scene[y.toInt().coerceIn(0, height - 1) * width + x.toInt().coerceIn(0, width - 1)] =
                    if (black) 25 else 230
            }
        }
    }
}
