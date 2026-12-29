package com.alinagari.transfrer_android

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.min

/**
 * Verifies the optical pipeline end to end on the JVM by rendering the same frames the
 * sender draws and decoding them the way the receiver does.
 */
class TransferPipelineTest {

    private val imageWidth = 240
    private val imageHeight = 320

    @Test
    fun detectsGridAndDecodesByte() {
        val frame = renderFrame(0x37)
        val region = GridDecoder.detect(frame.luma, frame.width, frame.height)

        assertNotNull("grid should be detected", region)
        val decoded = GridDecoder.sample(frame.luma, frame.width, frame.height, region!!)
        assertNotNull(decoded)
        assertEquals(0x37, decoded!!.byte)
    }

    @Test
    fun decodesWholeMessage() {
        val message = "Hello, optical world!"
        val encoded = TransferProtocol.encodeMessage(TransferProtocol.textToBytes(message))

        val received = ArrayList<Byte>()
        encoded.forEachIndexed { index, byte ->
            val frame = renderFrame(byte)
            val region = GridDecoder.detect(frame.luma, frame.width, frame.height)
            assertNotNull("grid missing on frame $index", region)
            val decoded = GridDecoder.sample(frame.luma, frame.width, frame.height, region!!)
            assertNotNull("frame $index undecodable", decoded)
            received.add(decoded!!.byte.toByte())
        }

        assertArrayEquals(encoded, received.toByteArray())
    }

    @Test
    fun decodesEveryOrientation() {
        val source = renderFrame(0x5A)
        val cases = listOf(
            GridDecoder.Orientation.NORMAL to source,
            GridDecoder.Orientation.ROT90 to rotateCw(source),
            GridDecoder.Orientation.ROT180 to rotateCw(rotateCw(source)),
            GridDecoder.Orientation.ROT270 to rotateCw(rotateCw(rotateCw(source)))
        )

        for ((orientation, image) in cases) {
            val region = GridDecoder.detect(image.luma, image.width, image.height)
            assertNotNull("no region for $orientation", region)
            val decoded = GridDecoder.sample(
                image.luma,
                image.width,
                image.height,
                region!!,
                orientation
            )
            assertNotNull("undecodable for $orientation", decoded)
            assertEquals(orientation.name, 0x5A, decoded!!.byte)
        }
    }

    @Test
    fun decodesNoisyBlurredFrames() {
        val values = listOf(
            0x00, 0xFF, 0xAA, 0x55, 0x01, 0x80, 0x7F, 0x3C,
            0xC3, 0x96, 0x69, 0x24, 0x1B, 0xE7, 0x5A, 0xA5
        )

        for (seed in 1..3) {
            for (value in values) {
                val frame = renderFrame(value.toByte())
                val degraded = blur(addNoise(frame.luma, seed * 31 + value))
                val region = GridDecoder.detect(degraded, frame.width, frame.height)

                assertNotNull("grid lost for ${value.toString(16)} seed $seed", region)
                val decoded = GridDecoder.sample(degraded, frame.width, frame.height, region!!)
                assertNotNull("undecodable for ${value.toString(16)} seed $seed", decoded)
                assertEquals("byte ${value.toString(16)} seed $seed", value, decoded!!.byte)
            }
        }
    }

    @Test
    fun decodesDimmedFrame() {
        val frame = renderFrame(0x33)
        val dimmed = IntArray(frame.luma.size) { (frame.luma[it] * 0.45f).toInt() }

        val region = GridDecoder.detect(dimmed, frame.width, frame.height)
        assertNotNull(region)
        val decoded = GridDecoder.sample(dimmed, frame.width, frame.height, region!!)
        assertEquals(0x33, decoded!!.byte)
    }

    private fun addNoise(luma: IntArray, seed: Int): IntArray {
        var state = seed * 2654435761u.toInt() or 1
        return IntArray(luma.size) { index ->
            state = state * 1103515245 + 12345
            val noise = ((state ushr 16) and 0xFF) - 128
            (luma[index] + noise / 6).coerceIn(0, 255)
        }
    }

    private fun blur(luma: IntArray): IntArray {
        val width = imageWidth
        val height = imageHeight
        val out = IntArray(luma.size)
        for (y in 0 until height) {
            for (x in 0 until width) {
                var sum = 0
                var count = 0
                for (dy in -1..1) {
                    for (dx in -1..1) {
                        val ny = y + dy
                        val nx = x + dx
                        if (ny in 0 until height && nx in 0 until width) {
                            sum += luma[ny * width + nx]
                            count++
                        }
                    }
                }
                out[y * width + x] = sum / count
            }
        }
        return out
    }

