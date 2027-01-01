package com.alinagari.transfrer_android

import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.Rect
import androidx.camera.core.ImageInfo
import androidx.camera.core.ImageProxy
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import java.lang.reflect.Proxy
import java.nio.ByteBuffer
import kotlin.random.Random

/** Draws codes as the sender does and reads them back with the camera decoder. */
@RunWith(AndroidJUnit4::class)
class QrTransferTest {

    private inline fun <reified T> fake(crossinline answer: (String) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
            answer(method.name)
        } as T

    /** A camera frame showing [picture] magnified [scale] times, its top left at ([left], [top]). */
    private fun cameraFrame(
        picture: Bitmap?, scale: Int, left: Int, top: Int, rotation: Int
    ): ImageProxy {
        val width = 1920
        val height = 1080
        val rowStride = width + 64 // sensors often pad their rows
        val luma = ByteBuffer.allocateDirect(rowStride * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                var value = 120
                if (picture != null) {
                    val px = Math.floorDiv(x - left, scale)
                    val py = Math.floorDiv(y - top, scale)
                    if (px in 0 until picture.width && py in 0 until picture.height) {
                        value = picture.getPixel(px, py) and 0xFF
                    }
                }
                luma.put(y * rowStride + x, value.toByte())
            }
        }
        val plane = fake<ImageProxy.PlaneProxy> { name ->
            when (name) {
                "getBuffer" -> luma
                "getRowStride" -> rowStride
                else -> 1
            }
        }
        val info = fake<ImageInfo> { if (it == "getRotationDegrees") rotation else null }
        return fake<ImageProxy> { name ->
            when (name) {
                "getFormat" -> ImageFormat.YUV_420_888
                "getWidth" -> width
                "getHeight" -> height
                "getCropRect" -> Rect(0, 0, width, height)
                "getPlanes" -> arrayOf(plane)
                "getImageInfo" -> info
                else -> null
            }
        }
    }

    private fun assertBounds(expected: IntArray, corners: FloatArray) {
        val xs = corners.filterIndexed { i, _ -> i % 2 == 0 }
        val ys = corners.filterIndexed { i, _ -> i % 2 == 1 }
        val actual = floatArrayOf(xs.min(), ys.min(), xs.max(), ys.max())
        for (i in 0 until 4) assertEquals("bound $i", expected[i].toFloat(), actual[i], 12f)
    }

    @Test
    fun codesUseTheIntendedVersions() {
        val message = FrameCodec.packFile("a.bin", Random(1).nextBytes(20_000))
        val sizes = mapOf(
            FrameCodec.FRAME_SMALL to 57, FrameCodec.FRAME_MEDIUM to 97, FrameCodec.FRAME_LARGE to 117
        )
        for ((frameSize, modules) in sizes) {
            assertEquals(modules + 8, QrView.render(Encoder(message, frameSize).frame(0)).width)
        }
    }

    @Test
    fun aFileSurvivesTheWholePipelineUprightAndRotated() {
        val content = Random(2).nextBytes(12_000)
        val reader = QrReader()
        for (frameSize in intArrayOf(FrameCodec.FRAME_SMALL, FrameCodec.FRAME_MEDIUM, FrameCodec.FRAME_LARGE)) {
            for (rotation in intArrayOf(0, 90)) {
                val encoder = Encoder(FrameCodec.packFile("photo.jpg", content), frameSize)
                val assembler = Assembler()
                var sequence = 0
                while (assembler.data == null && sequence < 3 * encoder.total) {
                    // Every third frame is "missed".
                    if (sequence % 3 != 1) {
                        val frame = encoder.frame(sequence)
                        val picture = QrView.render(frame)
                        val found = reader.decode(cameraFrame(picture, 7, 400, 100, rotation))
                        assertNotNull("size $frameSize frame $sequence", found)
                        assertArrayEquals(frame, found!!.frame)
                        assembler.add(found.frame!!)

                        // The outline is reported in upright image coordinates.
                        val near = 4 * 7
                        val far = (picture.width - 4) * 7
                        if (rotation == 0) {
                            assertEquals(1920, found.width)
                            assertBounds(intArrayOf(400 + near, 100 + near, 400 + far, 100 + far), found.corners)
                        } else {
                            assertEquals(1080, found.width)
                            assertBounds(
                                intArrayOf(1080 - (100 + far), 400 + near, 1080 - (100 + near), 400 + far),
                                found.corners
                            )
                        }
                    }
                    sequence++
                }
                val result = FrameCodec.unpack(assembler.data!!)
                assertEquals("photo.jpg", result.name)
                assertArrayEquals(content, result.data)
            }
        }
    }

    @Test
    fun anEmptyPictureIsNotACode() {
        assertNull(QrReader().decode(cameraFrame(null, 1, 0, 0, 0)))
    }
}
