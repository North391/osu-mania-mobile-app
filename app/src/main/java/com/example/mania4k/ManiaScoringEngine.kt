package com.example.mania4k

import kotlin.math.abs

enum class ManiaJudgment(
    val label: String,
    val weight: Double,
    val colorHex: String
) {
    MAX("MAX", 1.00, "#80E5FF"),
    PERFECT_300("300", 1.00, "#FFD24C"), // Standard 300
    GREAT_200("200", 2.0 / 3.0, "#66FF88"),
    GOOD_100("100", 1.0 / 3.0, "#66A3FF"),
    MEH_50("50", 1.0 / 6.0, "#D982FF"),
    MISS("MISS", 0.00, "#FF4D6D")
}

data class ManiaHitWindows(
    val maxMs: Double,
    val great300Ms: Double,
    val good200Ms: Double,
    val ok100Ms: Double,
    val meh50Ms: Double,
    val missMs: Double
)

enum class ManiaRank(val label: String) {
    SS("SS"),
    S("S"),
    A("A"),
    B("B"),
    C("C"),
    D("D")
}

class ManiaScoringEngine(overallDifficulty: Float = 5.0f, judgmentMode: Int = 0) {

    var windows: ManiaHitWindows = calculateHitWindows(overallDifficulty, judgmentMode)
        private set

    private val counts = mutableMapOf<ManiaJudgment, Int>().apply {
        ManiaJudgment.entries.forEach { put(it, 0) }
    }

    val hitErrorOffsetsMs = mutableListOf<Float>()

    var currentCombo: Int = 0
        private set

    var maxCombo: Int = 0
        private set

    fun setOverallDifficulty(overallDifficulty: Float, judgmentMode: Int = 0, windowMultiplier: Double = 1.0) {
        val baseWindows = calculateHitWindows(overallDifficulty, judgmentMode)
        if (windowMultiplier != 1.0) {
            windows = ManiaHitWindows(
                maxMs = baseWindows.maxMs * windowMultiplier,
                great300Ms = baseWindows.great300Ms * windowMultiplier,
                good200Ms = baseWindows.good200Ms * windowMultiplier,
                ok100Ms = baseWindows.ok100Ms * windowMultiplier,
                meh50Ms = baseWindows.meh50Ms * windowMultiplier,
                missMs = baseWindows.missMs * windowMultiplier
            )
        } else {
            windows = baseWindows
        }
    }

    fun reset() {
        counts.keys.forEach { counts[it] = 0 }
        currentCombo = 0
        maxCombo = 0
        hitErrorOffsetsMs.clear()
    }

    fun recordHitOffset(offsetMs: Float) {
        hitErrorOffsetsMs.add(offsetMs)
    }

    /**
     * Evaluates a hit offset in milliseconds (signed or unsigned).
     * Returns null if the tap is still too early to be judged.
     */
    fun evaluateTap(deltaMs: Double): ManiaJudgment? {
        val absDelta = abs(deltaMs)
        val judgment = when {
            absDelta <= windows.maxMs -> ManiaJudgment.MAX
            absDelta <= windows.great300Ms -> ManiaJudgment.PERFECT_300
            absDelta <= windows.good200Ms -> ManiaJudgment.GREAT_200
            absDelta <= windows.ok100Ms -> ManiaJudgment.GOOD_100
            absDelta <= windows.meh50Ms -> ManiaJudgment.MEH_50
            absDelta <= windows.missMs -> ManiaJudgment.MISS
            else -> return null
        }

        recordJudgment(judgment)
        if (judgment != ManiaJudgment.MISS) {
            recordHitOffset(deltaMs.toFloat())
        }
        return judgment
    }

    /**
     * Records a judgment directly (for example, when a note passes without being pressed
     * or a hold note is released early).
     */
    fun recordJudgment(judgment: ManiaJudgment) {
        counts[judgment] = (counts[judgment] ?: 0) + 1

        if (judgment == ManiaJudgment.MISS) {
            currentCombo = 0
        } else {
            currentCombo++
            if (currentCombo > maxCombo) {
                maxCombo = currentCombo
            }
        }
    }

