package com.example.mania4k

import android.content.Context
import android.net.Uri
import com.example.mania4k.beatmap.OsuManiaDifficultyCalculator
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.util.UUID
import java.util.zip.ZipInputStream
import kotlin.math.floor

fun calculateManiaStarRating(notes: List<ManiaNote>, overallDifficulty: Float): Float {
    if (notes.isEmpty()) return 1.0f
    val minTime = notes.minOf { it.startTimeMs }
    val maxTime = notes.maxOf { it.endTimeMs ?: it.startTimeMs }
    val durationSec = maxOf(1f, (maxTime - minTime) / 1000f)
    val avgNps = notes.size / durationSec

    val bucketCounts = mutableMapOf<Long, Int>()
    for (note in notes) {
        val bucket = note.startTimeMs / 1000L
        bucketCounts[bucket] = (bucketCounts[bucket] ?: 0) + 1
    }
    val peakNps = (bucketCounts.values.maxOrNull() ?: avgNps.toInt()).toFloat()

    val rawSr = (avgNps * 0.28f + peakNps * 0.22f) * (0.80f + 0.04f * overallDifficulty.coerceIn(0f, 10f))
    return rawSr.coerceIn(0.10f, 10.00f)
}

data class Mania4KChart(
    val id: String,
    val folder: File,
    val osuFile: File,
    val audioFile: File?,
    val backgroundFile: File?,
    val title: String,
    val artist: String,
    val creator: String,
    val version: String,
    val overallDifficulty: Float,
    val hpDrainRate: Float = 5.0f,
    val notes: List<ManiaNote>,
    val starRating: Float = calculateManiaStarRating(notes, overallDifficulty),
    val lengthMs: Long = 0L,
    val lastModifiedMs: Long = 0L
) {
    val osuFilePath: String get() = osuFile.absolutePath
    val beatmapSetDir: File get() = folder
}

object OszMania4KImporter {

    private const val OSU_PLAYFIELD_WIDTH = 512f
    private const val LANE_COUNT = 4
    private const val HOLD_NOTE_BIT = 128

    /**
     * Extracts an .osz archive from a content Uri into app-private storage
     * and returns all valid 4-key osu!mania charts (Mode == 3, CircleSize == 4).
     */
    fun importOszFromUri(context: Context, oszUri: Uri): List<Mania4KChart> {
        val targetFolder = File(context.filesDir, "beatmaps/${UUID.randomUUID()}")
        if (!targetFolder.exists() && !targetFolder.mkdirs()) {
            return emptyList()
        }

        val inputStream = context.contentResolver.openInputStream(oszUri) ?: return emptyList()
        inputStream.use { rawStream ->
            extractZipSafely(rawStream, targetFolder)
        }

        val osuFiles = targetFolder.walkTopDown()
            .filter { it.isFile && it.extension.equals("osu", ignoreCase = true) }
            .toList()

        val existingCharts = BeatmapLibraryScanner.scanSaved4KCharts(context)
        val existingChartKeys = existingCharts.map { chart ->
            "${chart.title.trim().lowercase()}_${chart.artist.trim().lowercase()}_${chart.creator.trim().lowercase()}_${chart.version.trim().lowercase()}"
        }.toSet()

        val valid4KCharts = mutableListOf<Mania4KChart>()
        for (osuFile in osuFiles) {
            parse4KOsuFile(osuFile, targetFolder)?.let { chart ->
                valid4KCharts.add(chart)
            }
        }

        val isDuplicate = valid4KCharts.isNotEmpty() && valid4KCharts.all { newChart ->
            val key = "${newChart.title.trim().lowercase()}_${newChart.artist.trim().lowercase()}_${newChart.creator.trim().lowercase()}_${newChart.version.trim().lowercase()}"
            existingChartKeys.contains(key)
        }

        // Clean up extracted folder if no 4K mania charts were found inside or if it's a duplicate set
        if (isDuplicate || valid4KCharts.isEmpty()) {
            targetFolder.deleteRecursively()
            return emptyList()
        }

        return valid4KCharts
    }

    /**
     * Extracts a zip/osz stream while guarding against Zip Slip directory traversal.
     */
    private fun extractZipSafely(inputStream: InputStream, destDir: File) {
        val canonicalDestPath = destDir.canonicalPath + File.separator
        val buffer = ByteArray(8 * 1024)

        ZipInputStream(inputStream).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                val outFile = File(destDir, entry.name)
                val canonicalOutPath = outFile.canonicalPath
                if (!canonicalOutPath.startsWith(canonicalDestPath)) {
                    throw SecurityException("Blocked Zip Slip entry: ${entry.name}")
                }

                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { fos ->
                        var bytesRead = zip.read(buffer)
                        while (bytesRead != -1) {
                            fos.write(buffer, 0, bytesRead)
                            bytesRead = zip.read(buffer)
                        }
                    }
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
    }

