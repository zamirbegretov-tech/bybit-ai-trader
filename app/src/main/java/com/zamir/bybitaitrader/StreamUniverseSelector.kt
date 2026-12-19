package com.zamir.bybitaitrader

import kotlin.math.abs
import kotlin.math.ln1p
import kotlin.math.min

/** Ranks the limited live-stream slots across liquidity and fast 24h movers. */
data class StreamCandidate(
    val symbol: String,
    val turnover24h: Double,
    val absoluteChange24h: Double
)

object StreamUniverseSelector {
    fun select(
        candidates: List<StreamCandidate>,
        maxSymbols: Int = BybitStreamConfig.MAX_STREAM_SYMBOLS,
        liquiditySlots: Int = 12
    ): List<String> {
        if (maxSymbols <= 0) return emptyList()
        val valid = candidates.filter {
            it.symbol.matches(Regex("[A-Z0-9]{2,20}USDT")) &&
                it.turnover24h.isFinite() && it.turnover24h >= 1_000_000.0 &&
                it.absoluteChange24h.isFinite()
        }.distinctBy { it.symbol }
        if (valid.isEmpty()) return emptyList()

        val liquid = valid.sortedByDescending { it.turnover24h }
            .take(min(liquiditySlots.coerceAtLeast(0), maxSymbols))
        val momentumSlots = (maxSymbols - liquid.size).coerceAtLeast(0)
        val momentum = valid.sortedByDescending {
            abs(it.absoluteChange24h) * (1.0 + min(3.0, ln1p(it.turnover24h / 1_000_000.0)))
        }.take(momentumSlots)

        return (liquid + momentum + valid.sortedByDescending { it.turnover24h })
            .distinctBy { it.symbol }
            .take(maxSymbols)
            .map { it.symbol }
    }
}
