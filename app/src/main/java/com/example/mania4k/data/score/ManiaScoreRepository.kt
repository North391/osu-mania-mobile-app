package com.example.mania4k.data.score

import android.content.Context
import com.example.mania4k.ManiaResultsSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

class ManiaScoreRepository(context: Context) {
    private val dao = ManiaScoreDatabase.getInstance(context).scoreHistoryDao()

    suspend fun recordRun(
        chartId: String,
        scoreV2: Long,
        summary: ManiaResultsSummary,
        playedAtEpochMs: Long = System.currentTimeMillis()
    ) {
        withContext(Dispatchers.IO) {
            val existing = dao.getScoresForChart(chartId)
            val isDuplicate = existing.any {
                it.scoreV2 == scoreV2 &&
                    it.accuracyPercent == summary.accuracyPercent &&
                    it.maxCombo == summary.maxCombo
            }
            if (!isDuplicate) {
                val offsetsCsv = summary.hitErrorOffsetsMs.joinToString(",") { offset ->
                    String.format(Locale.US, "%.1f", offset)
                }
                dao.insertScore(
                    ManiaScoreHistoryEntity(
                        chartId = chartId,
                        scoreV2 = scoreV2,
                        accuracyPercent = summary.accuracyPercent,
                        maxCombo = summary.maxCombo,
                        countMax = summary.countMax,
                        count300 = summary.count300,
                        count200 = summary.count200,
                        count100 = summary.count100,
                        count50 = summary.count50,
                        countMiss = summary.countMiss,
                        hitErrorOffsetsCsv = offsetsCsv,
                        replayFilePath = summary.replayFilePath,
                        rank = summary.rankLabel,
                        playedAtEpochMs = playedAtEpochMs
                    )
                )
            }
        }
    }

    suspend fun getScoreListForChart(chartId: String): List<ManiaScoreHistoryEntity> = withContext(Dispatchers.IO) {
        dao.getScoresForChart(chartId)
            .distinctBy { Triple(it.scoreV2, it.accuracyPercent, it.maxCombo) }
    }

    suspend fun getAllScores(): List<ManiaScoreHistoryEntity> = withContext(Dispatchers.IO) {
        dao.getAllScores()
    }

    suspend fun deleteScoreForChart(chartId: String) {
        withContext(Dispatchers.IO) {
            dao.deleteByChartId(chartId)
        }
    }

    suspend fun deleteScoresForCharts(chartIds: List<String>) {
        if (chartIds.isNotEmpty()) {
            withContext(Dispatchers.IO) {
                dao.deleteByChartIds(chartIds)
            }
        }
    }
}