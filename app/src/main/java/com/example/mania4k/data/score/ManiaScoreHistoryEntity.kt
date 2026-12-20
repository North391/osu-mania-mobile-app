package com.example.mania4k.data.score

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import android.content.Context
import com.example.mania4k.data.beatmap.ManiaBeatmapDao
import com.example.mania4k.data.beatmap.ManiaBeatmapEntity

@Entity(tableName = "mania_4k_score_history")
data class ManiaScoreHistoryEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val chartId: String,
    val scoreV2: Long,
    val accuracyPercent: Double,
    val maxCombo: Int = 0,
    val countMax: Int = 0,
    val count300: Int = 0,
    val count200: Int = 0,
    val count100: Int = 0,
    val count50: Int = 0,
    val countMiss: Int = 0,
    val hitErrorOffsetsCsv: String = "",
    val replayFilePath: String? = null,
    val rank: String = "SS",
    val playedAtEpochMs: Long = System.currentTimeMillis()
)

@Dao
interface ManiaScoreHistoryDao {

    @Query("SELECT * FROM mania_4k_score_history WHERE chartId = :chartId ORDER BY scoreV2 DESC, accuracyPercent DESC LIMIT 20")
    fun getScoresForChart(chartId: String): List<ManiaScoreHistoryEntity>

    @Query("SELECT * FROM mania_4k_score_history ORDER BY playedAtEpochMs DESC")
    fun getAllScores(): List<ManiaScoreHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertScore(entry: ManiaScoreHistoryEntity): Long

    @Query("DELETE FROM mania_4k_score_history WHERE chartId = :chartId")
    fun deleteByChartId(chartId: String): Int

    @Query("DELETE FROM mania_4k_score_history WHERE chartId IN (:chartIds)")
    fun deleteByChartIds(chartIds: List<String>): Int
}

@Database(
    entities = [ManiaScoreHistoryEntity::class, ManiaBeatmapEntity::class],
    version = 4,
    exportSchema = false
)
abstract class ManiaScoreDatabase : RoomDatabase() {
    abstract fun scoreHistoryDao(): ManiaScoreHistoryDao
    abstract fun beatmapDao(): ManiaBeatmapDao

    companion object {
        @Volatile
        private var INSTANCE: ManiaScoreDatabase? = null

        fun getInstance(context: Context): ManiaScoreDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    ManiaScoreDatabase::class.java,
                    "mania_4k_scores_v2.db"
                )
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}