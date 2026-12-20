package com.example.mania4k.editor

import com.example.mania4k.ManiaNote
import kotlin.math.max

data class DifficultySpikeResult(
    val buckets: FloatArray,
    val peakNps: Int,
    val maxStrain: Float
)

object DifficultySpikeCalculator {

    const val BUCKET_DURATION_MS = 500L

    fun calculateSpikes(notes: List<ManiaNote>, totalDurationMs: Long): DifficultySpikeResult {
        if (notes.isEmpty()) {
            return DifficultySpikeResult(FloatArray(0), 0, 0f)
        }

        val sorted = notes.sortedBy { it.startTimeMs }
        val maxNoteTime = sorted.maxOf { it.endTimeMs ?: it.startTimeMs }
        val effectiveDuration = maxOf(totalDurationMs, maxNoteTime + 2000L)
        val bucketCount = maxOf(1, (effectiveDuration / BUCKET_DURATION_MS).toInt() + 1)

        val rawStrains = FloatArray(bucketCount)
        var maxRawStrain = 0.001f
        var maxNps = 0

        val columnLastTime = LongArray(4) { -10000L }

        for (bucketIdx in 0 until bucketCount) {
            val bucketStart = bucketIdx * BUCKET_DURATION_MS
            val bucketEnd = bucketStart + BUCKET_DURATION_MS

            // 1. Density & Chord Weight
            val bucketNotes = sorted.filter { it.startTimeMs in bucketStart until bucketEnd }
            val noteCount = bucketNotes.size
            if (noteCount * 2 > maxNps) {
                maxNps = noteCount * 2 // 500ms window -> NPS = noteCount * 2
            }

            var chordFactorSum = 0.0
            val timestampGroups = bucketNotes.groupBy { it.startTimeMs }
            for ((_, group) in timestampGroups) {
                val chordSize = group.size
                val factor = when (chordSize) {
                    1 -> 1.0
                    2 -> 1.65
                    3 -> 2.60
                    4 -> 3.90
                    else -> 1.0 + chordSize * 0.75
                }
                chordFactorSum += factor
            }

            // 2. Jack / Speed Strain
            var jackBonus = 0.0
            for (note in bucketNotes) {
                val lane = note.lane.coerceIn(0, 3)
                val deltaMs = note.startTimeMs - columnLastTime[lane]
                if (deltaMs in 1..149) {
                    jackBonus += (150.0 - deltaMs) / 100.0
                }
                columnLastTime[lane] = note.startTimeMs
            }

            // 3. LN Sustain Strain
            val activeHolds = sorted.count {
                it.isHoldNote && it.endTimeMs != null &&
                        it.startTimeMs < bucketEnd && it.endTimeMs!! > bucketStart
            }
            val holdSustainWeight = activeHolds * 0.35

            val bucketStrain = (chordFactorSum * 1.2 + jackBonus * 0.8 + holdSustainWeight).toFloat()
            rawStrains[bucketIdx] = bucketStrain
            if (bucketStrain > maxRawStrain) {
                maxRawStrain = bucketStrain
            }
        }

        val normalizedBuckets = FloatArray(bucketCount) { i ->
            (rawStrains[i] / maxRawStrain).coerceIn(0f, 1f)
        }

        return DifficultySpikeResult(
            buckets = normalizedBuckets,
            peakNps = maxNps,
            maxStrain = maxRawStrain
        )
    }
}