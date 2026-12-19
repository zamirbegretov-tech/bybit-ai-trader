package com.zamir.bybitaitrader

/**
 * Rejects out-of-order public market events per symbol.
 * A delayed older ticker/trade event must not roll a paper mark price backwards.
 */
internal object MarketEventOrderGuard {
    private val lastTimestampBySymbol = HashMap<String, Long>()

    @Synchronized
    fun accept(symbol: String, eventTimestampMs: Long, exchange: String = "BYBIT"): Boolean {
        if (!symbol.matches(Regex("[A-Z0-9]{2,20}USDT")) || eventTimestampMs <= 0L) return false
        val key = "$exchange:$symbol"
        val previous = lastTimestampBySymbol[key]
        if (previous != null && eventTimestampMs < previous) return false
        lastTimestampBySymbol[key] = eventTimestampMs
        return true
    }

    @Synchronized
    fun clearForTests() {
        lastTimestampBySymbol.clear()
    }
}
