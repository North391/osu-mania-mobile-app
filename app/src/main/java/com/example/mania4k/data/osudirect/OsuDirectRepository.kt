package com.example.mania4k.data.osudirect

import android.content.Context
import com.example.mania4k.BeatmapLibraryScanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

data class OsuDirectBeatmapSet(
    val id: Long,
    val title: String,
    val artist: String,
    val creator: String,
    val status: String,          // "RANKED", "APPROVED", "QUALIFIED", "LOVED", "PENDING"
    val plays: Long,             // play_count
    val favourites: Long,        // favourite_count
    val lengthSec: Int,          // hit_length / total_length
    val bpm: Float,              // bpm
    val mania4KStarRatings: List<Float>
)

class OsuDirectRepository(private val context: Context) {

    companion object {
        private const val PRIMARY_SEARCH_URL = "https://osu.direct/api/v2/search"
        private const val FALLBACK_SEARCH_URL = "https://catboy.best/api/v2/search"

        private const val PRIMARY_DOWNLOAD_URL = "https://osu.direct/api/d/"
        private const val FALLBACK_DOWNLOAD_URL = "https://catboy.best/d/"

        private val downloadingSetIds = ConcurrentHashMap.newKeySet<Long>()
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    suspend fun search4KBeatmapSets(
        query: String,
        statusParam: String = "1",
        offset: Int = 0
    ): List<OsuDirectBeatmapSet> = withContext(Dispatchers.IO) {
        val encodedQuery = URLEncoder.encode(query.trim(), "UTF-8")
        val statusQuery = if (statusParam.isNotBlank()) "&status=$statusParam" else ""
        val urlPrimary = "$PRIMARY_SEARCH_URL?query=$encodedQuery&mode=3$statusQuery&offset=$offset"
        val urlFallback = "$FALLBACK_SEARCH_URL?query=$encodedQuery&mode=3$statusQuery&offset=$offset"

        val jsonStr = fetchUrlString(urlPrimary) ?: fetchUrlString(urlFallback) ?: return@withContext emptyList()
        parseSearchJson(jsonStr)
    }

    private fun fetchUrlString(url: String): String? {
        return try {
            val req = Request.Builder().url(url).build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.string() else null
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun parseSearchJson(jsonStr: String): List<OsuDirectBeatmapSet> {
        val results = mutableListOf<OsuDirectBeatmapSet>()
        try {
            val array: JSONArray = if (jsonStr.trim().startsWith("[")) {
                JSONArray(jsonStr)
            } else {
                val obj = JSONObject(jsonStr)
                obj.optJSONArray("direct_search_results")
                    ?: obj.optJSONArray("beatmapsets")
                    ?: obj.optJSONArray("results")
                    ?: JSONArray()
            }

            for (i in 0 until array.length()) {
                val setObj = array.optJSONObject(i) ?: continue
                val setId = setObj.optLong("id", setObj.optLong("beatmapset_id", 0L))
                if (setId <= 0L) continue

                val title = setObj.optString("title", "Unknown Title")
                val artist = setObj.optString("artist", "Unknown Artist")
                val creator = setObj.optString("creator", setObj.optJSONObject("user")?.optString("username", "Unknown") ?: "Unknown")

                val statusRaw = setObj.optString("status", setObj.optString("ranked", "")).trim().lowercase()
                val statusInt = setObj.optInt("status", setObj.optInt("ranked", 1))
                val status = when {
                    statusRaw == "ranked" || statusInt == 1 -> "RANKED"
                    statusRaw == "approved" || statusInt == 2 -> "APPROVED"
                    statusRaw == "qualified" || statusInt == 3 -> "QUALIFIED"
                    statusRaw == "loved" || statusInt == 4 -> "LOVED"
                    else -> "PENDING"
                }

                val plays = setObj.optLong("play_count", setObj.optLong("playcount", setObj.optLong("plays", 0L)))
                val favourites = setObj.optLong("favourite_count", setObj.optLong("favourites", setObj.optLong("faves", 0L)))
                val bpm = setObj.optDouble("bpm", 120.0).toFloat()

                val beatmapsArray = setObj.optJSONArray("beatmaps") ?: continue
                val mania4KSr = mutableListOf<Float>()
                var maxLen = 0

                for (b in 0 until beatmapsArray.length()) {
                    val bObj = beatmapsArray.optJSONObject(b) ?: continue
                    val mode = bObj.optString("mode", "")
                    val modeInt = bObj.optInt("mode_int", bObj.optInt("mode", -1))

                    val isMania = mode.equals("mania", ignoreCase = true) || modeInt == 3
                    val cs = bObj.optDouble("cs", 0.0)

                    val hitLen = bObj.optInt("hit_length", bObj.optInt("total_length", bObj.optInt("length", 0)))
                    if (hitLen > maxLen) maxLen = hitLen

                    if (isMania && (cs == 4.0 || cs.toInt() == 4)) {
                        val sr = bObj.optDouble("difficulty_rating", bObj.optDouble("stars", 0.0)).toFloat()
                        if (sr > 0f) {
                            mania4KSr.add(sr)
                        }
                    }
                }

                if (mania4KSr.isNotEmpty()) {
                    mania4KSr.sort()
                    results.add(
                        OsuDirectBeatmapSet(
                            id = setId,
                            title = title,
                            artist = artist,
                            creator = creator,
                            status = status,
                            plays = plays,
                            favourites = favourites,
                            lengthSec = maxLen,
                            bpm = bpm,
                            mania4KStarRatings = mania4KSr
                        )
                    )
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return results
    }

    fun isDownloaded(setId: Long): Boolean {
        val beatmapsRoot = File(context.filesDir, "beatmaps")
        if (!beatmapsRoot.exists()) return false
        val prefix = "$setId "
        val matching = beatmapsRoot.listFiles()?.any { it.isDirectory && it.name.startsWith(prefix) }
        return matching == true
    }

    suspend fun downloadAndExtractOsz(
        set: OsuDirectBeatmapSet,
        onProgress: (Int) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        if (!downloadingSetIds.add(set.id)) {
            return@withContext false
        }

        val primaryUrl = "$PRIMARY_DOWNLOAD_URL${set.id}?noVideo=1"
        val fallbackUrl = "$FALLBACK_DOWNLOAD_URL${set.id}?noVideo=1"

        val tempOszFile = File(context.cacheDir, "temp_${set.id}.osz")

        try {
            var success = downloadFileWithProgress(primaryUrl, tempOszFile, onProgress)
            if (!success) {
                success = downloadFileWithProgress(fallbackUrl, tempOszFile, onProgress)
            }

            if (!success || !tempOszFile.exists() || tempOszFile.length() <= 0L) {
                return@withContext false
            }

            val sanitizeName = { str: String -> str.replace(Regex("[^a-zA-Z0-9._ -]"), "_").trim() }
            val folderName = "${set.id} ${sanitizeName(set.artist)} - ${sanitizeName(set.title)}"
            val songsRoot = File(context.filesDir, "beatmaps")
            val targetDir = File(songsRoot, folderName)

            if (!targetDir.exists()) {
                targetDir.mkdirs()
            }

            extractZipWithSafety(tempOszFile, targetDir)

            BeatmapLibraryScanner.scanSaved4KCharts(context, forceRefresh = true)
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        } finally {
            downloadingSetIds.remove(set.id)
            if (tempOszFile.exists()) {
                tempOszFile.delete()
            }
        }
    }

    private fun downloadFileWithProgress(
        url: String,
        targetFile: File,
        onProgress: (Int) -> Unit
    ): Boolean {
        return try {
            val req = Request.Builder().url(url).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return false
                val body = resp.body ?: return false
                val contentLength = body.contentLength()

                body.byteStream().use { input ->
                    FileOutputStream(targetFile).use { output ->
                        val buffer = ByteArray(8192)
                        var bytesRead: Int
                        var totalBytesRead = 0L

                        while (input.read(buffer).also { bytesRead = it } != -1) {
                            output.write(buffer, 0, bytesRead)
                            totalBytesRead += bytesRead
                            if (contentLength > 0L) {
                                val pct = ((totalBytesRead * 100L) / contentLength).toInt().coerceIn(0, 100)
                                onProgress(pct)
                            } else {
                                onProgress(-1)
                            }
                        }
                    }
                }
                true
            }
        } catch (e: Exception) {
            false
        }
    }

    private fun extractZipWithSafety(zipFile: File, targetDir: File) {
        val buffer = ByteArray(8192)
        ZipInputStream(zipFile.inputStream().buffered()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val name = entry.name
                    if (!name.endsWith(".mp4", ignoreCase = true) && !name.endsWith(".avi", ignoreCase = true)) {
                        val outFile = File(targetDir, name)
                        if (!outFile.canonicalPath.startsWith(targetDir.canonicalPath)) {
                            throw SecurityException("Zip slip detected in entry: $name")
                        }
                        outFile.parentFile?.let { if (!it.exists()) it.mkdirs() }

                        FileOutputStream(outFile).use { fos ->
                            var len: Int
                            while (zis.read(buffer).also { len = it } > 0) {
                                fos.write(buffer, 0, len)
                            }
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
    }
}
