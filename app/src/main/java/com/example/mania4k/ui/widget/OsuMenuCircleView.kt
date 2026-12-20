package com.example.mania4k.ui.widget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.example.mania4k.R
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Authentic Zero-Lag osu!lazer 5-Sector Radial Visualizer View:
 * - Pre-allocated cosTable & sinTable (200 entries) and lineBuffers for 60/120 FPS zero-lag rendering.
 * - Zero setShadowLayer or blur filters for maximum rendering performance.
 * - 5 Repeating Sectors x 40 Frequency Bands = 200 Total Radial Bars spaced 1.8° apart.
 * - Flat-capped rectangular bars (Paint.Cap.BUTT) with strokeWidth = ~68% of baseRadius arc pitch.
 * - Two Translucent Stepped Glow Passes: Pass 1 primary 5-lobe wave (Color.argb(68, 255, 255, 255), 1.0x height)
 *   + Pass 2 secondary overlapping wave (Color.argb(42, 255, 255, 255), offset +20 indices (+36°), 0.62x height).
 * - Frequency Shaping: strong sub-bass/mid weighting (bands 0..18) + heavy treble roll-off (bands 22..39 * 0.12f)
 *   + 2-pass 3-tap neighbor curve smoothing for 5 distinct, smooth rhythmic bar clusters.
 * - Snappy attack (0.48f upward), smooth exponential decay (0.87f downward, max 42dp), ~6°/sec slow rotation,
 *   and kick-drum scale pulse (1.0f -> 1.04f) on pink disc with ZERO allocations in onDraw().
 * - Prominent bold white "osu!" text scaled to fill ~84% of the inner pink circle.
 */
