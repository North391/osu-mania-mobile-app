package com.example.mania4k.ui.widget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import kotlin.math.abs

class HitErrorProgressView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var samples: List<Float> = emptyList()
    private val linePath = Path()

    private val baselinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2E3A59")
        strokeWidth = 2f
        style = Paint.Style.STROKE
    }

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#38BDF8")
        strokeWidth = 3f
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }

    private val nodePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    fun setSamples(offsetsMs: List<Float>) {
        // Subsample down to max 48 points so rendering stays fast on any chart length
        if (offsetsMs.size <= 48) {
            samples = offsetsMs
        } else {
            val step = offsetsMs.size.toFloat() / 48f
            samples = List(48) { idx ->
                offsetsMs[(idx * step).toInt().coerceIn(0, offsetsMs.lastIndex)]
            }
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val midY = h * 0.5f
        val padX = 14f
        val padY = 12f
        canvas.drawLine(padX, midY, w - padX, midY, baselinePaint)

        if (samples.size < 2) return

        val usableW = (w - padX * 2f).coerceAtLeast(1f)
        val maxAbsMs = 150f
        val usableH = (h * 0.5f - padY).coerceAtLeast(1f)

        linePath.reset()
        for (i in samples.indices) {
            val x = padX + (i.toFloat() / (samples.size - 1)) * usableW
            val clampedOffset = samples[i].coerceIn(-maxAbsMs, maxAbsMs)
            val y = midY + (clampedOffset / maxAbsMs) * usableH

            if (i == 0) linePath.moveTo(x, y) else linePath.lineTo(x, y)
        }

        canvas.drawPath(linePath, linePaint)

        for (i in samples.indices) {
            val x = padX + (i.toFloat() / (samples.size - 1)) * usableW
            val err = abs(samples[i])
            val clampedOffset = samples[i].coerceIn(-maxAbsMs, maxAbsMs)
            val y = midY + (clampedOffset / maxAbsMs) * usableH

            nodePaint.color = when {
                err <= 22f -> Color.parseColor("#2CE6FF")
                err <= 60f -> Color.parseColor("#FACC15")
                else -> Color.parseColor("#F43F5E")
            }
            canvas.drawCircle(x, y, 4.5f, nodePaint)
        }
    }
}
