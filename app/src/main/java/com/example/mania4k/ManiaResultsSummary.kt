package com.example.mania4k

import com.example.mania4k.data.mod.ManiaMod
import com.example.mania4k.data.score.ManiaScoreHistoryEntity
import java.io.Serializable

data class ManiaResultsSummary(
    val chartId: String = "",
    val osuFilePath: String = "",
    val title: String = "",
    val artist: String = "",
    val version: String = "",
    val backgroundPath: String? = null,
    val scoreV2: Long = 0L,
    val accuracyPercent: Double = 0.0,
    val maxCombo: Int = 0,
    val countMax: Int = 0,
    val count300: Int = 0,
    val count200: Int = 0,
    val count100: Int = 0,
    val count50: Int = 0,
    val countMiss: Int = 0,
    val isFailed: Boolean = false,
    val hitErrorOffsetsMs: List<Float> = emptyList(),
    val replayFilePath: String? = null,
    val isReplayMode: Boolean = false,
    val activeMods: List<ManiaMod> = emptyList()
) : Serializable {
    val rankLabel: String
        get() {
            if (isFailed) return "F"
            return when {
                accuracyPercent >= 100.0 -> "SS"
                accuracyPercent >= 95.0 -> "S"
                accuracyPercent >= 90.0 -> "A"
                accuracyPercent >= 80.0 -> "B"
                accuracyPercent >= 70.0 -> "C"
                else -> "D"
            }
        }

    companion object {
        const val EXTRA_RESULTS = "extra_mania_results"

        fun fromEngine(
            chart: Mania4KChart,
            scoringEngine: ManiaScoringEngine,
            scoreV2: Long = 0L,
            failed: Boolean = false,
            activeMods: Set<ManiaMod> = emptySet(),
            replayFilePath: String? = null,
            isReplayMode: Boolean = false
        ): ManiaResultsSummary {
            return ManiaResultsSummary(
                chartId = chart.id,
                osuFilePath = chart.osuFilePath,
                title = chart.title,
                artist = chart.artist,
                version = chart.version,
                backgroundPath = chart.backgroundFile?.absolutePath,
                scoreV2 = scoreV2,
                accuracyPercent = scoringEngine.getAccuracyPercent(),
                maxCombo = scoringEngine.maxCombo,
                countMax = scoringEngine.getCount(ManiaJudgment.MAX),
                count300 = scoringEngine.getCount(ManiaJudgment.PERFECT_300),
                count200 = scoringEngine.getCount(ManiaJudgment.GREAT_200),
                count100 = scoringEngine.getCount(ManiaJudgment.GOOD_100),
                count50 = scoringEngine.getCount(ManiaJudgment.MEH_50),
                countMiss = scoringEngine.getCount(ManiaJudgment.MISS),
                isFailed = failed,
                hitErrorOffsetsMs = scoringEngine.hitErrorOffsetsMs.toList(),
                replayFilePath = replayFilePath,
                isReplayMode = isReplayMode,
                activeMods = activeMods.toList()
            )
        }

        fun fromHistoryEntry(
            entry: ManiaScoreHistoryEntity,
            title: String,
            artist: String,
            version: String,
            osuFilePath: String,
            backgroundPath: String?
        ): ManiaResultsSummary {
            val offsets = entry.hitErrorOffsetsCsv
                .split(",")
                .mapNotNull { token -> token.trim().toFloatOrNull() }

            return ManiaResultsSummary(
                chartId = entry.chartId,
                osuFilePath = osuFilePath,
                title = title,
                artist = artist,
                version = version,
                backgroundPath = backgroundPath,
                scoreV2 = entry.scoreV2,
                accuracyPercent = entry.accuracyPercent,
                maxCombo = entry.maxCombo,
                countMax = entry.countMax,
                count300 = entry.count300,
                count200 = entry.count200,
                count100 = entry.count100,
                count50 = entry.count50,
                countMiss = entry.countMiss,
                isFailed = false,
                hitErrorOffsetsMs = offsets,
                replayFilePath = entry.replayFilePath,
                isReplayMode = false
            )
        }
    }
}