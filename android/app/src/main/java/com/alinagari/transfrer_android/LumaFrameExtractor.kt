package com.alinagari.transfrer_android

import androidx.camera.core.ImageProxy

/**
 * Converts a camera frame into a grayscale array in display orientation.
 * Buffers are reused between frames, so it must stay on one thread.
 */
class LumaFrameExtractor {

    class Frame(val luma: IntArray, val width: Int, val height: Int)

    private var bytes = ByteArray(0)
    private var luma = IntArray(0)

    fun extract(proxy: ImageProxy): Frame? {
        val plane = proxy.planes.firstOrNull() ?: return null
        val buffer = plane.buffer
        val sourceWidth = proxy.width
        val sourceHeight = proxy.height
        val length = buffer.remaining()
        if (sourceWidth <= 0 || sourceHeight <= 0 || length == 0) return null

        if (bytes.size < length) bytes = ByteArray(length)
        buffer.get(bytes, 0, length)

        val rotation = proxy.imageInfo.rotationDegrees
        // Full resolution up to 720p; only larger streams are thinned out.
        val step = maxOf(1, minOf(sourceWidth, sourceHeight) / MAX_SHORT_SIDE)
        val turned = rotation == 90 || rotation == 270
        val width = (if (turned) sourceHeight else sourceWidth) / step
        val height = (if (turned) sourceWidth else sourceHeight) / step
        if (luma.size != width * height) luma = IntArray(width * height)

        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        for (y in 0 until height) {
            val dy = y * step
            for (x in 0 until width) {
                val dx = x * step
                val index = when (rotation) {
                    90 -> (sourceHeight - 1 - dx) * rowStride + dy * pixelStride
                    180 -> (sourceHeight - 1 - dy) * rowStride + (sourceWidth - 1 - dx) * pixelStride
                    270 -> dx * rowStride + (sourceWidth - 1 - dy) * pixelStride
                    else -> dy * rowStride + dx * pixelStride
                }
                luma[y * width + x] = bytes[index].toInt() and 0xFF
            }
        }
        return Frame(luma, width, height)
    }

    private companion object {
        const val MAX_SHORT_SIDE = 720
    }
}
