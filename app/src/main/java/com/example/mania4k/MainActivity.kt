package com.example.mania4k

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.example.mania4k.data.mod.ManiaMod
import com.example.mania4k.data.stats.ManiaUserStatsRepository
import com.example.mania4k.replay.ReplayController
import com.example.mania4k.replay.ReplayStorage
import com.example.mania4k.skin.Mania4KSkinManager
import com.example.mania4k.ui.PreSongSummaryController
import com.example.mania4k.ui.widget.ShearedPillView
import java.io.File

object FailAudioPlayer {
    private var currentPlayer: MediaPlayer? = null

    fun play(context: Context, resId: Int) {
        release()
        try {
            currentPlayer = MediaPlayer.create(context.applicationContext, resId)?.apply {
                setVolume(0.85f, 0.85f)
                setOnCompletionListener { mp ->
                    mp.release()
                    if (currentPlayer === mp) currentPlayer = null
                }
                setOnErrorListener { mp, _, _ ->
                    mp.release()
                    if (currentPlayer === mp) currentPlayer = null
                    true
                }
                start()
            }
        } catch (_: Exception) {
            release()
        }
    }

    fun release() {
        currentPlayer?.runCatching {
            if (isPlaying) stop()
            release()
        }
        currentPlayer = null
    }
}

class MainActivity : AppCompatActivity() {

    private lateinit var gameView: Mania4KSurfaceView
    private lateinit var audioController: RhythmAudioController
    private lateinit var pauseOverlay: View
    private lateinit var failedOverlay: View
    private lateinit var summaryController: PreSongSummaryController
    private var currentChart: Mania4KChart? = null

    private var replayController: ReplayController? = null
    private var isReplayMode: Boolean = false

