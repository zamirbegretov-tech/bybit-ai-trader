package com.zamir.bybitaitrader

/** Deterministic exit rules for virtual positions; no exchange orders are submitted. */
object PaperExitPolicy {
    fun exitReason(
        currentGainPct: Double,
        takeProfitPct: Double? = 5.0,
        stopLossPct: Double = DemoTradeConfig.STOP_LOSS_PERCENT,
        trailingFloorPct: Double? = null
    ): String? {
        if (!currentGainPct.isFinite() || !stopLossPct.isFinite() || stopLossPct <= 0.0) return null
        if (takeProfitPct != null && (!takeProfitPct.isFinite() || takeProfitPct <= 0.0)) return null
        // A null target means open-ended profit capture: only the protective stop can close.
        if (trailingFloorPct == null && takeProfitPct != null && currentGainPct >= takeProfitPct) {
            return "Цель прибыли +${takeProfitPct}%"
        }
        if (trailingFloorPct == null && currentGainPct <= -stopLossPct) return "Стоп-лосс -${stopLossPct}%"
        if (trailingFloorPct != null && trailingFloorPct.isFinite() && currentGainPct <= trailingFloorPct) {
            val floor = String.format(java.util.Locale.US, "%.2f", trailingFloorPct)
            return "Адаптивная защита прибыли: уровень +${floor}%"
        }
        return null
    }
}
