package com.alinagari.transfrer_android

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat

/** Outlines where the bit grid was found on top of the camera preview. */
class DetectionOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var corners: FloatArray? = null
    private var readable = false
    private val path = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4f * resources.displayMetrics.density
        strokeJoin = Paint.Join.ROUND
    }

    /** [viewCorners] are x0,y0 .. x3,y3 in view coordinates, or null to clear. */
    fun show(viewCorners: FloatArray?, readable: Boolean) {
        corners = viewCorners
        this.readable = readable
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val points = corners ?: return
        path.reset()
        path.moveTo(points[0], points[1])
        for (i in 1 until 4) path.lineTo(points[i * 2], points[i * 2 + 1])
        path.close()
        paint.color = ContextCompat.getColor(context, if (readable) R.color.success else R.color.primary)
        canvas.drawPath(path, paint)
    }
}
