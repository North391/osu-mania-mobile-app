package com.example.mania4k.beatmap

import com.example.mania4k.Mania4KChart
import java.io.File

data class BeatmapSetGroup(
    val setFolderPath: String,
    val title: String,
    val artist: String,
    val creator: String,
    val backgroundFile: File?,
    val audioFile: File?,
    val charts: List<Mania4KChart>,
    val lastModifiedMs: Long = 0L,
    val representativeLengthMs: Long = 0L
) {
    companion object {
        fun groupCharts(allCharts: List<Mania4KChart>): List<BeatmapSetGroup> {
            return allCharts
                .groupBy { File(it.osuFilePath).parentFile?.absolutePath ?: it.id }
                .map { (folderPath, groupCharts) ->
                    val sorted = groupCharts.sortedBy { it.starRating }
                    val first = sorted.first()
                    val folderLastMod = File(folderPath).lastModified()
                    val maxMod = groupCharts.maxOfOrNull { it.lastModifiedMs }?.takeIf { it > 0L } ?: folderLastMod
                    val repLength = first.lengthMs

                    BeatmapSetGroup(
                        setFolderPath = folderPath,
                        title = first.title,
                        artist = first.artist,
                        creator = first.creator,
                        backgroundFile = first.backgroundFile,
                        audioFile = first.audioFile,
                        charts = sorted,
                        lastModifiedMs = maxMod,
                        representativeLengthMs = repLength
                    )
                }
                .sortedBy { it.title.lowercase() }
        }
    }
}
