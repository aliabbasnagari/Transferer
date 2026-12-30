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
    private var grid = FrameCodec.STANDARD
    private val paint = Paint()

    /** Shows [frame], or a neutral checkerboard when null. */
    fun setFrame(frame: ByteArray?) {
        grid = frame?.let { FrameCodec.gridOf(it) } ?: FrameCodec.STANDARD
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
        val total = grid + 2
        val size = minOf(width, height) / (total + 2)
        val left = (width - size * total) / 2
        val top = (height - size * total) / 2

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

        fill(0, 0, total, Color.BLACK)
        fill(1, 1, grid, Color.WHITE)
        for (row in 0 until grid) {
            for (col in 0 until grid) {
                val black = cells?.get(row * grid + col) ?: ((row + col) % 2 == 0)
                if (black) fill(col + 1, row + 1, 1, Color.BLACK)
            }
        }
    }
}
