package com.zamir.bybitaitrader

/**
 * Liquidity and execution-cost gate for the top-200 USDT perpetual altcoin universe.
 * The excluded set intentionally omits large, slower benchmark contracts.
 */
object ActiveAltcoinUniverse {
    val EXCLUDED_SYMBOLS = setOf(
        "BTCUSDT", "ETHUSDT", "XRPUSDT", "DOGEUSDT",
        "BNBUSDT", "SOLUSDT", "ADAUSDT", "TRXUSDT", "TONUSDT",
        "LINKUSDT", "BCHUSDT", "LTCUSDT", "DOTUSDT", "AVAXUSDT"
    )

    const val MIN_TURNOVER_24H_USDT = 5_000_000.0
    const val MAX_UNIVERSE_SPREAD_PCT = 0.10
    const val MAX_ENTRY_SPREAD_PCT = 0.08
    const val MAX_BOOK_AGE_MS = 5_000L
    const val MAX_FLOW_AGE_MS = 15_000L

    /** Accept only active USDT-settled linear perpetual contracts; spot and dated futures are rejected. */
    fun isUsdtLinearPerpetual(
        contractType: String,
        status: String,
        quoteCoin: String,
        settleCoin: String
    ): Boolean = contractType == "LinearPerpetual" &&
        status == "Trading" && quoteCoin == "USDT" && settleCoin == "USDT"

    fun isEligible(
        symbol: String,
        turnover24h: Double,
        bidPrice: Double,
        askPrice: Double
    ): Boolean {
        if (!symbol.matches(Regex("[A-Z0-9]{2,20}USDT")) || EXCLUDED_SYMBOLS.contains(symbol)) return false
        if (!turnover24h.isFinite() || turnover24h < MIN_TURNOVER_24H_USDT) return false
        if (!bidPrice.isFinite() || !askPrice.isFinite() || bidPrice <= 0.0 || askPrice < bidPrice) return false
        val mid = (bidPrice + askPrice) / 2.0
        if (mid <= 0.0) return false
        val spreadPct = (askPrice - bidPrice) / mid * 100.0
        return spreadPct.isFinite() && spreadPct <= MAX_UNIVERSE_SPREAD_PCT
    }

    fun activityScore(turnover24h: Double, priceChange24h: Double): Double {
        val momentum = kotlin.math.abs(priceChange24h).coerceIn(0.0, 0.30)
        return turnover24h.coerceAtLeast(0.0) * (1.0 + momentum)
    }

    fun executionReady(book: OrderBookMetrics?, flow: MarketIntelligenceSnapshot?, nowMs: Long): Boolean {
        val freshBook = book != null && nowMs >= book.updatedAtMs &&
            nowMs - book.updatedAtMs <= MAX_BOOK_AGE_MS &&
            book.bestBid > 0.0 && book.bestAsk >= book.bestBid &&
            book.spreadPct.isFinite() && book.spreadPct in 0.0..MAX_ENTRY_SPREAD_PCT &&
            book.bidDepth.isFinite() && book.askDepth.isFinite() &&
            book.bidDepth > 0.0 && book.askDepth > 0.0
        val freshFlow = flow != null && flow.isFresh && flow.ageMs != null &&
            flow.ageMs in 0L..MAX_FLOW_AGE_MS && flow.oneMinute.tradeCount >= 3 && flow.thirtySeconds.tradeCount >= 2 &&
            flow.oneMinute.buyVolume + flow.oneMinute.sellVolume > 0.0
        return freshBook && freshFlow
    }
}
