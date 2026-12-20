package com.example.mania4k

import java.util.Locale

data class ManiaMusicSummary(
    val title: String,
    val artist: String,
    val version: String,
    val creator: String,
    val bpm: Double,
    val overallDifficulty: Float,
    val totalNotes: Int,
    val holdNoteCount: Int,
    val lengthMs: Long
) {
    val formattedBpm: String
        get() = if (bpm > 0.0) String.format(Locale.US, "%.1f BPM", bpm) else "Unknown BPM"

    val formattedLength: String
        get() {
            val totalSec = (lengthMs.coerceAtLeast(0L) / 1000L).toInt()
            val mins = totalSec / 60
            val secs = totalSec % 60
            return String.format(Locale.US, "%d:%02d", mins, secs)
        }

    companion object {
        fun extractPrimaryBpm(timingPoints: List<TimingPoint>): Double {
            val basePoint = timingPoints.firstOrNull { it.uninherited && it.beatLength > 0.0 }
                ?: return 0.0
            return 60_000.0 / basePoint.beatLength
        }

        fun fromChart(chart: Mania4KChart, primaryBpm: Double): ManiaMusicSummary {
            val holdCount = chart.notes.count { it.isHoldNote }
            val firstTime = chart.notes.minOfOrNull { it.startTimeMs } ?: 0L
            val lastTime = chart.notes.maxOfOrNull { it.endTimeMs ?: it.startTimeMs } ?: 0L
            val spanMs = (lastTime - firstTime).coerceAtLeast(0L)

            return ManiaMusicSummary(
                title = chart.title,
                artist = chart.artist,
                version = chart.version,
                creator = chart.creator,
                bpm = primaryBpm,
                overallDifficulty = chart.overallDifficulty,
                totalNotes = chart.notes.size,
                holdNoteCount = holdCount,
                lengthMs = spanMs
            )
        }
    }
}