class OsuMenuCircleView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    companion object {
        private const val BANDS_PER_SECTOR = 40
        private const val SECTORS = 5
        private const val TOTAL_BARS = BANDS_PER_SECTOR * SECTORS // 200 bars
        private const val TRIANGLE_COUNT = 24
    }

    private class AscendingTriangle(
        var relX: Float,        // -0.8f to 0.8f relative to radius
        var y: Float,           // relative y offset from center
        var sizePx: Float,      // 14dp to 52dp in pixels
        var baseSpeedY: Float,  // upward drift speed px/frame
        var alpha: Int,         // 0..255 alpha
        var isStroked: Boolean,
        var strokeWidthPx: Float
    )

    private val density = context.resources.displayMetrics.density

    // Pre-allocated FFT frequency processing buffers
    private val rawBarHeights = FloatArray(BANDS_PER_SECTOR)
    private val smoothedPass1 = FloatArray(BANDS_PER_SECTOR)
    private val targetBarHeights = FloatArray(BANDS_PER_SECTOR)
    private val currentBarHeights = FloatArray(BANDS_PER_SECTOR)

    // Precomputed math lookup tables for 200 radial bars (zero sin/cos in onDraw)
    private val cosTable = FloatArray(TOTAL_BARS)
    private val sinTable = FloatArray(TOTAL_BARS)

    // Pre-allocated line buffers for zero-allocation canvas.drawLines calls
    private val lineBufferPrimary = FloatArray(TOTAL_BARS * 4)
    private val lineBufferSecondary = FloatArray(TOTAL_BARS * 4)

    // Pre-allocated paints (NO setShadowLayer for maximum FPS)
    private val barPaintPrimary = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.BUTT
        color = Color.argb(68, 255, 255, 255) // ~27% opacity
    }

    private val barPaintSecondary = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.BUTT
        color = Color.argb(42, 255, 255, 255) // ~16% opacity
    }

    private val circleFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val circleBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 7.0f * density
        color = Color.WHITE
    }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        isFakeBoldText = true
        textAlign = Paint.Align.CENTER
        setShadowLayer(12f, 0f, 4f, Color.parseColor("#66000000"))
    }

    private val trianglePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tempTrianglePath = Path()
    private val circleBounds = RectF()
    private val clipPath = Path()

    private var discGradient: LinearGradient? = null
    private var lastCx = -1f
    private var lastCy = -1f
    private var lastRadius = -1f

    private var launcherBgDrawable: Drawable? = null
    private var launcherFgDrawable: Drawable? = null

    private var isAudioPlaying = true
    private var isMenuOpen = false
    private var morphProgress = 0f
    private var bassPulseScale = 1.0f
    private var currentBassEnergy = 0f

    private var rotationOffsetFloat = 0f
    private var lastDrawTimeMs = -1L
    private var lastFftTimeMs = -1L

    // Pre-allocate triangle pool for zero allocations in onDraw
    private val triangles: Array<AscendingTriangle> = Array(TRIANGLE_COUNT) { i ->
        val isStroked = i % 5 == 0 // ~20% stroked outline triangles
        val sizeDp = 14f + (Math.random() * 38f).toFloat() // 14dp to 52dp
        val speedDp = 0.35f + (Math.random() * 0.65f).toFloat()
        val alpha = if (isStroked) {
            0x28 // #28FFFFFF
        } else {
            (0x18 + (Math.random() * (0x3A - 0x18))).toInt() // #18FFFFFF to #3AFFFFFF
        }
        AscendingTriangle(
            relX = ((Math.random() * 1.6 - 0.8)).toFloat(),
            y = ((Math.random() * 2.4 - 1.2)).toFloat() * 125f * density,
            sizePx = sizeDp * density,
            baseSpeedY = speedDp * density,
            alpha = alpha,
            isStroked = isStroked,
            strokeWidthPx = (1.5f + (Math.random() * 1.0f).toFloat()) * density
        )
    }

    init {
        // Pre-calculate 200 radial bar angles once
        val angleStep = (2.0 * Math.PI) / TOTAL_BARS.toDouble()
        for (i in 0 until TOTAL_BARS) {
            val angle = i * angleStep
            cosTable[i] = cos(angle).toFloat()
            sinTable[i] = sin(angle).toFloat()
        }

        try {
            launcherBgDrawable = ContextCompat.getDrawable(context, R.drawable.ic_launcher_background)
            launcherFgDrawable = ContextCompat.getDrawable(context, R.drawable.ic_launcher_foreground)
        } catch (_: Exception) {}
    }

    fun setIsMenuOpen(open: Boolean) {
        isMenuOpen = open
        invalidate()
    }

    fun setMorphProgress(progress: Float) {
        morphProgress = progress.coerceIn(0f, 1f)
        invalidate()
    }

    fun setAudioPlaying(playing: Boolean) {
        isAudioPlaying = playing
        if (!playing) {
            for (i in 0 until BANDS_PER_SECTOR) {
                targetBarHeights[i] = 0f
            }
        }
        postInvalidateOnAnimation()
    }

    fun updateAudioEnergy64(fftBars: FloatArray, bassEnergy: Float = 0f) {
        lastFftTimeMs = SystemClock.elapsedRealtime()
        currentBassEnergy = bassEnergy.coerceIn(0f, 1f)

        if (fftBars.isNotEmpty()) {
            val srcCount = fftBars.size
            // 1. Map raw FFT energy onto 40 bands + strong bass/mid weighting & heavy treble roll-off (bands 22..39 * 0.12f)
            for (i in 0 until BANDS_PER_SECTOR) {
                val srcIndexFloat = (i.toFloat() / BANDS_PER_SECTOR.toFloat()) * (srcCount - 1).toFloat()
                val idx0 = srcIndexFloat.toInt().coerceIn(0, srcCount - 1)
                val idx1 = (idx0 + 1).coerceIn(0, srcCount - 1)
                val frac = srcIndexFloat - idx0

                var valNorm = (fftBars[idx0] * (1f - frac) + fftBars[idx1] * frac).coerceIn(0f, 1f)

                if (i >= 22) {
                    val trebleFactor = 1.0f - ((i - 22).toFloat() / 17.0f * 0.88f) // 1.0 down to 0.12
                    valNorm *= trebleFactor
                } else if (i <= 18) {
                    valNorm *= (1.0f + 0.15f * (18 - i) / 18f)
                }
                rawBarHeights[i] = valNorm.coerceIn(0f, 1f)
            }

            // 2. Spatial 2-Pass Neighbor Curve Smoothing (0.25 * prev + 0.50 * curr + 0.25 * next)
            for (i in 0 until BANDS_PER_SECTOR) {
                val prev = rawBarHeights[(i - 1 + BANDS_PER_SECTOR) % BANDS_PER_SECTOR]
                val curr = rawBarHeights[i]
                val next = rawBarHeights[(i + 1) % BANDS_PER_SECTOR]
                smoothedPass1[i] = 0.25f * prev + 0.50f * curr + 0.25f * next
            }

            for (i in 0 until BANDS_PER_SECTOR) {
                val prev = smoothedPass1[(i - 1 + BANDS_PER_SECTOR) % BANDS_PER_SECTOR]
                val curr = smoothedPass1[i]
                val next = smoothedPass1[(i + 1) % BANDS_PER_SECTOR]
                targetBarHeights[i] = (0.25f * prev + 0.50f * curr + 0.25f * next).coerceIn(0f, 1f)
            }
        }

        postInvalidateOnAnimation()
    }

    // Backward compatibility for 108-bar calls
    fun updateFftBars108(fft20Bars: FloatArray, bassIntensity: Float = 0f) {
        updateAudioEnergy64(fft20Bars, bassIntensity)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val cx = w / 2f
        val now = SystemClock.elapsedRealtime()

        val dt = if (lastDrawTimeMs > 0L) ((now - lastDrawTimeMs) / 1000f).coerceIn(0.001f, 0.1f) else 0.016f
        lastDrawTimeMs = now

        // 1. Slow continuous rotation (~6°/sec) -> (6 / 360) * 200 = 3.333 bar indices per sec
        rotationOffsetFloat = (rotationOffsetFloat + 3.333f * dt) % TOTAL_BARS.toFloat()
        val rotationOffsetIdx = rotationOffsetFloat.toInt()

        // 2. Idle fallback envelope generator when audio is paused or inactive
        val isAudioActive = isAudioPlaying && (now - lastFftTimeMs < 300L)
        if (!isAudioActive) {
            val idlePulse = (sin(now / 450.0) * 0.5 + 0.5).toFloat()
            for (i in 0 until BANDS_PER_SECTOR) {
                val wave = (sin(now / 350.0 + i * 0.2) * 0.5 + 0.5).toFloat()
                targetBarHeights[i] = 0.08f * idlePulse * wave
            }
        }

        // 3. Snappy attack (0.48f upward) & smooth exponential decay (0.87f downward)
        for (i in 0 until BANDS_PER_SECTOR) {
            val target = targetBarHeights[i]
            val current = currentBarHeights[i]
            if (target > current) {
                currentBarHeights[i] = current + (target - current) * 0.48f
            } else {
                currentBarHeights[i] = (current * 0.87f).coerceAtLeast(0f)
            }
        }

        // 4. Subtle kick-drum scale pulse (1.0f -> 1.04f) on center osu! disc
        val targetBassScale = 1.0f + (currentBassEnergy * 0.040f).coerceIn(0f, 0.040f)
        if (targetBassScale > bassPulseScale) {
            bassPulseScale += (targetBassScale - bassPulseScale) * 0.60f
        } else {
            bassPulseScale += (1.0f - bassPulseScale) * 0.15f
        }

        val floatOffsetY = if (!isMenuOpen && morphProgress < 0.05f) (sin(now / 450.0) * 5.0 * density).toFloat() else 0f
        val breatheScale = if (!isMenuOpen && morphProgress < 0.05f) (1.0f + 0.012f * sin(now / 320.0).toFloat()) else 1.0f

        val totalScale = breatheScale * bassPulseScale
        val cy = h / 2f + floatOffsetY

        // Inner circle diameter ~250dp -> baseRadius ~125dp
        val baseRadius = minOf(125f * density, minOf(w, h) * 0.33f)

        canvas.save()
        canvas.scale(totalScale, totalScale, cx, cy)

        val innerRadius = baseRadius - (2.0f * density) // emerges from behind white ring with zero gap
        val maxBarLength = 42f * density                 // sleek 42dp max protrusion

        // Stroke width set to ~68% of arc pitch at baseRadius for flat-ended block geometry
        val strokeW = (((2.0 * Math.PI * baseRadius) / TOTAL_BARS.toDouble()) * 0.68).toFloat()
        barPaintPrimary.strokeWidth = strokeW
        barPaintSecondary.strokeWidth = strokeW

        var pIdx = 0
        var sIdx = 0

        // 5. Populate pre-allocated line buffers for 200 radial bars (zero sin/cos/allocations)
        for (i in 0 until TOTAL_BARS) {
            val rotatedIdx = (i + rotationOffsetIdx) % TOTAL_BARS
            val cosA = cosTable[rotatedIdx]
            val sinA = sinTable[rotatedIdx]

            val bandIdx = i % BANDS_PER_SECTOR
            val heightNorm = currentBarHeights[bandIdx]
            val barLen = maxBarLength * heightNorm

            // Pass 1: Primary 5-Lobe Wave (1.0x height, ~27% opacity)
            val x1 = cx + innerRadius * cosA
            val y1 = cy + innerRadius * sinA
            val x2 = cx + (innerRadius + barLen) * cosA
            val y2 = cy + (innerRadius + barLen) * sinA

            lineBufferPrimary[pIdx++] = x1
            lineBufferPrimary[pIdx++] = y1
            lineBufferPrimary[pIdx++] = x2
            lineBufferPrimary[pIdx++] = y2

            // Pass 2: Secondary Overlapping Wave (offset +20 indices = +36°, 0.62x height, ~16% opacity)
            val secRotatedIdx = (i + 20 + rotationOffsetIdx) % TOTAL_BARS
            val secCosA = cosTable[secRotatedIdx]
            val secSinA = sinTable[secRotatedIdx]
            val secBarLen = barLen * 0.62f

            val sx1 = cx + innerRadius * secCosA
            val sy1 = cy + innerRadius * secSinA
            val sx2 = cx + (innerRadius + secBarLen) * secCosA
            val sy2 = cy + (innerRadius + secBarLen) * secSinA

            lineBufferSecondary[sIdx++] = sx1
            lineBufferSecondary[sIdx++] = sy1
            lineBufferSecondary[sIdx++] = sx2
            lineBufferSecondary[sIdx++] = sy2
        }

        // Draw both translucent layered passes before drawing the disc & white ring
        canvas.drawLines(lineBufferPrimary, barPaintPrimary)
        canvas.drawLines(lineBufferSecondary, barPaintSecondary)

        circleBounds.set(cx - baseRadius, cy - baseRadius, cx + baseRadius, cy + baseRadius)

        // Update linear gradient if dimensions changed (zero allocations during animation)
        if (cx != lastCx || cy != lastCy || baseRadius != lastRadius) {
            discGradient = LinearGradient(
                cx, cy - baseRadius,
                cx, cy + baseRadius,
                Color.parseColor("#FF5599"),
                Color.parseColor("#FF3B82"),
                Shader.TileMode.CLAMP
            )
            circleFillPaint.shader = discGradient
            lastCx = cx
            lastCy = cy
            lastRadius = baseRadius
        }

        clipPath.reset()
        clipPath.addCircle(cx, cy, baseRadius - 1f, Path.Direction.CW)

        canvas.save()
        try {
            canvas.clipPath(clipPath)

            // Closed / Morphing: Vibrant pink gradient disc + ascending equilateral triangles
            if (morphProgress < 0.95f) {
                canvas.drawOval(circleBounds, circleFillPaint)
                drawAscendingTriangles(canvas, cx, cy, baseRadius)
            }

            // Open / Morphing: Combined launcher background + foreground icons
            if (morphProgress > 0.05f) {
                val alphaInt = (morphProgress * 255f).toInt().coerceIn(0, 255)
                val l = (cx - baseRadius).toInt()
                val t = (cy - baseRadius).toInt()
                val r = (cx + baseRadius).toInt()
                val b = (cy + baseRadius).toInt()

                launcherBgDrawable?.run {
                    setBounds(l, t, r, b)
                    alpha = alphaInt
                    draw(canvas)
                }

                launcherFgDrawable?.run {
                    val inset = (baseRadius * 0.15f).toInt()
                    setBounds(l - inset, t - inset, r + inset, b + inset)
                    alpha = alphaInt
                    draw(canvas)
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            canvas.restore()
        }

        // Crisp 7dp White Outer Ring
        canvas.drawOval(circleBounds, circleBorderPaint)

        // Prominent "osu!" Logo Text inside the pink circle
        textPaint.textSize = baseRadius * 0.84f // Prominent bold "osu!" logo text
        textPaint.alpha = 255
        val textY = cy - ((textPaint.descent() + textPaint.ascent()) / 2f)
        canvas.drawText("osu!", cx, textY, textPaint)

        canvas.restore()

        if (isAudioPlaying || currentBarHeights.any { it > 0.01f } || abs(floatOffsetY) > 0.1f || morphProgress in 0.01f..0.99f) {
            postInvalidateOnAnimation()
        }
    }

    private fun drawAscendingTriangles(canvas: Canvas, cx: Float, cy: Float, radius: Float) {
        val bassBoost = currentBassEnergy.coerceIn(0f, 1f) * 2.2f * density

        for (t in triangles) {
            // Drift upward continuously
            t.y -= (t.baseSpeedY + bassBoost)

            // Recycle seamlessly to bottom once exiting top edge
            if (t.y < -radius - t.sizePx) {
                t.y = radius + t.sizePx + (Math.random() * 20f * density).toFloat()
                t.relX = ((Math.random() * 1.6 - 0.8)).toFloat()
                val sizeDp = 14f + (Math.random() * 38f).toFloat()
                t.sizePx = sizeDp * density
                t.baseSpeedY = (0.35f + (Math.random() * 0.65f).toFloat()) * density
            }

            val tx = cx + t.relX * radius
            val ty = cy + t.y

            val halfS = t.sizePx * 0.5f
            val h = t.sizePx * 0.8660254f // sqrt(3)/2 for equilateral triangle height
            val halfH = h * 0.5f

            tempTrianglePath.reset()
            tempTrianglePath.moveTo(tx, ty - halfH)
            tempTrianglePath.lineTo(tx - halfS, ty + halfH)
            tempTrianglePath.lineTo(tx + halfS, ty + halfH)
            tempTrianglePath.close()

            if (t.isStroked) {
                trianglePaint.style = Paint.Style.STROKE
                trianglePaint.strokeWidth = t.strokeWidthPx
                trianglePaint.color = Color.WHITE
                trianglePaint.alpha = t.alpha
            } else {
                trianglePaint.style = Paint.Style.FILL
                trianglePaint.color = Color.WHITE
                trianglePaint.alpha = t.alpha
            }

            canvas.drawPath(tempTrianglePath, trianglePaint)
        }
    }
}
