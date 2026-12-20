package com.example.mania4k

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import android.util.AttributeSet
import android.util.Log
import android.view.Choreographer
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.graphics.LinearGradient
import android.graphics.Shader
import com.example.mania4k.data.mod.ManiaMod
import com.example.mania4k.data.settings.ManiaGameSettings
import com.example.mania4k.replay.ReplayController
import com.example.mania4k.skin.Mania4KSkinManager
import java.io.File
import java.util.Locale
import kotlin.math.abs

data class ManiaNote(
    val id: Int,
    val lane: Int, // 0..3
    val startTimeMs: Long,
    val endTimeMs: Long? = null, // Non-null = Long Note (Hold)
    var isHit: Boolean = false,
    var isHolding: Boolean = false,
    var isMissed: Boolean = false,
    var isEarlyReleased: Boolean = false
) {
    val isHoldNote: Boolean get() = endTimeMs != null
}

class Mania4KSurfaceView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : SurfaceView(context, attrs), SurfaceHolder.Callback {

    companion object {
        private const val TAG = "Mania4KSurfaceView"
        private const val LANE_COUNT = 4
    }

    // Configurable gameplay parameters
    var scrollSpeedPxPerMs: Float = 1.25f // Pixels per millisecond
    var audioOffsetMs: Long = 0L // Positive = shift notes later if audio is early
    private var backgroundDimAlpha: Float = 0.65f
    private var audioController: RhythmAudioController? = null

    // Play Orientation
    var playOrientation: ManiaPlayOrientation = ManiaPlayOrientation.PORTRAIT
        set(value) {
            field = value
            if (width > 0 && height > 0) {
                recalculateLayout(width, height)
            }
        }

    // Skin renderer
    private val skinRenderer = Mania4KSkinRenderer()

    // Active Mods
    var activeMods: Set<ManiaMod> = emptySet()
        set(value) {
            field = value
            scoreMultiplier = ManiaMod.calculateMultiplier(value)
        }

    private var fadeInShader: Shader? = null
    private val fadeInPaint = Paint().apply {
        style = Paint.Style.FILL
    }

    // Health controller & Fail state
    private var healthController: ManiaHealthController = ManiaHealthController()
    var onPlayerFailed: (() -> Unit)? = null
    private var failTriggered: Boolean = false
    val isFailed: Boolean get() = failTriggered || healthController.isFailed

    fun configureHealth(hpDrainRate: Float) {
        val effectiveHpDrain = if (activeMods.contains(ManiaMod.EASY)) hpDrainRate * 0.5f else hpDrainRate
        val noFail = activeMods.contains(ManiaMod.NO_FAIL) || activeMods.contains(ManiaMod.AUTO)
        healthController = ManiaHealthController(hpDrainRate = effectiveHpDrain, noFail = noFail)
        failTriggered = false
    }

    // Pause & grace window state
    @Volatile
    private var isPaused: Boolean = false
    private var resumeGraceUntilMs: Long = 0L
    private val resumeGraceDurationMs: Long = 450L

    // Start curtain transition
    private val transitionCoverHoldMs: Long = 220L // Covers initial MediaPlayer startup hiccup
    private val transitionRevealMs: Long = 380L // Smooth wipe-open duration
    var isTransitionEnabled: Boolean = false
    private var startAnchorSongTimeMs: Double = 0.0

    // SV Timing timeline
    private var timingTimeline: ManiaTimingTimeline = ManiaTimingTimeline(emptyList())

    // Scoring & ScoreV2 & Progress tracking
    val scoringEngine = ManiaScoringEngine()
    private var scoreV2Engine: ManiaScoreV2Engine = ManiaScoreV2Engine(totalJudgableObjects = 1)
    val currentScoreV2: Long get() = scoreV2Engine.getRawScore()

    private var totalSongDurationMs: Long = 1L
    var scoreMultiplier: Double = 1.00
        set(value) {
            field = value
            scoreV2Engine.scoreMultiplier = value
        }

    fun configureScoreV2(totalNotes: Int, multiplier: Double = 1.00) {
        scoreV2Engine = ManiaScoreV2Engine(
            totalJudgableObjects = totalNotes.coerceAtLeast(1),
            scoreMultiplier = multiplier
        )
    }

    // Replay Recording & Playback Controller
    private var replayController: ReplayController? = null

    fun attachReplayController(controller: ReplayController) {
        replayController = controller
        replayController?.resetPlayback()
    }

    fun handleLaneDown(lane: Int, currentSongTimeMs: Long, fromReplay: Boolean = false) {
        if (replayController?.hasReplayMode == true && !fromReplay) {
            return
        }
        if (!fromReplay) {
            replayController?.recordLanePress(currentSongTimeMs, lane)
        }
        synchronized(isLanePressed) {
            if (lane in 0 until LANE_COUNT) {
                isLanePressed[lane] = true
            }
        }
        onLanePress(lane, currentSongTimeMs)
    }

    fun handleLaneUp(lane: Int, currentSongTimeMs: Long, fromReplay: Boolean = false) {
        if (replayController?.hasReplayMode == true && !fromReplay) {
            return
        }
        if (!fromReplay) {
            replayController?.recordLaneRelease(currentSongTimeMs, lane)
        }
        synchronized(isLanePressed) {
            if (lane in 0 until LANE_COUNT) {
                isLanePressed[lane] = false
            }
        }
        onLaneRelease(lane, currentSongTimeMs)
    }

    fun stepReplay(currentSongTimeMs: Long) {
        replayController?.dispatchDueEvents(
            currentSongTimeMs = currentSongTimeMs,
            onLaneDown = { lane, eventTimeMs -> handleLaneDown(lane, eventTimeMs, fromReplay = true) },
            onLaneUp = { lane, eventTimeMs -> handleLaneUp(lane, eventTimeMs, fromReplay = true) }
        )
    }

    // Render thread state (VSYNC-locked Choreographer driven on dedicated HandlerThread)
    private var renderHandlerThread: HandlerThread? = null
    private var renderHandler: Handler? = null
    @Volatile
    private var isRunning = false

    // Song / clock state
    private var songStartTimeMs: Long = 0L
    @Volatile
    private var isPlaying: Boolean = false

    // 4 lanes: active touch state + chronological note queues
    private val isLanePressed = BooleanArray(LANE_COUNT)
    private val activePointerToLane = HashMap<Int, Int>()
    private val laneQueues: Array<ArrayDeque<ManiaNote>> = Array(LANE_COUNT) { ArrayDeque() }

    // HUD / feedback state
    private var lastJudgment: ManiaJudgment? = null
    private var lastJudgmentTimeMs: Long = 0L

    // Cached layout metrics (updated on size change)
    private var playfieldLeft: Float = 0f
    private var playfieldRight: Float = 0f
    private var laneWidth: Float = 0f
    private var hitLineY: Float = 0f
    private var playfieldZoomScale: Float = 1.0f
    private var noteHeight: Float = 36f

    private var touchKeyWidth: Float = 0f
    private var leftTouchEndX: Float = 0f
    private var rightTouchStartX: Float = 0f

    // Reusable objects to avoid per-frame allocations
    private val receptorRect = RectF()

