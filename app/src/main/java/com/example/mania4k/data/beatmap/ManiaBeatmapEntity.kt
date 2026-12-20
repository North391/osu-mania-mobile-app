package com.example.mania4k.data.beatmap

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query

@Entity(tableName = "mania_4k_beatmap_cache")
data class ManiaBeatmapEntity(
    @PrimaryKey
    val osuFilePath: String,
    val chartId: String,
    val title: String,
    val artist: String,
    val creator: String,
    val version: String,
    val overallDifficulty: Float,
    val hpDrainRate: Float,
    val starRating: Float,
    val noteCount: Int,
    val lastModifiedMs: Long
)

@Dao
interface ManiaBeatmapDao {

    @Query("SELECT * FROM mania_4k_beatmap_cache WHERE osuFilePath = :filePath")
    fun getBeatmapByPath(filePath: String): ManiaBeatmapEntity?

    @Query("SELECT * FROM mania_4k_beatmap_cache")
    fun getAllBeatmaps(): List<ManiaBeatmapEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertBeatmap(entity: ManiaBeatmapEntity)

    @Query("DELETE FROM mania_4k_beatmap_cache WHERE osuFilePath = :filePath")
    fun deleteByPath(filePath: String)

    @Query("DELETE FROM mania_4k_beatmap_cache WHERE osuFilePath IN (:filePaths)")
    fun deleteByPaths(filePaths: List<String>)
}
