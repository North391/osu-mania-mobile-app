package com.example.mania4k

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import android.util.AttributeSet
import android.view.SurfaceHolder
import android.view.SurfaceView

class ManiaPreviewStripView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : SurfaceView(context, attrs), SurfaceHolder.Callback, Runnable {

    companion object {
        private const val LANE_COUNT = 4
        private const val LOOP_PERIOD_MS = 1600L // Repeats a 4-beat demo pattern every 1.6s
    }

    @Volatile
    var scrollSpeedPxPerMs: Float = ManiaSettingsPrefs.DEFAULT_SCROLL_SPEED

    @Volatile
    var backgroundDimAlpha: Float = ManiaSettingsPrefs.DEFAULT_BG_DIM_PERCENT / 100f

    private val skinRenderer = Mania4KSkinRenderer()

    private var renderThread: Thread? = null
    @Volatile
    private var isRunning = false
    private var startElapsedMs: Long = 0L

    // Sample 4K pattern times (in ms) relative to loop start
    private val sampleNotes: List<Pair<Int, Long>> = listOf(
        0 to 400L,
        1 to 800L,
        2 to 1200L,
        3 to 1500L,
        0 to 1200L,
        3 to 800L
    )

    private val bgPaint = Paint().apply { color = Color.parseColor("#101420") }
    private val stripePaint = Paint().apply { color = Color.parseColor("#1D253B") }
    private val laneDividerPaint = Paint().apply {
        color = Color.parseColor("#2E3854")
        strokeWidth = 2.5f
    }
    private val dimPaint = Paint()

    init {
        holder.addCallback(this)
    }

    fun setSkinType(type: ManiaSkinType) {
        skinRenderer.skinType = type
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        isRunning = true
        startElapsedMs = SystemClock.elapsedRealtime()
        renderThread = Thread(this, "ManiaPreviewStripThread").apply { start() }
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        isRunning = false
        try {
            renderThread?.join(400)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        renderThread = null
        skinRenderer.release()
    }

    override fun run() {
        while (isRunning) {
            val canvas = holder.lockCanvas()
            if (canvas != null) {
                try {
                    drawPreviewFrame(canvas)
                } finally {
                    holder.unlockCanvasAndPost(canvas)
                }
            }
        }
    }

    private fun drawPreviewFrame(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val playfieldWidth = (w * 0.72f).coerceAtMost(520f)
        val left = (w - playfieldWidth) * 0.5f
        val right = left + playfieldWidth
        val laneWidth = playfieldWidth / LANE_COUNT
        val hitLineY = h * 0.80f
        val noteHeight = (h * 0.08f).coerceIn(14f, 26f)

        // Base background + subtle decorative backdrop stripes so dim is clearly visible
        canvas.drawRect(0f, 0f, w, h, bgPaint)
        for (i in 0 until 6) {
            val sy = (i * h) / 6f
            canvas.drawRect(0f, sy, w, sy + h * 0.06f, stripePaint)
        }

        // 4 lanes & dividers
        for (i in 0..LANE_COUNT) {
            val x = left + i * laneWidth
            canvas.drawLine(x, 0f, x, h, laneDividerPaint)
        }

        // Apply live background dim overlay before rendering notes
        dimPaint.color = Color.BLACK
        dimPaint.alpha = (backgroundDimAlpha.coerceIn(0f, 0.95f) * 255).toInt().coerceIn(0, 255)
        canvas.drawRect(0f, 0f, w, h, dimPaint)

        // Receptors
        for (lane in 0 until LANE_COUNT) {
            val nLeft = left + lane * laneWidth
            skinRenderer.drawReceptor(
                canvas = canvas,
                lane = lane,
                laneLeft = nLeft,
                laneWidth = laneWidth,
                hitLineY = hitLineY,
                noteHeight = noteHeight,
                isPressed = false
            )
        }

        // Compute wrapped loop time so notes continuously scroll through the strip
        val elapsed = (SystemClock.elapsedRealtime() - startElapsedMs).coerceAtLeast(0L)
        val loopTimeMs = elapsed % LOOP_PERIOD_MS

        // Scale preview speed slightly so changes are easy to read in a short strip
        val effectiveSpeed = scrollSpeedPxPerMs * 0.45f

        for ((lane, noteTimeMs) in sampleNotes) {
            // Wrap noteTimeMs around the loop boundary for seamless repetition
            var deltaMs = (noteTimeMs - loopTimeMs).toFloat()
            if (deltaMs < -250f) {
                deltaMs += LOOP_PERIOD_MS.toFloat()
            }

            val centerY = hitLineY - deltaMs * effectiveSpeed
            val top = centerY - noteHeight * 0.5f
            val bottom = centerY + noteHeight * 0.5f

            if (bottom >= 0f && top <= h) {
                val nLeft = left + lane * laneWidth
                skinRenderer.drawNoteHead(
                    canvas = canvas,
                    lane = lane,
                    laneLeft = nLeft,
                    laneWidth = laneWidth,
                    centerY = centerY,
                    noteHeight = noteHeight,
                    isHoldHead = false
                )
            }
        }
    }
}
