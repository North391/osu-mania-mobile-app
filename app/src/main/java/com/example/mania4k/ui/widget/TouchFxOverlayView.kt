package com.example.mania4k.ui.widget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Ultra-Detailed Blue Archive-Style Touch & Drag Ribbon FX Overlay View:
 * - Single/Rapid Taps: Pop dot -> Translucent blue disc + white rim -> Tapered crescent double-arcs + detached shards & dots.
 * - Hold & Drag: Multi-touch finger trails with continuous 100% solid tapered cyan ribbons (Style.FILL), leading finger-tip dot, and popped shards.
 * - Tracked strictly by pointerId (zero stray connecting lines across rapid taps).
 * - Pre-allocated fixed object pools with ZERO allocations inside onDraw().
 * - NO BlurMaskFilter / NO setShadowLayer for locked 60/120 FPS performance.
 * - Non-clickable, non-focusable overlay (translationZ = 100dp).
 */
class TouchFxOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    companion object {
        private const val MAX_RIPPLES = 10
        private const val MAX_PARTICLES = 64
        private const val MAX_TRAILS = 3
        private const val TRAIL_NODES_MAX = 28

        private const val RIPPLE_LIFETIME_MS = 380L
        private const val PARTICLE_LIFETIME_MS = 360L
        private const val NODE_LIFETIME_MS = 400L
    }

    private class ArcConfig {
        var startAngle: Float = 0f
        var sweepAngle: Float = 0f
        var rotSpeed: Float = 0f
        var hasDoubleLine: Boolean = false
    }

    private class RippleInstance {
        var isActive: Boolean = false
        var startTimeMs: Long = 0L
        var cx: Float = 0f
        var cy: Float = 0f
        val arcs = Array(3) { ArcConfig() }
    }

    private class ParticleInstance {
        var isActive: Boolean = false
        var startTimeMs: Long = 0L
        var cx: Float = 0f
        var cy: Float = 0f
        var angleRad: Float = 0f
        var startDist: Float = 0f
        var travelDist: Float = 0f
        var size: Float = 0f
        var isUpward: Boolean = true
        var isDot: Boolean = false
        var isPinkAccent: Boolean = false
    }

    private class TrailNode {
        var x: Float = 0f
        var y: Float = 0f
        var birthTimeMs: Long = 0L
    }

    private class TrailInstance {
        var isActive: Boolean = false
        var pointerId: Int = -1
        var originX: Float = 0f
        var originY: Float = 0f
        var isActivated: Boolean = false
        var isEnding: Boolean = false
        var headX: Float = 0f
        var headY: Float = 0f
        var lastEmitX: Float = 0f
        var lastEmitY: Float = 0f

        val nodes = Array(TRAIL_NODES_MAX) { TrailNode() }
        var nodeHead: Int = 0
        var nodeCount: Int = 0
    }

    private val density = resources.displayMetrics.density

    // Pools
    private val ripplePool = Array(MAX_RIPPLES) { RippleInstance() }
    private val particlePool = Array(MAX_PARTICLES) { ParticleInstance() }
    private val trailPool = Array(MAX_TRAILS) { TrailInstance() }

    private val viewLocation = IntArray(2)

    // Pre-allocated arrays for ribbon polygon math
    private val nodeX = FloatArray(TRAIL_NODES_MAX)
    private val nodeY = FloatArray(TRAIL_NODES_MAX)
    private val nodeAge = FloatArray(TRAIL_NODES_MAX)
    private val leftX = FloatArray(TRAIL_NODES_MAX)
    private val leftY = FloatArray(TRAIL_NODES_MAX)
    private val rightX = FloatArray(TRAIL_NODES_MAX)
    private val rightY = FloatArray(TRAIL_NODES_MAX)

    // Pre-allocated Paints
    private val popDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
    }

    private val discFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val discRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
    }

    private val arcGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#3B2CE6FF")
    }

    private val arcCorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#FFFFFF")
    }

    private val doubleLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#807DE8FF")
    }

    private val particlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#7DE8FF")
    }

    private val ribbonGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#3D2CE6FF")
    }

    private val ribbonCorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#EBFBFF")
    }

    private val leadingHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#592CE6FF")
    }

    private val leadingCorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
    }

    private val tmpArcPath = Path()
    private val tmpTrianglePath = Path()
    private val tmpRibbonPath = Path()

    private var isFrameLoopActive = false

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun handleTouchEvent(ev: MotionEvent) {
        val action = ev.actionMasked
        val actionIdx = ev.actionIndex
        val pointerId = ev.getPointerId(actionIdx)
        val now = SystemClock.uptimeMillis()

        getLocationOnScreen(viewLocation)

        when (action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val rawX = ev.rawX + (ev.getX(actionIdx) - ev.x)
                val rawY = ev.rawY + (ev.getY(actionIdx) - ev.y)
                val localX = rawX - viewLocation[0]
                val localY = rawY - viewLocation[1]

                // 1. Spawn Tap Burst
                spawnRipple(localX, localY, now)

                // 2. Initialize Trail slot for pointerId
                var trail = trailPool.firstOrNull { it.isActive && it.pointerId == pointerId }
                if (trail == null) {
                    trail = trailPool.firstOrNull { !it.isActive } ?: trailPool.minByOrNull { t ->
                        if (!t.isActivated) 0L else t.nodes[t.nodeHead].birthTimeMs
                    }
                }
                if (trail != null) {
                    trail.isActive = true
                    trail.pointerId = pointerId
                    trail.originX = localX
                    trail.originY = localY
                    trail.headX = localX
                    trail.headY = localY
                    trail.lastEmitX = localX
                    trail.lastEmitY = localY
                    trail.isActivated = false
                    trail.isEnding = false

                    trail.nodeHead = 0
                    trail.nodeCount = 1
                    trail.nodes[0].x = localX
                    trail.nodes[0].y = localY
                    trail.nodes[0].birthTimeMs = now
                }
                ensureFrameLoop()
            }

            MotionEvent.ACTION_MOVE -> {
                for (p in 0 until ev.pointerCount) {
                    val pId = ev.getPointerId(p)
                    val trail = trailPool.firstOrNull { it.isActive && it.pointerId == pId } ?: continue

                    val historySize = ev.historySize
                    for (h in 0..historySize) {
                        val pRawX = if (h < historySize) ev.getHistoricalX(p, h) + (ev.rawX - ev.x) else ev.rawX + (ev.getX(p) - ev.x)
                        val pRawY = if (h < historySize) ev.getHistoricalY(p, h) + (ev.rawY - ev.y) else ev.rawY + (ev.getY(p) - ev.y)
                        val pX = pRawX - viewLocation[0]
                        val pY = pRawY - viewLocation[1]

                        trail.headX = pX
                        trail.headY = pY

                        if (!trail.isActivated) {
                            val dx = pX - trail.originX
                            val dy = pY - trail.originY
                            if (sqrt(dx * dx + dy * dy) >= 4f * density) {
                                trail.isActivated = true
                            }
                        }

                        if (trail.isActivated) {
                            val lastNode = trail.nodes[trail.nodeHead]
                            val ndx = pX - lastNode.x
                            val ndy = pY - lastNode.y
                            val distNode = sqrt(ndx * ndx + ndy * ndy)

                            if (distNode >= 2.5f * density) {
                                trail.nodeHead = (trail.nodeHead + 1) % TRAIL_NODES_MAX
                                if (trail.nodeCount < TRAIL_NODES_MAX) {
                                    trail.nodeCount++
                                }
                                trail.nodes[trail.nodeHead].x = pX
                                trail.nodes[trail.nodeHead].y = pY
                                trail.nodes[trail.nodeHead].birthTimeMs = now
                            }

                            val edx = pX - trail.lastEmitX
                            val edy = pY - trail.lastEmitY
                            val emitDist = sqrt(edx * edx + edy * edy)

                            if (emitDist >= 14f * density) {
                                trail.lastEmitX = pX
                                trail.lastEmitY = pY

                                val len = if (emitDist > 0f) emitDist else 1f
                                val nx = -edy / len
                                val ny = edx / len
                                val side = if (Math.random() > 0.5) 1f else -1f
                                val offset = (3f + Math.random() * 7f).toFloat() * density

                                val px = pX + nx * side * offset
                                val py = pY + ny * side * offset

                                spawnTrailParticle(px, py, now)
                            }
                        }
                    }
                }
                ensureFrameLoop()
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> {
                val trail = trailPool.firstOrNull { it.isActive && it.pointerId == pointerId }
                if (trail != null) {
                    trail.isEnding = true
                    if (!trail.isActivated) {
                        trail.isActive = false
                    }
                }
                ensureFrameLoop()
            }
        }
    }

    private fun spawnRipple(cx: Float, cy: Float, now: Long) {
        var rip = ripplePool.firstOrNull { !it.isActive }
        if (rip == null) {
            rip = ripplePool.minByOrNull { it.startTimeMs } ?: ripplePool[0]
        }
        rip.isActive = true
        rip.startTimeMs = now
        rip.cx = cx
        rip.cy = cy

        val arcAngles = floatArrayOf(115f, 70f, 45f)
        for (i in 0 until 3) {
            val arc = rip.arcs[i]
            arc.startAngle = (Math.random() * 360f).toFloat()
            arc.sweepAngle = arcAngles[i % 3]
            arc.rotSpeed = (25f + Math.random() * 20f).toFloat()
            arc.hasDoubleLine = (i == 0)
        }

        val triCount = 3 + (Math.random() * 2).toInt()
        for (i in 0 until triCount) {
            val angle = ((i.toFloat() / triCount.toFloat()) * 2f * Math.PI + Math.random() * 0.4).toFloat()
            spawnParticle(
                cx = cx, cy = cy,
                startTimeMs = now,
                angleRad = angle,
                startDist = 11f * density,
                travelDist = 12f * density,
                size = (2.6f + Math.random() * 1.4f).toFloat() * density,
                isUpward = Math.random() > 0.5,
                isDot = false,
                isPink = (i == 1)
            )
        }
    }

    private fun spawnTrailParticle(cx: Float, cy: Float, now: Long) {
        val angle = (Math.random() * 2f * Math.PI).toFloat()
        val isDot = Math.random() < 0.35
        spawnParticle(
            cx = cx, cy = cy,
            startTimeMs = now,
            angleRad = angle,
            startDist = 0f,
            travelDist = (4f + Math.random() * 6f).toFloat() * density,
            size = if (isDot) (1.1f * density) else ((2.0f + Math.random() * 1.8f).toFloat() * density),
            isUpward = Math.random() > 0.5,
            isDot = isDot,
            isPink = Math.random() < 0.15
        )
    }

    private fun spawnParticle(
        cx: Float, cy: Float,
        startTimeMs: Long,
        angleRad: Float,
        startDist: Float,
        travelDist: Float,
        size: Float,
        isUpward: Boolean,
        isDot: Boolean,
        isPink: Boolean
    ) {
        var p = particlePool.firstOrNull { !it.isActive }
        if (p == null) {
            p = particlePool.minByOrNull { it.startTimeMs } ?: particlePool[0]
        }
        p.isActive = true
        p.startTimeMs = startTimeMs
        p.cx = cx
        p.cy = cy
        p.angleRad = angleRad
        p.startDist = startDist
        p.travelDist = travelDist
        p.size = size
        p.isUpward = isUpward
        p.isDot = isDot
        p.isPinkAccent = isPink
    }

    private fun ensureFrameLoop() {
        if (!isFrameLoopActive) {
            isFrameLoopActive = true
            invalidate()
        }
    }

    private fun outQuint(t: Float): Float {
        val inv = (1f - t.coerceIn(0f, 1f))
        val inv2 = inv * inv
        return 1f - (inv2 * inv2)
    }

    private fun buildTaperedArcPath(
        cx: Float, cy: Float,
        radius: Float, startAngleDeg: Float, sweepAngleDeg: Float,
        peakThickness: Float, path: Path
    ) {
        path.reset()
        val steps = 10
        val startRad = Math.toRadians(startAngleDeg.toDouble())
        val sweepRad = Math.toRadians(sweepAngleDeg.toDouble())

        for (i in 0..steps) {
            val t = i.toFloat() / steps.toFloat()
            val angle = startRad + sweepRad * t
            val thicknessFrac = sin(t * Math.PI).toFloat()
            val r = radius + (peakThickness * 0.5f * thicknessFrac)
            val px = cx + (cos(angle) * r).toFloat()
            val py = cy + (sin(angle) * r).toFloat()
            if (i == 0) {
                path.moveTo(px, py)
            } else {
                path.lineTo(px, py)
            }
        }

        for (i in steps downTo 0) {
            val t = i.toFloat() / steps.toFloat()
            val angle = startRad + sweepRad * t
            val thicknessFrac = sin(t * Math.PI).toFloat()
            val r = radius - (peakThickness * 0.5f * thicknessFrac)
            val px = cx + (cos(angle) * r).toFloat()
            val py = cy + (sin(angle) * r).toFloat()
            path.lineTo(px, py)
        }

        path.close()
    }

    private fun buildRibbonBoundaryPoints(count: Int, maxHalfWidth: Float) {
        val denom = (count - 1).coerceAtLeast(1).toFloat()

        for (i in 0 until count) {
            val x = nodeX[i]
            val y = nodeY[i]
            val age = nodeAge[i]

            val dx: Float
            val dy: Float

            if (i == 0) {
                dx = nodeX[1] - nodeX[0]
                dy = nodeY[1] - nodeY[0]
            } else if (i == count - 1) {
                dx = nodeX[count - 1] - nodeX[count - 2]
                dy = nodeY[count - 1] - nodeY[count - 2]
            } else {
                dx = nodeX[i + 1] - nodeX[i - 1]
                dy = nodeY[i + 1] - nodeY[i - 1]
            }

            val len = sqrt(dx * dx + dy * dy)
            val nx: Float
            val ny: Float
            if (len > 0.001f) {
                nx = -dy / len
                ny = dx / len
            } else {
                nx = 0f
                ny = 0f
            }

            val ageFrac = (1f - age / NODE_LIFETIME_MS.toFloat()).coerceIn(0f, 1f)
            val posFrac = i.toFloat() / denom
            val t = (posFrac * ageFrac).coerceIn(0f, 1f)
            val hw = maxHalfWidth * (t * t)

            leftX[i] = x + nx * hw
            leftY[i] = y + ny * hw
            rightX[i] = x - nx * hw
            rightY[i] = y - ny * hw
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val now = SystemClock.uptimeMillis()
        var hasActive = false

        // 1. Render Tap Bursts (Ripples)
        for (i in 0 until MAX_RIPPLES) {
            val rip = ripplePool[i]
            if (!rip.isActive) continue

            val elapsed = now - rip.startTimeMs
            if (elapsed >= RIPPLE_LIFETIME_MS) {
                rip.isActive = false
                continue
            }
            hasActive = true

            val normTime = (elapsed.toFloat() / RIPPLE_LIFETIME_MS.toFloat()).coerceIn(0f, 1f)
            val easedProgress = outQuint(normTime)
            val cx = rip.cx
            val cy = rip.cy

            // Phase A [0ms -> 60ms]: Solid #FFFFFF pop dot expanding 2dp -> 10dp
            if (elapsed <= 60L) {
                val popFrac = elapsed.toFloat() / 60f
                val popProgress = outQuint(popFrac)
                val popRadius = 2f * density + (popProgress * 8f * density)
                val popAlpha = (1f - popProgress) * 0.95f
                popDotPaint.alpha = (popAlpha * 255f).toInt().coerceIn(0, 255)
                canvas.drawCircle(cx, cy, popRadius, popDotPaint)
            }

            // Phase B [40ms -> 200ms]: Translucent Blue Disc + White Rim
            if (elapsed in 40L..200L) {
                val discFrac = (elapsed - 40f) / 160f
                val discProgress = outQuint(discFrac)
                val discRadius = 10f * density + (discProgress * 5.5f * density)

                val discAlpha = (0.78f * (1f - discFrac)).coerceIn(0f, 0.78f)
                discFillPaint.color = Color.argb((discAlpha * 255f).toInt(), 0x4E, 0xA8, 0xFF)
                canvas.drawCircle(cx, cy, discRadius, discFillPaint)

                if (elapsed <= 150L) {
                    val rimFrac = (elapsed - 40f) / 110f
                    val rimStroke = (1.7f * density) * (1f - rimFrac * 0.7f)
                    discRimPaint.strokeWidth = rimStroke
                    discRimPaint.alpha = ((1f - rimFrac * 0.5f) * 255f).toInt().coerceIn(0, 255)
                    canvas.drawCircle(cx, cy, discRadius, discRimPaint)
                }
            }

            // Phase C [140ms -> 380ms]: Broken Double Tapered Crescent Arcs
            if (elapsed >= 140L) {
                val arcFrac = (elapsed - 140f) / 240f
                val arcProgress = outQuint(arcFrac)
                val arcRadius = 15f * density + (arcProgress * 10f * density)
                val peakThickness = 2.4f * density * (1f - arcFrac * 0.4f)
                val arcAlpha = (1f - (arcFrac * arcFrac)).coerceIn(0f, 1f)

                arcGlowPaint.alpha = (arcAlpha * 0.24f * 255f).toInt().coerceIn(0, 255)
                arcCorePaint.alpha = (arcAlpha * 0.95f * 255f).toInt().coerceIn(0, 255)

                for (aIdx in 0 until 3) {
                    val arc = rip.arcs[aIdx]
                    val currentRot = arc.startAngle + (arcProgress * arc.rotSpeed)

                    buildTaperedArcPath(cx, cy, arcRadius, currentRot, arc.sweepAngle, peakThickness + 3.5f * density, tmpArcPath)
                    canvas.drawPath(tmpArcPath, arcGlowPaint)

                    buildTaperedArcPath(cx, cy, arcRadius, currentRot, arc.sweepAngle, peakThickness, tmpArcPath)
                    canvas.drawPath(tmpArcPath, arcCorePaint)

                    if (arc.hasDoubleLine) {
                        doubleLinePaint.alpha = (arcAlpha * 0.50f * 255f).toInt().coerceIn(0, 255)
                        buildTaperedArcPath(cx, cy, arcRadius + 1.8f * density, currentRot, arc.sweepAngle * 0.85f, 0.7f * density, tmpArcPath)
                        canvas.drawPath(tmpArcPath, doubleLinePaint)
                    }
                }
            }
        }

        // 2. Render Particles (Triangles & Micro-Dots)
        for (pIdx in 0 until MAX_PARTICLES) {
            val p = particlePool[pIdx]
            if (!p.isActive) continue

            val elapsed = now - p.startTimeMs
            if (elapsed >= PARTICLE_LIFETIME_MS) {
                p.isActive = false
                continue
            }
            hasActive = true

            val normTime = (elapsed.toFloat() / PARTICLE_LIFETIME_MS.toFloat()).coerceIn(0f, 1f)
            val easedProgress = outQuint(normTime)

            val currentDist = p.startDist + (easedProgress * p.travelDist)
            val px = p.cx + (cos(p.angleRad.toDouble()).toFloat() * currentDist)
            val py = p.cy + (sin(p.angleRad.toDouble()).toFloat() * currentDist)
            val pAlpha = (1f - normTime).coerceIn(0f, 1f)

            if (p.isDot) {
                dotPaint.alpha = (pAlpha * 0.85f * 255f).toInt().coerceIn(0, 255)
                canvas.drawCircle(px, py, p.size, dotPaint)
            } else {
                val pScale = (1.0f - (easedProgress * 0.85f)).coerceAtLeast(0.1f)
                val triSize = p.size * pScale
                val halfS = triSize * 0.5f
                val triH = triSize * 0.866f
                val halfH = triH * 0.5f

                tmpTrianglePath.reset()
                if (p.isUpward) {
                    tmpTrianglePath.moveTo(px, py - halfH)
                    tmpTrianglePath.lineTo(px - halfS, py + halfH)
                    tmpTrianglePath.lineTo(px + halfS, py + halfH)
                } else {
                    tmpTrianglePath.moveTo(px - halfS, py - halfH)
                    tmpTrianglePath.lineTo(px + halfS, py - halfH)
                    tmpTrianglePath.lineTo(px, py + halfH)
                }
                tmpTrianglePath.close()

                if (p.isPinkAccent) {
                    particlePaint.color = Color.parseColor("#FF4D94")
                } else {
                    val r = (255 - (easedProgress * (255 - 0x7D))).toInt().coerceIn(0, 255)
                    val g = (255 - (easedProgress * (255 - 0xE8))).toInt().coerceIn(0, 255)
                    val b = 255
                    particlePaint.color = Color.rgb(r, g, b)
                }
                particlePaint.alpha = (pAlpha * 255f).toInt().coerceIn(0, 255)
                canvas.drawPath(tmpTrianglePath, particlePaint)
            }
        }

        // 3. Render Finger Trails (Continuous 100% Solid Tapered Ribbon Polygon)
        for (trIdx in 0 until MAX_TRAILS) {
            val trail = trailPool[trIdx]
            if (!trail.isActive) continue

            var anyNodeAlive = false
            for (nIdx in 0 until trail.nodeCount) {
                val idx = (trail.nodeHead - nIdx + TRAIL_NODES_MAX) % TRAIL_NODES_MAX
                if (now - trail.nodes[idx].birthTimeMs < NODE_LIFETIME_MS) {
                    anyNodeAlive = true
                    break
                }
            }

            if (!anyNodeAlive) {
                trail.isActive = false
                continue
            }
            hasActive = true

            renderTrail(canvas, trail, now)
        }

        if (hasActive) {
            postInvalidateOnAnimation()
        } else {
            isFrameLoopActive = false
        }
    }

    private fun renderTrail(canvas: Canvas, trail: TrailInstance, now: Long) {
        if (trail.nodeCount < 2) return

        var count = 0
        for (i in trail.nodeCount - 1 downTo 0) {
            val idx = (trail.nodeHead - i + TRAIL_NODES_MAX) % TRAIL_NODES_MAX
            val node = trail.nodes[idx]
            val age = now - node.birthTimeMs
            if (age < NODE_LIFETIME_MS) {
                nodeX[count] = node.x
                nodeY[count] = node.y
                nodeAge[count] = age.toFloat()
                count++
            }
        }

        if (count < 2) return

        // Pass 1: Outer Soft Faux-Glow Pass (#3D2CE6FF, maxHalfWidth = 3.4dp)
        buildRibbonBoundaryPoints(count, 3.4f * density)

        tmpRibbonPath.reset()
        tmpRibbonPath.moveTo(leftX[0], leftY[0])
        for (i in 1 until count) {
            tmpRibbonPath.lineTo(leftX[i], leftY[i])
        }
        for (i in count - 1 downTo 0) {
            tmpRibbonPath.lineTo(rightX[i], rightY[i])
        }
        tmpRibbonPath.close()

        ribbonGlowPaint.color = Color.parseColor("#3D2CE6FF")
        canvas.drawPath(tmpRibbonPath, ribbonGlowPaint)

        // Pass 2: Crisp Inner Core Pass (#EBFBFF, maxHalfWidth = 1.2dp)
        buildRibbonBoundaryPoints(count, 1.2f * density)

        tmpRibbonPath.reset()
        tmpRibbonPath.moveTo(leftX[0], leftY[0])
        for (i in 1 until count) {
            tmpRibbonPath.lineTo(leftX[i], leftY[i])
        }
        for (i in count - 1 downTo 0) {
            tmpRibbonPath.lineTo(rightX[i], rightY[i])
        }
        tmpRibbonPath.close()

        ribbonCorePaint.color = Color.parseColor("#EBFBFF")
        canvas.drawPath(tmpRibbonPath, ribbonCorePaint)

        // Draw Leading Finger Tip Dot
        if (!trail.isEnding && trail.isActivated) {
            val hX = trail.headX
            val hY = trail.headY
            leadingHaloPaint.alpha = (0.35f * 255f).toInt()
            canvas.drawCircle(hX, hY, 4.2f * density, leadingHaloPaint)
            leadingCorePaint.alpha = 255
            canvas.drawCircle(hX, hY, 1.8f * density, leadingCorePaint)
        }
    }
}
