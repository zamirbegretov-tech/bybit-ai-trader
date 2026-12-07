package com.zamir.bybitaitrader

/** Converts independent evidence into a normalized 0..100 score without a synthetic base bonus. */
object HybridScore {
    fun calculate(
        trend: Boolean,
        impulse: Boolean,
        pullback: Boolean,
        orderFlow: Boolean,
        trapPenalty: Int = 0
    ): Int {
        val raw = (if (trend) 15 else 0) +
            (if (impulse) 20 else 0) +
            (if (pullback) 20 else 0) +
            (if (orderFlow) 25 else 0)
        val normalized = (raw * 100.0 / 80.0).toInt()
        return (normalized - trapPenalty.coerceAtLeast(0)).coerceIn(0, 100)
    }
}
