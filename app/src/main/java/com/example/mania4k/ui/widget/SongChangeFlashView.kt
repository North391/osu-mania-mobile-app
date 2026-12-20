package com.example.mania4k.ui.widget

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import androidx.interpolator.view.animation.FastOutSlowInInterpolator

/**
 * Full-screen SongChangeFlashView rendering a fast 650ms luminous light flash:
 * 0ms-200ms bright white-to-cyan flash peak (triggering background image swap at 200ms peak),
 * and 200ms-650ms smooth fade out.
 */
class SongChangeFlashView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val flashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private var flashAnimator: ValueAnimator? = null
    private var flashAlphaInt = 0

    init {
        visibility = GONE
    }

    fun triggerFlash(onPeak: () -> Unit) {
        visibility = VISIBLE
        flashAnimator?.cancel()

        var peakTriggered = false

        val anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 650L
            interpolator = FastOutSlowInInterpolator()
            addUpdateListener { a ->
                val progress = a.animatedValue as Float
                val elapsedMs = (progress * 650f).toLong()

                if (elapsedMs >= 200L && !peakTriggered) {
                    peakTriggered = true
                    onPeak()
                }

                // 0..200ms ramp up, 200..650ms fade out
                flashAlphaInt = if (progress < 0.31f) {
                    (progress / 0.31f * 200f).toInt().coerceIn(0, 200)
                } else {
                    ((1.0f - (progress - 0.31f) / 0.69f) * 200f).toInt().coerceIn(0, 200)
                }

                invalidate()
            }
        }
        flashAnimator = anim
        anim.start()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f || flashAlphaInt <= 0) return

        flashPaint.color = Color.WHITE
        flashPaint.alpha = flashAlphaInt
        canvas.drawRect(0f, 0f, w, h, flashPaint)
    }

    fun stopAnimation() {
        flashAnimator?.cancel()
        flashAnimator = null
        visibility = GONE
    }

    override fun onDetachedFromWindow() {
        stopAnimation()
        super.onDetachedFromWindow()
    }
}