    @Test
    fun endToEndPipelineDecodesMessage() {
        val message = "Hello, optical world! 42"
        val encoded = TransferProtocol.encodeMessage(TransferProtocol.textToBytes(message))
        val stabilizer = ByteStabilizer()
        val receiver = BitGridReceiver()

        var now = 0L
        encoded.forEachIndexed { index, byte ->
            val frame = renderFrame(byte)
            val degraded = blur(addNoise(frame.luma, index + 7))
            val region = GridDecoder.detect(degraded, frame.width, frame.height)
            val decoded = region?.let { GridDecoder.sample(degraded, frame.width, frame.height, it) }

            assertNotNull("frame $index undecodable", decoded)
            val byteValue = decoded!!.byte

            // Roughly five camera samples land on every transmitted frame.
            repeat(5) {
                stabilizer.accept(byteValue, now)?.let { receiver.accept(it, now) }
                now += 35
            }
            now += 140
        }

        assertEquals(BitGridReceiver.State.COMPLETE, receiver.state)
        assertArrayEquals(TransferProtocol.textToBytes(message), receiver.payload)
    }

    @Test
    fun rejectsUniformScreens() {
        val dark = IntArray(imageWidth * imageHeight) { 12 }
        assertNull(GridDecoder.detect(dark, imageWidth, imageHeight))

        val bright = IntArray(imageWidth * imageHeight) { 245 }
        assertNull(GridDecoder.detect(bright, imageWidth, imageHeight))
    }

    @Test
    fun receiverDecodesEncodedMessage() {
        val message = "Transfer works"
        val encoded = TransferProtocol.encodeMessage(TransferProtocol.textToBytes(message))
        val receiver = BitGridReceiver()

        encoded.forEach { receiver.accept(it.toInt()) }

        assertEquals(BitGridReceiver.State.COMPLETE, receiver.state)
        assertArrayEquals(
            TransferProtocol.textToBytes(message),
            receiver.payload
        )
    }

    @Test
    fun receiverReportsChecksumFailure() {
        val encoded = TransferProtocol.encodeMessage(TransferProtocol.textToBytes("data"))
        val corrupted = encoded.copyOf()
        corrupted[corrupted.size - 1] = (corrupted[corrupted.size - 1] + 1).toByte()

        val receiver = BitGridReceiver()
        corrupted.forEach { receiver.accept(it.toInt()) }

        assertEquals(BitGridReceiver.State.ERROR, receiver.state)
        assertNotNull(receiver.error)
    }

    @Test
    fun receiverIgnoresStrayBytes() {
        val encoded = TransferProtocol.encodeMessage(TransferProtocol.textToBytes("ok"))
        val receiver = BitGridReceiver()

        receiver.accept(0x01)
        receiver.accept(0x99)
        assertEquals(BitGridReceiver.State.WAITING, receiver.state)

        encoded.forEach { receiver.accept(it.toInt()) }
        assertEquals(BitGridReceiver.State.COMPLETE, receiver.state)
    }

    @Test
    fun stabilizerEmitsOneBytePerChangedFrame() {
        val frames = listOf(0xAA, 0x55, 0x03, 0x41, 0x42, 0x43, 0x7E, 0x10)

        val emitted = playFrames(ByteStabilizer(), frames, frameDurationMs = 180)

        assertEquals(frames, emitted)
    }

    @Test
    fun stabilizerRecoversRepeatedBytes() {
        val stabilizer = ByteStabilizer()
        val frames = listOf(0x48, 0x69, 0x41, 0x41, 0x41, 0x41, 0x4F)

        val emitted = playFrames(stabilizer, frames, frameDurationMs = 180)

        assertEquals(frames, emitted)
    }

    @Test
    fun stabilizerRecoversRepeatedBytesAtFastAndSlowSpeeds() {
        val frames = listOf(0x48, 0x41, 0x41, 0x41, 0x4F)

        assertEquals(frames, playFrames(ByteStabilizer(), frames, frameDurationMs = 120))
        assertEquals(frames, playFrames(ByteStabilizer(), frames, frameDurationMs = 300))
    }