    /**
     * Parses a .osu file and returns a Mania4KChart ONLY if Mode == 3 and CircleSize == 4.
     */
    fun parse4KOsuFile(
        osuFile: File,
        beatmapFolder: File = osuFile.parentFile ?: File("."),
        overrideStarRating: Float? = null,
        allowEmptyNotes: Boolean = false
    ): Mania4KChart? = runCatching {
        var section = ""
        var mode = -1
        var circleSize = -1f
        var overallDifficulty = 5f
        var hpDrainRate = 5f
        var explicitStarRating: Float? = null
        var audioFilename: String? = null
        var backgroundFilename: String? = null
        var title = beatmapFolder.name
        var artist = "Unknown Artist"
        var creator = "Unknown"
        var version = "4K"

        val notes = mutableListOf<ManiaNote>()
        var nextNoteId = 1

        BufferedReader(InputStreamReader(osuFile.inputStream(), Charsets.UTF_8)).use { reader ->
            while (true) {
                val rawLine = reader.readLine() ?: break
                val line = rawLine.trim()
                if (line.isEmpty() || line.startsWith("//")) continue

                if (line.startsWith("[") && line.endsWith("]")) {
                    section = line.substring(1, line.length - 1)
                    continue
                }

                when (section) {
                    "General" -> {
                        val (key, value) = splitKeyValue(line) ?: continue
                        when (key) {
                            "AudioFilename" -> audioFilename = value
                            "Mode" -> mode = value.split("//")[0].trim().toIntOrNull() ?: -1
                        }
                    }

                    "Events" -> {
                        if (backgroundFilename == null && line.startsWith("0,0,")) {
                            val parts = line.split(",")
                            if (parts.size >= 3) {
                                backgroundFilename = parts[2].trim().removeSurrounding("\"")
                            }
                        }
                    }

                    "Metadata" -> {
                        val (key, value) = splitKeyValue(line) ?: continue
                        when (key) {
                            "Title" -> if (value.isNotEmpty()) title = value
                            "Artist" -> if (value.isNotEmpty()) artist = value
                            "Creator" -> if (value.isNotEmpty()) creator = value
                            "Version" -> if (value.isNotEmpty()) version = value
                            "StarRating", "Stars", "DifficultyRating" -> explicitStarRating = value.toFloatOrNull()
                        }
                    }

                    "Difficulty" -> {
                        val (key, value) = splitKeyValue(line) ?: continue
                        when (key) {
                            "CircleSize" -> circleSize = value.split("//")[0].trim().toFloatOrNull() ?: -1f
                            "OverallDifficulty" -> overallDifficulty = value.split("//")[0].trim().toFloatOrNull() ?: 5f
                            "HPDrainRate" -> hpDrainRate = value.split("//")[0].trim().toFloatOrNull() ?: 5f
                            "StarRating", "Stars", "DifficultyRating" -> explicitStarRating = value.toFloatOrNull()
                        }
                    }

                    "HitObjects" -> {
                        parseHitObjectLine(line, nextNoteId)?.let { note ->
                            notes.add(note)
                            nextNoteId++
                        }
                    }
                }
            }
        }

        val isManiaMode = (mode == 3 || mode == -1 || (mode == 0 && (circleSize.toInt() == LANE_COUNT || (circleSize > 3.9f && circleSize < 4.1f))))
        val is4Keys = (circleSize.toInt() == LANE_COUNT || (circleSize > 3.9f && circleSize < 4.1f) || (mode == 3 && circleSize <= 0f))

        if (!isManiaMode || !is4Keys || (!allowEmptyNotes && notes.isEmpty())) {
            return@runCatching null
        }

        // Sort notes chronologically by startTimeMs
        notes.sortBy { it.startTimeMs }

        val finalStarRating = overrideStarRating
            ?: explicitStarRating?.takeIf { it > 0f }
            ?: OsuManiaDifficultyCalculator.calculateStarRating(notes, overallDifficulty)

        val audioFile = audioFilename?.let { File(beatmapFolder, it) }
            ?.takeIf { it.exists() && it.isFile }

        val bgFile = backgroundFilename?.let { File(beatmapFolder, it) }
            ?.takeIf { it.exists() && it.isFile }

        val firstTime = notes.minOfOrNull { it.startTimeMs } ?: 0L
        val lastTime = notes.maxOfOrNull { it.endTimeMs ?: it.startTimeMs } ?: 0L
        val spanMs = (lastTime - firstTime).coerceAtLeast(0L)

        Mania4KChart(
            id = osuFile.nameWithoutExtension,
            folder = beatmapFolder,
            osuFile = osuFile,
            audioFile = audioFile,
            backgroundFile = bgFile,
            title = title,
            artist = artist,
            creator = creator,
            version = version,
            overallDifficulty = overallDifficulty,
            hpDrainRate = hpDrainRate,
            notes = notes,
            starRating = finalStarRating,
            lengthMs = spanMs,
            lastModifiedMs = osuFile.lastModified()
        )
    }.getOrNull()

    private fun parseHitObjectLine(line: String, noteId: Int): ManiaNote? {
        val parts = line.split(",")
        if (parts.size < 5) return null

        val x = parts[0].toFloatOrNull() ?: return null
        val startTimeMs = parts[2].toLongOrNull() ?: return null
        val type = parts[3].toIntOrNull() ?: return null

        // Map osu! X coordinate (0..512) into 4 equal columns: floor(x * 4 / 512).coerceIn(0, 3)
        val lane = floor(x * 4.0 / OSU_PLAYFIELD_WIDTH.toDouble()).toInt().coerceIn(0, LANE_COUNT - 1)

        val isHold = (type and HOLD_NOTE_BIT) != 0
        var endTimeMs: Long? = null

        if (isHold && parts.size >= 6) {
            // For hold notes, split the 6th parameter on : to extract endTimeMs
            val endPart = parts[5].split(":")[0].trim()
            endTimeMs = endPart.toLongOrNull()
        }

        return ManiaNote(
            id = noteId,
            lane = lane,
            startTimeMs = startTimeMs,
            endTimeMs = endTimeMs
        )
    }

    private fun splitKeyValue(line: String): Pair<String, String>? {
        var cleanLine = line
        val commentIdx = cleanLine.indexOf("//")
        if (commentIdx >= 0) {
            cleanLine = cleanLine.substring(0, commentIdx).trim()
        }
        val colonIndex = cleanLine.indexOf(':')
        if (colonIndex == -1) return null
        val key = cleanLine.substring(0, colonIndex).trim()
        val value = cleanLine.substring(colonIndex + 1).trim()
        return key to value
    }
}
