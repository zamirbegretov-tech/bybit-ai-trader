package com.zamir.bybitaitrader

/**
 * Single source of truth for the demo scalping profile.
 * Position sizing is expressed as margin and leverage; notional is their product.
 */
object DemoTradeConfig {
    const val TAKE_PROFIT_PERCENT = 1.5
    const val STOP_LOSS_PERCENT = 1.0
    const val MARGIN_USD = 40.0
    const val LEVERAGE = 5.0
    const val POSITION_NOTIONAL_USD = MARGIN_USD * LEVERAGE
    const val MAX_OPEN_POSITIONS = 30
    const val RISK_PER_TRADE = 0.0025

    fun stopDistance(entryPrice: Double): Double {
        require(entryPrice.isFinite() && entryPrice > 0.0) { "Entry price must be finite and positive" }
        return entryPrice * STOP_LOSS_PERCENT / 100.0
    }

    fun stopPrice(entryPrice: Double, side: String): Double {
        require(entryPrice.isFinite() && entryPrice > 0.0) { "Entry price must be finite and positive" }
        return when (side) {
            "LONG" -> entryPrice * (1.0 - STOP_LOSS_PERCENT / 100.0)
            "SHORT" -> entryPrice * (1.0 + STOP_LOSS_PERCENT / 100.0)
            else -> throw IllegalArgumentException("Side must be LONG or SHORT")
        }
    }

    fun takeProfitPrice(entryPrice: Double, side: String, percent: Double = TAKE_PROFIT_PERCENT): Double {
        require(entryPrice.isFinite() && entryPrice > 0.0) { "Entry price must be finite and positive" }
        require(percent.isFinite() && percent > 0.0) { "Take-profit percent must be finite and positive" }
        return when (side) {
            "LONG" -> entryPrice * (1.0 + percent / 100.0)
            "SHORT" -> entryPrice * (1.0 - percent / 100.0)
            else -> throw IllegalArgumentException("Side must be LONG or SHORT")
        }
    }
}