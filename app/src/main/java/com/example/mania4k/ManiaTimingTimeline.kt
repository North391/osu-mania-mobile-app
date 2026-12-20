package com.example.mania4k

import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import kotlin.math.abs

data class TimingPoint(
    val timeMs: Double,
    val beatLength: Double,
    val meter: Int,
    val uninherited: Boolean
)

/**
 * Represents a piecewise-constant Scroll Velocity (SV) segment over [startTimeMs, endTimeMs).
 * When endTimeMs is Double.POSITIVE_INFINITY, this segment extends indefinitely.
 */
private data class SvSegment(
    val startTimeMs: Double,
    val endTimeMs: Double,
    val svMultiplier: Double,
    val prefixVisualMs: Double // Cumulative visual distance from startTimeMs = 0 up to startTimeMs
)

class ManiaTimingTimeline(rawTimingPoints: List<TimingPoint>) {

    private val segments: List<SvSegment>

    init {
        if (rawTimingPoints.isEmpty()) {
            segments = listOf(
                SvSegment(
                    startTimeMs = Double.NEGATIVE_INFINITY,
                    endTimeMs = Double.POSITIVE_INFINITY,
                    svMultiplier = 1.0,
                    prefixVisualMs = 0.0
                )
            )
        } else {
            // Sort chronologically; if multiple points share the exact same timestamp,
            // keep uninherited first, then inherited in file order.
            val sorted = rawTimingPoints.sortedWith(
                compareBy<TimingPoint> { it.timeMs }
                    .thenByDescending { it.uninherited }
            )

            // Build discrete SV events at each unique timestamp
            val events = ArrayList<Pair<Double, Double>>(sorted.size)
            var currentSv = 1.0

            for (tp in sorted) {
                val svForPoint = if (!tp.uninherited && tp.beatLength < 0.0) {
                    (-100.0 / tp.beatLength).coerceIn(0.05, 25.0)
                } else {
                    // Uninherited point sets a new timing anchor; in osu!mania SV is
                    // controlled by inherited points (defaulting to 1.0x when uninherited).
                    1.0
                }

                if (events.isNotEmpty() && abs(events.last().first - tp.timeMs) < 1e-6) {
                    // Same timestamp: later event at same ms wins
                    events[events.lastIndex] = tp.timeMs to svForPoint
                } else {
                    currentSv = svForPoint
                    events.add(tp.timeMs to currentSv)
                }
            }

            val built = ArrayList<SvSegment>(events.size + 1)
            val firstEventTime = events.first().first

            // Pre-first-timing-point region uses 1.0x SV
            built.add(
                SvSegment(
                    startTimeMs = Double.NEGATIVE_INFINITY,
                    endTimeMs = firstEventTime,
                    svMultiplier = 1.0,
                    prefixVisualMs = 0.0
                )
            )

            // Anchor cumulativeVisual at firstEventTime so i = 0 is continuous with Segment 0
            var cumulativeVisual = firstEventTime * 1.0

            for (i in events.indices) {
                val segStart = events[i].first
                val segEnd = if (i + 1 < events.size) events[i + 1].first else Double.POSITIVE_INFINITY
                val sv = events[i].second

                built.add(
                    SvSegment(
                        startTimeMs = segStart,
                        endTimeMs = segEnd,
                        svMultiplier = sv,
                        prefixVisualMs = cumulativeVisual
                    )
                )

                if (segEnd.isFinite()) {
                    cumulativeVisual += (segEnd - segStart) * sv
                }
            }

            segments = built
        }
    }

    /**
     * Returns signed visual time (in SV-scaled ms) between `fromTimeMs` and `toTimeMs`.
     * Positive when `toTimeMs > fromTimeMs` (note is in the future / above hit line).
     */
    fun visualDeltaMs(fromTimeMs: Double, toTimeMs: Double): Double {
        if (fromTimeMs == toTimeMs) return 0.0
        return if (toTimeMs > fromTimeMs) {
            visualPositionAt(toTimeMs) - visualPositionAt(fromTimeMs)
        } else {
            -(visualPositionAt(fromTimeMs) - visualPositionAt(toTimeMs))
        }
    }

    /**
     * Returns the active SV multiplier at a given song timestamp.
     */
    fun svMultiplierAt(timeMs: Double): Double {
        return findSegment(timeMs).svMultiplier
    }

    private fun visualPositionAt(timeMs: Double): Double {
        val seg = findSegment(timeMs)
        if (!seg.startTimeMs.isFinite()) {
            // Before first timing point: integrate linearly from 0.0
            return timeMs * seg.svMultiplier
        }
        return seg.prefixVisualMs + (timeMs - seg.startTimeMs) * seg.svMultiplier
    }

    private fun findSegment(timeMs: Double): SvSegment {
        var low = 0
        var high = segments.lastIndex
        var result = segments.first()

        while (low <= high) {
            val mid = (low + high) ushr 1
            val candidate = segments[mid]
            if (timeMs >= candidate.startTimeMs) {
                result = candidate
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return result
    }

    companion object {
        fun parseRawTimingPointsFromOsuFile(osuFile: File): List<TimingPoint> {
            val points = mutableListOf<TimingPoint>()
            var inTimingSection = false

            try {
                BufferedReader(InputStreamReader(osuFile.inputStream(), Charsets.UTF_8)).use { reader ->
                    while (true) {
                        val rawLine = reader.readLine() ?: break
                        val line = rawLine.trim()
                        if (line.isEmpty() || line.startsWith("//")) continue

                        if (line.startsWith("[") && line.endsWith("]")) {
                            val section = line.substring(1, line.length - 1)
                            inTimingSection = section == "TimingPoints"
                            if (section == "HitObjects" && points.isNotEmpty()) {
                                break
                            }
                            continue
                        }

                        if (inTimingSection) {
                            parseTimingPointLine(line)?.let { points.add(it) }
                        }
                    }
                }
            } catch (_: Exception) {}

            return points
        }

        fun parseTimingPointsFromOsuFile(osuFile: File): ManiaTimingTimeline {
            val points = parseRawTimingPointsFromOsuFile(osuFile)
            return ManiaTimingTimeline(points)
        }

        /**
         * .osu TimingPoints format:
         * time,beatLength,meter,sampleSet,sampleIndex,volume,uninherited,effects
         */
        fun parseTimingPointLine(line: String): TimingPoint? {
            val parts = line.split(",")
            if (parts.size < 2) return null

            val timeMs = parts[0].toDoubleOrNull() ?: return null
            val beatLength = parts[1].toDoubleOrNull() ?: return null
            val meter = parts.getOrNull(2)?.toIntOrNull() ?: 4

            // Newer .osu versions use `uninherited` at index 6 (1 = red/uninherited, 0 = green/inherited).
            // Fallback: negative beatLength always means inherited in .osu format.
            val uninherited = when (parts.getOrNull(6)?.trim()?.toIntOrNull()) {
                1 -> true
                0 -> false
                else -> beatLength > 0.0
            }

            return TimingPoint(
                timeMs = timeMs,
                beatLength = beatLength,
                meter = meter,
                uninherited = uninherited
            )
        }
    }
}
