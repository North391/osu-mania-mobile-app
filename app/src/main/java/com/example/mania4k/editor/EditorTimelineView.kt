package com.example.mania4k.editor

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import com.example.mania4k.ManiaNote
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

enum class EditorToolMode {
    SELECT,
    TAP_NOTE,
    HOLD_NOTE,
    ERASE
}

enum class BeatSnapDivisor(val denominator: Int, val label: String) {
    DIV_1_1(1, "1/1"),
    DIV_1_2(2, "1/2"),
    DIV_1_3(3, "1/3"),
    DIV_1_4(4, "1/4"),
    DIV_1_6(6, "1/6"),
    DIV_1_8(8, "1/8")
}

class EditorTimelineView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    companion object {
        private const val LANE_COUNT = 4
    }

    private val density = resources.displayMetrics.density

    // Pre-allocated Paints (Zero allocations in onDraw!)
    private val laneBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#0A0F1D")
    }

    private val spikeStripBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#070B16")
    }

    private val outerBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        color = Color.parseColor("#1E293B")
    }

    private val laneDividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.0f * density
        color = Color.parseColor("#1E293B")
    }

    private val columnHeaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#141C2E")
    }

    private val columnHeaderTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#94A3B8")
        textSize = 10f * density
        isFakeBoldText = true
        textAlign = Paint.Align.CENTER
    }

    // Grid Paints
    private val gridLine1_1 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.0f * density
        color = Color.parseColor("#CCFFFFFF")
    }

    private val gridLine1_2 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        color = Color.parseColor("#CCFF4D94")
    }

    private val gridLine1_4 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.0f * density
        color = Color.parseColor("#992CE6FF")
    }

    private val gridLineSub = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.0f * density
        color = Color.parseColor("#5594A3B8")
    }

    private val measureTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 10f * density
        isFakeBoldText = true
    }

    // Playhead & Badge
    private val playheadGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6.0f * density
        color = Color.parseColor("#442CE6FF")
    }

    private val playheadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
        color = Color.WHITE
    }

    private val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#0F1629")
    }

    private val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2CE6FF")
        textSize = 9.5f * density
        isFakeBoldText = true
        textAlign = Paint.Align.CENTER
    }

    // Note Paints
    private val noteCyanPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#2CE6FF")
    }

    private val notePinkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#FF4D94")
    }

    private val noteHighlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
    }

    private val holdBodyCyan = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#442CE6FF")
    }

    private val holdBodyPink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#44FF4D94")
    }

    // Spike Graph Paints
    private val spikeFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val spikeStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * density
        color = Color.parseColor("#FF4D94")
    }

    private val spikeDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#FF4D94")
    }

    private val spikeDotGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#66FF4D94")
    }

    // Pre-allocated Objects for Zero allocations in onDraw
    private val noteRect = RectF()
    private val badgeRect = RectF()
    private val spikePath = Path()
    private val spikeFillPath = Path()

    var toolMode: EditorToolMode = EditorToolMode.TAP_NOTE
    var currentSnapDivisor: BeatSnapDivisor = BeatSnapDivisor.DIV_1_4

    var currentTimeMs: Long = 0L
        set(value) {
            field = value.coerceAtLeast(0L)
            checkHitsoundsPassed(field)
            invalidate()
        }

    var totalDurationMs: Long = 180000L
    var bpm: Double = 120.0
    var offsetMs: Long = 0L

    var isPlaying: Boolean = false
    var zoomLevelScale: Float = 1.0f

    var notes = mutableListOf<ManiaNote>()
        set(value) {
            field = value
            recalculateSpikes()
            invalidate()
        }

    var spikeResult: DifficultySpikeResult = DifficultySpikeResult(FloatArray(0), 0, 0f)

    var onNotesChanged: (() -> Unit)? = null
    var onSeekRequested: ((Long) -> Unit)? = null
    var onHitsoundPassed: (() -> Unit)? = null
    var onSpikeCalculated: ((DifficultySpikeResult) -> Unit)? = null

    private var lastHitsoundTimeMs: Long = -100L

    private var touchStartY = 0f
    private var touchStartMs = 0L
    private var isDraggingTimeline = false
    private var creatingHoldNoteLane = -1
    private var creatingHoldStartMs = 0L
    private var creatingHoldCurrentMs = 0L

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    fun recalculateSpikes() {
        spikeResult = DifficultySpikeCalculator.calculateSpikes(notes, totalDurationMs)
        onSpikeCalculated?.invoke(spikeResult)
    }

    fun quantizeTimestampMs(rawTimeMs: Long): Long {
        val beatLengthMs = if (bpm > 0) 60000.0 / bpm else 500.0
        val snapStepMs = beatLengthMs / currentSnapDivisor.denominator.toDouble()
        val relMs = (rawTimeMs - offsetMs).toDouble()
        val snappedStep = (relMs / snapStepMs).roundToLong()
        val snappedMs = (offsetMs + (snappedStep * snapStepMs)).roundToLong()
        return snappedMs.coerceAtLeast(0L)
    }

    private fun checkHitsoundsPassed(timeMs: Long) {
        if (!isPlaying) return
        val thresholdMs = 18L
        val currentNotesSnapshot = notes.toList()
        val hit = currentNotesSnapshot.any { note ->
            val diff = abs(note.startTimeMs - timeMs)
            diff <= thresholdMs
        }
        if (hit && abs(timeMs - lastHitsoundTimeMs) > 60L) {
            lastHitsoundTimeMs = timeMs
            onHitsoundPassed?.invoke()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (h > 0) {
            spikeFillPaint.shader = LinearGradient(
                0f, 0f, 0f, h.toFloat(),
                Color.parseColor("#88FF4D94"),
                Color.parseColor("#222CE6FF"),
                Shader.TileMode.CLAMP
            )
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val spikeStripW = 44f * density
        val laneAreaW = w - spikeStripW
        val laneW = laneAreaW / LANE_COUNT.toFloat()

        val playheadY = h * 0.82f
        val pixelsPerMs = 0.55f * zoomLevelScale

        // EXACT SPEC: Full View Top-of-Screen Visible Time Window
        val pastVisibleMs = ((h - playheadY) / pixelsPerMs).toLong()
        val futureVisibleMs = (playheadY / pixelsPerMs).toLong()
        val minVisibleTimeMs = (currentTimeMs - pastVisibleMs).coerceAtLeast(0L)
        val maxVisibleTimeMs = currentTimeMs + futureVisibleMs

        // 1. Draw Spike Strip Background & Lane Backgrounds
        canvas.drawRect(0f, 0f, spikeStripW, h, spikeStripBgPaint)
        canvas.drawRect(spikeStripW, 0f, w, h, laneBgPaint)

        // Column Dividers & Outer Border
        canvas.drawLine(spikeStripW, 0f, spikeStripW, h, outerBorderPaint)
        for (col in 1..LANE_COUNT) {
            val x = spikeStripW + col * laneW
            canvas.drawLine(x, 0f, x, h, laneDividerPaint)
        }

        // 2. Render Live Difficulty Spike Curve across full height (y = h down to y = 0f)
        val buckets = spikeResult.buckets
        if (buckets.isNotEmpty()) {
            val bucketMs = DifficultySpikeCalculator.BUCKET_DURATION_MS

            val minIdx = ((minVisibleTimeMs - bucketMs) / bucketMs).toInt().coerceIn(0, buckets.lastIndex)
            val maxIdx = ((maxVisibleTimeMs + bucketMs) / bucketMs).toInt().coerceIn(0, buckets.lastIndex)

            spikePath.reset()
            spikeFillPath.reset()

            var isFirst = true

            for (idx in minIdx..maxIdx) {
                val tMs = idx * bucketMs
                val y = playheadY - ((tMs - currentTimeMs) * pixelsPerMs)
                val strain = buckets[idx]
                val x = spikeStripW - (strain * (spikeStripW - 6f * density)) - 2f * density

                if (isFirst) {
                    spikePath.moveTo(x, y)
                    spikeFillPath.moveTo(spikeStripW, y)
                    spikeFillPath.lineTo(x, y)
                    isFirst = false
                } else {
                    spikePath.lineTo(x, y)
                    spikeFillPath.lineTo(x, y)
                }

                // Draw Pink Dot for Peaks > 80% Max Strain
                if (strain >= 0.80f && y in -10f..(h + 10f)) {
                    canvas.drawCircle(x, y, 4.5f * density, spikeDotGlowPaint)
                    canvas.drawCircle(x, y, 2.5f * density, spikeDotPaint)
                }
            }

            if (!isFirst) {
                val topY = playheadY - ((maxIdx * bucketMs - currentTimeMs) * pixelsPerMs)
                spikeFillPath.lineTo(spikeStripW, topY)
                spikeFillPath.close()

                canvas.drawPath(spikeFillPath, spikeFillPaint)
                canvas.drawPath(spikePath, spikeStrokePaint)
            }
        }

        // 3. Render Color-Coded Beat Snap Grid Lines across full view height (y = h down to y = 0f)
        val beatLengthMs = if (bpm > 0) 60000.0 / bpm else 500.0
        val snapStepMs = beatLengthMs / currentSnapDivisor.denominator.toDouble()

        val startStep = ((minVisibleTimeMs - offsetMs) / snapStepMs).toLong() - 1
        val endStep = ((maxVisibleTimeMs - offsetMs) / snapStepMs).toLong() + 1

        for (step in startStep..endStep) {
            val lineTimeMs = (offsetMs + (step * snapStepMs)).roundToLong()
            val y = playheadY - ((lineTimeMs - currentTimeMs) * pixelsPerMs)

            if (y in -10f..(h + 10f)) {
                val subIdx = (step % currentSnapDivisor.denominator).toInt().let { if (it < 0) it + currentSnapDivisor.denominator else it }
                val paint = when (subIdx) {
                    0 -> gridLine1_1
                    currentSnapDivisor.denominator / 2 -> gridLine1_2
                    else -> if (currentSnapDivisor.denominator % 3 == 0) gridLineSub else gridLine1_4
                }
                canvas.drawLine(spikeStripW, y, w, y, paint)

                // Measure label on every 4th beat (M1, M2, M3...)
                if (subIdx == 0 && (step / currentSnapDivisor.denominator) % 4 == 0L) {
                    val measureNum = ((step / currentSnapDivisor.denominator) / 4) + 1
                    if (measureNum > 0) {
                        canvas.drawText("M$measureNum", spikeStripW + 6f * density, y - 4f * density, measureTextPaint)
                    }
                }
            }
        }

        // 4. Render Tap Notes & Long Notes (Arcade Mania Key Style)
        val noteHeightPx = 14f * density
        val noteListSnapshot = notes.toList()
        noteListSnapshot.forEach { note ->
            val lane = note.lane.coerceIn(0, 3)
            val isPink = lane == 1 || lane == 2
            val paintCore = if (isPink) notePinkPaint else noteCyanPaint
            val paintHold = if (isPink) holdBodyPink else holdBodyCyan

            val startY = playheadY - ((note.startTimeMs - currentTimeMs) * pixelsPerMs)
            val xStart = spikeStripW + lane * laneW + 4f * density
            val xEnd = spikeStripW + (lane + 1) * laneW - 4f * density

            if (note.isHoldNote && note.endTimeMs != null) {
                val endY = playheadY - ((note.endTimeMs - currentTimeMs) * pixelsPerMs)
                val topY = minOf(startY, endY)
                val botY = maxOf(startY, endY)

                if (botY >= -50f && topY <= h + 50f) {
                    // LN Hold Body
                    noteRect.set(xStart + 5f * density, topY, xEnd - 5f * density, botY)
                    canvas.drawRect(noteRect, paintHold)

                    // LN Head
                    noteRect.set(xStart, startY - noteHeightPx / 2f, xEnd, startY + noteHeightPx / 2f)
                    canvas.drawRoundRect(noteRect, 4f * density, 4f * density, paintCore)

                    // LN Tail Cap
                    noteRect.set(xStart + 2f * density, endY - noteHeightPx / 2f, xEnd - 2f * density, endY + noteHeightPx / 2f)
                    canvas.drawRoundRect(noteRect, 3f * density, 3f * density, noteHighlightPaint)
                }
            } else {
                if (startY >= -30f && startY <= h + 30f) {
                    noteRect.set(xStart, startY - noteHeightPx / 2f, xEnd, startY + noteHeightPx / 2f)
                    canvas.drawRoundRect(noteRect, 4f * density, 4f * density, paintCore)

                    // Inner Arcade Key Highlight
                    noteRect.set(xStart + 6f * density, startY - 2f * density, xEnd - 6f * density, startY + 2f * density)
                    canvas.drawRoundRect(noteRect, 2f * density, 2f * density, noteHighlightPaint)
                }
            }
        }

        // 5. In-Progress Hold Note Drag Preview
        if (creatingHoldNoteLane in 0..3) {
            val isPink = creatingHoldNoteLane == 1 || creatingHoldNoteLane == 2
            val paintCore = if (isPink) notePinkPaint else noteCyanPaint
            val paintHold = if (isPink) holdBodyPink else holdBodyCyan

            val startY = playheadY - ((creatingHoldStartMs - currentTimeMs) * pixelsPerMs)
            val endY = playheadY - ((creatingHoldCurrentMs - currentTimeMs) * pixelsPerMs)
            val topY = minOf(startY, endY)
            val botY = maxOf(startY, endY)

            val xStart = spikeStripW + creatingHoldNoteLane * laneW + 4f * density
            val xEnd = spikeStripW + (creatingHoldNoteLane + 1) * laneW - 4f * density

            noteRect.set(xStart + 5f * density, topY, xEnd - 5f * density, botY)
            canvas.drawRect(noteRect, paintHold)

            noteRect.set(xStart, startY - noteHeightPx / 2f, xEnd, startY + noteHeightPx / 2f)
            canvas.drawRoundRect(noteRect, 4f * density, 4f * density, paintCore)
        }

        // 6. Column Headers (K1, K2, K3, K4) at Top
        val headerH = 22f * density
        canvas.drawRect(spikeStripW, 0f, w, headerH, columnHeaderPaint)
        canvas.drawLine(spikeStripW, headerH, w, headerH, outerBorderPaint)
        for (col in 0 until LANE_COUNT) {
            val cx = spikeStripW + (col + 0.5f) * laneW
            canvas.drawText("K${col + 1}", cx, headerH - 6f * density, columnHeaderTextPaint)
        }

        // 7. Glowing White-Cyan Playhead Judgement Line & Timestamp Badge
        canvas.drawLine(0f, playheadY, w, playheadY, playheadGlowPaint)
        canvas.drawLine(0f, playheadY, w, playheadY, playheadPaint)

        // Timestamp Badge (e.g. 00:01.294) on right edge
        val badgeText = formatTimeWithMs(currentTimeMs)
        val badgeW = 68f * density
        val badgeH = 18f * density
        val badgeX = w - badgeW - 2f * density
        val badgeY = playheadY - badgeH / 2f

        badgeRect.set(badgeX, badgeY, badgeX + badgeW, badgeY + badgeH)
        canvas.drawRoundRect(badgeRect, 4f * density, 4f * density, badgeBgPaint)
        canvas.drawRoundRect(badgeRect, 4f * density, 4f * density, outerBorderPaint)
        canvas.drawText(badgeText, badgeRect.centerX(), badgeRect.centerY() + 3.5f * density, badgeTextPaint)
    }

    private fun formatTimeWithMs(ms: Long): String {
        val totalSec = (ms / 1000L).toInt()
        val min = totalSec / 60
        val sec = totalSec % 60
        val remMs = (ms % 1000L).toInt()
        return String.format(Locale.US, "%02d:%02d.%03d", min, sec, remMs)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return super.onTouchEvent(event)

        val spikeStripW = 44f * density
        val laneAreaW = w - spikeStripW
        val laneW = laneAreaW / LANE_COUNT.toFloat()
        val playheadY = h * 0.82f
        val pixelsPerMs = 0.55f * zoomLevelScale

        val touchX = event.x
        val touchY = event.y

        val rawTouchMs = (currentTimeMs + (playheadY - touchY) / pixelsPerMs).toLong()
        val snappedTimeMs = quantizeTimestampMs(rawTouchMs)
        val lane = ((touchX - spikeStripW) / laneW).toInt().coerceIn(0, 3)

        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                touchStartY = touchY
                touchStartMs = currentTimeMs
                isDraggingTimeline = false

                if (touchX >= spikeStripW) {
                    when (toolMode) {
                        EditorToolMode.TAP_NOTE -> {
                            addOrRemoveTapNote(lane, snappedTimeMs)
                        }
                        EditorToolMode.ERASE -> {
                            removeNotesAt(lane, snappedTimeMs)
                        }
                        EditorToolMode.HOLD_NOTE -> {
                            creatingHoldNoteLane = lane
                            creatingHoldStartMs = snappedTimeMs
                            creatingHoldCurrentMs = snappedTimeMs
                            invalidate()
                        }
                        EditorToolMode.SELECT -> {
                            isDraggingTimeline = true
                        }
                    }
                } else {
                    isDraggingTimeline = true
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val deltaY = touchY - touchStartY
                if (abs(deltaY) > touchSlop && !isPlaying) {
                    if (creatingHoldNoteLane in 0..3 && toolMode == EditorToolMode.HOLD_NOTE) {
                        creatingHoldCurrentMs = snappedTimeMs
                        invalidate()
                    } else if (isDraggingTimeline || toolMode == EditorToolMode.SELECT) {
                        val deltaMs = (deltaY / pixelsPerMs).toLong()
                        val newTimeMs = (touchStartMs + deltaMs).coerceAtLeast(0L)
                        onSeekRequested?.invoke(newTimeMs)
                    }
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (creatingHoldNoteLane in 0..3 && toolMode == EditorToolMode.HOLD_NOTE) {
                    val startMs = minOf(creatingHoldStartMs, creatingHoldCurrentMs)
                    val endMs = maxOf(creatingHoldStartMs, creatingHoldCurrentMs)

                    if (endMs > startMs + 60L) {
                        addHoldNote(creatingHoldNoteLane, startMs, endMs)
                    } else {
                        addOrRemoveTapNote(creatingHoldNoteLane, startMs)
                    }

                    creatingHoldNoteLane = -1
                    invalidate()
                }
                isDraggingTimeline = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun addOrRemoveTapNote(lane: Int, timeMs: Long) {
        val existing = notes.firstOrNull { it.lane == lane && abs(it.startTimeMs - timeMs) < 30L }
        if (existing != null) {
            notes.remove(existing)
        } else {
            val newId = (notes.maxOfOrNull { it.id } ?: 0) + 1
            notes.add(ManiaNote(id = newId, lane = lane, startTimeMs = timeMs))
            notes.sortBy { it.startTimeMs }
        }
        recalculateSpikes()
        onNotesChanged?.invoke()
        invalidate()
    }

    private fun removeNotesAt(lane: Int, timeMs: Long) {
        val removed = notes.removeAll { it.lane == lane && abs(it.startTimeMs - timeMs) < 60L }
        if (removed) {
            recalculateSpikes()
            onNotesChanged?.invoke()
            invalidate()
        }
    }

    private fun addHoldNote(lane: Int, startMs: Long, endMs: Long) {
        notes.removeAll { it.lane == lane && it.startTimeMs >= startMs && (it.endTimeMs ?: it.startTimeMs) <= endMs }
        val newId = (notes.maxOfOrNull { it.id } ?: 0) + 1
        notes.add(ManiaNote(id = newId, lane = lane, startTimeMs = startMs, endTimeMs = endMs))
        notes.sortBy { it.startTimeMs }
        recalculateSpikes()
        onNotesChanged?.invoke()
        invalidate()
    }
}
