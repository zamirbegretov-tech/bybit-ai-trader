package com.zamir.bybitaitrader

import kotlin.math.floor

/**
 * Paper-only profit ladder. Gain percentages are measured from entry.
 * At +5%: protect +4%, next target +7%.
 * Every additional +1 percentage point at the peak raises the floor by 1
 * and the guide target by 2 percentage points. The floor never moves down.
 */
object TrailingProfitPolicy {
    data class Levels(val step: Int, val stopGainPct: Double, val takeProfitPct: Double)

    fun levels(peakGainPct: Double): Levels? {
        if (!peakGainPct.isFinite() || peakGainPct < 5.0) return null
        val step = floor((peakGainPct - 5.0 + 1e-9).coerceAtLeast(0.0)).toInt()
        return Levels(
            step = step,
            stopGainPct = 4.0 + step,
            takeProfitPct = 7.0 + 2.0 * step
        )
    }
}
