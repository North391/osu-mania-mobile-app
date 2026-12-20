package com.example.mania4k.ui.widget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import com.example.mania4k.Mania4KSkinRenderer
import com.example.mania4k.data.settings.NoteSkinType
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class SkinGameplayPreviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var noteSkin: NoteSkinType = NoteSkinType.BAR
    private var scrollSpeed: Int = 24
    private var backgroundDimPercent: Int = 70
    private var noteSizeScale: Float = 1.0f
    private var hitPosition: Int = 402 // 240..480 (402 = osu!mania default)
    private var laneWidthOffsetPx: Int = 0
    private var playfieldZoomPercent: Int = 100 // 50..100 %
    private var isAnimating: Boolean = false
    private val skinRenderer = Mania4KSkinRenderer()

    private val keyColors = intArrayOf(
        Color.parseColor("#F8FAFC"), // K1
        Color.parseColor("#2CE6FF"), // K2
        Color.parseColor("#2CE6FF"), // K3
        Color.parseColor("#F8FAFC")  // K4
    )

    private val laneFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#111728")
        style = Paint.Style.FILL
    }
    private val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#26324D")
        strokeWidth = 2f
    }
    private val hitLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#38BDF8")
        strokeWidth = 3f
    }
    private val notePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val holdBodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val receptorStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }

    private val tempRect = RectF()
    private val arrowPath = Path()

    private data class PreviewNote(val col: Int, val startMs: Long, val holdMs: Long)

    private val loopDurationMs = 2400L
    private val pattern = listOf(
        PreviewNote(0, 150L, 0L),
        PreviewNote(1, 450L, 520L),
        PreviewNote(3, 750L, 0L),
        PreviewNote(2, 1050L, 600L),
        PreviewNote(0, 1450L, 450L),
        PreviewNote(3, 1750L, 0L),
        PreviewNote(1, 2050L, 0L)
    )

    fun setNoteSkin(skin: NoteSkinType) {
        noteSkin = skin
        invalidate()
    }

    fun setScrollSpeed(speed: Int) {
        scrollSpeed = speed.coerceIn(10, 100)
        invalidate()
    }

    fun setBackgroundDim(dimPercent: Int) {
        backgroundDimPercent = dimPercent.coerceIn(0, 100)
        invalidate()
    }

    fun setKeyColors(colors: IntArray) {
        for (i in 0 until minOf(4, colors.size)) {
            keyColors[i] = colors[i]
        }
        invalidate()
    }

    fun setKeyColor(keyIndex: Int, color: Int) {
        if (keyIndex in 0..3) {
            keyColors[keyIndex] = color
            invalidate()
        }
    }

    fun setNoteSizePercent(percent: Int) {
        noteSizeScale = (percent.coerceIn(50, 150) / 100f)
        invalidate()
    }

    fun setHitPosition(position: Int) {
        hitPosition = position.coerceIn(240, 480)
        invalidate()
    }

    fun setLaneWidthOffsetPx(offsetPx: Int) {
        laneWidthOffsetPx = offsetPx.coerceIn(0, 40)
        invalidate()
    }

    fun setPlayfieldZoomPercent(percent: Int) {
        playfieldZoomPercent = percent.coerceIn(50, 100)
        invalidate()
    }

    fun startPreviewLoop() {
        if (!isAnimating) {
            isAnimating = true
            postInvalidateOnAnimation()
        }
    }

    fun stopPreviewLoop() {
        isAnimating = false
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // Simulated dim backdrop
        val dimAlpha = ((backgroundDimPercent / 100f) * 235f).toInt().coerceIn(20, 245)
        canvas.drawColor(Color.argb(dimAlpha, 11, 15, 26))

        val zoomScale = (playfieldZoomPercent.coerceIn(50, 100) / 100f)
        val laneGap = laneWidthOffsetPx.toFloat()
        val maxPlayfieldW = (w * 0.86f)
        val basePlayfieldW = (w * 0.62f).coerceAtLeast(150f)
        val totalGaps = laneGap * 3f
        val unzoomedPlayfieldW = (basePlayfieldW + totalGaps).coerceAtMost(maxPlayfieldW)
        val effectivePlayfieldW = unzoomedPlayfieldW * zoomScale
        val laneW = ((effectivePlayfieldW - totalGaps) / 4f).coerceAtLeast(12f)
        val leftX = (w - effectivePlayfieldW) * 0.5f
        val rightX = leftX + effectivePlayfieldW

        val normalizedHitRatio = (hitPosition / 480f).coerceIn(0.50f, 1.0f)
        val hitY = (h * normalizedHitRatio).coerceIn(h * 0.40f, h - 16f)

        // Draw Stage Side-Graphics (mania_stage_left & mania_stage_right)
        skinRenderer.drawStageSideGraphics(canvas, leftX, rightX, h)

        canvas.drawLine(leftX, hitY, rightX, hitY, hitLinePaint)

        // Draw bottom receptors at hitY using per-key color keyColors[col]
        for (col in 0 until 4) {
            val colLeft = leftX + col * (laneW + laneGap)
            drawSkinShape(
                canvas = canvas,
                col = col,
                colLeft = colLeft,
                laneW = laneW,
                centerY = hitY,
                color = keyColors[col],
                isReceptor = true
            )
        }

        val pxPerMs = (h / 950f) * (scrollSpeed / 24f) * zoomScale
        val nowMs = SystemClock.uptimeMillis() % loopDurationMs

        for (note in pattern) {
            val colLeft = leftX + note.col * (laneW + laneGap)
            val isLongNote = note.holdMs > 0L
            val activeColor = keyColors[note.col]

            for (cycleOffset in -1..1) {
                val noteStart = note.startMs + cycleOffset * loopDurationMs
                val headY = hitY - (noteStart - nowMs) * pxPerMs

                if (isLongNote) {
                    val tailY = hitY - ((noteStart + note.holdMs) - nowMs) * pxPerMs
                    if (headY < -40f || tailY > h + 40f) continue

                    val clampedBottom = headY.coerceAtMost(hitY)
                    val clampedTop = tailY.coerceAtLeast(0f)

                    if (clampedBottom > clampedTop) {
                        val scaledWidth = (laneW * 0.62f * noteSizeScale).coerceIn(8f, laneW * 0.92f)
                        val bodyLeft = colLeft + (laneW - scaledWidth) * 0.5f
                        holdBodyPaint.color = activeColor
                        holdBodyPaint.alpha = 120
                        tempRect.set(bodyLeft, clampedTop, bodyLeft + scaledWidth, clampedBottom)
                        canvas.drawRoundRect(tempRect, 10f, 10f, holdBodyPaint)
                    }

                    if (tailY in -24f..hitY) {
                        drawSkinShape(canvas, note.col, colLeft, laneW, tailY, activeColor, isReceptor = false)
                    }
                    if (headY in -24f..hitY) {
                        drawSkinShape(canvas, note.col, colLeft, laneW, headY, activeColor, isReceptor = false)
                    }
                } else {
                    if (headY in -24f..hitY) {
                        drawSkinShape(canvas, note.col, colLeft, laneW, headY, activeColor, isReceptor = false)
                    }
                }
            }
        }

        if (isAnimating) {
            postInvalidateOnAnimation()
        }
    }

    private fun drawSkinShape(
        canvas: Canvas,
        col: Int,
        colLeft: Float,
        laneW: Float,
        centerY: Float,
        color: Int,
        isReceptor: Boolean
    ) {
        val cx = colLeft + laneW * 0.5f
        val effectiveW = (laneW * 0.76f * noteSizeScale).coerceIn(10f, laneW * 0.96f)
        val halfW = effectiveW * 0.5f

        when (noteSkin) {
            NoteSkinType.BAR -> {
                val barHalfH = (laneW * 0.16f * noteSizeScale).coerceIn(5f, 22f)
                tempRect.set(cx - halfW, centerY - barHalfH, cx + halfW, centerY + barHalfH)
                if (isReceptor) {
                    receptorStrokePaint.color = color
                    receptorStrokePaint.alpha = 190
                    canvas.drawRoundRect(tempRect, 8f, 8f, receptorStrokePaint)
                } else {
                    notePaint.color = color
                    notePaint.alpha = 255
                    canvas.drawRoundRect(tempRect, 8f, 8f, notePaint)
                }
            }

            NoteSkinType.CIRCLE -> {
                val radius = (laneW * 0.34f * noteSizeScale).coerceIn(6f, laneW * 0.48f)
                if (isReceptor) {
                    receptorStrokePaint.color = color
                    receptorStrokePaint.alpha = 190
                    canvas.drawCircle(cx, centerY, radius, receptorStrokePaint)
                } else {
                    notePaint.color = color
                    notePaint.alpha = 255
                    canvas.drawCircle(cx, centerY, radius, notePaint)
                }
            }

            NoteSkinType.ARROW -> {
                val angleDeg = when (col) {
                    0 -> 180f
                    1 -> 90f
                    2 -> -90f
                    else -> 0f
                }
                val r = (laneW * 0.36f * noteSizeScale).coerceIn(7f, laneW * 0.48f)
                buildArrowPath(cx, centerY, r, angleDeg)
                if (isReceptor) {
                    receptorStrokePaint.color = color
                    receptorStrokePaint.alpha = 190
                    canvas.drawPath(arrowPath, receptorStrokePaint)
                } else {
                    notePaint.color = color
                    notePaint.alpha = 255
                    canvas.drawPath(arrowPath, notePaint)
                }
            }
        }
    }

    private fun buildArrowPath(cx: Float, cy: Float, radius: Float, angleDeg: Float) {
        arrowPath.reset()
        val rad = angleDeg * (PI / 180.0)
        val cosA = cos(rad).toFloat()
        val sinA = sin(rad).toFloat()

        fun rotX(x: Float, y: Float) = cx + x * cosA - y * sinA
        fun rotY(x: Float, y: Float) = cy + x * sinA + y * cosA

        val pts = arrayOf(
            floatArrayOf(radius, 0f),
            floatArrayOf(0f, -radius * 0.85f),
            floatArrayOf(0f, -radius * 0.35f),
            floatArrayOf(-radius * 0.85f, -radius * 0.35f),
            floatArrayOf(-radius * 0.85f, radius * 0.35f),
            floatArrayOf(0f, radius * 0.35f),
            floatArrayOf(0f, radius * 0.85f)
        )
        arrowPath.moveTo(rotX(pts[0][0], pts[0][1]), rotY(pts[0][0], pts[0][1]))
        for (i in 1 until pts.size) {
            arrowPath.lineTo(rotX(pts[i][0], pts[i][1]), rotY(pts[i][0], pts[i][1]))
        }
        arrowPath.close()
    }
}
