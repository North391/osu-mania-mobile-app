package com.example.mania4k.data.stats

import java.util.Locale
import kotlin.math.floor
import kotlin.math.pow

data class LevelProgress(
    val level: Int,
    val levelStartScore: Long,
    val nextLevelScore: Long,
    val currentLevelXp: Long,
    val requiredXpForNextLevel: Long,
    val progressRatio: Float,
    val progressPercentage: Float
) {
    val formattedCurrentXp: String
        get() = String.format(Locale.US, "%,d", currentLevelXp)

    val formattedRequiredXp: String
        get() = String.format(Locale.US, "%,d", requiredXpForNextLevel)

    val formattedPercentage: String
        get() = String.format(Locale.US, "%.1f%%", progressPercentage)
}

object PlayerLevelCalculator {

    fun requiredScoreForLevel(level: Int): Long {
        if (level <= 1) return 0L
        val l = level.toDouble()
        val score = floor(250000.0 * (l - 1.0).pow(1.85))
        return score.toLong().coerceAtLeast(0L)
    }

    fun calculateLevel(totalScore: Long): LevelProgress {
        val score = totalScore.coerceAtLeast(0L)

        // Find the highest integer level where requiredScoreForLevel(level) <= score
        var level = 1
        while (requiredScoreForLevel(level + 1) <= score && level < 999) {
            level++
        }

        val levelStartScore = requiredScoreForLevel(level)
        val nextLevelScore = requiredScoreForLevel(level + 1)

        val currentLevelXp = (score - levelStartScore).coerceAtLeast(0L)
        val requiredXpForNextLevel = (nextLevelScore - levelStartScore).coerceAtLeast(1L)

        val ratio = (currentLevelXp.toDouble() / requiredXpForNextLevel.toDouble()).toFloat().coerceIn(0f, 1f)
        val percentage = ratio * 100f

        return LevelProgress(
            level = level,
            levelStartScore = levelStartScore,
            nextLevelScore = nextLevelScore,
            currentLevelXp = currentLevelXp,
            requiredXpForNextLevel = requiredXpForNextLevel,
            progressRatio = ratio,
            progressPercentage = percentage
        )
    }
}
