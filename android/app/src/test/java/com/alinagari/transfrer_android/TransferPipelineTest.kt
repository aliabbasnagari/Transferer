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
    fun matchesPythonVectors() {
        // Printed by windows/core/protocol.py for the same message.
        val message = FrameCodec.packFile("a.txt", "Transferer v3".toByteArray())
        fun hex(grid: Int) = FrameCodec.encodeFrames(message, grid)[0]
            .joinToString("") { "%02x".format(it) }
        assertEquals("83f8000000020d0105612e7478745472616e736605b46ad2", hex(FrameCodec.STANDARD))
        assertEquals(
            "83f800000001140105612e7478745472616e736665726572207633" + "0".repeat(162) + "7da81e03",
            hex(FrameCodec.DENSE)
        )
    }

    @Test
    fun assemblesFilesOutOfOrderWithDuplicates() {
        val data = ByteArray(10_000) { (it * 31).toByte() }
        for (grid in FrameCodec.GRIDS) {
            val frames = FrameCodec.encodeFrames(FrameCodec.packFile("a.bin", data), grid)
            val assembler = Assembler()
            (frames + frames).shuffled(Random(1)).forEach { assembler.add(it) }
            val content = FrameCodec.unpack(assembler.data!!)
            assertEquals("a.bin", content.name)
            assertArrayEquals(data, content.data)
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

    @Test
    fun rejectsCorruptFrame() {
        val frame = FrameCodec.encodeFrames(FrameCodec.packText("hello"))[0]
        frame[8] = (frame[8].toInt() xor 1).toByte()
        assertFalse(Assembler().add(frame))
    }

    @Test
    fun readsStandardGrid() = readDegraded(FrameCodec.STANDARD, 95)

    @Test
    fun readsDenseGrid() = readDegraded(FrameCodec.DENSE, 90)

    private fun readDegraded(grid: Int, percent: Int) {
        val random = Random(7)
        val decoder = GridDecoder()
        val attempts = 120
        var read = 0
        repeat(attempts) { i ->
            val data = random.nextBytes(FrameCodec.payloadSize(grid))
            val sent = FrameCodec.encodeFrames(data, grid)[0]
            val photo = photograph(sent, random, mirrored = i % 4 == 0)
            val found = decoder.decode(photo.luma, width, height)?.frame
            if (found != null) {
                assertArrayEquals("accepted a wrong frame", sent, found)
                read++
            }
        }
        println("$grid: read $read/$attempts degraded pictures")
        assertTrue("$grid: only read $read/$attempts", read >= attempts * percent / 100)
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
        val grid = FrameCodec.gridOf(frame)
        val total = grid + 2
        val side = total + 2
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

        // Project like a real camera does: the homography from the unit square.
        val (q0, q1, q2, q3) = quad
        val dx1 = q1.first - q2.first
        val dy1 = q1.second - q2.second
        val dx2 = q3.first - q2.first
        val dy2 = q3.second - q2.second
        val sx = q0.first - q1.first + q2.first - q3.first
        val sy = q0.second - q1.second + q2.second - q3.second
        val det = dx1 * dy2 - dx2 * dy1
        val g = (sx * dy2 - dx2 * sy) / det
        val k = (dx1 * sy - sx * dy1) / det

        val steps = side * 48
        for (j in 0 until steps) {
            val v = (j + 0.5) / steps
            for (i in 0 until steps) {
                val u = (i + 0.5) / steps
                val w = g * u + k * v + 1
                val x = ((q1.first - q0.first + g * q1.first) * u +
                    (q3.first - q0.first + k * q3.first) * v + q0.first) / w
                val y = ((q1.second - q0.second + g * q1.second) * u +
                    (q3.second - q0.second + k * q3.second) * v + q0.second) / w
                val col = (u * side).toInt() - 1
                val row = (v * side).toInt() - 1
                val black = when {
                    row !in 0 until total || col !in 0 until total -> false
                    row == 0 || col == 0 || row == total - 1 || col == total - 1 -> true
                    else -> cells[(row - 1) * grid + col - 1]
                }
                scene[y.toInt().coerceIn(0, height - 1) * width + x.toInt().coerceIn(0, width - 1)] =
                    if (black) 25 else 230
            }
        }
    }
}