    val pickOszLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri ?: return@registerForActivityResult
        Thread {
            val charts4K = OszMania4KImporter.importOszFromUri(this, uri)
            val firstChart = charts4K.firstOrNull() ?: return@Thread

            runOnUiThread {
                presentChartWithSummary(firstChart)
            }
        }.start()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        applyRefreshRateMode()
        val settings = ManiaSettingsPrefs.load(this)
        requestedOrientation = if (settings.playOrientation == ManiaPlayOrientation.LANDSCAPE) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }

        hideSystemBars()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        gameView = findViewById(R.id.maniaSurfaceView)
        pauseOverlay = findViewById(R.id.pauseOverlay)
        failedOverlay = findViewById(R.id.failedOverlay)

        summaryController = PreSongSummaryController(
            overlayRoot = findViewById(R.id.preSongSummaryOverlay),
            onStartGameplay = {
                audioController.applyVolumesFromSettings(this@MainActivity)
                startGameplay()
            },
            onVolumeChanged = {
                audioController.applyVolumesFromSettings(this@MainActivity)
            }
        )

        audioController = RhythmAudioController(this).apply {
            applyVolumesFromSettings(this@MainActivity)
            val skinHitsoundFile = Mania4KSkinManager.getHitsoundFile()
            if (skinHitsoundFile != null && skinHitsoundFile.exists()) {
                loadCustomHitsound(skinHitsoundFile)
            } else {
                val hitsoundResId = resources.getIdentifier("hitsound", "raw", packageName)
                if (hitsoundResId != 0) {
                    loadDefaultHitsoundRes(hitsoundResId)
                }
            }
        }

        gameView.attachAudioController(audioController)
        gameView.onPlayerFailed = {
            audioController.releaseMusic()
            FailAudioPlayer.play(this@MainActivity, R.raw.mi_bombo_with_fart)
            failedOverlay.visibility = View.VISIBLE
        }

        applySettings()

        findViewById<ShearedPillView>(R.id.btnPause).apply {
            enablePlayAccentBorder(true)
            setOnClickListener {
                showPauseMenu()
            }
        }

        findViewById<ShearedPillView>(R.id.cardPauseMenu).apply {
            enablePlayAccentBorder(true)
        }

        findViewById<ShearedPillView>(R.id.btnResume).apply {
            enablePlayAccentBorder(true)
            setOnClickListener {
                hidePauseMenuAndResume()
            }
        }

        val isPlaytest = intent.getBooleanExtra("EXTRA_IS_PLAYTEST", false)
        val btnBackToEditor = findViewById<ShearedPillView>(R.id.btnBackToEditor)

        if (isPlaytest) {
            btnBackToEditor?.visibility = View.VISIBLE
            btnBackToEditor?.fillColor = Color.parseColor("#0F1629")
            btnBackToEditor?.strokeColor = Color.parseColor("#2CE6FF")
            btnBackToEditor?.strokeWidthPx = 1.5f * resources.displayMetrics.density

            btnBackToEditor?.setOnClickListener {
                cancelResultsTransition()
                FailAudioPlayer.release()
                summaryController.release()
                audioController.releaseAll()
                finish()
            }

            // Update Quit button text in pause overlay for playtest mode
            findViewById<TextView>(R.id.tvQuitToSelect)?.text = "BACK TO EDITOR"

            onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    cancelResultsTransition()
                    FailAudioPlayer.release()
                    summaryController.release()
                    audioController.releaseAll()
                    finish()
                }
            })
        }

        findViewById<View>(R.id.btnRestartSong).setOnClickListener {
            cancelResultsTransition()
            FailAudioPlayer.release()
            pauseOverlay.visibility = View.GONE
            val osuPath = intent.getStringExtra("EXTRA_OSU_PATH")
            if (isPlaytest && osuPath != null) {
                presentPlaytestChart(osuPath)
            } else {
                currentChart?.let { presentChartWithSummary(it) }
            }
        }

        findViewById<View>(R.id.btnQuitToSelect).setOnClickListener {
            cancelResultsTransition()
            FailAudioPlayer.release()
            summaryController.release()
            audioController.releaseAll()
            finish()
        }

        findViewById<ShearedPillView>(R.id.cardFailedMenu).apply {
            strokeColor = Color.parseColor("#F43F5E")
            strokeWidthPx = 3f
        }

        findViewById<ShearedPillView>(R.id.btnFailedRetry).apply {
            enablePlayAccentBorder(true)
            setOnClickListener {
                cancelResultsTransition()
                FailAudioPlayer.release()
                failedOverlay.visibility = View.GONE
                val osuPath = intent.getStringExtra("EXTRA_OSU_PATH")
                if (isPlaytest && osuPath != null) {
                    presentPlaytestChart(osuPath)
                } else {
                    currentChart?.let { presentChartWithSummary(it) }
                }
            }
        }

        findViewById<View>(R.id.btnFailedQuit).setOnClickListener {
            cancelResultsTransition()
            FailAudioPlayer.release()
            summaryController.release()
            audioController.releaseAll()
            finish()
        }

        val osuPath = intent.getStringExtra("EXTRA_OSU_PATH")
        if (osuPath != null) {
            if (isPlaytest) {
                presentPlaytestChart(osuPath)
            } else {
                val osuFile = File(osuPath)
                val chart = OszMania4KImporter.parse4KOsuFile(osuFile)
                if (chart != null) {
                    presentChartWithSummary(chart)
                }
            }
        }
    }

    private fun presentPlaytestChart(osuPath: String) {
        val file = File(osuPath)
        if (!file.exists()) {
            Toast.makeText(this, "Playtest file not found!", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        val chart = OszMania4KImporter.parse4KOsuFile(file, allowEmptyNotes = true)
        if (chart == null) {
            Toast.makeText(this, "Failed to parse 4K playtest chart!", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        FailAudioPlayer.release()
        ResultAudioPlayer.release()
        ResultAudioPlayer.resetFlag()
        RhythmAudioController.stopGlobalMusic()
        currentChart = chart
        failedOverlay.visibility = View.GONE
        pauseOverlay.visibility = View.GONE
        gameView.stopGame()

        // Bypass & hide pre-song summary completely in playtest mode
        summaryController.overlayRoot.visibility = View.GONE

        val playheadMs = intent.getLongExtra("EXTRA_START_TIME_MS", 0L)
        val audioFile = chart.audioFile

        val audioDuration = audioFile?.let {
            runCatching {
                val mmr = MediaMetadataRetriever()
                mmr.setDataSource(it.absolutePath)
                val durStr = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                mmr.release()
                durStr?.toLongOrNull() ?: 0L
            }.getOrDefault(0L)
        } ?: 0L

        // Compute startPositionMs and leadInMs for playtest:
        val (startPosMs, leadInMs) = if (playheadMs <= 1800L) {
            // Playtesting from start: start audio at 0ms with a 1800ms lead-in
            0L to 1800L
        } else {
            // Playtesting from mid-song: start audio 1500ms before playhead with a 1200ms lead-in
            val maxSeek = if (audioDuration > 2000L) audioDuration - 2000L else 0L
            val seekPos = (playheadMs - 1500L).coerceIn(0L, maxSeek)
            seekPos to 1200L
        }

        gameView.configureHealth(chart.hpDrainRate)
        val timeline = ManiaTimingTimeline.parseTimingPointsFromOsuFile(chart.osuFile)
        gameView.setTimingTimeline(timeline)

        gameView.setTotalSongDuration(maxOf(chart.lengthMs, audioDuration, 180000L))
        gameView.loadNotes(chart.notes, startFromMs = startPosMs - leadInMs)

        if (chart.notes.isEmpty()) {
            Toast.makeText(this, "No notes placed yet", Toast.LENGTH_SHORT).show()
        }

        if (audioFile != null && audioFile.exists()) {
            gameView.startGameWithAudio(
                audioFile = audioFile,
                startPositionMs = startPosMs,
                leadInMs = leadInMs,
                overallDifficulty = chart.overallDifficulty
            ) {
                runOnUiThread {
                    if (resultsTransitionRunnable == null && !isFinishing && !isDestroyed) {
                        finish()
                    }
                }
            }
        } else {
            gameView.startGame(chart.overallDifficulty, startPositionMs = startPosMs)
        }
    }

    private fun hideSystemBars() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun applySettings() {
        val settings = ManiaSettingsPrefs.load(this)
        gameView.scrollSpeedPxPerMs = settings.scrollSpeedPxPerMs
        gameView.audioOffsetMs = settings.audioOffsetMs
        gameView.setBackgroundDim(settings.backgroundDimAlpha)
        gameView.setSkinType(settings.skinType)
        gameView.playOrientation = settings.playOrientation
        audioController.applyVolumesFromSettings(this)
        Mania4KSkinManager.refreshCustomStageBitmaps(this)
    }

    fun presentChartWithSummary(chart: Mania4KChart) {
        FailAudioPlayer.release()
        ResultAudioPlayer.release()
        ResultAudioPlayer.resetFlag()
        RhythmAudioController.stopGlobalMusic()
        currentChart = chart
        failedOverlay.visibility = View.GONE
        pauseOverlay.visibility = View.GONE
        gameView.stopGame()

        isReplayMode = intent.getBooleanExtra("IS_REPLAY_MODE", false)
        val replayFilePath = intent.getStringExtra("REPLAY_FILE_PATH")

        val loadedEvents = if (isReplayMode) {
            ReplayStorage(this).loadReplay(replayFilePath)?.events.orEmpty()
        } else {
            emptyList()
        }

        val controller = ReplayController(
            context = this,
            chartId = chart.id,
            osuFilePath = chart.osuFilePath,
            isReplayMode = isReplayMode,
            loadedEvents = loadedEvents
        )
        replayController = controller
        gameView.attachReplayController(controller)

        val replayHudBar = findViewById<View>(R.id.replayHudBar)
        replayHudBar.visibility = if (isReplayMode) View.VISIBLE else View.GONE

        findViewById<ShearedPillView>(R.id.pillReplayBadge)?.enablePlayAccentBorder(true)
        findViewById<ShearedPillView>(R.id.btnExitReplay)?.setOnClickListener {
            FailAudioPlayer.release()
            summaryController.release()
            audioController.releaseAll()
            finish()
        }

        val modNames = intent.getStringArrayListExtra("EXTRA_ACTIVE_MODS") ?: emptyList()
        val activeMods = modNames.mapNotNull { name ->
            runCatching { ManiaMod.valueOf(name) }.getOrNull()
        }.toSet()

        gameView.activeMods = activeMods
        audioController.playbackSpeed = ManiaMod.getSpeedMultiplier(activeMods)

        gameView.configureHealth(chart.hpDrainRate)
        val timeline = ManiaTimingTimeline.parseTimingPointsFromOsuFile(chart.osuFile)
        gameView.setTimingTimeline(timeline)
        gameView.loadNotes(chart.notes)

        chart.audioFile?.let { audioFile ->
            audioController.prepareMusic(audioFile)
        }

        summaryController.show(chart)
    }

    private fun applyRefreshRateMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val settings = ManiaSettingsPrefs.load(this)
            val display = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                display
            } else {
                @Suppress("DEPRECATION")
                windowManager.defaultDisplay
            } ?: return

            val modes = display.supportedModes
            val currentMode = display.mode

            val targetHz = settings.targetRefreshRate
            val matchedModes = modes.filter { it.physicalWidth == currentMode.physicalWidth && it.physicalHeight == currentMode.physicalHeight }

            val chosenMode = if (targetHz <= 60) {
                matchedModes.filter { it.refreshRate <= 65f }.maxByOrNull { it.refreshRate }
                    ?: modes.filter { it.refreshRate <= 65f }.maxByOrNull { it.refreshRate }
            } else {
                matchedModes.maxByOrNull { it.refreshRate }
                    ?: modes.maxByOrNull { it.refreshRate }
            }

            if (chosenMode != null) {
                val params = window.attributes
                params.preferredDisplayModeId = chosenMode.modeId
                window.attributes = params
            }
        }
    }

    private var resultsTransitionRunnable: Runnable? = null

    private fun cancelResultsTransition() {
        resultsTransitionRunnable?.let { Handler(Looper.getMainLooper()).removeCallbacks(it) }
        resultsTransitionRunnable = null
    }

    private fun startGameplay() {
        val chart = currentChart ?: return
        cancelResultsTransition()
        ManiaUserStatsRepository(this).incrementPlayCount()

        if (chart.audioFile != null) {
            gameView.startPreparedGameWithAudio(chart.overallDifficulty) {
                runOnUiThread {
                    if (resultsTransitionRunnable == null && !isFinishing && !isDestroyed) {
                        val runnable = Runnable {
                            resultsTransitionRunnable = null
                            finishGameplayAndShowResults(chart, gameView.scoringEngine)
                        }
                        resultsTransitionRunnable = runnable
                        Handler(Looper.getMainLooper()).postDelayed(runnable, 2000L)
                    }
                }
            }
        } else {
            gameView.startGame(chart.overallDifficulty)
        }
    }

    private fun showPauseMenu() {
        if (gameView.isGamePaused()) return
        gameView.pauseGameplay()
        pauseOverlay.visibility = View.VISIBLE
    }

    private fun hidePauseMenuAndResume() {
        pauseOverlay.visibility = View.GONE
        gameView.resumeGameplay()
    }

    private fun finishGameplayAndShowResults(
        chart: Mania4KChart,
        scoringEngine: ManiaScoringEngine
    ) {
        FailAudioPlayer.release()
        summaryController.release()
        audioController.releaseMusic()

        if (!gameView.isFailed) {
            ResultAudioPlayer.playResultClearSound(this)
        }

        val savedReplayPath = if (!isReplayMode) {
            replayController?.saveRecordedReplay()
        } else {
            intent.getStringExtra("REPLAY_FILE_PATH")
        }

        val summary = ManiaResultsSummary.fromEngine(
            chart = chart,
            scoringEngine = scoringEngine,
            scoreV2 = gameView.currentScoreV2,
            activeMods = gameView.activeMods,
            replayFilePath = savedReplayPath,
            isReplayMode = isReplayMode
        )
        val intent = Intent(this, ManiaResultsActivity::class.java).apply {
            putExtra(ManiaResultsSummary.EXTRA_RESULTS, summary)
        }
        startActivity(intent)
        finish()
    }

    override fun onPause() {
        super.onPause()
        FailAudioPlayer.release()
        if (!gameView.isGamePaused()) {
            showPauseMenu()
        }
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        applySettings()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            hideSystemBars()
        }
    }

    override fun onDestroy() {
        cancelResultsTransition()
        FailAudioPlayer.release()
        summaryController.release()
        audioController.releaseAll()
        super.onDestroy()
    }
}
