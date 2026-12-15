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
        if (currentGainPct >= takeProfitPct) return "Цель прибыли +${takeProfitPct}%"
        if (currentGainPct <= -stopLossPct) return "Стоп-лосс -${stopLossPct}%"
        if (trailingFloorPct != null && trailingFloorPct.isFinite() && currentGainPct <= trailingFloorPct) {
            val floor = String.format(java.util.Locale.US, "%.1f", trailingFloorPct)
            return "Защита прибыли: уровень +${floor}%"
        }
        return null
    }
}
