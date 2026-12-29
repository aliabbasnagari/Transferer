package com.alinagari.transfrer_android

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import kotlin.math.min

/**
 * Draws the bit grid that is shown on screen while transmitting.
 * Cells are pure black (bit 1) and pure white (bit 0) so a camera can read them.
 */
class BitGridView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var cols: Int = GridDecoder.COLS
        set(value) {
            field = value.coerceAtLeast(1)
            rebuild()
        }

    var rows: Int = GridDecoder.ROWS
        set(value) {
            field = value.coerceAtLeast(1)
            rebuild()
        }

    private var bitGrid: Array<BooleanArray> = Array(GridDecoder.ROWS) { BooleanArray(GridDecoder.COLS) }

    private fun rebuild() {
        bitGrid = Array(rows) { BooleanArray(cols) }
    }

    private val cellPaint = Paint().apply { style = Paint.Style.FILL }
    private val borderPaint = Paint().apply {
        color = Color.argb(60, 128, 128, 128)
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val gridBorderPaint = Paint().apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 6f
    }
    private val gridBounds = RectF()

    /** Neutral checkerboard shown while nothing is being transmitted. */
    fun idle() {
        for (row in 0 until rows) {
            for (col in 0 until cols) {
                bitGrid[row][col] = (row + col) % 2 == 0
            }
        }
        invalidate()
    }

    fun setBitGrid(grid: Array<BooleanArray>) {
        bitGrid = grid
        invalidate()
    }

    fun setByte(byte: Byte) {
        for (row in 0 until rows) {
            for (col in 0 until cols) {
                val bitIndex = row * cols + col
                val bitPosition = 7 - bitIndex
                bitGrid[row][col] = if (bitIndex < 8) {
                    ((byte.toInt() shr bitPosition) and 1) == 1
                } else {
                    false
                }
            }
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val padding = 12f * resources.displayMetrics.density

        val availableWidth = width - 2 * padding
        val availableHeight = height - 2 * padding
        if (availableWidth <= 0 || availableHeight <= 0) return

        val cellSize = min(availableWidth / cols, availableHeight / rows)
        val gridWidth = cellSize * cols
        val gridHeight = cellSize * rows

        val startX = (width - gridWidth) / 2f
        val startY = (height - gridHeight) / 2f

        for (row in 0 until rows) {
            for (col in 0 until cols) {
                val left = startX + col * cellSize
                val top = startY + row * cellSize
                val rect = Rect(
                    left.toInt(),
                    top.toInt(),
                    (left + cellSize).toInt(),
                    (top + cellSize).toInt()
                )

                cellPaint.color = if (bitGrid[row][col]) Color.BLACK else Color.WHITE
                canvas.drawRect(rect, cellPaint)
                canvas.drawRect(rect, borderPaint)
            }
        }

        gridBounds.set(startX, startY, startX + gridWidth, startY + gridHeight)
        gridBorderPaint.strokeWidth = cellSize * FRAME_RATIO
        canvas.drawRoundRect(gridBounds, cellSize * FRAME_RATIO, cellSize * FRAME_RATIO, gridBorderPaint)
    }

    private companion object {
        /** Frame thickness relative to a cell, thick enough to survive camera downscaling. */
        const val FRAME_RATIO = 0.07f
    }
}