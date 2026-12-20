package com.example.mania4k.ui.widget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.CornerPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.AttributeSet
import android.widget.FrameLayout

/**
 * Dedicated Custom View for osu!droid Slanted Parallelogram Ribbon Menu Cards:
 * - Forward-slanted right edge (~14° slant angle: shearXFactor = 0.25f).
 * - Smooth corner rounding via CornerPathEffect(6dp).
 * - Flat left edge tucked cleanly behind the center of the osu! logo circle.
 * - Color-coded gradient fill (startColor -> endColor) with crisp glowing stroke border.
 * - Subtle translucent geometric triangle accents (Color.argb(18, 255, 255, 255)) drawn inside.
 */
class OsuDroidRibbonView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    var shearXFactor: Float = 0.25f // ~14° forward slant angle on right edge
        set(value) {
            field = value
            rebuildPath()
            invalidate()
        }

    var startColor: Int = Color.parseColor("#E60F1629")
        set(value) {
            field = value
            updateGradientShader()
            invalidate()
        }

    var endColor: Int = Color.parseColor("#E60F1629")
        set(value) {
            field = value
            updateGradientShader()
            invalidate()
        }

    var strokeColor: Int = Color.parseColor("#2CE6FF")
        set(value) {
            field = value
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

    private val clipPath = Path()
    private val strokePath = Path()
    private var fillShader: LinearGradient? = null

    private val cornerPathEffect = CornerPathEffect(6f * resources.displayMetrics.density)

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        pathEffect = cornerPathEffect
    }

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = strokeWidthPx
        color = strokeColor
        pathEffect = cornerPathEffect
    }

    private val accentTrianglePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(18, 255, 255, 255) // Subtle translucent white triangle accents (Color.argb(18, 255, 255, 255))
    }
    private val trianglePath = Path()

    init {
        setWillNotDraw(false)
    }

    fun setGradientColors(start: Int, end: Int) {
        startColor = start
        endColor = end
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildPath()
        updateGradientShader()
    }

    private fun updateGradientShader() {
        if (width <= 0 || height <= 0) return
        fillShader = LinearGradient(
            0f, 0f, width.toFloat(), 0f,
            startColor, endColor,
            Shader.TileMode.CLAMP
        )
        fillPaint.shader = fillShader
    }

    private fun rebuildPath() {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val rightSlantOffset = shearXFactor * h
        val inset = strokeWidthPx * 0.5f

        clipPath.reset()
        // Path: Top-left (0,0) -> Top-right (w - rightSlantOffset, 0) -> Bottom-right (w, h) -> Bottom-left (0, h) -> Close
        clipPath.moveTo(0f, 0f)
        clipPath.lineTo((w - rightSlantOffset).coerceAtLeast(0f), 0f)
        clipPath.lineTo(w, h)
        clipPath.lineTo(0f, h)
        clipPath.close()

        strokePath.reset()
        strokePath.moveTo(inset, inset)
        strokePath.lineTo((w - rightSlantOffset - inset).coerceAtLeast(inset), inset)
        strokePath.lineTo(w - inset, h - inset)
        strokePath.lineTo(inset, h - inset)
        strokePath.close()
    }

    override fun dispatchDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) {
            super.dispatchDraw(canvas)
            return
        }

        val saveCount = canvas.save()
        try {
            canvas.clipPath(clipPath)
        } catch (_: Exception) {}

        // 1. Draw slanted gradient background
        canvas.drawPath(clipPath, fillPaint)

        // 2. Draw subtle translucent geometric triangle accents (osu! aesthetic)
        val rightX = w - (shearXFactor * h * 0.5f)
        // Accent Triangle 1 (near top right)
        trianglePath.reset()
        trianglePath.moveTo(rightX - 50f, 4f)
        trianglePath.lineTo(rightX - 25f, 34f)
        trianglePath.lineTo(rightX - 75f, 34f)
        trianglePath.close()
        canvas.drawPath(trianglePath, accentTrianglePaint)

        // Accent Triangle 2 (near bottom middle)
        trianglePath.reset()
        trianglePath.moveTo(w * 0.55f, h - 30f)
        trianglePath.lineTo(w * 0.55f + 20f, h - 4f)
        trianglePath.lineTo(w * 0.55f - 20f, h - 4f)
        trianglePath.close()
        canvas.drawPath(trianglePath, accentTrianglePaint)

        super.dispatchDraw(canvas)
        canvas.restoreToCount(saveCount)

        // 3. Draw crisp glowing stroke border
        if (strokeWidthPx > 0f) {
            canvas.drawPath(strokePath, strokePaint)
        }
    }
}
