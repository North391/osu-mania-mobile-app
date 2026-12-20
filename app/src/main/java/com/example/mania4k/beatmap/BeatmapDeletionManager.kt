package com.example.mania4k.beatmap

import android.content.Context
import com.example.mania4k.BeatmapLibraryScanner
import com.example.mania4k.Mania4KChart
import com.example.mania4k.data.score.ManiaScoreDatabase
import com.example.mania4k.data.score.ManiaScoreRepository
import java.io.File

object BeatmapDeletionManager {

    private fun beatmapsRoot(context: Context): File {
        return File(context.filesDir, "beatmaps").canonicalFile
    }

    private fun isInsideBeatmapsRoot(context: Context, target: File): Boolean {
        val root = beatmapsRoot(context)
        val canonicalTarget = target.canonicalFile
        return canonicalTarget.path.startsWith(root.path + File.separator) && canonicalTarget != root
    }

    /**
     * Deletes only this single difficulty (.osu file) and its saved high score.
     * Shared audio/background files remain intact for sibling difficulties in the same folder.
     */
    suspend fun deleteDifficulty(context: Context, chart: Mania4KChart): Boolean {
        val scoreRepo = ManiaScoreRepository(context)
        val beatmapDao = runCatching { ManiaScoreDatabase.getInstance(context).beatmapDao() }.getOrNull()
        val osuFile = File(chart.osuFilePath)

        if (osuFile.exists() && isInsideBeatmapsRoot(context, osuFile)) {
            val deleted = osuFile.delete()
            if (!deleted) return false
        }

        beatmapDao?.deleteByPath(chart.osuFilePath)
        scoreRepo.deleteScoreForChart(chart.id)
        BeatmapLibraryScanner.invalidateCache()
        return true
    }

    /**
     * Deletes the entire beatmap set folder (all difficulties + audio + background)
     * and removes saved high scores for all charts in that set.
     */
    suspend fun deleteEntireSongSet(
        context: Context,
        beatmapSetFolder: File,
        chartsInSet: List<Mania4KChart>
    ): Boolean {
        if (!isInsideBeatmapsRoot(context, beatmapSetFolder)) return false

        val scoreRepo = ManiaScoreRepository(context)
        val beatmapDao = runCatching { ManiaScoreDatabase.getInstance(context).beatmapDao() }.getOrNull()
        val chartIds = chartsInSet.map { it.id }
        val filePaths = chartsInSet.map { it.osuFilePath }

        if (beatmapSetFolder.exists()) {
            val removed = beatmapSetFolder.deleteRecursively()
            if (!removed) return false
        }

        beatmapDao?.deleteByPaths(filePaths)
        scoreRepo.deleteScoresForCharts(chartIds)
        BeatmapLibraryScanner.invalidateCache()
        return true
    }
}