    @Test
    fun stabilizerCollapsesTheSyncPreamble() {
        // Repeated bytes before the frame period is learned are collapsed. This is harmless
        // because the receiver only needs one sync byte before the start delimiter.
        val frames = listOf(0xAA, 0xAA, 0xAA, 0x55, 0x05, 0x48, 0x65, 0x6C, 0x6C, 0x6F)

        val emitted = playFrames(ByteStabilizer(), frames, frameDurationMs = 180)

        assertTrue(emitted.containsAll(listOf(0xAA, 0x55, 0x05, 0x48, 0x65, 0x6C, 0x6F)))
        assertEquals(1, emitted.count { it == 0xAA })
    }

    private fun playFrames(
        stabilizer: ByteStabilizer,
        frames: List<Int>,
        frameDurationMs: Int,
        sampleIntervalMs: Int = 35
    ): List<Int> {
        val emitted = ArrayList<Int>()
        var now = 0L
        frames.forEach { byte ->
            val frameEnd = now + frameDurationMs
            while (now < frameEnd) {
                stabilizer.accept(byte, now)?.let { emitted.add(it) }
                now += sampleIntervalMs
            }
        }
        return emitted
    }

    @Test
    fun stabilizerCollapsesSamplesWithinOneFrame() {
        val stabilizer = ByteStabilizer()
        val emitted = ArrayList<Int>()
        var now = 0L
        val frameEnd = 180L
        while (now < frameEnd) {
            stabilizer.accept(0x41, now)?.let { emitted.add(it) }
            now += 35
        }

        assertEquals(1, emitted.size)
    }

    private class Rendered(val luma: IntArray, val width: Int, val height: Int)

    /** Draws the frame the way [BitGridView] does, on a dark screen background. */
    private fun renderFrame(byte: Byte): Rendered {
        val cols = GridDecoder.COLS
        val rows = GridDecoder.ROWS
        val luma = IntArray(imageWidth * imageHeight) { 10 }

        val padding = 12f
        val availableWidth = imageWidth - 2 * padding
        val availableHeight = imageHeight - 2 * padding
        val cellSize = min(availableWidth / cols, availableHeight / rows).toInt()
        val gridWidth = cellSize * cols
        val gridHeight = cellSize * rows
        val startX = ((imageWidth - gridWidth) / 2f).toInt()
        val startY = ((imageHeight - gridHeight) / 2f).toInt()

        for (row in 0 until rows) {
            for (col in 0 until cols) {
                val bitIndex = row * cols + col
                val isBlack = bitIndex < 8 && ((byte.toInt() shr (7 - bitIndex)) and 1) == 1
                val value = if (isBlack) 0 else 255
                fillRect(
                    luma,
                    startX + col * cellSize,
                    startY + row * cellSize,
                    cellSize,
                    cellSize,
                    value
                )
            }
        }

        val stroke = (cellSize * 0.07f).toInt().coerceAtLeast(1)
        drawFrame(luma, startX, startY, gridWidth, gridHeight, stroke)

        return Rendered(luma, imageWidth, imageHeight)
    }

    private fun fillRect(
        luma: IntArray,
        left: Int,
        top: Int,
        width: Int,
        height: Int,
        value: Int
    ) {
        for (y in top until top + height) {
            if (y < 0 || y >= imageHeight) continue
            for (x in left until left + width) {
                if (x < 0 || x >= imageWidth) continue
                luma[y * imageWidth + x] = value
            }
        }
    }

    private fun drawFrame(
        luma: IntArray,
        left: Int,
        top: Int,
        width: Int,
        height: Int,
        stroke: Int
    ) {
        fillRect(luma, left - stroke, top - stroke, width + 2 * stroke, stroke, 255)
        fillRect(luma, left - stroke, top + height, width + 2 * stroke, stroke, 255)
        fillRect(luma, left - stroke, top, stroke, height, 255)
        fillRect(luma, left + width, top, stroke, height, 255)
    }

    private fun rotateCw(frame: Rendered): Rendered {
        val width = frame.height
        val height = frame.width
        val luma = IntArray(width * height)
        for (y in 0 until frame.height) {
            for (x in 0 until frame.width) {
                luma[x * width + (frame.height - 1 - y)] = frame.luma[y * frame.width + x]
            }
        }
        return Rendered(luma, width, height)
    }
}