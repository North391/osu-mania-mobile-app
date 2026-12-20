package com.example.mania4k.data.stats

import android.content.Context
import android.content.SharedPreferences
import com.example.mania4k.data.score.ManiaScoreRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

data class ManiaUserStats(
    val username: String = "Player1",
    val level: Int = 1,
    val avatarPath: String? = null,
    val totalScore: Long = 0L,
    val totalWeightedAccSum: Double = 0.0,
    val totalPlaysWithAcc: Long = 0L,
    val playCount: Int = 0,
    val countS: Int = 0,
    val countA: Int = 0,
    val countB: Int = 0
) {
    val overallAccuracyPct: Double
        get() = if (totalPlaysWithAcc > 0L) {
            (totalWeightedAccSum / totalPlaysWithAcc.toDouble()).coerceIn(0.0, 100.0)
        } else {
            0.0
        }

    val formattedTotalScore: String
        get() = String.format(Locale.US, "%,d", totalScore)

    val formattedAccuracy: String
        get() = String.format(Locale.US, "%.2f%%", overallAccuracyPct)
}

class ManiaUserStatsRepository(private val context: Context) {

    companion object {
        private const val PREFS_NAME = "mania_4k_user_stats_prefs"
        private const val KEY_USERNAME = "key_username"
        private const val KEY_AVATAR_PATH = "key_avatar_path"
        private const val KEY_PLAY_COUNT = "key_play_count"
    }

    private val prefs: SharedPreferences by lazy {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    suspend fun loadStats(): ManiaUserStats = withContext(Dispatchers.IO) {
        val username = prefs.getString(KEY_USERNAME, "Player1") ?: "Player1"
        val avatarPath = prefs.getString(KEY_AVATAR_PATH, null)?.takeIf { File(it).exists() }
        val playCount = prefs.getInt(KEY_PLAY_COUNT, 0)

        val scoreRepo = ManiaScoreRepository(context)
        val allHistory = scoreRepo.getAllScores()

        var totalScoreSum = 0L
        var totalAccSum = 0.0
        var accCount = 0L
        var sCount = 0
        var aCount = 0
        var bCount = 0

        for (entry in allHistory) {
            totalScoreSum += entry.scoreV2
            if (entry.accuracyPercent > 0.0) {
                totalAccSum += entry.accuracyPercent
                accCount++
            }
            val g = entry.rank.uppercase(Locale.US)
            when {
                g == "SS" || g == "S" -> sCount++
                g == "A" -> aCount++
                g == "B" -> bCount++
            }
        }

        ManiaUserStats(
            username = username,
            level = 1,
            avatarPath = avatarPath,
            totalScore = totalScoreSum,
            totalWeightedAccSum = totalAccSum,
            totalPlaysWithAcc = accCount,
            playCount = maxOf(playCount, allHistory.size),
            countS = sCount,
            countA = aCount,
            countB = bCount
        )
    }

    fun saveUsername(username: String) {
        prefs.edit().putString(KEY_USERNAME, username.ifBlank { "Player1" }).apply()
    }

    fun saveAvatarPath(path: String?) {
        prefs.edit().putString(KEY_AVATAR_PATH, path).apply()
    }

    fun incrementPlayCount(): Int {
        val current = prefs.getInt(KEY_PLAY_COUNT, 0)
        val next = current + 1
        prefs.edit().putInt(KEY_PLAY_COUNT, next).apply()
        return next
    }
}
