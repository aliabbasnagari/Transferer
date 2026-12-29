package com.alinagari.transfrer_android

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Rect
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import kotlin.math.max
import kotlin.math.min

/**
 * Draws where the bit grid was found and lets the user drag a custom area when
 * automatic detection is not locking on.
 */
class DetectionOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    /** Region in view coordinates, refreshed by the activity on every analysed frame. */
    var regionInView: Rect? = null
        set(value) {
            field = value
            invalidate()
        }

    /** Shows the detected region and dims everything outside of it. */
    var highlight = false
        set(value) {
            field = value
            invalidate()
        }

    /** When true a drag on the view selects the area to decode. */
    var manualMode = false
        set(value) {
            field = value
            dragging = null
            if (value) highlight = false
            invalidate()
        }

    var onRegionSelected: ((Rect) -> Unit)? = null

    private var dragging: Rect? = null
    private var dragStartX = 0f
    private var dragStartY = 0f

    private val scrimPaint = Paint().apply {
        color = Color.argb(140, 0, 0, 0)
        style = Paint.Style.FILL
    }
    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(3f)
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(90, 255, 255, 255)
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
        pathEffect = DashPathEffect(floatArrayOf(dp(6f), dp(6f)), 0f)
    }

    private val cols get() = GridDecoder.COLS
    private val rows get() = GridDecoder.ROWS

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val region = dragging ?: regionInView ?: return
        if (region.width() < dp(8f) || region.height() < dp(8f)) return

        if (highlight && dragging == null) {
            canvas.drawRect(0f, 0f, width.toFloat(), region.top.toFloat(), scrimPaint)
            canvas.drawRect(0f, region.bottom.toFloat(), width.toFloat(), height.toFloat(), scrimPaint)
            canvas.drawRect(0f, region.top.toFloat(), region.left.toFloat(), region.bottom.toFloat(), scrimPaint)
            canvas.drawRect(region.right.toFloat(), region.top.toFloat(), width.toFloat(), region.bottom.toFloat(), scrimPaint)
        }

        val isManual = dragging != null || manualMode
        outlinePaint.color = if (isManual) successColor() else primaryColor()
        canvas.drawRect(region, outlinePaint)

        val cellWidth = region.width() / cols.toFloat()
        val cellHeight = region.height() / rows.toFloat()
        for (c in 1 until cols) {
            val x = region.left + cellWidth * c
            canvas.drawLine(x, region.top.toFloat(), x, region.bottom.toFloat(), gridPaint)
        }
        for (r in 1 until rows) {
            val y = region.top + cellHeight * r
            canvas.drawLine(region.left.toFloat(), y, region.right.toFloat(), y, gridPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!manualMode) return false

        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                dragStartX = event.x
                dragStartY = event.y
                dragging = Rect(dragStartX.toInt(), dragStartY.toInt(), dragStartX.toInt(), dragStartY.toInt())
                parent?.requestDisallowInterceptTouchEvent(true)
            }

            MotionEvent.ACTION_MOVE -> {
                dragging = Rect(
                    min(dragStartX, event.x).toInt(),
                    min(dragStartY, event.y).toInt(),
                    max(dragStartX, event.x).toInt(),
                    max(dragStartY, event.y).toInt()
                )
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val rect = dragging
                dragging = null
                parent?.requestDisallowInterceptTouchEvent(false)
                invalidate()
                if (rect != null && rect.width() > dp(24f) && rect.height() > dp(24f)) {
                    onRegionSelected?.invoke(rect)
                }
            }
        }
        invalidate()
        return true
    }

    private fun primaryColor(): Int = ContextCompat.getColor(context, R.color.primary)

    private fun successColor(): Int = ContextCompat.getColor(context, R.color.success)

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}