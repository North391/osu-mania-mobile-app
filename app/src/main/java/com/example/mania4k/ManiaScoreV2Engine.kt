package com.example.mania4k

import java.util.Locale
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.roundToLong

class ManiaScoreV2Engine(
    private val totalJudgableObjects: Int,
    var scoreMultiplier: Double = 1.00
) {
    companion object {
        private const val BASE_MAX_SCORE = 1_000_000.0
        private const val ACCURACY_POOL = 850_000.0 // 85% of base score
        private const val COMBO_POOL = 150_000.0    // 15% of base score
        private const val COMBO_CAP = 400.0         // Matches mania SV2 combo cap idea
    }

    private var accScoreAccumulated: Double = 0.0
    private var comboScoreAccumulated: Double = 0.0

    // Precompute sum of combo weights over total objects so a full combo
    // at 1.00x with all MAX hits reaches exactly 1,000,000.
    private val maxComboWeightSum: Double = run {
        val count = totalJudgableObjects.coerceAtLeast(1)
        var sum = 0.0
        for (comboAfterHit in 1..count) {
            sum += comboFactor(comboAfterHit)
        }
        sum.coerceAtLeast(1.0)
    }

    fun reset() {
        accScoreAccumulated = 0.0
        comboScoreAccumulated = 0.0
    }

    /**
     * Call whenever a judgment occurs, passing the updated combo count after that judgment.
     */
    fun onJudgment(judgment: ManiaJudgment, comboAfterJudgment: Int) {
        val objectCount = totalJudgableObjects.coerceAtLeast(1)
        val perObjectAccBase = ACCURACY_POOL / objectCount

        // 1. Accuracy portion
        accScoreAccumulated += perObjectAccBase * judgment.weight

        // 2. Combo portion (0 on MISS; scales smoothly with combo up to COMBO_CAP)
        if (judgment != ManiaJudgment.MISS && comboAfterJudgment > 0) {
            val perObjectComboBase = COMBO_POOL / maxComboWeightSum
            comboScoreAccumulated += perObjectComboBase * comboFactor(comboAfterJudgment)
        }
    }

    fun getRawScore(): Long {
        val maxScore = (BASE_MAX_SCORE * scoreMultiplier).roundToLong().coerceAtLeast(1_000_000L)
        val total = (accScoreAccumulated + comboScoreAccumulated) * scoreMultiplier
        return total.roundToLong().coerceIn(0L, maxScore)
    }

    fun getFormattedScore(): String {
        return String.format(Locale.US, "%,d", getRawScore())
    }

    private fun comboFactor(combo: Int): Double {
        val capped = min(combo.toDouble(), COMBO_CAP)
        // Smooth logarithmic growth starting at 1.0 for combo = 1
        return 1.0 + ln(1.0 + capped) / ln(1.0 + COMBO_CAP)
    }
}
