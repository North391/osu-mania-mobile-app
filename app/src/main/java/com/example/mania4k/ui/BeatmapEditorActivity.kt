package com.example.mania4k.ui

import android.animation.ValueAnimator
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.media.AudioAttributes
import android.media.SoundPool
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.EditText
import android.widget.ImageView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.annotation.OptIn
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.example.mania4k.BeatmapLibraryScanner
import com.example.mania4k.MainActivity
import com.example.mania4k.Mania4KChart
import com.example.mania4k.ManiaMusicSummary
import com.example.mania4k.ManiaNote
import com.example.mania4k.ManiaTimingTimeline
import com.example.mania4k.OszMania4KImporter
import com.example.mania4k.R
import com.example.mania4k.editor.BeatSnapDivisor
import com.example.mania4k.editor.EditorTimelineView
import com.example.mania4k.editor.EditorToolMode
import com.example.mania4k.editor.OsuFileSerializer
import com.example.mania4k.editor.PcmWaveformExtractor
import com.example.mania4k.ui.widget.ShearedPillView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.ArrayDeque
import java.util.Locale

@OptIn(UnstableApi::class)
class BeatmapEditorActivity : AppCompatActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private var exoPlayer: ExoPlayer? = null

    private var chart: Mania4KChart? = null
    private var osuFile: File? = null

    private lateinit var timelineView: EditorTimelineView
    private lateinit var tvSongTitle: TextView
    private lateinit var tvSubTitle: TextView
    private lateinit var tvSpeedText: TextView
    private lateinit var tvSnapText: TextView
    private lateinit var tvTimeReadout: TextView
    private lateinit var sbScrubber: SeekBar
    private lateinit var btnPlayPause: ImageView

    private lateinit var btnToolSelect: ShearedPillView
    private lateinit var btnToolTapNote: ShearedPillView
    private lateinit var btnToolHoldNote: ShearedPillView
    private lateinit var btnToolErase: ShearedPillView

    private lateinit var tvToolSelect: TextView
    private lateinit var tvToolTapNote: TextView
    private lateinit var tvToolHoldNote: TextView
    private lateinit var tvToolErase: TextView

    private val undoStack = ArrayDeque<List<ManiaNote>>()
    private val redoStack = ArrayDeque<List<ManiaNote>>()
    private var isModified = false

    private val speedList = listOf(1.0f, 0.75f, 0.5f)
    private var currentSpeedIndex = 0

    private val snapDivisors = BeatSnapDivisor.values()
    private var currentSnapIndex = 3 // Default 1/4

    private var isUserScrubbing = false

    private val playbackRunnable = object : Runnable {
        override fun run() {
            updatePlaybackProgressUi()
            handler.postDelayed(this, 30L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        hideSystemBars()
        setContentView(R.layout.activity_beatmap_editor)

        val osuPath = intent.getStringExtra("EXTRA_OSU_FILE_PATH")
        if (osuPath.isNullOrBlank()) {
            Toast.makeText(this, "No beatmap file provided!", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        val file = File(osuPath)
        if (!file.exists()) {
            Toast.makeText(this, "Beatmap file not found!", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        osuFile = file

        val parsedChart = OszMania4KImporter.parse4KOsuFile(
            file,
            file.parentFile ?: file.dirParent(),
            allowEmptyNotes = true
        )
        if (parsedChart == null) {
            Toast.makeText(this, "Failed to parse 4K beatmap file!", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        chart = parsedChart

        initViews()
        setupExoPlayer(parsedChart)
        setupTimelineView(parsedChart)
        setupToolButtons()
        setupSnapAndScrubber()
        setupHeaderActions()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                checkSaveBeforeExit()
            }
        })
    }

    private fun File.dirParent(): File = parentFile ?: File(".")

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

    private fun initViews() {
        timelineView = findViewById(R.id.editorTimelineView)
        tvSongTitle = findViewById(R.id.tvEditorSongTitle)
        tvSubTitle = findViewById(R.id.tvEditorSubTitle)
        tvSpeedText = findViewById(R.id.tvEditorSpeedText)
        tvSnapText = findViewById(R.id.tvSnapDivisorText)
        tvTimeReadout = findViewById(R.id.tvEditorTimeReadout)
        sbScrubber = findViewById(R.id.sbTimelineScrubber)
        btnPlayPause = findViewById(R.id.btnEditorPlayPause)

        btnToolSelect = findViewById(R.id.btnToolSelect)
        btnToolTapNote = findViewById(R.id.btnToolTapNote)
        btnToolHoldNote = findViewById(R.id.btnToolHoldNote)
        btnToolErase = findViewById(R.id.btnToolErase)

        tvToolSelect = findViewById(R.id.tvToolSelect)
        tvToolTapNote = findViewById(R.id.tvToolTapNote)
        tvToolHoldNote = findViewById(R.id.tvToolHoldNote)
        tvToolErase = findViewById(R.id.tvToolErase)
    }

    private fun setupExoPlayer(c: Mania4KChart) {
        try {
            val audioFile = c.audioFile
            if (audioFile != null && audioFile.exists()) {
                val player = ExoPlayer.Builder(this).build().apply {
                    setMediaItem(MediaItem.fromUri(Uri.fromFile(audioFile)))
                    prepare()
                }
                exoPlayer = player
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun setupTimelineView(c: Mania4KChart) {
        val rawPoints = ManiaTimingTimeline.parseRawTimingPointsFromOsuFile(c.osuFile)
        val primaryBpm = ManiaMusicSummary.extractPrimaryBpm(rawPoints)
        val firstPoint = rawPoints.minByOrNull { it.timeMs }

        timelineView.bpm = if (primaryBpm > 0) primaryBpm else 120.0
        timelineView.offsetMs = firstPoint?.timeMs?.toLong() ?: 0L
        timelineView.notes = c.notes.toMutableList()
        timelineView.totalDurationMs = c.lengthMs.coerceAtLeast(180000L)

        tvSongTitle.text = "${c.title} [${c.version}]"
        tvSubTitle.text = String.format(Locale.US, "%.1f BPM • 4K Mania", timelineView.bpm)

        pushSnapshot(c.notes)

        timelineView.onNotesChanged = {
            isModified = true
            pushSnapshot(timelineView.notes)
        }

        timelineView.onSeekRequested = { targetMs ->
            exoPlayer?.seekTo(targetMs)
            timelineView.currentTimeMs = targetMs
        }
    }

    private fun setupToolButtons() {
        val cyan = Color.parseColor("#2CE6FF")
        val slate = Color.parseColor("#94A3B8")

        val updateToolUI = { mode: EditorToolMode ->
            timelineView.toolMode = mode
            tvToolSelect.setTextColor(if (mode == EditorToolMode.SELECT) cyan else slate)
            tvToolTapNote.setTextColor(if (mode == EditorToolMode.TAP_NOTE) cyan else slate)
            tvToolHoldNote.setTextColor(if (mode == EditorToolMode.HOLD_NOTE) cyan else slate)
            tvToolErase.setTextColor(if (mode == EditorToolMode.ERASE) cyan else slate)
        }

        btnToolSelect.setOnClickListener { updateToolUI(EditorToolMode.SELECT) }
        btnToolTapNote.setOnClickListener { updateToolUI(EditorToolMode.TAP_NOTE) }
        btnToolHoldNote.setOnClickListener { updateToolUI(EditorToolMode.HOLD_NOTE) }
        btnToolErase.setOnClickListener { updateToolUI(EditorToolMode.ERASE) }

        findViewById<View>(R.id.btnEditorTiming).setOnClickListener {
            showTimingDialog()
        }
    }

    private fun setupSnapAndScrubber() {
        tvSnapText.text = snapDivisors[currentSnapIndex].label
        timelineView.currentSnapDivisor = snapDivisors[currentSnapIndex]

        findViewById<View>(R.id.btnSnapPrev).setOnClickListener {
            currentSnapIndex = (currentSnapIndex - 1 + snapDivisors.size) % snapDivisors.size
            tvSnapText.text = snapDivisors[currentSnapIndex].label
            timelineView.currentSnapDivisor = snapDivisors[currentSnapIndex]
        }

        findViewById<View>(R.id.btnSnapNext).setOnClickListener {
            currentSnapIndex = (currentSnapIndex + 1) % snapDivisors.size
            tvSnapText.text = snapDivisors[currentSnapIndex].label
            timelineView.currentSnapDivisor = snapDivisors[currentSnapIndex]
        }

        sbScrubber.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    val player = exoPlayer
                    val dur = player?.duration?.takeIf { it > 0L } ?: timelineView.totalDurationMs
                    val targetMs = ((progress / 1000.0) * dur).toLong()
                    timelineView.currentTimeMs = targetMs
                    player?.seekTo(targetMs)
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {
                isUserScrubbing = true
            }

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                isUserScrubbing = false
            }
        })

        btnPlayPause.setOnClickListener {
            val player = exoPlayer ?: return@setOnClickListener
            if (player.isPlaying) {
                player.pause()
                timelineView.isPlaying = false
                btnPlayPause.setImageResource(R.drawable.ic_play_arrow)
            } else {
                player.play()
                timelineView.isPlaying = true
                btnPlayPause.setImageResource(R.drawable.ic_pause)
            }
        }

        findViewById<View>(R.id.btnEditorStop).setOnClickListener {
            exoPlayer?.pause()
            exoPlayer?.seekTo(0L)
            timelineView.currentTimeMs = 0L
            timelineView.isPlaying = false
            btnPlayPause.setImageResource(R.drawable.ic_play_arrow)
        }

        findViewById<View>(R.id.btnEditorZoomIn).setOnClickListener {
            timelineView.zoomLevelScale = (timelineView.zoomLevelScale + 0.25f).coerceAtMost(2.5f)
            timelineView.invalidate()
        }

        findViewById<View>(R.id.btnEditorZoomOut).setOnClickListener {
            timelineView.zoomLevelScale = (timelineView.zoomLevelScale - 0.25f).coerceAtLeast(0.5f)
            timelineView.invalidate()
        }
    }

    private fun setupHeaderActions() {
        findViewById<View>(R.id.btnEditorBack).setOnClickListener { checkSaveBeforeExit() }

        findViewById<View>(R.id.btnEditorUndo).setOnClickListener { performUndo() }
        findViewById<View>(R.id.btnEditorRedo).setOnClickListener { performRedo() }

        findViewById<View>(R.id.btnEditorPlaybackSpeed).setOnClickListener {
            currentSpeedIndex = (currentSpeedIndex + 1) % speedList.size
            val speed = speedList[currentSpeedIndex]
            exoPlayer?.setPlaybackSpeed(speed)
            tvSpeedText.text = "${speed}x"
        }

        findViewById<View>(R.id.btnEditorTest).setOnClickListener {
            lifecycleScope.launch {
                exoPlayer?.pause()
                timelineView.isPlaying = false
                btnPlayPause.setImageResource(R.drawable.ic_play_arrow)
                saveChartToDisk(forPlaytest = true)
                launchGameplayTest()
            }
        }

        findViewById<View>(R.id.btnEditorSave).setOnClickListener {
            lifecycleScope.launch {
                val ok = saveChartToDisk(forPlaytest = false)
                if (ok) {
                    Toast.makeText(this@BeatmapEditorActivity, "Beatmap saved successfully!", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this@BeatmapEditorActivity, "Failed to save beatmap!", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun pushSnapshot(noteList: List<ManiaNote>) {
        undoStack.push(noteList.map { it.copy() })
        redoStack.clear()
    }

    private fun performUndo() {
        if (undoStack.size > 1) {
            val current = undoStack.pop()
            redoStack.push(current)
            val previous = undoStack.peek()
            if (previous != null) {
                timelineView.notes = previous.map { it.copy() }.toMutableList()
                timelineView.invalidate()
                isModified = true
            }
        }
    }

    private fun performRedo() {
        if (redoStack.isNotEmpty()) {
            val nextState = redoStack.pop()
            undoStack.push(nextState)
            timelineView.notes = nextState.map { it.copy() }.toMutableList()
            timelineView.invalidate()
            isModified = true
        }
    }

    private fun updatePlaybackProgressUi() {
        val player = exoPlayer
        if (player != null && player.isPlaying) {
            val pos = player.currentPosition.coerceAtLeast(0L)
            timelineView.currentTimeMs = pos

            if (!isUserScrubbing) {
                val dur = player.duration.takeIf { it > 0L } ?: timelineView.totalDurationMs
                val pct = if (dur > 0L) ((pos.toDouble() / dur.toDouble()) * 1000.0).toInt().coerceIn(0, 1000) else 0
                sbScrubber.progress = pct
                tvTimeReadout.text = "${formatTimeWithMs(pos)} / ${formatTimeWithMs(dur)}"
            }
        }
    }

    private fun formatTimeWithMs(ms: Long): String {
        val totalSec = (ms / 1000L).toInt()
        val min = totalSec / 60
        val sec = totalSec % 60
        val remMs = (ms % 1000L).toInt()
        return String.format(Locale.US, "%02d:%02d.%03d", min, sec, remMs)
    }

    private suspend fun saveChartToDisk(forPlaytest: Boolean = false): Boolean {
        val file = osuFile ?: return false
        val c = chart ?: return false
        val notesSnapshot = timelineView.notes.map { it.copy() }
        val bpm = timelineView.bpm
        val offsetMs = timelineView.offsetMs

        return withContext(Dispatchers.IO) {
            val success = OsuFileSerializer.serializeOsuFile(
                osuFile = file,
                audioFilename = c.audioFile?.name ?: "audio.mp3",
                bgFilename = c.backgroundFile?.name,
                title = c.title,
                artist = c.artist,
                creator = c.creator,
                version = c.version,
                bpm = bpm,
                offsetMs = offsetMs,
                overallDifficulty = c.overallDifficulty,
                hpDrainRate = c.hpDrainRate,
                notes = notesSnapshot
            )

            if (success && !forPlaytest) {
                isModified = false
                runCatching {
                    BeatmapLibraryScanner.scanSaved4KCharts(this@BeatmapEditorActivity, forceRefresh = true)
                }
            }
            success
        }
    }

    private fun launchGameplayTest() {
        val file = osuFile ?: return
        val c = chart
        val playheadMs = timelineView.currentTimeMs
        val intent = Intent(this, MainActivity::class.java).apply {
            putExtra("EXTRA_IS_PLAYTEST", true)
            putExtra("EXTRA_OSU_PATH", file.absolutePath)
            c?.audioFile?.let { putExtra("EXTRA_AUDIO_PATH", it.absolutePath) }
            c?.backgroundFile?.let { putExtra("EXTRA_BG_PATH", it.absolutePath) }
            putExtra("EXTRA_START_TIME_MS", playheadMs)
        }
        startActivity(intent)
    }

    private fun showTimingDialog() {
        val dialogView = layoutInflater.inflate(R.layout.dialog_editor_timing, null)
        val etBpm = dialogView.findViewById<EditText>(R.id.etTimingBpm)
        val etOffset = dialogView.findViewById<EditText>(R.id.etTimingOffset)
        val btnTapBpm = dialogView.findViewById<View>(R.id.btnTapBpm)
        val tvBpmReadout = dialogView.findViewById<TextView>(R.id.tvTapBpmReadout)

        etBpm.setText(String.format(Locale.US, "%.1f", timelineView.bpm))
        etOffset.setText("${timelineView.offsetMs}")

        val tapTimes = mutableListOf<Long>()
        btnTapBpm.setOnClickListener {
            val now = SystemClock.elapsedRealtime()
            tapTimes.add(now)
            if (tapTimes.size > 8) tapTimes.removeAt(0)

            if (tapTimes.size >= 2) {
                val intervals = mutableListOf<Long>()
                for (i in 1 until tapTimes.size) {
                    intervals.add(tapTimes[i] - tapTimes[i - 1])
                }
                val avgIntervalMs = intervals.average()
                if (avgIntervalMs > 0) {
                    val calculatedBpm = 60000.0 / avgIntervalMs
                    tvBpmReadout.text = String.format(Locale.US, "Calculated: %.1f BPM", calculatedBpm)
                    etBpm.setText(String.format(Locale.US, "%.1f", calculatedBpm))
                }
            }
        }

        AlertDialog.Builder(this)
            .setTitle("Timing & BPM Editor")
            .setView(dialogView)
            .setPositiveButton("Apply", DialogInterface.OnClickListener { _, _ ->
                val newBpm = etBpm.text.toString().toDoubleOrNull() ?: timelineView.bpm
                val newOffset = etOffset.text.toString().toLongOrNull() ?: timelineView.offsetMs

                timelineView.bpm = newBpm
                timelineView.offsetMs = newOffset
                tvSubTitle.text = String.format(Locale.US, "%.1f BPM • 4K Mania", newBpm)
                timelineView.invalidate()
                isModified = true
            })
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun checkSaveBeforeExit() {
        if (!isModified) {
            finish()
            return
        }

        AlertDialog.Builder(this)
            .setTitle("Unsaved Changes")
            .setMessage("Do you want to save your changes before exiting?")
            .setPositiveButton("Save") { _, _ ->
                lifecycleScope.launch {
                    saveChartToDisk()
                    finish()
                }
            }
            .setNegativeButton("Don't Save") { _, _ ->
                finish()
            }
            .setNeutralButton("Cancel", null)
            .show()
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        handler.removeCallbacks(playbackRunnable)
        handler.post(playbackRunnable)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(playbackRunnable)
        exoPlayer?.pause()
    }

    override fun onDestroy() {
        handler.removeCallbacks(playbackRunnable)
        try {
            exoPlayer?.stop()
            exoPlayer?.release()
        } catch (_: Exception) {}
        super.onDestroy()
    }
}