package com.example.mania4k.ui

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import com.example.mania4k.Mania4KChart
import com.example.mania4k.ManiaMusicSummary
import com.example.mania4k.ManiaTimingTimeline
import com.example.mania4k.R
import com.example.mania4k.data.settings.ManiaGameSettings
import com.example.mania4k.ui.widget.ShearedPillView
import java.io.File
import java.util.Locale

class PreSongSummaryController(
    val overlayRoot: View,
    private val onStartGameplay: () -> Unit,
    private val onVolumeChanged: ((Int) -> Unit)? = null
) {
    private val ivBackdrop: ImageView = overlayRoot.findViewById(R.id.ivSummaryBackdrop)
    private val ivCover: ImageView = overlayRoot.findViewById(R.id.ivSummaryCover)
    private val cardSummary: View = overlayRoot.findViewById(R.id.cardPreSongSummary)
    private val pillDifficulty: ShearedPillView = overlayRoot.findViewById(R.id.pillSummaryDifficulty)

    private val tvTitle: TextView = overlayRoot.findViewById(R.id.tvSummaryTitle)
    private val tvArtist: TextView = overlayRoot.findViewById(R.id.tvSummaryArtist)
    private val tvMapper: TextView = overlayRoot.findViewById(R.id.tvSummaryMapper)
    private val tvDifficulty: TextView = overlayRoot.findViewById(R.id.tvSummaryDifficulty)
    private val tvBpm: TextView = overlayRoot.findViewById(R.id.tvSummaryBpm)
    private val tvLength: TextView = overlayRoot.findViewById(R.id.tvSummaryLength)
    private val tvNotes: TextView = overlayRoot.findViewById(R.id.tvSummaryNotes)
    private val tvOd: TextView = overlayRoot.findViewById(R.id.tvSummaryOd)
    private val tvStatus: TextView = overlayRoot.findViewById(R.id.tvSummaryStatus)
    private val pbCountdown: ProgressBar = overlayRoot.findViewById(R.id.pbSummaryCountdown)

    private val tvTapToStart: TextView? = overlayRoot.findViewById(R.id.tvSummaryTapToStart)

    private var countdownAnimator: ValueAnimator? = null
    private var loadedBitmap: Bitmap? = null
    private var hasStarted: Boolean = false

    init {
        pillDifficulty.fillColor = Color.parseColor("#FF18243C")
        pillDifficulty.strokeColor = Color.parseColor("#2CE6FF")
        pillDifficulty.strokeWidthPx = 2f

        // Only tapping "Tap here to start now" skips the summary!
        tvTapToStart?.setOnClickListener {
            triggerStart()
        }
    }

    fun show(chart: Mania4KChart, durationMs: Long = 3000L) {
        hasStarted = false
        overlayRoot.visibility = View.VISIBLE
        overlayRoot.alpha = 1f

        val rawTimingPoints = ManiaTimingTimeline.parseRawTimingPointsFromOsuFile(chart.osuFile)
        val primaryBpm = ManiaMusicSummary.extractPrimaryBpm(rawTimingPoints)
        val summary = ManiaMusicSummary.fromChart(chart, primaryBpm)

        val diffColor = OsuDifficultyColor.getColor(chart.starRating)
        val textColor = OsuDifficultyColor.getTextColor(chart.starRating)
        val formattedSr = String.format(Locale.US, "%.2f★", chart.starRating)

        pillDifficulty.fillColor = diffColor
        pillDifficulty.strokeColor = diffColor

        tvTitle.text = chart.title
        tvArtist.text = chart.artist
        tvMapper.text = "(Mapped by ${chart.creator})"
        tvDifficulty.text = "[4K] ${chart.version}  $formattedSr"
        tvDifficulty.setTextColor(textColor)
        tvBpm.text = summary.formattedBpm
        tvLength.text = summary.formattedLength
        tvNotes.text = "${summary.totalNotes}"
        tvOd.text = "${summary.overallDifficulty}"
        tvStatus.text = "Ready..."

        val context = overlayRoot.context

        clearBitmap()
        val bgFile = chart.backgroundFile
        if (bgFile != null && bgFile.exists()) {
            val bmp = BitmapFactory.decodeFile(bgFile.absolutePath)
            loadedBitmap = bmp
            ivBackdrop.setImageBitmap(bmp)
        } else {
            ivBackdrop.setImageDrawable(null)
        }

        var lastCountStage = -1
        countdownAnimator?.cancel()
        countdownAnimator = ValueAnimator.ofInt(0, 1000).apply {
            duration = durationMs
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                val value = anim.animatedValue as Int
                pbCountdown.progress = value
                val remainingMs = (durationMs * (1000 - value) / 1000).coerceAtLeast(0L)
                val secondsLeft = ((remainingMs + 999L) / 1000L).toInt().coerceIn(1, 3)

                if (value >= 920) {
                    tvStatus.text = "GO!"
                } else {
                    tvStatus.text = "Starting in ${secondsLeft}s..."
                }

                if (remainingMs in 2001L..3000L && lastCountStage != 3) {
                    lastCountStage = 3
                    animateCoverCountdownGraphic(R.drawable.count3)
                } else if (remainingMs in 1001L..2000L && lastCountStage != 2) {
                    lastCountStage = 2
                    animateCoverCountdownGraphic(R.drawable.count2)
                } else if (remainingMs in 1L..1000L && lastCountStage != 1) {
                    lastCountStage = 1
                    animateCoverCountdownGraphic(R.drawable.count1)
                }

                if (value >= 1000) {
                    triggerStart()
                }
            }
            start()
        }
    }

    private fun animateCoverCountdownGraphic(resId: Int) {
        ivCover.animate().cancel()
        ivCover.setImageResource(resId)
        ivCover.alpha = 0.4f
        ivCover.scaleX = 1.20f
        ivCover.scaleY = 1.20f
        ivCover.animate()
            .alpha(1.0f)
            .scaleX(1.0f)
            .scaleY(1.0f)
            .setDuration(320L)
            .setInterpolator(OvershootInterpolator(1.1f))
            .start()
    }

    fun triggerStart() {
        if (hasStarted) return
        hasStarted = true
        countdownAnimator?.cancel()
        ivCover.animate().cancel()

        overlayRoot.animate()
            .alpha(0f)
            .setDuration(220L)
            .withEndAction {
                overlayRoot.visibility = View.GONE
                onStartGameplay()
            }
            .start()
    }

    private fun clearBitmap() {
        ivBackdrop.setImageDrawable(null)
        ivCover.setImageDrawable(null)
        loadedBitmap?.recycle()
        loadedBitmap = null
    }

    fun release() {
        countdownAnimator?.cancel()
        countdownAnimator = null
        ivCover.animate().cancel()
        overlayRoot.animate().cancel()
        clearBitmap()
    }
}
