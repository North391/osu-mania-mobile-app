package com.example.mania4k.beatmap

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import com.example.mania4k.BeatmapLibraryScanner
import com.example.mania4k.Mania4KChart
import com.example.mania4k.OszMania4KImporter
import com.example.mania4k.data.beatmap.ManiaBeatmapEntity
import com.example.mania4k.data.score.ManiaScoreDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.UUID
import java.util.zip.ZipInputStream

object OszAutoImporter {

    private const val TAG = "OszAutoImporter"
    private const val PREFS_NAME = "mania_4k_osz_imports"

    data class DiscoveredOsz(
        val name: String,
        val file: File?,
        val size: Long,
        val lastModified: Long,
        val uri: Uri? = null,
        val openStream: () -> InputStream?
    ) {
        val fingerprint: String
            get() = "${name}_${size}_${lastModified}"
    }

    fun clearProcessedFingerprints(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().remove("processed_fingerprints").apply()
    }

    /**
     * Scans for .osz files across Downloads & app external storage, checks fingerprints,
     * extracts valid 4K beatmaps safely, caches them into Room, and reports progress.
     */
    suspend fun autoScanAndImport(
        context: Context,
        onProgress: (current: Int, total: Int, name: String) -> Unit,
        onNewSetImported: (chartCount: Int) -> Unit
    ): Int = withContext(Dispatchers.IO) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val processedFingerprints = (prefs.getStringSet("processed_fingerprints", emptySet()) ?: emptySet()).toMutableSet()

        val existingCharts = BeatmapLibraryScanner.scanSaved4KCharts(context)
        val existingChartKeys = existingCharts.map { chart ->
            "${chart.title.trim().lowercase()}_${chart.artist.trim().lowercase()}_${chart.creator.trim().lowercase()}_${chart.version.trim().lowercase()}"
        }.toSet()

        val discovered = discoverOszFiles(context)
        val newOszList = discovered.filter { !processedFingerprints.contains(it.fingerprint) }

        if (newOszList.isEmpty()) {
            return@withContext 0
        }

        var importedSetCount = 0
        val total = newOszList.size

