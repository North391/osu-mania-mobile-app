package com.example.mania4k

class ManiaHealthController(
    hpDrainRate: Float = 5.0f,
    var noFail: Boolean = false
) {
    companion object {
        const val MIN_HP = 0.0
        const val MAX_HP = 100.0
    }

    private val drain: Double = hpDrainRate.coerceIn(0f, 10f).toDouble()

    // Highly forgiving miss penalty (~1.8% at HP0, ~3.8% at HP5, ~5.8% at HP10)
    private val missPenalty: Double = 1.8 + drain * 0.4
    private val meh50Delta: Double = 0.5                      // Positive gain on 50s
    private val ok100Delta: Double = (1.2 - drain * 0.04).coerceAtLeast(0.6)
    private val good200Delta: Double = (2.8 - drain * 0.08).coerceAtLeast(1.5)
    private val great300Delta: Double = (4.5 - drain * 0.10).coerceAtLeast(2.5)
    private val max300Delta: Double = (5.5 - drain * 0.12).coerceAtLeast(3.0)

    var currentHp: Double = MAX_HP
        private set

    var isFailed: Boolean = false
        private set

    val hpFraction: Float
        get() = ((currentHp - MIN_HP) / (MAX_HP - MIN_HP)).toFloat().coerceIn(0f, 1f)

    fun reset(hpDrainRate: Float = this.drain.toFloat()) {
        currentHp = MAX_HP
        isFailed = false
    }

    fun drainToZero() {
        currentHp = MIN_HP
        if (!noFail) {
            isFailed = true
        }
    }

    fun onJudgment(judgment: ManiaJudgment): Boolean {
        if (isFailed) return true

        val delta = when (judgment) {
            ManiaJudgment.MAX -> max300Delta
            ManiaJudgment.PERFECT_300 -> great300Delta
            ManiaJudgment.GREAT_200 -> good200Delta
            ManiaJudgment.GOOD_100 -> ok100Delta
            ManiaJudgment.MEH_50 -> meh50Delta
            ManiaJudgment.MISS -> -missPenalty
        }

        currentHp = (currentHp + delta).coerceIn(MIN_HP, MAX_HP)

        if (!noFail && currentHp <= MIN_HP) {
            currentHp = MIN_HP
            isFailed = true
        }
        return isFailed
    }
}
