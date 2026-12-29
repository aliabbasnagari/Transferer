package com.alinagari.transfrer_android

import androidx.camera.core.ImageProxy
import kotlin.math.max

/**
 * Converts a camera frame into a small grayscale array that is already rotated into
 * display orientation, which keeps [GridDecoder] free of rotation concerns.
 */
object LumaFrameExtractor {

    /** Working resolution; the bit grid only needs a couple of hundred pixels. */
    const val TARGET_WIDTH = 240

    data class Frame(
        val luma: IntArray,
        val width: Int,
        val height: Int,
        /** Dimensions of the camera image as displayed on screen, before downscaling. */
        val displayWidth: Int,
        val displayHeight: Int
    )

    fun extract(proxy: ImageProxy, targetWidth: Int = TARGET_WIDTH): Frame? {
        val plane = proxy.planes.firstOrNull() ?: return null
        val buffer = plane.buffer
        val sourceWidth = proxy.width
        val sourceHeight = proxy.height
        if (sourceWidth <= 0 || sourceHeight <= 0 || buffer.capacity() == 0) return null

        val rotated = proxy.imageInfo.rotationDegrees == 90 || proxy.imageInfo.rotationDegrees == 270
        val displayWidth = if (rotated) sourceHeight else sourceWidth
        val displayHeight = if (rotated) sourceWidth else sourceHeight

        val step = max(1, displayWidth / targetWidth)
        val outWidth = max(1, displayWidth / step)
        val outHeight = max(1, displayHeight / step)

        val luma = IntArray(outWidth * outHeight)
        val rowStride = plane.rowStride
        val pixelStride = max(1, plane.pixelStride)
        val capacity = buffer.capacity()

        for (oy in 0 until outHeight) {
            val dy = oy * step
            val outRow = oy * outWidth
            for (ox in 0 until outWidth) {
                val dx = ox * step
                val sx: Int
                val sy: Int
                when (proxy.imageInfo.rotationDegrees) {
                    90 -> {
                        sx = dy
                        sy = sourceHeight - 1 - dx
                    }
                    180 -> {
                        sx = sourceWidth - 1 - dx
                        sy = sourceHeight - 1 - dy
                    }
                    270 -> {
                        sx = sourceWidth - 1 - dy
                        sy = dx
                    }
                    else -> {
                        sx = dx
                        sy = dy
                    }
                }
                val index = sy * rowStride + sx * pixelStride
                luma[outRow + ox] = if (index in 0 until capacity) buffer.get(index).toInt() and 0xFF else 0
            }
        }

        return Frame(luma, outWidth, outHeight, displayWidth, displayHeight)
    }
}