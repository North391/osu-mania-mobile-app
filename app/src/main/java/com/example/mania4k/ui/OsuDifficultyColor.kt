package com.example.mania4k.ui

import android.graphics.Color
import kotlin.math.roundToInt

/**
 * Helper utility that maps osu!mania Star Ratings to official osu! website difficulty colors
 * using linear RGB interpolation across exact difficulty stops, with dynamic high-contrast text color.
 */
object OsuDifficultyColor {

    private data class ColorStop(val starRating: Float, val r: Int, val g: Int, val b: Int)

    private val STOPS = listOf(
        ColorStop(0.10f, 66, 144, 251),
        ColorStop(1.25f, 79, 192, 255),
        ColorStop(2.00f, 79, 255, 213),
        ColorStop(2.50f, 124, 255, 79),
        ColorStop(3.30f, 246, 240, 92),
        ColorStop(4.20f, 255, 128, 104),
        ColorStop(4.90f, 255, 78, 111),
        ColorStop(5.80f, 198, 69, 184),
        ColorStop(6.70f, 101, 99, 222),
        ColorStop(7.70f, 24, 21, 142),
        ColorStop(9.00f, 0, 0, 0)
    )

    /**
     * Returns the interpolated RGB color integer for a given star rating.
     */
    fun getColor(starRating: Double): Int = getColor(starRating.toFloat())

    /**
     * Returns the interpolated RGB color integer for a given star rating.
     */
    fun getColor(starRating: Float): Int {
        if (starRating <= STOPS.first().starRating) {
            val first = STOPS.first()
            return Color.rgb(first.r, first.g, first.b)
        }
        if (starRating >= STOPS.last().starRating) {
            val last = STOPS.last()
            return Color.rgb(last.r, last.g, last.b)
        }

        for (i in 0 until STOPS.size - 1) {
            val s1 = STOPS[i]
            val s2 = STOPS[i + 1]
            if (starRating in s1.starRating..s2.starRating) {
                val t = (starRating - s1.starRating) / (s2.starRating - s1.starRating)
                val r = (s1.r + t * (s2.r - s1.r)).roundToInt().coerceIn(0, 255)
                val g = (s1.g + t * (s2.g - s1.g)).roundToInt().coerceIn(0, 255)
                val b = (s1.b + t * (s2.b - s1.b)).roundToInt().coerceIn(0, 255)
                return Color.rgb(r, g, b)
            }
        }

        return Color.rgb(0, 0, 0)
    }

    /**
     * Returns high-contrast text color:
     * - Dark Charcoal RGB(18, 22, 33) when star rating < 6.50★
     * - Gold RGB(255, 217, 102) when star rating >= 6.50★
     */
    fun getTextColor(starRating: Double): Int = getTextColor(starRating.toFloat())

    /**
     * Returns high-contrast text color:
     * - Dark Charcoal RGB(18, 22, 33) when star rating < 6.50★
     * - Gold RGB(255, 217, 102) when star rating >= 6.50★
     */
    fun getTextColor(starRating: Float): Int {
        return if (starRating < 6.50f) {
            Color.rgb(18, 22, 33) // Dark charcoal
        } else {
            Color.rgb(255, 217, 102) // Gold
        }
    }
}
