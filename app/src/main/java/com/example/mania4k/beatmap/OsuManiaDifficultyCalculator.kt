package com.example.mania4k.beatmap

import com.example.mania4k.ManiaNote
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow

/**
 * Accurate strain-based 4K osu!mania Star Rating difficulty calculator.
 *
 * Divides the beatmap timeline into 400ms section windows, tracks individual column jack strain
 * (penalizing fast repeated key taps) and overall density/chord complexity strain (multi-key chords
 * and active hold-note overlaps), applies exponential strain decay, extracts 400ms section peaks,
 * computes the weighted sum (peak[i] * 0.90^i), and scales to standard osu!mania Star Rating ranges.
 */
object OsuManiaDifficultyCalculator {

    private const val SECTION_LENGTH = 400.0 // 400ms section windows
    private const val DECAY_WEIGHT = 0.90 // Exponential weighting factor

    /**
     * Calculates strain-based 4K osu!mania Star Rating.
     */
    fun calculateStarRating(notes: List<ManiaNote>, overallDifficulty: Float): Float {
        if (notes.isEmpty()) return 0.10f

        val sortedNotes = notes.sortedBy { it.startTimeMs }
        val firstTime = sortedNotes.first().startTimeMs.toDouble()
        val lastTime = sortedNotes.maxOf { (it.endTimeMs ?: it.startTimeMs) }.toDouble()
        val durationMs = max(1.0, lastTime - firstTime)

        if (durationMs < 500) return 0.50f

        val columnLastTime = DoubleArray(4) { -10000.0 }
        val columnStrain = DoubleArray(4) { 0.0 }

        val sectionCount = max(1, ceil(durationMs / SECTION_LENGTH).toInt() + 1)
        val sectionPeaks = DoubleArray(sectionCount) { 0.0 }

        // Track active hold note end times
        val activeHoldEnds = mutableListOf<Long>()

        for (note in sortedNotes) {
            val time = note.startTimeMs.toDouble()
            val col = note.lane.coerceIn(0, 3)

            // Remove expired holds
            activeHoldEnds.removeAll { it <= note.startTimeMs }

            // Count simultaneous notes in chord (within 20ms)
            val chordSize = sortedNotes.count { abs(it.startTimeMs - note.startTimeMs) <= 20 }
            val chordFactor = when (chordSize) {
                1 -> 1.00
                2 -> 1.65
                3 -> 2.60
                4 -> 3.90
                else -> 1.00 + chordSize * 0.75
            }

            // Active hold complexity addition
            val activeHoldCount = activeHoldEnds.size
            if (note.isHoldNote && note.endTimeMs != null) {
                activeHoldEnds.add(note.endTimeMs)
            }
            val holdComplexity = 1.0 + activeHoldCount * 0.35

            // Column jack strain (decay + jack addition for fast repeated taps on same key)
            val deltaColMs = max(1.0, time - columnLastTime[col])
            columnStrain[col] *= exp(-deltaColMs / 190.0)

            val jackAddition = 1.0 + (920.0 / (deltaColMs + 45.0))
            columnStrain[col] += jackAddition
            columnLastTime[col] = time

            // Combined instantaneous strain
            val totalInstantStrain = (columnStrain[col] * 0.60 + chordFactor * 0.90 * holdComplexity)

            // Assign peak strain to corresponding 400ms section
            val sectionIdx = ((time - firstTime) / SECTION_LENGTH).toInt().coerceIn(0, sectionCount - 1)
            if (totalInstantStrain > sectionPeaks[sectionIdx]) {
                sectionPeaks[sectionIdx] = totalInstantStrain
            }
        }

        // Apply decay to empty/low-strain sections between peaks
        for (i in 1 until sectionCount) {
            val decayedPrev = sectionPeaks[i - 1] * exp(-SECTION_LENGTH / 1200.0)
            if (decayedPrev > sectionPeaks[i]) {
                sectionPeaks[i] = decayedPrev
            }
        }

        // Sort section peak strains in descending order
        val sortedPeaks = sectionPeaks.sortedDescending()

        // Calculate weighted sum: peak[i] * 0.90^i
        var weightedSum = 0.0
        var weight = 1.0
        for (peak in sortedPeaks) {
            if (peak <= 0.0) break
            weightedSum += peak * weight
            weight *= DECAY_WEIGHT
        }

        // Scaling to standard osu!mania Star Rating ranges
        val odBonus = 0.82 + 0.035 * overallDifficulty.coerceIn(0f, 10f)
        val rawStar = (weightedSum * 0.078).pow(0.86) * odBonus

        return rawStar.toFloat().coerceIn(0.10f, 10.00f)
    }
}
