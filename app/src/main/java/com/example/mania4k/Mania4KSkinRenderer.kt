package com.example.mania4k

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.example.mania4k.data.settings.ReceptorStyleOverride
import com.example.mania4k.skin.Mania4KSkinManager
import kotlin.math.cos
import kotlin.math.sin

class Mania4KSkinRenderer {

    var skinType: ManiaSkinType = ManiaSkinType.BAR
    var receptorStyleOverride: ReceptorStyleOverride = ReceptorStyleOverride.AUTO_OSK

    var keyColors: IntArray = intArrayOf(
        Color.parseColor("#F8FAFC"), // K1
        Color.parseColor("#2CE6FF"), // K2
        Color.parseColor("#2CE6FF"), // K3
        Color.parseColor("#F8FAFC")  // K4
    )

    fun updateKeyColors(colors: IntArray) {
        for (i in 0 until minOf(4, colors.size)) {
            keyColors[i] = colors[i]
        }
    }

    private val circleSprites = CircleManiaSpriteCache()
    private val spritePaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    // Reusable geometry objects (zero per-frame allocations)
    private val rect = RectF()
    private val arrowPath = Path()

    // Pre-allocated stage side graphics bounds (zero per-frame allocations at 120Hz)
    private val stageLeftRect = RectF()
    private val stageRightRect = RectF()
    private val stagePaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    fun drawStageSideGraphics(
        canvas: Canvas,
        playfieldLeft: Float,
        playfieldRight: Float,
        screenHeight: Float,
        context: Context? = null
    ) {
        val bmpLeft = Mania4KSkinManager.getStageLeftBitmap(context)
        if (bmpLeft != null && !bmpLeft.isRecycled && bmpLeft.height > 0) {
            val aspect = bmpLeft.width.toFloat() / bmpLeft.height.toFloat().coerceAtLeast(1f)
            val scaledWidth = screenHeight * aspect
            stageLeftRect.set(
                playfieldLeft - scaledWidth,
                0f,
                playfieldLeft,
                screenHeight
            )
            canvas.drawBitmap(bmpLeft, null, stageLeftRect, stagePaint)
        }

        val bmpRight = Mania4KSkinManager.getStageRightBitmap(context)
        if (bmpRight != null && !bmpRight.isRecycled && bmpRight.height > 0) {
            val aspect = bmpRight.width.toFloat() / bmpRight.height.toFloat().coerceAtLeast(1f)
            val scaledWidth = screenHeight * aspect
            stageRightRect.set(
                playfieldRight,
                0f,
                playfieldRight + scaledWidth,
                screenHeight
            )
            canvas.drawBitmap(bmpRight, null, stageRightRect, stagePaint)
        }
    }

