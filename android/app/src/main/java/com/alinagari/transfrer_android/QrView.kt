package com.alinagari.transfrer_android

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.util.AttributeSet
import android.view.View
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder as ZxingEncoder

/** Draws a protocol frame as a QR code on white. */
class QrView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var code: Bitmap? = null
    private val target = Rect()
    private val paint = Paint().apply {
        isFilterBitmap = false // module edges must stay sharp
    }

    /** Shows a picture from [render], or a blank square when null. */
    fun show(picture: Bitmap?) {
        code = picture
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(width, width)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.WHITE)
        val picture = code ?: return
        // A whole number of screen pixels per module.
        val side = maxOf(1, minOf(width, height) / picture.width) * picture.width
        val left = (width - side) / 2
        val top = (height - side) / 2
        target.set(left, top, left + side, top + side)
        canvas.drawBitmap(picture, null, target, paint)
    }

    companion object {
        private const val QUIET_ZONE = 4

        /**
         * One pixel per module, quiet zone included. Safe to call off the UI thread.
         * ISO-8859-1 maps bytes to characters one to one and is zxing's byte mode default.
         */
        fun render(frame: ByteArray): Bitmap {
            val matrix = ZxingEncoder
                .encode(String(frame, Charsets.ISO_8859_1), ErrorCorrectionLevel.L)
                .matrix
            val side = matrix.width + 2 * QUIET_ZONE
            val pixels = IntArray(side * side) { Color.WHITE }
            for (y in 0 until matrix.height) {
                for (x in 0 until matrix.width) {
                    if (matrix.get(x, y).toInt() == 1) {
                        pixels[(y + QUIET_ZONE) * side + x + QUIET_ZONE] = Color.BLACK
                    }
                }
            }
            return Bitmap.createBitmap(pixels, side, side, Bitmap.Config.ARGB_8888)
        }
    }
}
