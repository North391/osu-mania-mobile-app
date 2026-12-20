package com.example.mania4k.data.score

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface ManiaHighScoreDao {

    @Query("SELECT * FROM mania_4k_high_scores WHERE chartId = :chartId")
    fun getScoreForChart(chartId: String): ManiaHighScoreEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertScore(score: ManiaHighScoreEntity): Long

    @Query("DELETE FROM mania_4k_high_scores WHERE chartId = :chartId")
    fun deleteByChartId(chartId: String): Int

    @Query("DELETE FROM mania_4k_high_scores WHERE chartId IN (:chartIds)")
    fun deleteByChartIds(chartIds: List<String>): Int
}
