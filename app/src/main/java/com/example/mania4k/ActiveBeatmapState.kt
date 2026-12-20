package com.example.mania4k

import android.graphics.Bitmap

/**
 * Synchronous Frame-1 In-Memory Cache Singleton for seamless Activity handoffs
 * without disk I/O or TransactionTooLargeException.
 */
object ActiveBeatmapState {
    @Volatile
    var activeChart: Mania4KChart? = null

    @Volatile
    var cachedBackgroundBmp: Bitmap? = null

    @Volatile
    var cachedCoverBmp: Bitmap? = null
}
