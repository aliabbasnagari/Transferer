package com.alinagari.transfrer_android

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.util.AttributeSet
import android.view.View
import kotlin.math.min

class BitGridView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var cols: Int = 2
        set(value) { field = value; invalidate() }

    var rows: Int = 4
        set(value) { field = value; invalidate() }

    private val bits = Array(24) { BooleanArray(1) } { booleanArrayOf(false) }
    private var bitGrid: Array<BooleanArray> = Array(4) { BooleanArray(2) }

    private val cellPaint = Paint().apply { style = Paint.Style.FILL }
    private val borderPaint = Paint().apply {
        color = Color.GRAY
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }
    private val gridBorderPaint = Paint().apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 8f
    }

    fun setBitGrid(grid: Array<BooleanArray>) {
        bitGrid = grid
        invalidate()
    }

    fun setBits(byteArray: ByteArray) {
        for (row in 0 until rows) {
            for (col in 0 until cols) {
                val bitIndex = row * cols + col
                val byteIndex = bitIndex / 8
                val bitPosition = 7 - (bitIndex % 8)
                if (byteIndex < byteArray.size) {
                    bitGrid[row][col] = ((byteArray[byteIndex].toInt() shr bitPosition) and 1) == 1
                } else {
                    bitGrid[row][col] = false
                }
            }
        }
        invalidate()
    }

    fun setByte(byte: Byte) {
        for (row in 0 until rows) {
            for (col in 0 until cols) {
                val bitIndex = row * cols + col
                val bitPosition = 7 - bitIndex
                if (bitIndex < 8) {
                    bitGrid[row][col] = ((byte.toInt() shr bitPosition) and 1) == 1
                } else {
                    bitGrid[row][col] = false
                }
            }
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val viewWidth = width.toFloat()
        val viewHeight = height.toFloat()
        val padding = 20f

        val availableWidth = viewWidth - 2 * padding
        val availableHeight = viewHeight - 2 * padding

        val cellSize = min(
            availableWidth / cols,
            availableHeight / rows
        )

        val gridWidth = cellSize * cols
        val gridHeight = cellSize * rows

        val startX = (viewWidth - gridWidth) / 2
        val startY = (viewHeight - gridHeight) / 2

        for (row in 0 until rows) {
            for (col in 0 until cols) {
                val left = startX + col * cellSize
                val top = startY + row * cellSize
                val right = left + cellSize
                val bottom = top + cellSize

                val isBlack = bitGrid.getOrElse(row) { BooleanArray(cols) }[col]
                cellPaint.color = if (isBlack) Color.BLACK else Color.WHITE

                val rect = Rect(
                    left.toInt(),
                    top.toInt(),
                    right.toInt(),
                    bottom.toInt()
                )
                canvas.drawRect(rect, cellPaint)
                canvas.drawRect(rect, borderPaint)
            }
        }

        val gridRect = Rect(
            startX.toInt(),
            startY.toInt(),
            (startX + gridWidth).toInt(),
            (startY + gridHeight).toInt()
        )
        canvas.drawRect(gridRect, gridBorderPaint)
    }
}