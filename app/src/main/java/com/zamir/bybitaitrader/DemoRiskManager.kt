package com.zamir.bybitaitrader

import kotlin.math.min

/**
 * Deterministic guardrails for virtual trading only.
 * No exchange order API is called by this module.
 */
object DemoRiskManager {
    private const val RISK_PER_TRADE = DemoTradeConfig.RISK_PER_TRADE // 0.25% of virtual equity
    private const val MAX_NOTIONAL = 1.0            // cap exposure at 1x virtual equity
    private const val DAILY_LOSS_LIMIT = 0.01       // stop after 1% daily loss
    private const val MAX_TRADES_PER_DAY = 10
    private const val MAX_OPEN_POSITIONS = DemoTradeConfig.MAX_OPEN_POSITIONS
    private const val MAX_CONSECUTIVE_LOSSES = 3
    private const val LOSS_COOLDOWN_MS = 30 * 60 * 1000L

    fun canOpen(
        equity: Double,
        dailyPnl: Double,
        tradesToday: Int,
        lossStreak: Int,
        lastLossAt: Long,
        now: Long,
        openPositions: Int = 0
    ): Boolean {
        if (!equity.isFinite() || equity <= 0.0) return false
        if (!dailyPnl.isFinite() || dailyPnl <= -equity * DAILY_LOSS_LIMIT) return false
        if (tradesToday >= MAX_TRADES_PER_DAY) return false
        if (openPositions >= MAX_OPEN_POSITIONS) return false
        if (lossStreak >= MAX_CONSECUTIVE_LOSSES) return false
        if (lastLossAt > 0L && now - lastLossAt < LOSS_COOLDOWN_MS) return false
        return true
    }

    fun positionQty(equity: Double, price: Double, stopDistance: Double, existingNotional: Double = 0.0): Double {
        if (!equity.isFinite() || !price.isFinite() || !stopDistance.isFinite()) return 0.0
        if (equity <= 0.0 || price <= 0.0 || stopDistance <= 0.0) return 0.0
        val riskBasedQty = equity * RISK_PER_TRADE / stopDistance
        val remainingExposure = (equity * MAX_NOTIONAL - existingNotional).coerceAtLeast(0.0)
        val exposureCappedQty = remainingExposure / price
        return min(riskBasedQty, exposureCappedQty).coerceAtLeast(0.0)
    }
}