    // --- BAR SKIN PAINTS ---
    private val barOuterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#4CC9F0") }
    private val barInnerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F72585") }
    private val barHoldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#884CC9F0") }
    private val barReceptorStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4f
        color = Color.parseColor("#2CE6FF")
    }
    private val barReceptorFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#66FFFFFF")
    }

    // --- CIRCLE MANIA PAINTS ---
    private val circleHoldBodyFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#8C8E96A4")
    }
    private val circleReceptorRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.5f
        color = Color.parseColor("#2CE6FF")
    }
    private val circleReceptorPressed = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#882CE6FF")
    }
    private val circleNoteBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
    }
    private val circleNoteFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    // --- ARROW SKIN PAINTS ---
    private val arrowOuterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#38BDF8")
    }
    private val arrowInnerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#FB7185")
    }
    private val arrowOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4.5f
        color = Color.WHITE
    }
    private val arrowHoldBodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#8838BDF8")
    }
    private val arrowReceptorIdle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4f
        color = Color.parseColor("#2CE6FF")
    }
    private val arrowReceptorPressed = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#CCFFFFFF")
    }

    fun drawReceptor(
        canvas: Canvas,
        lane: Int,
        laneLeft: Float,
        laneWidth: Float,
        hitLineY: Float,
        noteHeight: Float,
        isPressed: Boolean
    ) {
        val centerX = laneLeft + laneWidth * 0.5f

        val activeReceptorStyle = when (receptorStyleOverride) {
            ReceptorStyleOverride.BAR -> ManiaSkinType.BAR
            ReceptorStyleOverride.CIRCLE -> ManiaSkinType.CIRCLE
            ReceptorStyleOverride.ARROW -> ManiaSkinType.ARROW
            ReceptorStyleOverride.AUTO_OSK -> null
        }

        // 1. Draw custom OSK skin receptor bitmap if present in active custom skin (and not overridden)
        if (activeReceptorStyle == null && Mania4KSkinManager.isCustomOskActive) {
            val customBmp = if (isPressed) {
                Mania4KSkinManager.getKeyPressedBitmap(lane) ?: Mania4KSkinManager.getKeyIdleBitmap(lane)
            } else {
                Mania4KSkinManager.getKeyIdleBitmap(lane)
            }

            if (customBmp != null && !customBmp.isRecycled) {
                val drawWidth = (laneWidth * 0.92f).coerceAtLeast(10f)
                val aspect = customBmp.height.toFloat() / customBmp.width.toFloat().coerceAtLeast(1f)
                val targetHeight = drawWidth * aspect
                rect.set(
                    centerX - drawWidth * 0.5f,
                    hitLineY - targetHeight * 0.5f,
                    centerX + drawWidth * 0.5f,
                    hitLineY + targetHeight * 0.5f
                )
                if (isPressed && Mania4KSkinManager.getKeyPressedBitmap(lane) == null) {
                    val scaleW = drawWidth * 0.94f
                    val scaleH = targetHeight * 0.94f
                    rect.set(
                        centerX - scaleW * 0.5f,
                        hitLineY - scaleH * 0.5f,
                        centerX + scaleW * 0.5f,
                        hitLineY + scaleH * 0.5f
                    )
                }
                canvas.drawBitmap(customBmp, null, rect, spritePaint)
                return
            }
        }

        val effectiveStyle = activeReceptorStyle ?: skinType
        val laneColor = keyColors.getOrElse(lane) { Color.parseColor("#2CE6FF") }

        // 2. Vector skin receptor fallback (BAR, CIRCLE, ARROW) when custom receptor bitmap is null or overridden
        when (effectiveStyle) {
            ManiaSkinType.BAR -> {
                val barH = (noteHeight * 0.35f).coerceIn(14f, 44f)
                rect.set(
                    laneLeft + 8f,
                    hitLineY - barH * 0.5f,
                    laneLeft + laneWidth - 8f,
                    hitLineY + barH * 0.5f
                )
                barReceptorStroke.color = laneColor
                if (isPressed) canvas.drawRoundRect(rect, 8f, 8f, barReceptorFill)
                canvas.drawRoundRect(rect, 8f, 8f, barReceptorStroke)
            }

            ManiaSkinType.CIRCLE -> {
                val radius = (laneWidth * 0.38f).coerceAtLeast(18f)
                circleReceptorRing.color = laneColor
                circleReceptorPressed.color = laneColor
                if (isPressed) {
                    canvas.drawCircle(centerX, hitLineY, radius, circleReceptorPressed)
                }
                canvas.drawCircle(centerX, hitLineY, radius, circleReceptorRing)
            }

            ManiaSkinType.ARROW -> {
                val radius = (laneWidth * 0.36f).coerceAtLeast(18f)
                arrowReceptorIdle.color = laneColor
                buildArrowPath(arrowPath, lane, centerX, hitLineY, radius)
                if (isPressed) {
                    canvas.drawPath(arrowPath, arrowReceptorPressed)
                }
                canvas.drawPath(arrowPath, arrowReceptorIdle)
            }
        }
    }

    fun drawHoldBody(
        canvas: Canvas,
        lane: Int,
        laneLeft: Float,
        laneWidth: Float,
        topY: Float,
        bottomY: Float,
        alphaMultiplier: Float = 1.0f
    ) {
        if (bottomY <= topY) return
        val clampedAlpha = alphaMultiplier.coerceIn(0f, 1f)
        val isOuter = (lane == 0 || lane == 3)
        val laneColor = keyColors.getOrElse(lane) { if (isOuter) Color.parseColor("#4CC9F0") else Color.parseColor("#F72585") }

        val centerX = laneLeft + laneWidth * 0.5f

        if (Mania4KSkinManager.isCustomOskActive) {
            val bodyBmp = Mania4KSkinManager.getHoldBodyBitmap(lane)
            val drawWidth = (laneWidth * 0.90f).coerceAtLeast(10f)

            rect.set(centerX - drawWidth * 0.5f, topY, centerX + drawWidth * 0.5f, bottomY)

            if (bodyBmp != null && !bodyBmp.isRecycled) {
                val origAlpha = spritePaint.alpha
                spritePaint.alpha = (clampedAlpha * 255).toInt().coerceIn(0, 255)
                canvas.drawBitmap(bodyBmp, null, rect, spritePaint)
                spritePaint.alpha = origAlpha
            } else {
                barHoldPaint.color = laneColor
                drawPaintWithAlpha(canvas, rect, barHoldPaint, clampedAlpha, roundRadius = 0f)
            }
            return
        }

        when (skinType) {
            ManiaSkinType.BAR -> {
                barHoldPaint.color = laneColor
                rect.set(laneLeft + 18f, topY, laneLeft + laneWidth - 18f, bottomY)
                drawPaintWithAlpha(canvas, rect, barHoldPaint, clampedAlpha, roundRadius = 0f)
            }

            ManiaSkinType.CIRCLE -> {
                val radius = (laneWidth * 0.38f).coerceAtLeast(18f)
                circleHoldBodyFill.color = laneColor
                rect.set(centerX - radius, topY, centerX + radius, bottomY)
                drawPaintWithAlpha(canvas, rect, circleHoldBodyFill, clampedAlpha, roundRadius = 0f)

                val origAlpha = circleHoldBodyFill.alpha
                circleHoldBodyFill.alpha = (origAlpha * clampedAlpha).toInt().coerceIn(0, 255)
                canvas.drawCircle(centerX, topY, radius, circleHoldBodyFill)
                canvas.drawCircle(centerX, bottomY, radius, circleHoldBodyFill)
                canvas.drawCircle(centerX, topY, radius, circleNoteBorderPaint)
                canvas.drawCircle(centerX, bottomY, radius, circleNoteBorderPaint)
                circleHoldBodyFill.alpha = origAlpha
            }

            ManiaSkinType.ARROW -> {
                val halfTrail = laneWidth * 0.18f
                arrowHoldBodyPaint.color = laneColor
                rect.set(centerX - halfTrail, topY, centerX + halfTrail, bottomY)
                drawPaintWithAlpha(canvas, rect, arrowHoldBodyPaint, clampedAlpha, roundRadius = 10f)
            }
        }
    }

    private fun drawPaintWithAlpha(
        canvas: Canvas,
        bounds: RectF?,
        basePaint: Paint,
        alphaMultiplier: Float,
        roundRadius: Float = 0f
    ) {
        val originalAlpha = basePaint.alpha
        basePaint.alpha = (originalAlpha * alphaMultiplier).toInt().coerceIn(0, 255)
        if (bounds != null) {
            if (roundRadius > 0f) {
                canvas.drawRoundRect(bounds, roundRadius, roundRadius, basePaint)
            } else {
                canvas.drawRect(bounds, basePaint)
            }
        }
        basePaint.alpha = originalAlpha
    }

    fun drawNoteHead(
        canvas: Canvas,
        lane: Int,
        laneLeft: Float,
        laneWidth: Float,
        centerY: Float,
        noteHeight: Float,
        isHoldHead: Boolean
    ) {
        if (Mania4KSkinManager.isCustomOskActive) {
            val noteBmp = if (isHoldHead) {
                Mania4KSkinManager.getHoldHeadBitmap(lane)
            } else {
                Mania4KSkinManager.getNoteHeadBitmap(lane)
            }

            if (noteBmp != null && !noteBmp.isRecycled) {
                val centerX = laneLeft + laneWidth * 0.5f
                val drawWidth = (laneWidth * 0.90f).coerceAtLeast(10f)
                val aspect = noteBmp.height.toFloat() / noteBmp.width.toFloat().coerceAtLeast(1f)
                val targetHeight = drawWidth * aspect
                rect.set(
                    centerX - drawWidth * 0.5f,
                    centerY - targetHeight * 0.5f,
                    centerX + drawWidth * 0.5f,
                    centerY + targetHeight * 0.5f
                )
                canvas.drawBitmap(noteBmp, null, rect, spritePaint)
                return
            }
        }

        val centerX = laneLeft + laneWidth * 0.5f
        val isOuter = (lane == 0 || lane == 3)
        val laneColor = keyColors.getOrElse(lane) { if (isOuter) Color.parseColor("#4CC9F0") else Color.parseColor("#F72585") }

        when (skinType) {
            ManiaSkinType.BAR -> {
                val barH = (noteHeight * 0.35f).coerceIn(14f, 44f)
                rect.set(
                    laneLeft + 10f,
                    centerY - barH * 0.5f,
                    laneLeft + laneWidth - 10f,
                    centerY + barH * 0.5f
                )
                barInnerPaint.color = laneColor
                canvas.drawRoundRect(rect, 10f, 10f, barInnerPaint)
            }

            ManiaSkinType.CIRCLE -> {
                val radius = (laneWidth * 0.38f).coerceAtLeast(18f)

                // Outer border ring
                circleNoteBorderPaint.color = Color.WHITE
                canvas.drawCircle(centerX, centerY, radius, circleNoteBorderPaint)

                // Filled inner circle matching custom key color!
                circleNoteFillPaint.color = laneColor
                canvas.drawCircle(centerX, centerY, radius * 0.82f, circleNoteFillPaint)
            }

            ManiaSkinType.ARROW -> {
                val radius = (laneWidth * 0.36f).coerceAtLeast(18f)
                buildArrowPath(arrowPath, lane, centerX, centerY, radius)
                arrowInnerPaint.color = laneColor
                canvas.drawPath(arrowPath, arrowInnerPaint)
                canvas.drawPath(arrowPath, arrowOutlinePaint)
            }
        }
    }

    fun drawHoldTail(
        canvas: Canvas,
        lane: Int,
        laneLeft: Float,
        laneWidth: Float,
        centerY: Float,
        noteHeight: Float
    ) {
        if (Mania4KSkinManager.isCustomOskActive) {
            val tailBmp = Mania4KSkinManager.getHoldTailBitmap(lane)
                ?: Mania4KSkinManager.getHoldHeadBitmap(lane)
                ?: Mania4KSkinManager.getNoteHeadBitmap(lane)

            if (tailBmp != null && !tailBmp.isRecycled) {
                val centerX = laneLeft + laneWidth * 0.5f
                val drawWidth = (laneWidth * 0.90f).coerceAtLeast(10f)
                val aspect = tailBmp.height.toFloat() / tailBmp.width.toFloat().coerceAtLeast(1f)
                val targetHeight = drawWidth * aspect
                rect.set(
                    centerX - drawWidth * 0.5f,
                    centerY - targetHeight * 0.5f,
                    centerX + drawWidth * 0.5f,
                    centerY + targetHeight * 0.5f
                )
                canvas.drawBitmap(tailBmp, null, rect, spritePaint)
            }
        }
    }

    fun drawJudgment(canvas: Canvas, judgment: ManiaJudgment, centerX: Float, centerY: Float) {
        val judgmentBmp = Mania4KSkinManager.getJudgmentBitmap(judgment)
        if (judgmentBmp != null) {
            val drawWidth = 260f
            val bmpRatio = judgmentBmp.height.toFloat() / judgmentBmp.width.toFloat().coerceAtLeast(1f)
            val drawHeight = drawWidth * bmpRatio
            rect.set(
                centerX - drawWidth * 0.5f,
                centerY - drawHeight * 0.5f,
                centerX + drawWidth * 0.5f,
                centerY + drawHeight * 0.5f
            )
            canvas.drawBitmap(judgmentBmp, null, rect, spritePaint)
        }
    }

    fun release() {
        circleSprites.release()
    }

    private fun buildArrowPath(path: Path, lane: Int, cx: Float, cy: Float, r: Float) {
        path.reset()
        val angleDeg = when (lane) {
            0 -> -90f // Left
            1 -> 180f // Down
            2 -> 0f   // Up
            3 -> 90f  // Right
            else -> 0f
        }

        val pts = floatArrayOf(
            0f, -r,
            r, 0.05f * r,
            0.42f * r, 0.05f * r,
            0.42f * r, r,
            -0.42f * r, r,
            -0.42f * r, 0.05f * r,
            -r, 0.05f * r
        )

        val rad = Math.toRadians(angleDeg.toDouble())
        val cos = cos(rad).toFloat()
        val sin = sin(rad).toFloat()

        for (i in pts.indices step 2) {
            val x = pts[i]
            val y = pts[i + 1]
            val rx = cx + (x * cos - y * sin)
            val ry = cy + (x * sin + y * cos)
            if (i == 0) path.moveTo(rx, ry) else path.lineTo(rx, ry)
        }
        path.close()
    }
}
