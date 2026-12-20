package com.example.mania4k.ui.widget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Real-time vertical frequency spectrum analyzer anchored above the MODS & RANDOM buttons.
 *
 * Driven by Media3 ExoPlayer TeeAudioProcessor PCM audio FFT (zero microphone permissions required).
 * Configured with silence noise-floor threshold, logarithmic FFT bin mapping (50 Hz - 10,000 Hz),
 * 3-tap spatial Gaussian smoothing, natural ballistics, accelerating peak-cap dot gravity,
 * and zero-allocation hardware acceleration on `onDraw`.
 */
class CyanAudioEqualizerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    companion object {
        private const val TAG = "CyanEqualizerView"
        private const val NUM_BARS = 20
    }

    private val barHeights = FloatArray(NUM_BARS)
    private val targetHeights = FloatArray(NUM_BARS)
    private val rawTargetHeights = FloatArray(NUM_BARS)
    private val peakPositions = FloatArray(NUM_BARS)
    private val peakVelocities = FloatArray(NUM_BARS)
    private val peakHoldTicks = IntArray(NUM_BARS)

    private val barRect = RectF()
    private val peakDotRect = RectF()
    private val glowRect = RectF()

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val peakDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#2CE6FF")
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#442CE6FF")
    }

    private var gradientShader: LinearGradient? = null
    private val gradientColors = intArrayOf(
        Color.parseColor("#2CE6FF"),   // Base: Bright cyan matching MODS icon & PLAY border
        Color.parseColor("#38BDF8"),   // Middle: Electric sky blue
        Color.parseColor("#352CE6FF")  // Top tips: Translucent cyan
    )
    private val gradientPositions = floatArrayOf(0.0f, 0.55f, 1.0f)

    private var isAudioPlaying: Boolean = false
    private var isUsingProceduralFallback: Boolean = false

    private var primaryBpm: Double = 120.0
    private var lastBassHitMs: Long = 0L

    var onBassHit: ((Float) -> Unit)? = null

    init {
        isClickable = false
        isFocusable = false
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            gradientShader = LinearGradient(
                0f, h.toFloat(), 0f, 0f,
                gradientColors, gradientPositions,
                Shader.TileMode.CLAMP
            )
            barPaint.shader = gradientShader
        }
    }

    fun setPrimaryBpm(bpm: Double) {
        primaryBpm = if (bpm > 0.0) bpm else 120.0
    }

    fun setAudioPlaying(playing: Boolean) {
        isAudioPlaying = playing
        if (!playing) {
            setAllTargetsZero()
        }
        postInvalidateOnAnimation()
    }

    fun setAllTargetsZero() {
        for (i in 0 until NUM_BARS) {
            rawTargetHeights[i] = 0f
            targetHeights[i] = 0f
        }
        postInvalidateOnAnimation()
    }

    /**
     * Called directly by ExoFftAudioBufferSink when real-time PCM FFT audio data is calculated.
     */
    fun updateFftBars(bars: FloatArray) {
        if (bars.isNotEmpty()) {
            isAudioPlaying = true
            isUsingProceduralFallback = false
            val srcCount = bars.size
            for (i in 0 until NUM_BARS) {
                val srcIndexFloat = (i.toFloat() / NUM_BARS.toFloat()) * (srcCount - 1).toFloat()
                val idx0 = srcIndexFloat.toInt().coerceIn(0, srcCount - 1)
                val idx1 = (idx0 + 1).coerceIn(0, srcCount - 1)
                val frac = srcIndexFloat - idx0
                targetHeights[i] = (bars[idx0] * (1f - frac) + bars[idx1] * frac).coerceIn(0f, 1f)
            }
            postInvalidateOnAnimation()
        }
    }

    fun enableProceduralFallback(enable: Boolean) {
        isUsingProceduralFallback = enable
    }

    /**
     * Procedural spectrum generator with natural acoustic frequency curves
     * (strictly vertical per-bar placement).
     */
    private fun generateProceduralWave(songTimeMs: Long) {
        val bps = (primaryBpm / 60.0).coerceAtLeast(0.6)
        val phase = (songTimeMs / 1000.0) * bps * 2.0 * Math.PI

        var bassSum = 0f
        for (i in 0 until NUM_BARS) {
            val bandRatio = i.toFloat() / (NUM_BARS - 1).toFloat()
            val trebleGain = 1.0f + 0.35f * bandRatio
            val freqMultiplier = 0.75 + (i * 0.38)
            val barBeat = (sin(phase * freqMultiplier + i * 0.42) + 1.0) * 0.42
            val bassPulse = if (i < 5 && sin(phase * 2.0) > 0.60) 0.30 else 0.0

            val rawVal = ((barBeat + bassPulse) * trebleGain).toFloat().coerceIn(0.06f, 0.92f)
            rawTargetHeights[i] = rawVal

            if (i < 4) bassSum += rawVal
        }

        // Spatial 3-tap smoothing in procedural mode too
        for (i in 0 until NUM_BARS) {
            val left = rawTargetHeights[max(0, i - 1)]
            val center = rawTargetHeights[i]
            val right = rawTargetHeights[min(NUM_BARS - 1, i + 1)]
            targetHeights[i] = 0.20f * left + 0.60f * center + 0.20f * right
        }

        val avgBass = bassSum / 4f
        if (avgBass > 0.68f) {
            val now = SystemClock.elapsedRealtime()
            if (now - lastBassHitMs > 240L) {
                lastBassHitMs = now
                post { onBassHit?.invoke(avgBass) }
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        if (isUsingProceduralFallback && isAudioPlaying) {
            generateProceduralWave(SystemClock.elapsedRealtime())
        }

        // Distinct vertical bars with ~38% horizontal spacing
        val barRatio = 0.62f
        val gapRatio = 0.38f
        val unitW = w / (NUM_BARS * barRatio + (NUM_BARS - 1) * gapRatio)
        val barWidth = unitW * barRatio
        val barGap = unitW * gapRatio
        val cornerRadius = (barWidth * 0.45f).coerceIn(1.5f, 4.0f)
        val dotHeight = 2.5f

        for (i in 0 until NUM_BARS) {
            val target = if (isAudioPlaying) targetHeights[i] else 0f
            val current = barHeights[i]

            // Natural ballistics: smooth 0.55f attack on upward hits, fluid 0.12f release decay
            val next = if (target > current) {
                current + (target - current) * 0.55f
            } else {
                current - (current - target) * 0.12f
            }
            val clampedNext = if (next < 0.005f) 0f else next.coerceIn(0f, 1f)
            barHeights[i] = clampedNext

            // Accelerating gravity physics for floating peak dots
            if (clampedNext >= peakPositions[i]) {
                peakPositions[i] = clampedNext
                peakVelocities[i] = 0f
                peakHoldTicks[i] = 4 // Hold brief 4 ticks at peak crest
            } else {
                if (peakHoldTicks[i] > 0) {
                    peakHoldTicks[i]--
                } else {
                    peakVelocities[i] += 0.004f // Gravity acceleration
                    val newPeak = peakPositions[i] - peakVelocities[i]
                    peakPositions[i] = if (newPeak < 0.005f) 0f else newPeak.coerceAtLeast(clampedNext)
                }
            }

            val x = i * (barWidth + barGap)
            val barH = (h * barHeights[i]).coerceAtLeast(0f)

            if (barH > 1f) {
                val yTop = h - barH

                // Subtle cyan glow behind active bars
                if (barHeights[i] > 0.22f) {
                    glowRect.set(x - 2f, yTop - 2f, x + barWidth + 2f, h)
                    glowPaint.alpha = ((barHeights[i] * 0.35f) * 255f).toInt().coerceIn(0, 90)
                    canvas.drawRoundRect(glowRect, cornerRadius + 2f, cornerRadius + 2f, glowPaint)
                }

                barRect.set(x, yTop, x + barWidth, h)
                canvas.drawRoundRect(barRect, cornerRadius, cornerRadius, barPaint)
            }

            // Draw thin 2.5dp cyan floating peak-cap dot above each bar (falls and disappears completely at 0f)
            val peakH = peakPositions[i]
            if (peakH > 0.02f && isAudioPlaying) {
                val peakY = (h - (h * peakH) - dotHeight - 2f).coerceIn(0f, h - dotHeight)
                peakDotRect.set(x, peakY, x + barWidth, peakY + dotHeight)
                peakDotPaint.alpha = ((peakH.coerceIn(0.25f, 1.0f)) * 255f).toInt().coerceIn(0, 255)
                canvas.drawRoundRect(peakDotRect, 1.5f, 1.5f, peakDotPaint)
            }
        }

        if (isAudioPlaying || barHeights.any { it > 0.001f } || peakPositions.any { it > 0.001f }) {
            postInvalidateOnAnimation()
        }
    }

    fun stopAudioAnimation() {
        setAudioPlaying(false)
    }

    fun releaseVisualizer() {
        setAudioPlaying(false)
    }

    override fun onDetachedFromWindow() {
        releaseVisualizer()
        super.onDetachedFromWindow()
    }
}
