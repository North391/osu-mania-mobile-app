package com.example.mania4k.ui.widget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import kotlin.math.pow
import kotlin.math.sin

/**
 * Lightweight, zero-allocation animated backdrop for SplashIntroActivity & MainMenuActivity rendering:
 * - Deep dark-navy radial background gradient (#0D1426 center to #070A12 edges).
 * - Perfectly edge-aligned cyan (#222CE6FF) and pink (#22FF4D94) circuit lines with terminal node dots.
 * - Drifting luminous bokeh particles.
 * - Pure 3-second audio entrance light flash fading smoothly over 3.0 seconds.
 */
class SplashBackdropView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    companion object {
        private const val PARTICLE_COUNT = 14
    }

    private class BokehParticle(
        var x: Float,
        var y: Float,
        var radius: Float,
        var alpha: Float,
        var speedY: Float,
        var color: Int
    )

    private class FloatingTriangle(
        var x: Float,
        var y: Float,
        var size: Float,
        var alpha: Float,
        var speedY: Float,
        var color: Int,
        var isStroked: Boolean
    )

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val circuitPaintCyan = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.8f
        color = Color.parseColor("#332CE6FF")
    }
    private val circuitPaintPink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.8f
        color = Color.parseColor("#33FF4D94")
    }

    private val circuitDotPaintCyan = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#882CE6FF")
    }
    private val circuitDotPaintPink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#88FF4D94")
    }

    private val particlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val trianglePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val trianglePath = Path()

    private val flashGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
    }

    private val circuitPathLeft = Path()
    private val circuitPathRight = Path()

    private var radialBgShader: RadialGradient? = null
    private val particles = mutableListOf<BokehParticle>()
    private val floatingTriangles = mutableListOf<FloatingTriangle>()
    private var isAnimating = true
    private var lightFlashStartTimeMs: Long = -1L

    init {
        val cyanColor = Color.parseColor("#332CE6FF")
        val pinkColor = Color.parseColor("#33FF4D94")
        val cyanAlphaColor = Color.parseColor("#2CE6FF")
        val pinkAlphaColor = Color.parseColor("#FF4D94")

        for (i in 0 until PARTICLE_COUNT) {
            val isCyan = i % 2 == 0
            particles.add(
                BokehParticle(
                    x = (Math.random() * 1000).toFloat(),
                    y = (Math.random() * 600).toFloat(),
                    radius = (14f + Math.random() * 24f).toFloat(),
                    alpha = (0.08f + Math.random() * 0.18f).toFloat(),
                    speedY = -(0.3f + Math.random() * 0.6f).toFloat(),
                    color = if (isCyan) cyanColor else pinkColor
                )
            )

            val isStroked = i % 3 == 0
            floatingTriangles.add(
                FloatingTriangle(
                    x = (Math.random() * 1000).toFloat(),
                    y = (Math.random() * 600).toFloat(),
                    size = (16f + Math.random() * 28f).toFloat(),
                    alpha = (0.05f + Math.random() * 0.09f).toFloat(), // 5% to 14% alpha
                    speedY = -(0.4f + Math.random() * 0.6f).toFloat(),
                    color = if (isCyan) cyanAlphaColor else pinkAlphaColor,
                    isStroked = isStroked
                )
            )
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return

        val wf = w.toFloat()
        val hf = h.toFloat()
        val cx = wf / 2f
        val cy = hf / 2f
        val radius = maxOf(wf, hf) * 0.75f

        radialBgShader = RadialGradient(
            cx, cy, radius,
            intArrayOf(Color.parseColor("#330D1426"), Color.parseColor("#CC070A12")),
            floatArrayOf(0.0f, 1.0f),
            Shader.TileMode.CLAMP
        )
        bgPaint.shader = radialBgShader

        // Re-scale particle positions to screen bounds
        particles.forEach { p ->
            p.x = (Math.random() * wf).toFloat()
            p.y = (Math.random() * hf).toFloat()
        }

        // Build corner circuit paths aligned neatly with screen borders
        circuitPathLeft.reset()
        circuitPathLeft.moveTo(0f, hf * 0.18f)
        circuitPathLeft.lineTo(wf * 0.12f, hf * 0.18f)
        circuitPathLeft.lineTo(wf * 0.18f, hf * 0.28f)
        circuitPathLeft.lineTo(wf * 0.26f, hf * 0.28f)

        circuitPathRight.reset()
        circuitPathRight.moveTo(wf, hf * 0.82f)
        circuitPathRight.lineTo(wf * 0.88f, hf * 0.82f)
        circuitPathRight.lineTo(wf * 0.82f, hf * 0.72f)
        circuitPathRight.lineTo(wf * 0.74f, hf * 0.72f)
    }

    fun triggerLightFlashSweep() {
        lightFlashStartTimeMs = SystemClock.elapsedRealtime()
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // 1. Radial Dark Navy Background
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        // 2. Corner Circuit Lines & Terminal Node Dots
        canvas.drawPath(circuitPathLeft, circuitPaintCyan)
        canvas.drawPath(circuitPathRight, circuitPaintPink)
        canvas.drawCircle(w * 0.26f, h * 0.28f, 3.5f, circuitDotPaintCyan)
        canvas.drawCircle(w * 0.74f, h * 0.72f, 3.5f, circuitDotPaintPink)

        // 3. Drifting Bokeh Particles
        particles.forEach { p ->
            p.y += p.speedY
            if (p.y + p.radius < 0) {
                p.y = h + p.radius
                p.x = (Math.random() * w).toFloat()
            }
            particlePaint.color = p.color
            particlePaint.alpha = (p.alpha * 255f).toInt().coerceIn(0, 255)
            canvas.drawCircle(p.x, p.y, p.radius, particlePaint)
        }

        // 3b. Drifting Floating Triangles (5% to 14% alpha, zero allocations in onDraw)
        floatingTriangles.forEach { t ->
            t.y += t.speedY
            if (t.y + t.size < 0) {
                t.y = h + t.size
                t.x = (Math.random() * w).toFloat()
            }
            trianglePaint.color = t.color
            trianglePaint.alpha = (t.alpha * 255f).toInt().coerceIn(0, 255)
            trianglePaint.style = if (t.isStroked) Paint.Style.STROKE else Paint.Style.FILL
            trianglePaint.strokeWidth = 1.5f

            val halfS = t.size * 0.5f
            val triangleH = t.size * 0.866f
            val halfH = triangleH * 0.5f

            trianglePath.reset()
            trianglePath.moveTo(t.x, t.y - halfH)
            trianglePath.lineTo(t.x - halfS, t.y + halfH)
            trianglePath.lineTo(t.x + halfS, t.y + halfH)
            trianglePath.close()

            canvas.drawPath(trianglePath, trianglePaint)
        }

        // 4. Subtle 3-Second Audio Entrance Light Flash
        if (lightFlashStartTimeMs > 0L) {
            val elapsedMs = SystemClock.elapsedRealtime() - lightFlashStartTimeMs
            val flashDuration = 3000L
            if (elapsedMs in 0..flashDuration) {
                val progress = elapsedMs.toFloat() / flashDuration.toFloat()
                val flashAlpha = ((1.0f - progress).pow(1.8f) * 65.0f).toInt().coerceIn(0, 65)
                if (flashAlpha > 0) {
                    flashGlowPaint.alpha = flashAlpha
                    canvas.drawRect(0f, 0f, w, h, flashGlowPaint)
                }
            }
        }

        if (isAnimating) {
            postInvalidateOnAnimation()
        }
    }

    fun stopAnimation() {
        isAnimating = false
    }
}