        newOszList.forEachIndexed { index, osz ->
            withContext(Dispatchers.Main) {
                onProgress(index + 1, total, osz.name)
            }

            val targetFolder = File(context.filesDir, "beatmaps/${UUID.randomUUID()}")
            var is4KValid = false

            try {
                targetFolder.mkdirs()
                val stream = osz.openStream()
                if (stream != null) {
                    stream.use { rawStream ->
                        extractZipSafely(rawStream, targetFolder)
                    }

                    val osuFiles = targetFolder.walkTopDown()
                        .filter { it.isFile && it.extension.equals("osu", ignoreCase = true) }
                        .toList()

                    val beatmapDao = runCatching { ManiaScoreDatabase.getInstance(context).beatmapDao() }.getOrNull()
                    val validCharts = mutableListOf<Mania4KChart>()

                    for (osuFile in osuFiles) {
                        OszMania4KImporter.parse4KOsuFile(osuFile, targetFolder)?.let { chart ->
                            validCharts.add(chart)
                        }
                    }

                    val isDuplicateSet = validCharts.isNotEmpty() && validCharts.all { newChart ->
                        val key = "${newChart.title.trim().lowercase()}_${newChart.artist.trim().lowercase()}_${newChart.creator.trim().lowercase()}_${newChart.version.trim().lowercase()}"
                        existingChartKeys.contains(key)
                    }

                    if (isDuplicateSet) {
                        Log.d(TAG, "Skipping duplicate beatmap set: ${validCharts.firstOrNull()?.title}")
                        targetFolder.deleteRecursively()
                        is4KValid = false
                    } else if (validCharts.isNotEmpty()) {
                        for (chart in validCharts) {
                            beatmapDao?.insertBeatmap(
                                ManiaBeatmapEntity(
                                    osuFilePath = chart.osuFile.absolutePath,
                                    chartId = chart.id,
                                    title = chart.title,
                                    artist = chart.artist,
                                    creator = chart.creator,
                                    version = chart.version,
                                    overallDifficulty = chart.overallDifficulty,
                                    hpDrainRate = chart.hpDrainRate,
                                    starRating = chart.starRating,
                                    noteCount = chart.notes.size,
                                    lastModifiedMs = chart.osuFile.lastModified()
                                )
                            )
                        }
                        is4KValid = true
                        importedSetCount++
                        BeatmapLibraryScanner.invalidateCache()
                        withContext(Dispatchers.Main) {
                            onNewSetImported(validCharts.size)
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error importing .osz ${osz.name}", e)
            } finally {
                // If it has no valid 4K charts or is a duplicate, delete extracted folder to save space
                if (!is4KValid && targetFolder.exists()) {
                    targetFolder.deleteRecursively()
                }

                // Delete the original source .osz file from Downloads/storage after auto-importing
                deleteSourceOsz(context, osz)

                // Always mark fingerprint as processed so it isn't re-extracted later
                processedFingerprints.add(osz.fingerprint)
                prefs.edit().putStringSet("processed_fingerprints", HashSet(processedFingerprints)).apply()
            }
        }

        importedSetCount
    }

    private fun deleteSourceOsz(context: Context, osz: DiscoveredOsz) {
        try {
            if (osz.file != null && osz.file.exists()) {
                val deleted = osz.file.delete()
                Log.d(TAG, "Deleted source .osz file after auto-import: ${osz.name} (deleted=$deleted)")
            }
            if (osz.uri != null) {
                try {
                    val rows = context.contentResolver.delete(osz.uri, null, null)
                    Log.d(TAG, "Deleted MediaStore .osz entry after auto-import: ${osz.name} (rows=$rows)")
                } catch (_: Exception) {}
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to delete source .osz file ${osz.name}", e)
        }
    }

    private fun discoverOszFiles(context: Context): List<DiscoveredOsz> {
        val list = mutableListOf<DiscoveredOsz>()
        val seenFingerprints = mutableSetOf<String>()

        fun addFileIfOsz(file: File?) {
            if (file != null && file.exists() && file.isFile) {
                val n = file.name.lowercase()
                if (n.endsWith(".osz") || n.endsWith(".osz.zip")) {
                    val fp = "${file.name}_${file.length()}_${file.lastModified()}"
                    if (seenFingerprints.add(fp)) {
                        list.add(
                            DiscoveredOsz(
                                name = file.name,
                                file = file,
                                size = file.length(),
                                lastModified = file.lastModified(),
                                openStream = { file.inputStream() }
                            )
                        )
                    }
                }
            }
        }

        fun scanDir(dir: File?) {
            if (dir == null || !dir.exists() || !dir.isDirectory) return
            dir.listFiles()?.forEach { file ->
                if (file.isFile) {
                    addFileIfOsz(file)
                } else if (file.isDirectory) {
                    file.listFiles()?.forEach { subFile ->
                        if (subFile.isFile) addFileIfOsz(subFile)
                    }
                }
            }
        }

        // 1. Direct directory scan of Environment.DIRECTORY_DOWNLOADS & common public folders
        try {
            scanDir(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS))
            scanDir(File(Environment.getExternalStorageDirectory(), "Download"))
            scanDir(File(Environment.getExternalStorageDirectory(), "Downloads"))
            scanDir(File(Environment.getExternalStorageDirectory(), "osu!/Songs"))
            scanDir(File(Environment.getExternalStorageDirectory(), "osu/Songs"))
            scanDir(File(Environment.getExternalStorageDirectory(), "Osu/Songs"))
        } catch (_: Exception) {}

        // 2. App-specific external storage dirs ("Songs", Downloads, root)
        try {
            scanDir(context.getExternalFilesDir("Songs"))
            scanDir(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS))
            scanDir(context.getExternalFilesDir(null))
        } catch (_: Exception) {}

        // 3. MediaStore Downloads query on Android 10+ (API 29+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val projection = arrayOf(
                    MediaStore.MediaColumns._ID,
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.SIZE,
                    MediaStore.MediaColumns.DATE_MODIFIED
                )
                val selection = "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ? OR ${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?"
                val selectionArgs = arrayOf("%.osz", "%.osz.zip")

                context.contentResolver.query(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    projection,
                    selection,
                    selectionArgs,
                    null
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                    val nameCol = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                    val sizeCol = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                    val dateCol = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)

                    if (idCol != -1 && nameCol != -1 && sizeCol != -1 && dateCol != -1) {
                        while (cursor.moveToNext()) {
                            val id = cursor.getLong(idCol)
                            val name = cursor.getString(nameCol) ?: "unknown.osz"
                            val size = cursor.getLong(sizeCol)
                            val dateModified = cursor.getLong(dateCol) * 1000L
                            val uri = ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id)

                            val fp = "${name}_${size}_${dateModified}"
                            if (seenFingerprints.add(fp)) {
                                list.add(
                                    DiscoveredOsz(
                                        name = name,
                                        file = null,
                                        size = size,
                                        lastModified = dateModified,
                                        uri = uri,
                                        openStream = { context.contentResolver.openInputStream(uri) }
                                    )
                                )
                            }
                        }
                    }
                }
            } catch (_: Exception) {}
        }

        // 4. MediaStore Files query across external storage
        try {
            val projection = arrayOf(
                MediaStore.Files.FileColumns._ID,
                MediaStore.Files.FileColumns.DISPLAY_NAME,
                MediaStore.Files.FileColumns.SIZE,
                MediaStore.Files.FileColumns.DATE_MODIFIED
            )
            val selection = "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ? OR ${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ?"
            val selectionArgs = arrayOf("%.osz", "%.osz.zip")

            context.contentResolver.query(
                MediaStore.Files.getContentUri("external"),
                projection,
                selection,
                selectionArgs,
                null
            )?.use { cursor ->
                val idCol = cursor.getColumnIndex(MediaStore.Files.FileColumns._ID)
                val nameCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val sizeCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.SIZE)
                val dateCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATE_MODIFIED)

                if (idCol != -1 && nameCol != -1 && sizeCol != -1 && dateCol != -1) {
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idCol)
                        val name = cursor.getString(nameCol) ?: "unknown.osz"
                        val size = cursor.getLong(sizeCol)
                        val dateModified = cursor.getLong(dateCol) * 1000L
                        val uri = ContentUris.withAppendedId(MediaStore.Files.getContentUri("external"), id)

                        val fp = "${name}_${size}_${dateModified}"
                        if (seenFingerprints.add(fp)) {
                            list.add(
                                DiscoveredOsz(
                                    name = name,
                                    file = null,
                                    size = size,
                                    lastModified = dateModified,
                                    uri = uri,
                                    openStream = { context.contentResolver.openInputStream(uri) }
                                )
                            )
                        }
                    }
                }
            }
        } catch (_: Exception) {}

        return list
    }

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
}
