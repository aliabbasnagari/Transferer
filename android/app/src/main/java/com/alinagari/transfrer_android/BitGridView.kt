package com.alinagari.transfrer_android

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View

/**
 * Draws one protocol frame: a square bit grid with a solid black border on white.
 * The white surround matters, the receiver needs contrast around the border.
 */
class BitGridView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var cells: BooleanArray? = null
    private val paint = Paint()

    /** Shows [frame], or a neutral checkerboard when null. */
    fun setFrame(frame: ByteArray?) {
        cells = frame?.let { FrameCodec.frameToCells(it) }
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(width, width)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.WHITE)

        // Whole pixels per cell, plus one white cell of quiet zone on every side.
        val size = minOf(width, height) / (FrameCodec.TOTAL + 2)
        val left = (width - size * FrameCodec.TOTAL) / 2
        val top = (height - size * FrameCodec.TOTAL) / 2

        fun fill(col: Int, row: Int, span: Int, color: Int) {
            paint.color = color
            canvas.drawRect(
                (left + col * size).toFloat(),
                (top + row * size).toFloat(),
                (left + (col + span) * size).toFloat(),
                (top + (row + span) * size).toFloat(),
                paint
            )
        }

        fill(0, 0, FrameCodec.TOTAL, Color.BLACK)
        fill(1, 1, FrameCodec.GRID, Color.WHITE)
        for (row in 0 until FrameCodec.GRID) {
            for (col in 0 until FrameCodec.GRID) {
                val black = cells?.get(row * FrameCodec.GRID + col) ?: ((row + col) % 2 == 0)
                if (black) fill(col + 1, row + 1, 1, Color.BLACK)
            }
        }
    }
}
