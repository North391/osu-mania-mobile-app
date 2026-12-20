package com.example.mania4k

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import kotlin.math.ceil

class CircleManiaSpriteCache {

    private var cachedRadius: Float = -1f
    var outerNoteBitmap: Bitmap? = null
        private set
    var innerNoteBitmap: Bitmap? = null
        private set
    var holdHeadBitmap: Bitmap? = null
        private set

    fun ensureSize(radius: Float) {
        val cleanRadius = radius.coerceAtLeast(12f)
        if (cleanRadius == cachedRadius &&
            outerNoteBitmap != null &&
            innerNoteBitmap != null &&
            holdHeadBitmap != null
        ) {
            return
        }

        release()
        cachedRadius = cleanRadius

        val padding = 6f // Room for stroke so border is never clipped
        val size = ceil((cleanRadius + padding) * 2f).toInt().coerceAtLeast(24)
        val center = size * 0.5f

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 4.5f
            color = Color.parseColor("#E6ECF5")
        }

        val outerFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            shader = LinearGradient(
                0f, center - cleanRadius, 0f, center + cleanRadius,
                Color.parseColor("#FFFFFF"),
                Color.parseColor("#9AA3B2"),
                Shader.TileMode.CLAMP
            )
        }

        val innerFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            shader = LinearGradient(
                0f, center - cleanRadius, 0f, center + cleanRadius,
                Color.parseColor("#4DA6FF"),
                Color.parseColor("#185ADB"),
                Shader.TileMode.CLAMP
            )
        }

        val holdHeadFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.parseColor("#2CE6FF")
        }

        outerNoteBitmap = bakeOrb(size, center, cleanRadius, outerFillPaint, borderPaint)
        innerNoteBitmap = bakeOrb(size, center, cleanRadius, innerFillPaint, borderPaint)
        holdHeadBitmap = bakeOrb(size, center, cleanRadius, holdHeadFillPaint, borderPaint)
    }

    private fun bakeOrb(
        size: Int,
        center: Float,
        radius: Float,
        fillPaint: Paint,
        borderPaint: Paint
    ): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawCircle(center, center, radius, fillPaint)
        c.drawCircle(center, center, radius, borderPaint)
        return bmp
    }

    fun release() {
        outerNoteBitmap?.recycle()
        innerNoteBitmap?.recycle()
        holdHeadBitmap?.recycle()
        outerNoteBitmap = null
        innerNoteBitmap = null
        holdHeadBitmap = null
        cachedRadius = -1f
    }
}