    // Paints
    private val bgPaint = Paint().apply { color = Color.parseColor("#0E1017") }
    private val laneBgPaint = Paint().apply { color = Color.parseColor("#161A26") }
    private val laneDividerPaint = Paint().apply {
        color = Color.parseColor("#2B3247")
        strokeWidth = 3f
    }
    private val touchZoneDividerPaint = Paint().apply {
        color = Color.parseColor("#2AFFFFFF")
        strokeWidth = 2f
    }

    // Key Input Box Outlines (K1, K2, K3, K4) - Muted & non-distracting
    private val keyBoxStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f
        color = Color.parseColor("#229AA5C4")
    }
    private val keyBoxFillIdlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#100E1017")
    }
    private val keyBoxRect = RectF()

    private val hpBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#44161A26")
    }
    private val hpFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val errorMeterBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#66161A26")
    }
    private val errorMeterTickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
    }
    private val musicProgressBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#44161A26")
    }
    private val musicProgressFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
    }
    private val progressTrackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#33FFFFFF")
    }
    private val progressFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#4CC9F0")
    }
    private val progressRect = RectF()

    private val hudTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        textSize = 64f
        isFakeBoldText = true
    }
    private val accHudPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#9AA5C4")
        isFakeBoldText = true
    }
    private val scoreHudPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        isFakeBoldText = true
    }
    private val judgmentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 54f
        isFakeBoldText = true
    }
    private val curtainPaint = Paint().apply {
        color = Color.parseColor("#0E1017")
        style = Paint.Style.FILL
    }
    private val curtainEdgeGlowPaint = Paint().apply {
        color = Color.parseColor("#4CC9F0")
        strokeWidth = 6f
    }
    private val readyTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        textSize = 68f
        isFakeBoldText = true
    }

    private val dimOverlayPaint = Paint().apply { color = Color.BLACK }

    // Live FPS & Offset Counter Paints (Bottom Right)
    private val fpsCounterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#B39AA5C4")
        isFakeBoldText = true
    }
    private val offsetCounterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2CE6FF")
        isFakeBoldText = true
    }

    // FPS calculation tracking
    private var lastFrameTimestampNs: Long = 0L
    private var liveFps: Int = 60
    private var frameCount: Int = 0
    private var fpsAccumulatedTimeNs: Long = 0L

    init {
        holder.addCallback(this)
        isFocusable = true
        isFocusableInTouchMode = true
        loadSampleChart()
    }

    fun setSkinType(type: ManiaSkinType) {
        skinRenderer.skinType = type
    }

    fun pauseGameplay() {
        if (!isPlaying || isPaused) return
        isPaused = true
        audioController?.pauseMusic()

        // Clear active touches so a held finger before pausing doesn't get stuck
        synchronized(activePointerToLane) {
            activePointerToLane.clear()
        }
        synchronized(isLanePressed) {
            isLanePressed.fill(false)
        }

        // Also release any active hold notes on pause
        for (lane in 0 until LANE_COUNT) {
            val queue = laneQueues[lane]
            synchronized(queue) {
                queue.forEach { note ->
                    if (note.isHoldNote && note.isHolding) {
                        note.isHolding = false
                        note.isMissed = true
                    }
                }
            }
        }
    }

    fun resumeGameplay() {
        if (!isPlaying || !isPaused) return
        audioController?.resumeMusic()

        // Anchor resume grace window against the current song position
        val currentTime = currentSongTimeMs()
        resumeGraceUntilMs = currentTime + resumeGraceDurationMs
        isPaused = false
    }

    fun isGamePaused(): Boolean = isPaused

    fun setBackgroundDim(alpha: Float) {
        backgroundDimAlpha = alpha.coerceIn(0f, 0.95f)
    }

    fun setTimingTimeline(timeline: ManiaTimingTimeline) {
        this.timingTimeline = timeline
    }

    fun attachAudioController(controller: RhythmAudioController) {
        this.audioController = controller
    }

    private var onSongFinishedCallback: (() -> Unit)? = null

    fun startPreparedGameWithAudio(overallDifficulty: Float = 5f, onSongFinished: (() -> Unit)? = null) {
        val controller = audioController ?: return
        val gameSettings = ManiaGameSettings(context).load()
        val windowMult = if (activeMods.contains(ManiaMod.EASY)) 1.40 else 1.00
        scoringEngine.setOverallDifficulty(overallDifficulty, gameSettings.judgmentDifficulty, windowMult)
        scoringEngine.reset()
        scoreV2Engine.reset()
        healthController.reset()
        failTriggered = false
        isPaused = false
        lastJudgment = null
        onSongFinishedCallback = onSongFinished

        val firstNoteTime = firstNoteStartTimeMs()
        val leadInMs = (1800L - firstNoteTime).coerceIn(0L, 2200L)
        startAnchorSongTimeMs = -leadInMs.toDouble()

        isPlaying = true
        controller.startPreparedMusic(leadInMs = leadInMs) {
            if (isPlaying) {
                isPlaying = false
                val cb = onSongFinishedCallback
                onSongFinishedCallback = null
                cb?.invoke()
            }
        }
    }

    private fun firstNoteStartTimeMs(): Long {
        var minTime = Long.MAX_VALUE
        for (lane in 0 until LANE_COUNT) {
            val head = synchronized(laneQueues[lane]) { laneQueues[lane].firstOrNull() }
            if (head != null && head.startTimeMs < minTime) {
                minTime = head.startTimeMs
            }
        }
        return if (minTime == Long.MAX_VALUE) 0L else minTime
    }

    fun startGameWithAudio(
        audioFile: File,
        startPositionMs: Long = 0L,
        leadInMs: Long = 1800L,
        overallDifficulty: Float = 5f,
        onSongFinished: (() -> Unit)? = null
    ) {
        val controller = audioController ?: return
        val gameSettings = ManiaGameSettings(context).load()
        val windowMult = if (activeMods.contains(ManiaMod.EASY)) 1.40 else 1.00
        scoringEngine.setOverallDifficulty(overallDifficulty, gameSettings.judgmentDifficulty, windowMult)
        scoringEngine.reset()
        scoreV2Engine.reset()
        healthController.reset()
        failTriggered = false
        isPaused = false
        lastJudgment = null
        startAnchorSongTimeMs = (startPositionMs - leadInMs).toDouble()
        onSongFinishedCallback = onSongFinished
        isPlaying = true
        controller.startMusic(audioFile, startPositionMs = startPositionMs, leadInMs = leadInMs) {
            if (isPlaying) {
                isPlaying = false
                val cb = onSongFinishedCallback
                onSongFinishedCallback = null
                cb?.invoke()
            }
        }
    }

    /**
     * Call this when your MediaPlayer / ExoPlayer / Oboe clock starts playing.
     */
    fun startGame(overallDifficulty: Float = 5f, startPositionMs: Long = 0L) {
        val gameSettings = ManiaGameSettings(context).load()
        val windowMult = if (activeMods.contains(ManiaMod.EASY)) 1.40 else 1.00
        songStartTimeMs = SystemClock.elapsedRealtime() - startPositionMs
        scoringEngine.setOverallDifficulty(overallDifficulty, gameSettings.judgmentDifficulty, windowMult)
        scoringEngine.reset()
        scoreV2Engine.reset()
        healthController.reset()
        failTriggered = false
        isPaused = false
        startAnchorSongTimeMs = startPositionMs.toDouble()
        isPlaying = true
        lastJudgment = null
    }

    fun stopGame() {
        isPlaying = false
        isPaused = false
        failTriggered = false
        healthController.reset()
        scoringEngine.reset()
        scoreV2Engine.reset()
    }

    fun setTotalSongDuration(durationMs: Long) {
        totalSongDurationMs = durationMs.coerceAtLeast(1L)
    }

    /**
     * Replace the 4 lane queues with parsed ManiaNote items (e.g., from a .osu parser).
     */
    fun loadNotes(notes: List<ManiaNote>, startFromMs: Long = 0L) {
        val mappedNotes = if (activeMods.contains(ManiaMod.MIRROR)) {
            notes.map { note ->
                val newLane = (LANE_COUNT - 1 - note.lane).coerceIn(0, 3)
                note.copy(lane = newLane)
            }
        } else {
            notes
        }

        val totalJudgableObjects = mappedNotes.sumOf { if (it.isHoldNote) 2 else 1 }
        configureScoreV2(totalJudgableObjects, scoreMultiplier)
        totalSongDurationMs = mappedNotes.lastOrNull()?.let {
            maxOf(it.startTimeMs, it.endTimeMs ?: it.startTimeMs)
        }?.coerceAtLeast(1L) ?: 1L

        for (lane in 0 until LANE_COUNT) {
            synchronized(laneQueues[lane]) {
                laneQueues[lane].clear()
            }
        }
        mappedNotes.sortedBy { it.startTimeMs }.forEach { note ->
            val noteEndTime = note.endTimeMs ?: note.startTimeMs
            if (noteEndTime >= startFromMs && note.lane in 0 until LANE_COUNT) {
                synchronized(laneQueues[note.lane]) {
                    laneQueues[note.lane].addLast(
                        note.copy(
                            isHit = false,
                            isHolding = false,
                            isMissed = false,
                            isEarlyReleased = false
                        )
                    )
                }
            }
        }
    }

    private fun loadSampleChart() {
        val sample = mutableListOf<ManiaNote>()
        var idCounter = 1
        // 16 beats at ~150 BPM (400ms per quarter note), starting 1500ms after startGame()
        val baseTime = 1500L
        val step = 400L
        for (i in 0 until 16) {
            val t = baseTime + i * step
            when (i % 4) {
                0 -> sample.add(ManiaNote(idCounter++, 0, t))
                1 -> sample.add(ManiaNote(idCounter++, 1, t, endTimeMs = t + 350L))
                2 -> sample.add(ManiaNote(idCounter++, 2, t))
                3 -> {
                    sample.add(ManiaNote(idCounter++, 3, t))
                    if (i % 8 == 7) {
                        sample.add(ManiaNote(idCounter++, 0, t, endTimeMs = t + 450L))
                    }
                }
            }
        }
        loadNotes(sample)
    }

    private fun currentSongTimeMs(frameTimeNanos: Long = 0L): Long {
        val controller = audioController
        val baseMs = if (controller != null) {
            if (!isPlaying) 0L
            else if (frameTimeNanos > 0L) {
                controller.getInterpolatedSongTimeMs(frameTimeNanos)
            } else {
                controller.getInterpolatedSongTimeMs()
            }
        } else {
            if (!isPlaying) 0L
            else (SystemClock.elapsedRealtime() - songStartTimeMs)
        }
        return baseMs - audioOffsetMs
    }

    private fun noteCenterY(targetTimeMs: Long, currentSongTimeMs: Long): Float {
        val visualMs = timingTimeline.visualDeltaMs(
            fromTimeMs = currentSongTimeMs.toDouble(),
            toTimeMs = targetTimeMs.toDouble()
        )
        val effectiveSpeed = scrollSpeedPxPerMs * playfieldZoomScale
        return (hitLineY - visualMs * effectiveSpeed).toFloat()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        recalculateLayout(w, h)
    }

    private fun recalculateLayout(w: Int, h: Int) {
        val screenWidth = w.toFloat()
        val screenHeight = h.toFloat()
        if (screenWidth <= 0f || screenHeight <= 0f) return

        val gameSettings = ManiaGameSettings(context).load()
        audioOffsetMs = gameSettings.offsetMs.toLong()
        val density = resources.displayMetrics.density
        val hitErrorReservePx = 48f * density
        val playfieldBottomY = screenHeight - hitErrorReservePx
        val laneGap = gameSettings.laneWidthOffsetPx.toFloat()
        val totalGaps = laneGap * (LANE_COUNT - 1)
        val sizeScale = (gameSettings.noteSizePercent.coerceIn(50, 150) / 100f)
        playfieldZoomScale = (gameSettings.playfieldZoomPercent.coerceIn(50, 100) / 100f)

        val activeSkinHitPos = Mania4KSkinManager.active4KConfig?.hitPosition?.toInt()
        val effectiveHitPos = activeSkinHitPos ?: gameSettings.hitPosition
        val baseHitLineY = (effectiveHitPos / 480f) * playfieldBottomY
        val finalHitLineY = baseHitLineY.coerceIn(screenHeight * 0.40f, playfieldBottomY - 30f)

        hitLineY = finalHitLineY
        fadeInShader = null

        if (playOrientation == ManiaPlayOrientation.LANDSCAPE) {
            // Dedicated outer touch panels: 1K (0..12%), 2K (12..24%) | 3K (76..88%), 4K (88..100%)
            touchKeyWidth = screenWidth * 0.12f
            leftTouchEndX = touchKeyWidth * 2f
            rightTouchStartX = screenWidth - (touchKeyWidth * 2f)

            // Centered 4K chart scaled by playfieldZoomScale
            val centerAreaWidth = rightTouchStartX - leftTouchEndX
            val baseHighwayWidth = (centerAreaWidth * 0.62f).coerceAtMost(screenHeight * 0.72f)
            val unzoomedHighwayW = (baseHighwayWidth + totalGaps).coerceAtMost(centerAreaWidth * 0.90f)
            val effectiveHighwayW = unzoomedHighwayW * playfieldZoomScale
            playfieldLeft = (screenWidth - effectiveHighwayW) * 0.5f
            playfieldRight = playfieldLeft + effectiveHighwayW
            laneWidth = ((effectiveHighwayW - totalGaps) / LANE_COUNT).coerceAtLeast(10f)

            noteHeight = (laneWidth * 0.82f * sizeScale).coerceIn(24f, laneWidth * 0.95f)
        } else {
            // Full-screen Portrait layout scaled by playfieldZoomScale
            touchKeyWidth = 0f
            leftTouchEndX = 0f
            rightTouchStartX = screenWidth
            val unzoomedHighwayW = screenWidth
            val effectiveHighwayW = unzoomedHighwayW * playfieldZoomScale
            playfieldLeft = (screenWidth - effectiveHighwayW) * 0.5f
            playfieldRight = playfieldLeft + effectiveHighwayW
            laneWidth = ((effectiveHighwayW - totalGaps) / LANE_COUNT).coerceAtLeast(10f)

            noteHeight = (laneWidth * 0.82f * sizeScale).coerceIn(24f, laneWidth * 0.95f)
        }

        skinRenderer.updateKeyColors(gameSettings.keyColors)
        skinRenderer.receptorStyleOverride = gameSettings.receptorStyle
        Mania4KSkinManager.preScaleBitmapsForLaneWidth(laneWidth)

        val config = Mania4KSkinManager.active4KConfig
        val keyBmpD0 = Mania4KSkinManager.getKeyPressedBitmap(0)
        Log.d("ReceptorDiag", "Mode=${if (Mania4KSkinManager.isCustomOskActive) "OSK" else "BUILTIN"}, keyImage0=${config?.keyImage?.getOrNull(0)}, keyImageD0_found=${keyBmpD0 != null}, laneWidth=$laneWidth, noteHeight=$noteHeight, hitLineY=$hitLineY, playfieldBottomY=$playfieldBottomY, keysUnderNotes=${config?.keysUnderNotes}")
    }

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!isRunning) return

            renderHandler?.post {
                if (isRunning) {
                    Choreographer.getInstance().postFrameCallback(this)
                }
            }

            renderFrame(frameTimeNanos)
        }
    }

    private var lastRenderTimeNanos: Long = 0L

    private fun renderFrame(frameTimeNanos: Long) {
        try {
            val gameSettings = ManiaGameSettings(context).load()
            val targetHz = gameSettings.targetRefreshRate

            if (targetHz <= 60 && lastRenderTimeNanos > 0L) {
                val elapsedNanos = frameTimeNanos - lastRenderTimeNanos
                // 60 Hz frame budget is ~16.67ms (16,666,666 ns). Skip intermediate 120Hz VSYNC ticks.
                if (elapsedNanos < 15_100_000L) {
                    return
                }
            }
            lastRenderTimeNanos = frameTimeNanos

            if (lastFrameTimestampNs > 0L) {
                val deltaNs = frameTimeNanos - lastFrameTimestampNs
                frameCount++
                fpsAccumulatedTimeNs += deltaNs
                if (fpsAccumulatedTimeNs >= 1_000_000_000L) {
                    liveFps = (frameCount * 1_000_000_000L / fpsAccumulatedTimeNs.coerceAtLeast(1L)).toInt().coerceIn(0, 999)
                    frameCount = 0
                    fpsAccumulatedTimeNs = 0L
                }
            }
            lastFrameTimestampNs = frameTimeNanos

            val songTime = currentSongTimeMs(frameTimeNanos)
            processAutoPlay(songTime)
            updateGameplay(songTime)

            val canvas = holder.lockHardwareCanvas()
            if (canvas != null) {
                try {
                    drawFrame(canvas, songTime)
                } finally {
                    holder.unlockCanvasAndPost(canvas)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error in VSYNC renderFrame", e)
        }
    }

    private fun startRenderThread() {
        if (isRunning) return
        isRunning = true
        lastFrameTimestampNs = 0L
        lastRenderTimeNanos = 0L

        val thread = HandlerThread("Mania4KRenderThread", Process.THREAD_PRIORITY_DISPLAY).apply { start() }
        renderHandlerThread = thread
        val handler = Handler(thread.looper)
        renderHandler = handler

        handler.post {
            Choreographer.getInstance().postFrameCallback(frameCallback)
        }
    }

    private fun stopRenderThread() {
        isRunning = false
        renderHandler?.post {
            Choreographer.getInstance().removeFrameCallback(frameCallback)
        }
        renderHandlerThread?.quitSafely()
        renderHandlerThread = null
        renderHandler = null
    }

    private fun setSurfaceFrameRate(holder: SurfaceHolder) {
        val gameSettings = ManiaGameSettings(context).load()
        val targetHz = gameSettings.targetRefreshRate.toFloat()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                val display = context.display
                val maxRefreshRate = display?.supportedModes?.maxOfOrNull { it.refreshRate } ?: 120f
                val requestedRate = if (targetHz <= 60f) 60f else maxRefreshRate
                holder.surface.setFrameRate(
                    requestedRate,
                    Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE,
                    Surface.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS
                )
            } catch (e: Exception) {
                Log.e(TAG, "Failed to set surface frame rate (API 31+)", e)
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val display = context.display
                val maxRefreshRate = display?.supportedModes?.maxOfOrNull { it.refreshRate } ?: 120f
                val requestedRate = if (targetHz <= 60f) 60f else maxRefreshRate
                holder.surface.setFrameRate(
                    requestedRate,
                    Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE
                )
            } catch (e: Exception) {
                Log.e(TAG, "Failed to set surface frame rate (API 30)", e)
            }
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        setSurfaceFrameRate(holder)
        startRenderThread()
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        setSurfaceFrameRate(holder)
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        stopRenderThread()
        skinRenderer.release()
    }

    private fun updateGameplay(songTimeMs: Long) {
        if (!isPlaying || isPaused) return

        val missThresholdMs = scoringEngine.windows.meh50Ms.toLong()

        for (lane in 0 until LANE_COUNT) {
            val queue = laneQueues[lane]

            synchronized(queue) {
                // Check the earliest active note in this lane
                while (true) {
                    val head = queue.firstOrNull() ?: break

                    if (!head.isHit && !head.isMissed && !head.isEarlyReleased) {
                        // Missed tap note (passed hit window without being pressed and grace window expired)
                        if (songTimeMs > resumeGraceUntilMs && (songTimeMs - head.startTimeMs) > missThresholdMs) {
                            head.isMissed = true
                            applyJudgment(ManiaJudgment.MISS, songTimeMs)
                            queue.removeFirst()
                            continue
                        }
                        break
                    } else if (head.isHoldNote && head.isEarlyReleased) {
                        val endTime = head.endTimeMs ?: head.startTimeMs
                        if (songTimeMs >= endTime) {
                            head.isEarlyReleased = false
                            queue.removeFirst()
                            continue
                        }
                        break
                    } else if (head.isHoldNote && head.isHolding) {
                        val endTime = head.endTimeMs ?: head.startTimeMs
                        // Player lifted finger early
                        val isPressed = synchronized(isLanePressed) { isLanePressed[lane] }
                        if (!isPressed && songTimeMs < endTime - scoringEngine.windows.good200Ms) {
                            head.isHolding = false
                            head.isEarlyReleased = true
                            applyJudgment(ManiaJudgment.MEH_50, songTimeMs)
                            continue
                        }
                        // Hold completed successfully
                        if (songTimeMs >= endTime) {
                            head.isHolding = false
                            applyJudgment(ManiaJudgment.MAX, songTimeMs)
                            queue.removeFirst()
                            continue
                        }
                        break
                    } else {
                        queue.removeFirst()
                    }
                }
            }
        }

        val allQueuesEmpty = laneQueues.all { queue -> synchronized(queue) { queue.isEmpty() } }
        if (allQueuesEmpty && isPlaying && !isPaused) {
            val chartEndTime = totalSongDurationMs
            if (songTimeMs > chartEndTime + 1200L) {
                isPlaying = false
                val cb = onSongFinishedCallback
                onSongFinishedCallback = null
                cb?.invoke()
            }
        }
    }

    private fun onLanePress(lane: Int, songTimeMs: Long) {
        val queue = laneQueues[lane]
        synchronized(queue) {
            val candidate = queue.firstOrNull { !it.isHit && !it.isMissed && !it.isEarlyReleased } ?: return

            val signedDeltaMs = (songTimeMs - candidate.startTimeMs).toDouble()
            val absDeltaMs = abs(signedDeltaMs)
            val windows = scoringEngine.windows

            // Tap is earlier than -meh50Ms (note hasn't reached the hit window yet) -> ignore empty tap
            if (signedDeltaMs < -windows.meh50Ms) {
                return
            }

            val judgment = when {
                absDeltaMs <= windows.maxMs -> ManiaJudgment.MAX
                absDeltaMs <= windows.great300Ms -> ManiaJudgment.PERFECT_300
                absDeltaMs <= windows.good200Ms -> ManiaJudgment.GREAT_200
                absDeltaMs <= windows.ok100Ms -> ManiaJudgment.GOOD_100
                absDeltaMs <= windows.meh50Ms -> ManiaJudgment.MEH_50
                else -> return // Beyond meh50Ms -> let updateGameplay handle miss when note passes
            }

            scoringEngine.recordHitOffset(signedDeltaMs.toFloat())
            candidate.isHit = true
            audioController?.playHitsound(lane)
            if (candidate.isHoldNote) {
                candidate.isHolding = true
                applyJudgment(judgment, songTimeMs)
            } else {
                applyJudgment(judgment, songTimeMs)
                queue.removeFirst()
            }
        }
    }

    private fun onLaneRelease(lane: Int, songTimeMs: Long) {
        val queue = laneQueues[lane]
        synchronized(queue) {
            val holdingNote = queue.firstOrNull { it.isHoldNote && it.isHolding } ?: return
            val endTime = holdingNote.endTimeMs ?: return
            holdingNote.isHolding = false

            val releaseWindowMs = scoringEngine.windows.good200Ms
            val absReleaseDeltaMs = abs(songTimeMs.toDouble() - endTime.toDouble())

            if (songTimeMs >= endTime - releaseWindowMs && absReleaseDeltaMs <= releaseWindowMs) {
                applyJudgment(ManiaJudgment.MAX, songTimeMs)
                queue.remove(holdingNote)
            } else if (songTimeMs < endTime - releaseWindowMs) {
                // Released early -> Judgment MEH_50 + 60% opacity until endTime passes
                holdingNote.isEarlyReleased = true
                applyJudgment(ManiaJudgment.MEH_50, songTimeMs)
            } else {
                // Released way late past the tail
                holdingNote.isMissed = true
                applyJudgment(ManiaJudgment.MISS, songTimeMs)
                queue.remove(holdingNote)
            }
        }
    }

    private fun applyJudgment(judgment: ManiaJudgment, songTimeMs: Long) {
        if (!isPlaying || isPaused || failTriggered) return

        scoringEngine.recordJudgment(judgment)
        scoreV2Engine.onJudgment(judgment, scoringEngine.currentCombo)

        lastJudgment = judgment
        lastJudgmentTimeMs = songTimeMs

        val isSdActive = activeMods.contains(ManiaMod.SUDDEN_DEATH) &&
            !activeMods.contains(ManiaMod.NO_FAIL) &&
            !activeMods.contains(ManiaMod.AUTO)

        if (judgment == ManiaJudgment.MISS && isSdActive) {
            failTriggered = true
            isPlaying = false
            healthController.drainToZero()
            audioController?.pauseMusic()
            post { onPlayerFailed?.invoke() }
            return
        }

        val failed = healthController.onJudgment(judgment)
        if (failed && !failTriggered) {
            failTriggered = true
            isPlaying = false
            audioController?.pauseMusic()
            post { onPlayerFailed?.invoke() }
        }
    }

    private fun processAutoPlay(songTimeMs: Long) {
        if (!activeMods.contains(ManiaMod.AUTO) || !isPlaying || isPaused || failTriggered) return
        for (col in 0 until LANE_COUNT) {
            val queue = laneQueues[col]
            val head = synchronized(queue) { queue.firstOrNull() } ?: continue

            if (head.isHolding) {
                val endTime = head.endTimeMs ?: head.startTimeMs
                if (songTimeMs >= endTime) {
                    handleLaneUp(col, songTimeMs, fromReplay = true)
                }
            } else if (!head.isHolding && !head.isHit && songTimeMs >= head.startTimeMs) {
                handleLaneDown(col, songTimeMs, fromReplay = true)
            }
        }
    }

    private fun drawStartTransition(canvas: Canvas, songTimeMs: Long) {
        if (!isTransitionEnabled || !isPlaying) return

        // Calculate elapsed time from the initial lead-in start anchor
        val elapsedSinceStart = (songTimeMs - startAnchorSongTimeMs).toLong()
        val totalTransitionMs = transitionCoverHoldMs + transitionRevealMs
        if (elapsedSinceStart >= totalTransitionMs) return

        val w = width.toFloat()
        val h = height.toFloat()
        val halfW = w * 0.5f

        if (elapsedSinceStart <= transitionCoverHoldMs) {
            // Stage 1: Full-screen cover while audio clock initializes
            curtainPaint.alpha = 255
            canvas.drawRect(0f, 0f, w, h, curtainPaint)

            // Subtle center accent line + READY label
            canvas.drawLine(halfW, 0f, halfW, h, curtainEdgeGlowPaint)
            readyTextPaint.alpha = 255
            canvas.drawText("GET READY", halfW, h * 0.48f, readyTextPaint)
            return
        }

        // Stage 2: Smooth ease-out split-curtain fill wipe
        val rawProgress = ((elapsedSinceStart - transitionCoverHoldMs).toFloat() / transitionRevealMs.toFloat())
            .coerceIn(0f, 1f)

        // Cubic ease-out
        val eased = 1f - (1f - rawProgress) * (1f - rawProgress) * (1f - rawProgress)

        val curtainWidth = halfW * (1f - eased)
        val fadeAlpha = ((1f - eased * 0.35f) * 255f).toInt().coerceIn(0, 255)
        curtainPaint.alpha = fadeAlpha

        // Left curtain panel
        canvas.drawRect(0f, 0f, curtainWidth, h, curtainPaint)
        // Right curtain panel
        canvas.drawRect(w - curtainWidth, 0f, w, h, curtainPaint)

        // Glowing leading edges on both curtains
        curtainEdgeGlowPaint.alpha = ((1f - eased) * 255f).toInt().coerceIn(0, 255)
        canvas.drawLine(curtainWidth, 0f, curtainWidth, h, curtainEdgeGlowPaint)
        canvas.drawLine(w - curtainWidth, 0f, w - curtainWidth, h, curtainEdgeGlowPaint)
    }

    private fun drawLandscapeTouchZones(canvas: Canvas) {
        if (playOrientation != ManiaPlayOrientation.LANDSCAPE) return

        val h = height.toFloat()

        // Vertical boundaries separating 1K | 2K | [Middle] | 3K | 4K
        canvas.drawLine(touchKeyWidth, 0f, touchKeyWidth, h, touchZoneDividerPaint)
        canvas.drawLine(leftTouchEndX, 0f, leftTouchEndX, h, touchZoneDividerPaint)
        canvas.drawLine(rightTouchStartX, 0f, rightTouchStartX, h, touchZoneDividerPaint)
        canvas.drawLine(rightTouchStartX + touchKeyWidth, 0f, rightTouchStartX + touchKeyWidth, h, touchZoneDividerPaint)

        if (activeMods.contains(ManiaMod.CO_OP)) {
            val oldAlign = hudTextPaint.textAlign
            val oldSize = hudTextPaint.textSize
            hudTextPaint.textSize = 32f
            hudTextPaint.textAlign = Paint.Align.CENTER
            hudTextPaint.color = Color.parseColor("#4ADE80")
            canvas.drawText("P1", leftTouchEndX * 0.5f, h * 0.94f, hudTextPaint)
            hudTextPaint.color = Color.parseColor("#C084FC")
            canvas.drawText("P2", (rightTouchStartX + width.toFloat()) * 0.5f, h * 0.94f, hudTextPaint)
            hudTextPaint.textAlign = oldAlign
            hudTextPaint.textSize = oldSize
        }
    }

    private fun drawKeyInputOutlines(canvas: Canvas) {
        if (playOrientation != ManiaPlayOrientation.LANDSCAPE) return

        val w = width.toFloat()

        // Align key boxes vertically with hitLineY (aligned with receptors, completely outside the chart)
        val boxHeight = (noteHeight * 1.2f).coerceIn(36f, 56f)
        val boxTop = hitLineY - boxHeight * 0.5f
        val boxBottom = hitLineY + boxHeight * 0.5f

        for (lane in 0 until LANE_COUNT) {
            val boxLeft = when (lane) {
                0 -> 14f
                1 -> touchKeyWidth + 14f
                2 -> rightTouchStartX + 14f
                3 -> rightTouchStartX + touchKeyWidth + 14f
                else -> 0f
            }
            val boxRight = when (lane) {
                0 -> touchKeyWidth - 14f
                1 -> leftTouchEndX - 14f
                2 -> rightTouchStartX + touchKeyWidth - 14f
                3 -> w - 14f
                else -> 0f
            }

            if (boxRight > boxLeft) {
                keyBoxRect.set(boxLeft, boxTop, boxRight, boxBottom)

                canvas.drawRoundRect(keyBoxRect, 8f, 8f, keyBoxFillIdlePaint)
                canvas.drawRoundRect(keyBoxRect, 8f, 8f, keyBoxStrokePaint)
            }
        }
    }

    private fun drawHud(canvas: Canvas, songTimeMs: Long) {
        val w = width.toFloat()
        val h = height.toFloat()
        val accPercent = scoringEngine.getAccuracyPercent()
        val accText = String.format(Locale.US, "%.2f%%", accPercent)
        val scoreText = scoreV2Engine.getFormattedScore()

        if (playOrientation == ManiaPlayOrientation.LANDSCAPE) {
            // 1. Left HUD column: Song Progress Bar (between 2K and center chart)
            val totalDuration = (audioController?.songDurationMs ?: totalSongDurationMs).coerceAtLeast(1L)
            val progress = (songTimeMs.toFloat() / totalDuration.toFloat()).coerceIn(0f, 1f)
            val gapPadding = 16f
            val barLeft = leftTouchEndX + gapPadding
            val barRight = (playfieldLeft - gapPadding).coerceAtLeast(barLeft + 40f)
            val barTop = 34f
            val barHeight = 12f

            progressRect.set(barLeft, barTop, barRight, barTop + barHeight)
            canvas.drawRoundRect(progressRect, 6f, 6f, progressTrackPaint)

            progressRect.set(barLeft, barTop, barLeft + (barRight - barLeft) * progress, barTop + barHeight)
            canvas.drawRoundRect(progressRect, 6f, 6f, progressFillPaint)

            // 2. Right HUD column: Vertical Health Bar hugging the right edge of the chart
            val hpWidth = 14f
            val hpLeft = playfieldRight + 10f
            val hpTop = h * 0.24f
            val hpBottom = hitLineY
            val hpHeight = (hpBottom - hpTop).coerceAtLeast(1f)
            val filledHeight = hpHeight * healthController.hpFraction

            hpBgPaint.color = Color.parseColor("#33121622")
            canvas.drawRect(hpLeft, hpTop, hpLeft + hpWidth, hpBottom, hpBgPaint)

            hpFillPaint.color = when {
                healthController.hpFraction > 0.5f -> Color.parseColor("#4ADE80")
                healthController.hpFraction > 0.25f -> Color.parseColor("#FACC15")
                else -> Color.parseColor("#F43F5E")
            }
            canvas.drawRect(hpLeft, hpBottom - filledHeight, hpLeft + hpWidth, hpBottom, hpFillPaint)

            // 3. Top-Right Corner HUD: ScoreV2 (Large) & Accuracy below it
            val topRightX = w - 32f
            scoreHudPaint.textAlign = Paint.Align.RIGHT
            scoreHudPaint.textSize = 58f
            canvas.drawText(scoreText, topRightX, 60f, scoreHudPaint)

            accHudPaint.textAlign = Paint.Align.RIGHT
            accHudPaint.textSize = 32f
            canvas.drawText(accText, topRightX, 102f, accHudPaint)
        } else {
            // Portrait HUD (ACC top-left below white music progress bar, ScoreV2 top-right below horizontal HP bar)
            val topHudY = (hitLineY * 0.14f).coerceAtLeast(84f)
            val marginX = 28f

            // Top-Left: White Music Progress Bar on top of Accuracy text
            val musicBarWidth = 220f
            val musicBarHeight = 12f
            val musicBarLeft = marginX
            val musicBarRight = musicBarLeft + musicBarWidth
            val musicBarBottom = topHudY - 50f
            val musicBarTop = musicBarBottom - musicBarHeight
            val songProgressFraction = (songTimeMs.toFloat() / totalSongDurationMs.toFloat()).coerceIn(0f, 1f)
            val musicFilledWidth = musicBarWidth * songProgressFraction

            canvas.drawRoundRect(musicBarLeft, musicBarTop, musicBarRight, musicBarBottom, 6f, 6f, musicProgressBgPaint)
            if (musicFilledWidth > 0f) {
                canvas.drawRoundRect(musicBarLeft, musicBarTop, musicBarLeft + musicFilledWidth, musicBarBottom, 6f, 6f, musicProgressFillPaint)
            }

            accHudPaint.textAlign = Paint.Align.LEFT
            accHudPaint.textSize = 42f
            canvas.drawText("ACC $accText", marginX, topHudY, accHudPaint)

            // Top-Right: Horizontal HP Bar on top of Score text (anchored at right edge, draining from left)
            val hpBarWidth = 220f
            val hpBarHeight = 12f
            val hpBarRight = w - marginX
            val hpBarLeft = hpBarRight - hpBarWidth
            val hpBarBottom = topHudY - 50f
            val hpBarTop = hpBarBottom - hpBarHeight
            val filledWidth = hpBarWidth * healthController.hpFraction

            hpBgPaint.color = Color.parseColor("#44161A26")
            canvas.drawRoundRect(hpBarLeft, hpBarTop, hpBarRight, hpBarBottom, 6f, 6f, hpBgPaint)

            if (filledWidth > 0f) {
                hpFillPaint.color = when {
                    healthController.hpFraction > 0.5f -> Color.parseColor("#4ADE80")
                    healthController.hpFraction > 0.25f -> Color.parseColor("#FACC15")
                    else -> Color.parseColor("#F43F5E")
                }
                val fillLeft = hpBarRight - filledWidth
                canvas.drawRoundRect(fillLeft, hpBarTop, hpBarRight, hpBarBottom, 6f, 6f, hpFillPaint)
            }

            scoreHudPaint.textAlign = Paint.Align.RIGHT
            scoreHudPaint.textSize = 58f
            canvas.drawText(scoreText, w - marginX, topHudY, scoreHudPaint)
        }

        drawBottomRightCounters(canvas)
    }

    private fun drawBottomRightCounters(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val marginX = 24f
        val marginY = 24f

        fpsCounterPaint.textAlign = Paint.Align.RIGHT
        fpsCounterPaint.textSize = 42f

        offsetCounterPaint.textAlign = Paint.Align.RIGHT
        offsetCounterPaint.textSize = 28f

        val lastOffset = scoringEngine.hitErrorOffsetsMs.lastOrNull()
        val offsetText = if (lastOffset != null) {
            val sign = if (lastOffset > 0) "+" else ""
            "$sign${String.format(Locale.US, "%.1f", lastOffset)} ms"
        } else {
            "0.0 ms"
        }

        offsetCounterPaint.color = if (lastOffset != null) {
            val absOff = abs(lastOffset)
            when {
                absOff <= scoringEngine.windows.maxMs -> Color.parseColor("#2CE6FF")
                absOff <= scoringEngine.windows.great300Ms -> Color.parseColor("#4ADE80")
                absOff <= scoringEngine.windows.good200Ms -> Color.parseColor("#FACC15")
                else -> Color.parseColor("#F43F5E")
            }
        } else {
            Color.parseColor("#809AA5C4")
        }

        val y2 = h - marginY
        val y1 = y2 - 36f

        canvas.drawText("$liveFps FPS", w - marginX, y1, fpsCounterPaint)
        canvas.drawText(offsetText, w - marginX, y2, offsetCounterPaint)
    }

    private fun drawFrame(canvas: Canvas, songTimeMs: Long) {
        stepReplay(songTimeMs)

        // Full-screen base background
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        // Side touch zones when in LANDSCAPE mode
        drawLandscapeTouchZones(canvas)

        // Draw background dim overlay across full screen (dims beatmap backdrop)
        if (backgroundDimAlpha > 0f) {
            dimOverlayPaint.alpha = (backgroundDimAlpha * 255).toInt().coerceIn(0, 255)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dimOverlayPaint)
        }

        // Draw Stage Side-Graphics (mania_stage_left & mania_stage_right) ABOVE background dim
        skinRenderer.drawStageSideGraphics(canvas, playfieldLeft, playfieldRight, height.toFloat(), context)

        val gameSettings = ManiaGameSettings(context).load()
        val laneGap = gameSettings.laneWidthOffsetPx.toFloat()

        // Draw receptors at hit line using skinRenderer
        for (lane in 0 until LANE_COUNT) {
            val laneLeft = playfieldLeft + lane * (laneWidth + laneGap)
            val isPressed = synchronized(isLanePressed) { isLanePressed[lane] }
            skinRenderer.drawReceptor(
                canvas = canvas,
                lane = lane,
                laneLeft = laneLeft,
                laneWidth = laneWidth,
                hitLineY = hitLineY,
                noteHeight = noteHeight,
                isPressed = isPressed
            )
        }

        // Draw Key Input Outlines & Labels in Landscape mode (K1, K2, K3, K4)
        drawKeyInputOutlines(canvas)

        // Draw notes in each lane (Hold bodies + Note heads) using skinRenderer with zero allocations
        for (lane in 0 until LANE_COUNT) {
            val laneLeft = playfieldLeft + lane * (laneWidth + laneGap)
            val queue = laneQueues[lane]

            synchronized(queue) {
                val queueSize = queue.size
                for (i in 0 until queueSize) {
                    val note = queue[i]
                    if (note.isMissed) continue

                    val effectiveStartMs = if (note.isHolding || note.isEarlyReleased) {
                        maxOf(note.startTimeMs, songTimeMs)
                    } else {
                        note.startTimeMs
                    }
                    val headCenterY = noteCenterY(effectiveStartMs, songTimeMs)
                    val tailCenterY = if (note.isHoldNote && note.endTimeMs != null) {
                        noteCenterY(note.endTimeMs, songTimeMs)
                    } else {
                        headCenterY
                    }

                    // Early Break: If this note and its tail are off-screen above the top,
                    // all future notes in this chronologically sorted queue are even further above top -> BREAK!
                    if (headCenterY < -300f && tailCenterY < -300f) {
                        break
                    }

                    if (note.isHoldNote && note.endTimeMs != null) {
                        val tailCenterY = noteCenterY(note.endTimeMs, songTimeMs)
                        val bodyTop = minOf(headCenterY, tailCenterY).coerceAtLeast(0f)
                        val bodyBottom = maxOf(headCenterY, tailCenterY).coerceAtMost(height.toFloat())
                        val holdAlpha = if (note.isEarlyReleased) 0.6f else 1.0f

                        if (bodyBottom > bodyTop && bodyTop < height.toFloat() && bodyBottom > 0f) {
                            skinRenderer.drawHoldBody(
                                canvas = canvas,
                                lane = lane,
                                laneLeft = laneLeft,
                                laneWidth = laneWidth,
                                topY = bodyTop,
                                bottomY = bodyBottom,
                                alphaMultiplier = holdAlpha
                            )
                        }

                        // Draw hold tail sprite at tailCenterY (back of long note)
                        if (tailCenterY >= -100f && tailCenterY <= height.toFloat() + 100f) {
                            skinRenderer.drawHoldTail(
                                canvas = canvas,
                                lane = lane,
                                laneLeft = laneLeft,
                                laneWidth = laneWidth,
                                centerY = tailCenterY,
                                noteHeight = noteHeight
                            )
                        }
                    }

                    if (!note.isHit && !note.isEarlyReleased) {
                        val top = headCenterY - noteHeight * 0.5f
                        val bottom = headCenterY + noteHeight * 0.5f
                        if (bottom >= 0f && top <= height.toFloat()) {
                            skinRenderer.drawNoteHead(
                                canvas = canvas,
                                lane = lane,
                                laneLeft = laneLeft,
                                laneWidth = laneWidth,
                                centerY = headCenterY,
                                noteHeight = noteHeight,
                                isHoldHead = note.isHoldNote
                            )
                        }
                    }
                }
            }
        }

        // Draw Fade In (FI) top-down dark gradient mask covering half of playfield lanes if active
        if (activeMods.contains(ManiaMod.FADE_IN)) {
            val topFadingY = hitLineY * 0.55f
            if (fadeInShader == null) {
                val colors = intArrayOf(
                    Color.parseColor("#0E1017"),
                    Color.parseColor("#0E1017"),
                    Color.TRANSPARENT
                )
                val stops = floatArrayOf(0f, 0.35f, 1f)
                fadeInShader = LinearGradient(
                    0f, 0f, 0f, topFadingY,
                    colors, stops,
                    Shader.TileMode.CLAMP
                )
                fadeInPaint.shader = fadeInShader
            }
            canvas.drawRect(playfieldLeft, 0f, playfieldRight, topFadingY, fadeInPaint)
        }

        // Draw combo
        val centerX = (playfieldLeft + playfieldRight) * 0.5f
        if (scoringEngine.currentCombo > 0) {
            canvas.drawText(scoringEngine.currentCombo.toString(), centerX, height * 0.28f, hudTextPaint)
        }

        // Draw HUD (Progress, ACC, HP, ScoreV2) based on orientation
        drawHud(canvas, songTimeMs)

        // Draw judgment text or custom OSK judgment bitmap
        val activeJudgment = lastJudgment
        if (activeJudgment != null && songTimeMs - lastJudgmentTimeMs <= 600L) {
            val centerY = height * 0.36f
            val judgmentBmp = Mania4KSkinManager.getJudgmentBitmap(activeJudgment)
            if (judgmentBmp != null) {
                skinRenderer.drawJudgment(canvas, activeJudgment, centerX, centerY)
            } else {
                judgmentPaint.color = Color.parseColor(activeJudgment.colorHex)
                canvas.drawText(activeJudgment.label, centerX, centerY, judgmentPaint)
            }
        }

        // Draw live Early/Late Hit Error Bargraph Meter below hit line
        drawHitErrorMeter(canvas)

        // Draw start curtain transition last so it covers everything cleanly at start
        drawStartTransition(canvas, songTimeMs)
    }

    private fun drawHitErrorMeter(canvas: Canvas) {
        val centerX = (playfieldLeft + playfieldRight) * 0.5f
        val meterY = height.toFloat() - 28f
        val meterWidth = (laneWidth * 2.8f).coerceIn(160f, 320f)
        val meterHeight = 8f
        val halfW = meterWidth * 0.5f

        // Draw meter background bar
        errorMeterBgPaint.color = Color.parseColor("#66161A26")
        receptorRect.set(centerX - halfW, meterY - meterHeight * 0.5f, centerX + halfW, meterY + meterHeight * 0.5f)
        canvas.drawRoundRect(receptorRect, 4f, 4f, errorMeterBgPaint)

        // Center 0ms tick mark (cyan)
        errorMeterTickPaint.color = Color.parseColor("#2CE6FF")
        errorMeterTickPaint.strokeWidth = 3f
        canvas.drawLine(centerX, meterY - 8f, centerX, meterY + 8f, errorMeterTickPaint)

        // Draw recent hit error ticks (up to last 18 hits)
        val recentOffsets = scoringEngine.hitErrorOffsetsMs.takeLast(18)
        val maxWinMs = scoringEngine.windows.good200Ms.toFloat().coerceAtLeast(50f)

        for (offsetMs in recentOffsets) {
            val normOffset = (offsetMs / maxWinMs).coerceIn(-1f, 1f)
            val tickX = centerX + normOffset * halfW
            val absOff = abs(offsetMs)

            errorMeterTickPaint.color = when {
                absOff <= scoringEngine.windows.maxMs -> Color.parseColor("#80E5FF")
                absOff <= scoringEngine.windows.great300Ms -> Color.parseColor("#FFD24C")
                absOff <= scoringEngine.windows.good200Ms -> Color.parseColor("#66FF88")
                else -> Color.parseColor("#FF4D6D")
            }
            errorMeterTickPaint.strokeWidth = 2.5f
            canvas.drawLine(tickX, meterY - 6f, tickX, meterY + 6f, errorMeterTickPaint)
        }
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isPlaying || isPaused) {
            return false // Let overlay UI buttons handle touches while paused
        }

        try {
            val nowUptimeMs = SystemClock.uptimeMillis()
            val currentSongMs = currentSongTimeMs()

            val action = event.actionMasked
            val pointerCount = event.pointerCount
            val actionIndex = event.actionIndex

            // Calculate exact touch song time using touch hardware timestamp offset
            fun calculateTouchSongTime(eventTimeMs: Long): Long {
                val touchLatencyOffsetMs = (eventTimeMs - nowUptimeMs).coerceIn(-35L, 0L)
                return currentSongMs + touchLatencyOffsetMs
            }

            val eventSongMs = calculateTouchSongTime(event.eventTime)

            when (action) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                    if (actionIndex in 0 until pointerCount) {
                        val pointerId = event.getPointerId(actionIndex)
                        val x = event.getX(actionIndex)
                        val lane = xToLane(x)
                        if (lane != null) {
                            synchronized(activePointerToLane) {
                                activePointerToLane[pointerId] = lane
                            }
                            recomputeLanePressStates()
                            handleLaneDown(lane, eventSongMs)
                        }
                    }
                    return true
                }

                MotionEvent.ACTION_MOVE -> {
                    for (i in 0 until pointerCount) {
                        val pointerId = event.getPointerId(i)
                        val previousLane = synchronized(activePointerToLane) { activePointerToLane[pointerId] } ?: continue
                        val newLane = xToLane(event.getX(i))
                        if (newLane != previousLane) {
                            if (newLane != null) {
                                synchronized(activePointerToLane) {
                                    activePointerToLane[pointerId] = newLane
                                }
                                recomputeLanePressStates()
                                handleLaneDown(newLane, eventSongMs)
                            } else {
                                synchronized(activePointerToLane) {
                                    activePointerToLane.remove(pointerId)
                                }
                                recomputeLanePressStates()
                                handleLaneUp(previousLane, eventSongMs)
                            }
                        }
                    }
                    return true
                }

                MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP -> {
                    if (action == MotionEvent.ACTION_UP) {
                        performClick()
                    }
                    if (actionIndex in 0 until pointerCount) {
                        val pointerId = event.getPointerId(actionIndex)
                        val releasedLane = synchronized(activePointerToLane) { activePointerToLane.remove(pointerId) }
                        recomputeLanePressStates()
                        if (releasedLane != null) {
                            val isStillPressed = synchronized(isLanePressed) { isLanePressed[releasedLane] }
                            if (!isStillPressed) {
                                handleLaneUp(releasedLane, eventSongMs)
                            }
                        }
                    }
                    return true
                }

                MotionEvent.ACTION_CANCEL -> {
                    val releasedLanes = synchronized(activePointerToLane) {
                        val copy = activePointerToLane.values.toSet()
                        activePointerToLane.clear()
                        copy
                    }
                    recomputeLanePressStates()
                    for (releasedLane in releasedLanes) {
                        val isStillPressed = synchronized(isLanePressed) { isLanePressed[releasedLane] }
                        if (!isStillPressed) {
                            handleLaneUp(releasedLane, eventSongMs)
                        }
                    }
                    return true
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error in onTouchEvent", e)
        }
        return super.onTouchEvent(event)
    }

    private fun xToLane(x: Float): Int? {
        val screenWidth = width.toFloat()
        if (screenWidth <= 0f || x < 0f || x >= screenWidth) return null

        return if (playOrientation == ManiaPlayOrientation.LANDSCAPE) {
            when {
                x < touchKeyWidth -> 0                                               // 1K
                x < leftTouchEndX -> 1                                               // 2K
                x >= rightTouchStartX && x < rightTouchStartX + touchKeyWidth -> 2   // 3K
                x >= rightTouchStartX + touchKeyWidth -> 3                           // 4K
                else -> null                                                         // Middle chart & HUD (no touch)
            }
        } else {
            if (laneWidth <= 0f) return null
            (x / laneWidth).toInt().coerceIn(0, LANE_COUNT - 1)
        }
    }

    private fun recomputeLanePressStates() {
        synchronized(isLanePressed) {
            isLanePressed.fill(false)
            synchronized(activePointerToLane) {
                for (lane in activePointerToLane.values) {
                    if (lane in 0 until LANE_COUNT) {
                        isLanePressed[lane] = true
                    }
                }
            }
        }
    }
}
