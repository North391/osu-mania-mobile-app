package com.example.mania4k.data.score

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "mania_4k_high_scores")
data class ManiaHighScoreEntity(
    @PrimaryKey val chartId: String,
    val score: Long,
    val accuracy: Double,
    val rank: String,
    val maxCombo: Int
)
