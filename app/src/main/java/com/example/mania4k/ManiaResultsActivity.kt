package com.example.mania4k

import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.example.mania4k.data.mod.ManiaMod
import com.example.mania4k.data.score.ManiaScoreRepository
import com.example.mania4k.ui.widget.HitErrorProgressView
import com.example.mania4k.ui.widget.ShearedPillView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

class ManiaResultsActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_CHART_ID = "extra_chart_id"
        const val EXTRA_OSU_FILE_PATH = "extra_osu_file_path"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_ARTIST = "extra_artist"
        const val EXTRA_VERSION = "extra_version"
        const val EXTRA_BG_PATH = "extra_bg_path"
        const val EXTRA_SCORE_V2 = "extra_score_v2"
        const val EXTRA_ACCURACY = "extra_accuracy"
        const val EXTRA_MAX_COMBO = "extra_max_combo"
        const val EXTRA_COUNT_MAX = "extra_count_max"
        const val EXTRA_COUNT_300 = "extra_count_300"
        const val EXTRA_COUNT_200 = "extra_count_200"
        const val EXTRA_COUNT_100 = "extra_count_100"
        const val EXTRA_COUNT_50 = "extra_count_50"
        const val EXTRA_COUNT_MISS = "extra_count_miss"
        const val EXTRA_IS_FAILED = "extra_is_failed"
        const val EXTRA_HIT_OFFSETS = "extra_hit_offsets"
        const val EXTRA_REPLAY_FILE_PATH = "extra_replay_file_path"

        fun launch(context: AppCompatActivity, summary: ManiaResultsSummary) {
            val intent = Intent(context, ManiaResultsActivity::class.java).apply {
                putExtra(EXTRA_CHART_ID, summary.chartId)
                putExtra(EXTRA_OSU_FILE_PATH, summary.osuFilePath)
                putExtra(EXTRA_TITLE, summary.title)
                putExtra(EXTRA_ARTIST, summary.artist)
                putExtra(EXTRA_VERSION, summary.version)
                putExtra(EXTRA_BG_PATH, summary.backgroundPath)
                putExtra(EXTRA_SCORE_V2, summary.scoreV2)
                putExtra(EXTRA_ACCURACY, summary.accuracyPercent)
                putExtra(EXTRA_MAX_COMBO, summary.maxCombo)
                putExtra(EXTRA_COUNT_MAX, summary.countMax)
                putExtra(EXTRA_COUNT_300, summary.count300)
                putExtra(EXTRA_COUNT_200, summary.count200)
                putExtra(EXTRA_COUNT_100, summary.count100)
                putExtra(EXTRA_COUNT_50, summary.count50)
                putExtra(EXTRA_COUNT_MISS, summary.countMiss)
                putExtra(EXTRA_IS_FAILED, summary.isFailed)
                putExtra(EXTRA_HIT_OFFSETS, summary.hitErrorOffsetsMs.toFloatArray())
                putExtra(EXTRA_REPLAY_FILE_PATH, summary.replayFilePath)
            }
            context.startActivity(intent)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        hideSystemBars()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_mania_results)

        val summary = readSummaryFromIntent() ?: run {
            finish()
            return
        }

        findViewById<TextView>(R.id.tvResultsSongTitle).text = summary.title
        findViewById<TextView>(R.id.tvResultsDiffArtist).text =
            "[4K] ${summary.version}   •   ${summary.artist}"

        val tvRank = findViewById<TextView>(R.id.tvRankBadge)
        tvRank.text = summary.rankLabel
        tvRank.setTextColor(
            when (summary.rankLabel) {
                "SS", "S" -> Color.parseColor("#FACC15")
                "A" -> Color.parseColor("#4ADE80")
                "B" -> Color.parseColor("#38BDF8")
                "C" -> Color.parseColor("#C084FC")
                else -> Color.parseColor("#F43F5E")
            }
        )

        findViewById<TextView>(R.id.tvFinalScore).text =
            String.format(Locale.US, "%,d", summary.scoreV2)
        findViewById<TextView>(R.id.tvFinalAccuracy).text =
            String.format(Locale.US, "%.2f%%", summary.accuracyPercent)
        findViewById<TextView>(R.id.tvMaxCombo).text =
            String.format(Locale.US, "%,dx", summary.maxCombo)

        findViewById<TextView>(R.id.tvCountMax).text = String.format(Locale.US, "%,d", summary.countMax)
        findViewById<TextView>(R.id.tvCount300).text = String.format(Locale.US, "%,d", summary.count300)
        findViewById<TextView>(R.id.tvCount200).text = String.format(Locale.US, "%,d", summary.count200)
        findViewById<TextView>(R.id.tvCount100).text = String.format(Locale.US, "%,d", summary.count100)
        findViewById<TextView>(R.id.tvCount50).text = String.format(Locale.US, "%,d", summary.count50)
        findViewById<TextView>(R.id.tvCountMiss).text = String.format(Locale.US, "%,d", summary.countMiss)

        findViewById<HitErrorProgressView>(R.id.hitErrorProgressView)
            .setSamples(summary.hitErrorOffsetsMs)

        val bgFile = summary.backgroundPath?.let { File(it) }
        if (bgFile != null && bgFile.exists()) {
            findViewById<ImageView>(R.id.ivResultsBackdrop)
                .setImageBitmap(BitmapFactory.decodeFile(bgFile.absolutePath))
        }

        val tvModsBadges = findViewById<TextView>(R.id.tvResultsModsBadges)
        val isAuto = summary.activeMods.contains(ManiaMod.AUTO)
        if (isAuto) {
            tvModsBadges.text = "AUTOPLAY (UNRANKED)"
            tvModsBadges.setTextColor(Color.parseColor("#F43F5E"))
        } else if (summary.activeMods.isNotEmpty()) {
            val modNames = summary.activeMods.joinToString(" ") { it.code }
            val mult = ManiaMod.calculateMultiplier(summary.activeMods.toSet())
            tvModsBadges.text = String.format(Locale.US, "+ %s (%.2fx)", modNames, mult)
            tvModsBadges.setTextColor(Color.parseColor("#2CE6FF"))
        } else {
            tvModsBadges.text = "MODS: NONE"
            tvModsBadges.setTextColor(Color.parseColor("#64748B"))
        }

        // Play result clear sound effect once upon map completion if HP > 0 (!isFailed)
        if (!summary.isFailed) {
            ResultAudioPlayer.playResultClearSound(this)
        }

        // Persist cleared scores into Room Score List ONLY for live runs (NOT for replay watches and NOT for Auto)
        if (savedInstanceState == null && !summary.isReplayMode && !summary.isFailed && !isAuto && summary.chartId.isNotBlank()) {
            lifecycleScope.launch(Dispatchers.IO) {
                ManiaScoreRepository(this@ManiaResultsActivity)
                    .recordRun(summary.chartId, summary.scoreV2, summary)
            }
        }

        val btnReplay = findViewById<ShearedPillView>(R.id.btnReplayChart)
        val tvReplayLabel = findViewById<TextView>(R.id.tvReplayLabel)
        val hasReplayFile = !summary.replayFilePath.isNullOrBlank() && File(summary.replayFilePath).exists()

        btnReplay.alpha = if (hasReplayFile) 1f else 0.45f
        tvReplayLabel.text = if (hasReplayFile) "REPLAY" else "NO REPLAY"

        btnReplay.setOnClickListener {
            if (!hasReplayFile) {
                Toast.makeText(
                    this,
                    "No replay data saved for this score.",
                    Toast.LENGTH_SHORT
                ).show()
                return@setOnClickListener
            }

            ResultAudioPlayer.release()
            RhythmAudioController.stopGlobalMusic()
            val replayIntent = Intent(this, MainActivity::class.java).apply {
                putExtra("EXTRA_OSU_PATH", summary.osuFilePath)
                putExtra("REPLAY_FILE_PATH", summary.replayFilePath)
                putExtra("IS_REPLAY_MODE", true)
            }
            startActivity(replayIntent)
            finish()
        }

        findViewById<ShearedPillView>(R.id.btnRetryChart).apply {
            enablePlayAccentBorder(true)
            setOnClickListener {
                ResultAudioPlayer.release()
                val retryIntent = Intent(this@ManiaResultsActivity, MainActivity::class.java).apply {
                    putExtra("EXTRA_OSU_PATH", summary.osuFilePath)
                }
                startActivity(retryIntent)
                finish()
            }
        }

        findViewById<ShearedPillView>(R.id.btnSelectSong).setOnClickListener {
            ResultAudioPlayer.release()
            val selectIntent = Intent(this, SongSelectActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            startActivity(selectIntent)
            finish()
        }
    }

    private fun readSummaryFromIntent(): ManiaResultsSummary? {
        val i = intent
        val legacySummary = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            @Suppress("DEPRECATION")
            i.getSerializableExtra(ManiaResultsSummary.EXTRA_RESULTS) as? ManiaResultsSummary
        } else {
            @Suppress("DEPRECATION")
            i.getSerializableExtra(ManiaResultsSummary.EXTRA_RESULTS) as? ManiaResultsSummary
        }

        if (legacySummary != null) {
            return legacySummary
        }

        val chartId = i.getStringExtra(EXTRA_CHART_ID) ?: return null
        val offsets = i.getFloatArrayExtra(EXTRA_HIT_OFFSETS)?.toList() ?: emptyList()

        return ManiaResultsSummary(
            chartId = chartId,
            osuFilePath = i.getStringExtra(EXTRA_OSU_FILE_PATH).orEmpty(),
            title = i.getStringExtra(EXTRA_TITLE).orEmpty(),
            artist = i.getStringExtra(EXTRA_ARTIST).orEmpty(),
            version = i.getStringExtra(EXTRA_VERSION).orEmpty(),
            backgroundPath = i.getStringExtra(EXTRA_BG_PATH),
            scoreV2 = i.getLongExtra(EXTRA_SCORE_V2, 0L),
            accuracyPercent = i.getDoubleExtra(EXTRA_ACCURACY, 0.0),
            maxCombo = i.getIntExtra(EXTRA_MAX_COMBO, 0),
            countMax = i.getIntExtra(EXTRA_COUNT_MAX, 0),
            count300 = i.getIntExtra(EXTRA_COUNT_300, 0),
            count200 = i.getIntExtra(EXTRA_COUNT_200, 0),
            count100 = i.getIntExtra(EXTRA_COUNT_100, 0),
            count50 = i.getIntExtra(EXTRA_COUNT_50, 0),
            countMiss = i.getIntExtra(EXTRA_COUNT_MISS, 0),
            isFailed = i.getBooleanExtra(EXTRA_IS_FAILED, false),
            hitErrorOffsetsMs = offsets,
            replayFilePath = i.getStringExtra(EXTRA_REPLAY_FILE_PATH)
        )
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

    override fun onResume() {
        super.onResume()
        hideSystemBars()
    }

    override fun onPause() {
        super.onPause()
        ResultAudioPlayer.release()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            hideSystemBars()
        }
    }

    override fun onDestroy() {
        ResultAudioPlayer.release()
        super.onDestroy()
    }
}