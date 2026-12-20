package com.example.mania4k

import android.graphics.Bitmap
import android.util.LruCache
import com.example.mania4k.beatmap.BeatmapSetGroup

/**
 * Memory-efficient, leak-free singleton cache for preloaded beatmaps,
 * active track state, and downsampled wallpaper Bitmaps.
 */
object GamePreloadCache {
    @Volatile
    var isPreloaded: Boolean = false

    @Volatile
    var cachedCharts: List<Mania4KChart> = emptyList()

    @Volatile
    var cachedBeatmapGroups: List<BeatmapSetGroup> = emptyList()

    @Volatile
    var activeChart: Mania4KChart? = null

    @Volatile
    var activeGroup: BeatmapSetGroup? = null

    @Volatile
    var preloadedActiveWallpaper: Bitmap? = null

    @Volatile
    var preloadedActiveCover: Bitmap? = null

    private val maxMemory = (Runtime.getRuntime().maxMemory() / 1024).toInt()
    private val cacheSize = (maxMemory / 8).coerceIn(8192, 16384)

    val wallpaperLruCache = object : LruCache<String, Bitmap>(cacheSize) {
        override fun sizeOf(key: String, bitmap: Bitmap): Int {
            return bitmap.byteCount / 1024
        }
    }

    val thumbnailLruCache = object : LruCache<String, Bitmap>(4096) {
        override fun sizeOf(key: String, bitmap: Bitmap): Int {
            return bitmap.byteCount / 1024
        }
    }

    fun clear() {
        isPreloaded = false
        cachedCharts = emptyList()
        cachedBeatmapGroups = emptyList()
        activeChart = null
        activeGroup = null
        preloadedActiveWallpaper = null
        preloadedActiveCover = null
        wallpaperLruCache.evictAll()
        thumbnailLruCache.evictAll()
    }
}
