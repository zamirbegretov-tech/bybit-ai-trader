package com.zamir.bybitaitrader

/** Rejects stale or future-dated market events before they can influence a demo position. */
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

    /** Exchange event timestamp must not be too old or implausibly far in the future. */
    fun isTimestampFresh(eventTimeMs: Long, nowMs: Long, maxAgeMs: Long = 15_000L): Boolean {
        if (eventTimeMs <= 0L || nowMs <= 0L || maxAgeMs <= 0L) return false
        if (eventTimeMs > nowMs + 2_000L) return false
        return nowMs - eventTimeMs <= maxAgeMs
    }
}
