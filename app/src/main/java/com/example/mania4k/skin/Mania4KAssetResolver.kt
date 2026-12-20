package com.example.mania4k.skin

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import java.io.File

class Mania4KAssetResolver(val skinDir: File) {

    companion object {
        private const val TAG = "Mania4KAssetResolver"
    }

    private val fileIndex = mutableMapOf<String, File>()

    init {
        indexSkinFiles(skinDir)
    }

    /**
     * Pre-indexes all extracted skin files by relative path and lowercase basename
     * for 0ms case-insensitive file resolution across subfolders and OS platforms.
     */
    fun indexSkinFiles(dir: File) {
        fileIndex.clear()
        if (!dir.exists() || !dir.isDirectory) return

        dir.walkTopDown().filter { it.isFile }.forEach { file ->
            val relPath = try {
                file.relativeTo(dir).path.replace("\\", "/").lowercase()
            } catch (_: Exception) {
                file.name.lowercase()
            }
            fileIndex[relPath] = file
            fileIndex[file.name.lowercase()] = file
        }
    }

    /**
     * Resolves an asset reference from skin.ini (e.g., "Arrows\\leftReceptor" or "Arrownote\\left")
     * into a valid [File] using the case-insensitive file index.
     */
    fun resolveAssetFile(rawPath: String?): File? {
        if (rawPath.isNullOrBlank()) return null

        val clean = rawPath.trim()
            .removeSuffix(".png").removeSuffix(".PNG")
            .removeSuffix(".jpg").removeSuffix(".jpeg")
            .replace("\\", "/")
            .lowercase()

        return fileIndex["$clean@2x.png"]
            ?: fileIndex["$clean.png"]
            ?: fileIndex["$clean@2x.jpg"]
            ?: fileIndex["$clean.jpg"]
            ?: fileIndex[clean]
            ?: fileIndex[File(clean).name.lowercase()]
    }

    /**
     * Decodes and downsamples high-res skin textures to <= [maxDimensionPx] (default 192px)
     * to eliminate rendering lag, GPU texture upload bottlenecks, and memory pressure during gameplay.
     */
    fun loadBitmap(rawPath: String?, maxDimensionPx: Int = 192): Bitmap? {
        val file = resolveAssetFile(rawPath) ?: return null
        return try {
            val boundsOpts = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            BitmapFactory.decodeFile(file.absolutePath, boundsOpts)

            var sampleSize = 1
            var w = boundsOpts.outWidth
            var h = boundsOpts.outHeight
            while (w > maxDimensionPx || h > maxDimensionPx) {
                w /= 2
                h /= 2
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
        } catch (e: Exception) {
            Log.e(TAG, "Error decoding bitmap from ${file.absolutePath}", e)
            null
        }
    }
}
