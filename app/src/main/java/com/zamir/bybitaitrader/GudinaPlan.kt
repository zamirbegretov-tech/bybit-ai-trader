package com.zamir.bybitaitrader

import kotlin.math.floor

/**
 * Manual LONG planning only. This class never submits, simulates, or manages orders.
 */
object GudinaPlan {
    const val REFERENCE_CAPITAL_USD = 1000.0
    const val POSITION_NOTIONAL_USD = 200.0
    const val BASE_TARGET_PCT = 10.0
    const val MAX_TARGET_PCT = 20.0
    const val TRAIL_STEP_PCT = 5.0

    fun quantity(price: Double): Double =
        if (price > 0.0) POSITION_NOTIONAL_USD / price else 0.0

    /** Profit-lock level relative to entry, based on the highest observed gain.
     * +5% peak -> breakeven; +10% -> lock +5%; +15% -> lock +10%.
     */
    fun protectedProfitPct(peakGainPct: Double): Double {
        if (peakGainPct < TRAIL_STEP_PCT) return Double.NaN
        return (floor(peakGainPct / TRAIL_STEP_PCT) - 1.0) * TRAIL_STEP_PCT
    }

    fun targetPrice(entry: Double, gainPct: Double): Double =
        if (entry > 0.0) entry * (1.0 + gainPct / 100.0) else 0.0
}