    fun getCount(judgment: ManiaJudgment): Int = counts[judgment] ?: 0

    fun getTotalJudgments(): Int = counts.values.sum()

    /**
     * Returns accuracy in the range 0.0 to 100.0.
     * Uses osu!mania ScoreV2 / modern osu! weights:
     * MAX = 100%, 300 = 100%, 200 = 66.67%, 100 = 33.33%, 50 = 16.67%, MISS = 0%.
     */
    fun getAccuracyPercent(): Double {
        val total = getTotalJudgments()
        if (total == 0) return 100.0

        val weightedSum = counts.entries.sumOf { (judgment, count) ->
            judgment.weight * count
        }
        return (weightedSum / total) * 100.0
    }

    /**
     * Calculates rank from accuracy percentage (0.0..100.0).
     * SS: 100%, S: >= 95%, A: >= 90%, B: >= 80%, C: >= 70%, D: < 70%.
     */
    fun getRank(): ManiaRank {
        val acc = getAccuracyPercent()
        val total = getTotalJudgments()
        return when {
            total > 0 && acc >= 99.999 -> ManiaRank.SS
            acc >= 95.0 -> ManiaRank.S
            acc >= 90.0 -> ManiaRank.A
            acc >= 80.0 -> ManiaRank.B
            acc >= 70.0 -> ManiaRank.C
            else -> ManiaRank.D
        }
    }

    companion object {
        /**
         * Computes half-window durations (in ms) based on OD and judgment mode (0=Easy, 1=Normal, 2=Strict).
         */
        fun calculateHitWindows(rawOd: Float, judgmentMode: Int = 0): ManiaHitWindows {
            val od = rawOd.coerceIn(0f, 10f).toDouble()

            return when (judgmentMode) {
                0 -> { // EASY MODE (Default: Generous touchscreen windows, 300 up to ~65ms, MAX up to ~32ms)
                    ManiaHitWindows(
                        maxMs = (34.0 - 0.5 * od).coerceAtLeast(26.0),
                        great300Ms = (72.0 - 2.0 * od).coerceAtLeast(52.0),
                        good200Ms = (112.0 - 2.5 * od).coerceAtLeast(85.0),
                        ok100Ms = (148.0 - 3.0 * od).coerceAtLeast(115.0),
                        meh50Ms = (180.0 - 3.0 * od).coerceAtLeast(140.0),
                        missMs = (210.0 - 3.0 * od).coerceAtLeast(160.0)
                    )
                }
                1 -> { // NORMAL MODE
                    ManiaHitWindows(
                        maxMs = (26.0 - 0.5 * od).coerceAtLeast(20.0),
                        great300Ms = (60.0 - 2.5 * od).coerceAtLeast(40.0),
                        good200Ms = (95.0 - 3.0 * od).coerceAtLeast(65.0),
                        ok100Ms = (125.0 - 3.0 * od).coerceAtLeast(95.0),
                        meh50Ms = (150.0 - 3.0 * od).coerceAtLeast(120.0),
                        missMs = (180.0 - 3.0 * od).coerceAtLeast(150.0)
                    )
                }
                else -> { // STRICT MODE (Arcade)
                    ManiaHitWindows(
                        maxMs = (18.0 - 0.4 * od).coerceAtLeast(14.0),
                        great300Ms = (48.0 - 2.0 * od).coerceAtLeast(28.0),
                        good200Ms = (78.0 - 2.5 * od).coerceAtLeast(50.0),
                        ok100Ms = (108.0 - 3.0 * od).coerceAtLeast(75.0),
                        meh50Ms = (135.0 - 3.0 * od).coerceAtLeast(100.0),
                        missMs = (165.0 - 3.0 * od).coerceAtLeast(130.0)
                    )
                }
            }
        }
    }
}
