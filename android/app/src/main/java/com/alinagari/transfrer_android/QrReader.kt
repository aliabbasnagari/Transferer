package com.alinagari.transfrer_android

import android.graphics.Point
import androidx.camera.core.ImageProxy
import zxingcpp.BarcodeReader

/** Finds and reads the sender's QR code in a camera frame (zxing-cpp). */
class QrReader {

    /**
     * [corners] are x0,y0 .. x3,y3 in the upright image of size [width] x [height].
     * [frame] is null when a code was seen but not readable.
     */
    class Detection(val corners: FloatArray, val width: Int, val height: Int, val frame: ByteArray?)

    private val reader = BarcodeReader(
        BarcodeReader.Options().apply {
            formats = setOf(BarcodeReader.Format.QR_CODE)
            tryHarder = true
            tryRotate = true
            tryDownscale = true
            tryInvert = false
            returnErrors = true
        }
    )

    fun decode(image: ImageProxy): Detection? {
        val turned = image.imageInfo.rotationDegrees % 180 != 0
        val width = if (turned) image.cropRect.height() else image.cropRect.width()
        val height = if (turned) image.cropRect.width() else image.cropRect.height()

        var unreadable: Detection? = null
        for (result in reader.read(image)) {
            val p = result.position
            val corners = corners(p.topLeft, p.topRight, p.bottomRight, p.bottomLeft)
            val bytes = result.bytes
            if (result.error != null) {
                unreadable = Detection(corners, width, height, null)
            } else if (bytes != null && FrameCodec.parse(bytes) != null) {
                return Detection(corners, width, height, bytes)
            }
        }
        return unreadable
    }

    private fun corners(vararg points: Point) = FloatArray(points.size * 2) { i ->
        (if (i % 2 == 0) points[i / 2].x else points[i / 2].y).toFloat()
    }
}
