package com.example.mania4k

import android.content.Context
import com.example.mania4k.data.beatmap.ManiaBeatmapEntity
import com.example.mania4k.data.score.ManiaScoreDatabase
import java.io.File

object BeatmapLibraryScanner {

    @Volatile
    private var inMemoryCache: List<Mania4KChart>? = null

    @Volatile
    var activeTrackChartId: String? = null

    fun getLoadedCharts(): List<Mania4KChart>? = inMemoryCache

    fun setLoadedCharts(charts: List<Mania4KChart>) {
        inMemoryCache = charts
    }

    fun invalidateCache() {
        inMemoryCache = null
    }

    /**
     * Scans filesDir/beatmaps for all saved 4K osu!mania charts (Mode == 3, CircleSize == 4)
     * using Room database caching for instant loading without recalculating strains every frame.
     */
    fun scanSaved4KCharts(context: Context, forceRefresh: Boolean = false): List<Mania4KChart> {
        if (!forceRefresh) {
            inMemoryCache?.let { return it }
        }

        val beatmapsRoot = File(context.filesDir, "beatmaps")
        if (!beatmapsRoot.exists() || !beatmapsRoot.isDirectory) {
            inMemoryCache = emptyList()
            return emptyList()
        }

        val beatmapDao = runCatching { ManiaScoreDatabase.getInstance(context).beatmapDao() }.getOrNull()
        val cachedEntitiesMap = runCatching { beatmapDao?.getAllBeatmaps()?.associateBy { it.osuFilePath } }.getOrNull()
            ?: emptyMap()

        val charts = mutableListOf<Mania4KChart>()

        beatmapsRoot.listFiles()?.forEach { songFolder ->
            if (!songFolder.isDirectory) return@forEach

            songFolder.walkTopDown()
                .filter { it.isFile && it.extension.equals("osu", ignoreCase = true) }
                .forEach { osuFile ->
                    val filePath = osuFile.absolutePath
                    val fileLastModified = osuFile.lastModified()
                    val cachedEntity = cachedEntitiesMap[filePath]

                    if (cachedEntity != null && cachedEntity.lastModifiedMs == fileLastModified) {
                        // FAST PATH: Instant loading from Room cache!
                        val chart = OszMania4KImporter.parse4KOsuFile(
                            osuFile,
                            songFolder,
                            overrideStarRating = cachedEntity.starRating,
                            allowEmptyNotes = true
                        )
                        if (chart != null) {
                            charts.add(chart)
                        }
                    } else {
                        // SLOW PATH: Full parse & calculate strain ONCE, then cache into Room DB!
                        val chart = OszMania4KImporter.parse4KOsuFile(
                            osuFile,
                            songFolder,
                            allowEmptyNotes = true
                        )
                        if (chart != null) {
                            charts.add(chart)
                            beatmapDao?.insertBeatmap(
                                ManiaBeatmapEntity(
                                    osuFilePath = filePath,
                                    chartId = chart.id,
                                    title = chart.title,
                                    artist = chart.artist,
                                    creator = chart.creator,
                                    version = chart.version,
                                    overallDifficulty = chart.overallDifficulty,
                                    hpDrainRate = chart.hpDrainRate,
                                    starRating = chart.starRating,
                                    noteCount = chart.notes.size,
                                    lastModifiedMs = fileLastModified
                                )
                            )
                        }
                    }
                }
        }

        inMemoryCache = charts
        return charts
    }
}
