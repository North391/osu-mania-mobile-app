package com.example.mania4k.ui.widget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SweepGradient
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

/**
 * Modern, ultra-smooth 48dp x 48dp glowing cyan-to-pink circular loading spinner featuring:
 * - Dynamic breathing arc sweep (expanding & contracting between 50° and 250°).
 * - Luminous comet head dot with soft neon aura.
 * - Frame-perfect VSYNC animation loop.
 */
class NeonSpinnerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.5f
        color = Color.parseColor("#162032")
    }

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 4.5f
    }

    private val headGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#662CE6FF")
    }

    private val headDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#FFFFFF")
    }

    private val oval = RectF()
    private var isAnimating = true

    private val sweepColors = intArrayOf(
        Color.parseColor("#002CE6FF"), // Transparent tail
        Color.parseColor("#FF4D94"),   // Magenta-pink mid
        Color.parseColor("#2CE6FF"),   // Electric cyan
        Color.parseColor("#E0FFFF")    // Bright white-cyan head
    )
    private val sweepPositions = floatArrayOf(0.0f, 0.45f, 0.85f, 1.0f)

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return

        val padding = 8f
        oval.set(padding, padding, w - padding, h - padding)

        val sweepShader = SweepGradient(w / 2f, h / 2f, sweepColors, sweepPositions)
        ringPaint.shader = sweepShader
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        if (oval.isEmpty) return

        val timeMs = SystemClock.elapsedRealtime()
        val rotationAngle = ((timeMs % 1200L) / 1200f) * 360f
        val sweepAngle = 50f + 200f * (0.5f + 0.5f * sin(timeMs / 380.0).toFloat())

        canvas.save()
        canvas.rotate(rotationAngle, oval.centerX(), oval.centerY())

        // 1. Static dark track ring
        canvas.drawOval(oval, trackPaint)

        // 2. Dynamic breathing sweep gradient arc
        canvas.drawArc(oval, 0f, sweepAngle, false, ringPaint)

        // 3. Calculate head dot location
        val headRad = Math.toRadians((rotationAngle + sweepAngle).toDouble())
        val radiusX = oval.width() / 2f
        val radiusY = oval.height() / 2f
        val headX = oval.centerX() + radiusX * cos(headRad).toFloat()
        val headY = oval.centerY() + radiusY * sin(headRad).toFloat()

        canvas.restore()

        // 4. Draw luminous comet head dot
        canvas.drawCircle(headX, headY, 6.0f, headGlowPaint)
        canvas.drawCircle(headX, headY, 3.2f, headDotPaint)

        if (isAnimating) {
            postInvalidateOnAnimation()
        }
    }

    fun stopAnimation() {
        isAnimating = false
    }

    override fun onDetachedFromWindow() {
        stopAnimation()
        super.onDetachedFromWindow()
    }
}
