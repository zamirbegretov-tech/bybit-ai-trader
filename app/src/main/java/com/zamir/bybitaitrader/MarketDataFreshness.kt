package com.zamir.bybitaitrader

/** Rejects stale or future-dated market candles before they can influence a demo entry. */
object MarketDataFreshness {
    fun isFresh(
        candleOpenTimeMs: Long,
        nowMs: Long,
        intervalMs: Long,
        maxAgeIntervals: Int = 2
    ): Boolean {
        if (candleOpenTimeMs <= 0L || nowMs <= 0L || intervalMs <= 0L || maxAgeIntervals < 1) return false
        if (candleOpenTimeMs > nowMs) return false
        return nowMs - candleOpenTimeMs <= intervalMs * maxAgeIntervals
    }
}
