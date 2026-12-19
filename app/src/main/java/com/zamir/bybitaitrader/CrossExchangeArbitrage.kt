package com.zamir.bybitaitrader

import kotlin.math.max
import kotlin.math.min

data class CrossExchangeArbitrageSignal(
    val symbol: String,
    val buyExchange: String,
    val sellExchange: String,
    val buyAsk: Double,
    val sellBid: Double,
    val grossSpreadPct: Double,
    val estimatedCostsPct: Double,
    val netEdgePct: Double,
    val buyBookAgeMs: Long,
    val sellBookAgeMs: Long,
    val detectedAtMs: Long
)

/**
 * Finds executable cross-exchange top-of-book dislocations.
 * This is a signal scanner only: it never submits exchange orders or opens directional paper trades.
 */
object CrossExchangeArbitrage {
    const val DEFAULT_FEE_BPS_PER_LEG = 5.0
    const val DEFAULT_SLIPPAGE_BPS_PER_LEG = 3.0
    const val DEFAULT_MIN_NET_EDGE_PCT = 0.08
    const val MAX_BOOK_AGE_MS = 2_000L

    fun evaluate(
        symbol: String,
        bybit: OrderBookMetrics?,
        binance: OrderBookMetrics?,
        nowMs: Long,
        feeBpsPerLeg: Double = DEFAULT_FEE_BPS_PER_LEG,
        slippageBpsPerLeg: Double = DEFAULT_SLIPPAGE_BPS_PER_LEG,
        minNetEdgePct: Double = DEFAULT_MIN_NET_EDGE_PCT
    ): CrossExchangeArbitrageSignal? {
        if (!symbol.matches(Regex("[A-Z0-9]{2,20}USDT"))) return null
        if (bybit == null || binance == null) return null
        if (feeBpsPerLeg < 0.0 || slippageBpsPerLeg < 0.0 || minNetEdgePct < 0.0) return null
        val bybitAge = nowMs - bybit.updatedAtMs
        val binanceAge = nowMs - binance.updatedAtMs
        if (bybitAge !in 0L..MAX_BOOK_AGE_MS || binanceAge !in 0L..MAX_BOOK_AGE_MS) return null
        if (bybit.bestBid <= 0.0 || bybit.bestAsk <= bybit.bestBid ||
            binance.bestBid <= 0.0 || binance.bestAsk <= binance.bestBid) return null

        val bybitBuyBinanceSell = edge(
            symbol, "BYBIT", "BINANCE", bybit.bestAsk, binance.bestBid,
            bybitAge, binanceAge, nowMs, feeBpsPerLeg, slippageBpsPerLeg
        )
        val binanceBuyBybitSell = edge(
            symbol, "BINANCE", "BYBIT", binance.bestAsk, bybit.bestBid,
            binanceAge, bybitAge, nowMs, feeBpsPerLeg, slippageBpsPerLeg
        )
        return listOfNotNull(bybitBuyBinanceSell, binanceBuyBybitSell)
            .filter { it.netEdgePct >= minNetEdgePct }
            .maxByOrNull { it.netEdgePct }
    }

    private fun edge(
        symbol: String, buyExchange: String, sellExchange: String,
        buyAsk: Double, sellBid: Double, buyAge: Long, sellAge: Long, nowMs: Long,
        feeBps: Double, slippageBps: Double
    ): CrossExchangeArbitrageSignal? {
        if (buyAsk <= 0.0 || sellBid <= buyAsk) return null
        val gross = (sellBid / buyAsk - 1.0) * 100.0
        val costs = 2.0 * (feeBps + slippageBps) / 100.0
        return CrossExchangeArbitrageSignal(
            symbol, buyExchange, sellExchange, buyAsk, sellBid,
            gross, costs, gross - costs, buyAge, sellAge, nowMs
        )
    }

    fun rank(signals: List<CrossExchangeArbitrageSignal>): List<CrossExchangeArbitrageSignal> =
        signals.sortedByDescending { it.netEdgePct }
}
