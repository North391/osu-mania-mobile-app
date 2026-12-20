package com.example.mania4k.ui.widget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View

/**
 * Lightweight GPU-Optimized Shockwave Ring Expansion View:
 * Animates a 3dp electric cyan (#2CE6FF) -> neon pink (#FF4D94) expanding ring
 * with ZERO per-frame allocations in onDraw().
 */
class ShockwaveRingView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val density = context.resources.displayMetrics.density

    private var centerX = 0f
    private var centerY = 0f
    private var currentRadius = 0f
    private var currentAlphaNorm = 0f

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f * density
    }

    private var ringGradient: LinearGradient? = null
    private var lastW = -1
    private var lastH = -1

    init {
        setWillNotDraw(false)
    }

    fun setShockwaveState(cx: Float, cy: Float, radius: Float, alphaNorm: Float) {
        centerX = cx
        centerY = cy
        currentRadius = radius
        currentAlphaNorm = alphaNorm.coerceIn(0f, 1f)
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w != lastW || h != lastH) {
            ringGradient = LinearGradient(
                0f, 0f, w.toFloat(), h.toFloat(),
                Color.parseColor("#2CE6FF"),
                Color.parseColor("#FF4D94"),
                Shader.TileMode.CLAMP
            )
            ringPaint.shader = ringGradient
            lastW = w
            lastH = h
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (currentRadius <= 0f || currentAlphaNorm <= 0.001f) return

        val alphaInt = (currentAlphaNorm * 0.85f * 255f).toInt().coerceIn(0, 255)
        ringPaint.alpha = alphaInt
        canvas.drawCircle(centerX, centerY, currentRadius, ringPaint)
    }
}
