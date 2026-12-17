package com.zamir.bybitaitrader

/**
 * Deterministic exit rules for the "Лонги у дна" virtual portfolio.
 * Percentages are measured from entry price; this policy never submits exchange orders.
 */
object PaperExitPolicy {
    fun exitReason(
        currentGainPct: Double,
        takeProfitPct: Double = 5.0,
        stopLossPct: Double = 2.0,
        trailingFloorPct: Double? = null
    ): String? {
        if (!currentGainPct.isFinite() || !takeProfitPct.isFinite() || !stopLossPct.isFinite()) return null
        if (takeProfitPct <= 0.0 || stopLossPct <= 0.0) return null
        // Once trailing protection is active, the moving profit floor replaces
        // the fixed take-profit and initial stop-loss. The target is a guide level.
        if (trailingFloorPct == null && currentGainPct >= takeProfitPct) return "Цель прибыли +${takeProfitPct}%"
        if (trailingFloorPct == null && currentGainPct <= -stopLossPct) return "Стоп-лосс -${stopLossPct}%"
        if (trailingFloorPct != null && trailingFloorPct.isFinite() && currentGainPct <= trailingFloorPct) {
            val floor = String.format(java.util.Locale.US, "%.1f", trailingFloorPct)
            return "Защита прибыли: уровень +${floor}%"
        }
        return null
    }
}
