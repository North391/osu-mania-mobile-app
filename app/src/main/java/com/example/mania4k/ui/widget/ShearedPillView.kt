package com.example.mania4k.ui.widget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.widget.FrameLayout
import kotlin.math.abs

class ShearedPillView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    companion object {
        // Equivalent to osu!framework Shear = new Vector2(0.2f, 0) (~11.3 degrees right slant)
        const val DEFAULT_SHEAR_X = 0.2f
    }

    var shearXFactor: Float = DEFAULT_SHEAR_X
        set(value) {
            field = value
            rebuildPath()
            invalidate()
        }

    var cornerRadiusPx: Float = 24f * resources.displayMetrics.density
        set(value) {
            field = value
            rebuildPath()
            invalidate()
        }

    var fillColor: Int = Color.parseColor("#CC141927")
        set(value) {
            field = value
            fillPaint.color = value
            invalidate()
        }

    var strokeColor: Int = Color.parseColor("#334CC9F0")
        set(value) {
            field = value
            strokePaint.shader = null
            strokePaint.color = value
            invalidate()
        }

    var strokeWidthPx: Float = 1.5f * resources.displayMetrics.density
        set(value) {
            field = value
            strokePaint.strokeWidth = value
            rebuildPath()
            invalidate()
        }

    private var useVectorAccentStroke: Boolean = false
    private val clipPath = Path()
    private val rect = RectF()
    private val shearMatrix = Matrix()

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = fillColor
    }

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = strokeWidthPx
        color = strokeColor
    }

    init {
        setWillNotDraw(false)
    }

    fun enablePlayAccentBorder(enabled: Boolean = true) {
        useVectorAccentStroke = enabled
        updateGradientShader()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildPath()
        updateGradientShader()
    }

    private fun updateGradientShader() {
        if (!useVectorAccentStroke || width <= 0) {
            strokePaint.shader = null
            return
        }
        strokePaint.shader = LinearGradient(
            0f, 0f, width.toFloat(), height.toFloat(),
            intArrayOf(
                Color.parseColor("#2CE6FF"),
                Color.parseColor("#8B5CF6"),
                Color.parseColor("#FF4D94")
            ),
            null,
            Shader.TileMode.CLAMP
        )
    }

    private fun rebuildPath() {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val horizontalShift = abs(shearXFactor) * h
        val inset = strokeWidthPx * 0.5f + 1f
        val innerWidth = (w - horizontalShift - inset * 2f).coerceAtLeast(1f)
        val innerHeight = (h - inset * 2f).coerceAtLeast(1f)

        rect.set(0f, 0f, innerWidth, innerHeight)
        clipPath.reset()
        clipPath.addRoundRect(rect, cornerRadiusPx, cornerRadiusPx, Path.Direction.CW)

        // Apply -shearXFactor so the top leans right (+0.2f forward slant)
        shearMatrix.reset()
        shearMatrix.setSkew(-shearXFactor, 0f)
        shearMatrix.postTranslate(horizontalShift + inset, inset)
        clipPath.transform(shearMatrix)
    }

    override fun dispatchDraw(canvas: Canvas) {
        if (width <= 0 || height <= 0) {
            super.dispatchDraw(canvas)
            return
        }

        val saveCount = canvas.save()
        try {
            canvas.clipPath(clipPath)
        } catch (_: Exception) {}
        canvas.drawPath(clipPath, fillPaint)
        super.dispatchDraw(canvas)
        canvas.restoreToCount(saveCount)

        if (strokeWidthPx > 0f) {
            canvas.drawPath(clipPath, strokePaint)
        }
    }
}
