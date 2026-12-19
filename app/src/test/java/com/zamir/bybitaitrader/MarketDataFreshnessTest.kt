package com.zamir.bybitaitrader

import org.junit.Assert.*
import org.junit.Test

class MarketDataFreshnessTest {
    @Test fun rejectsFutureAndOldExchangeEvents() {
        val now = 1_000_000L
        assertTrue(MarketDataFreshness.isTimestampFresh(now - 1_000L, now))
        assertTrue(MarketDataFreshness.isTimestampFresh(now + 2_000L, now))
        assertFalse(MarketDataFreshness.isTimestampFresh(now - 15_001L, now))
        assertFalse(MarketDataFreshness.isTimestampFresh(now + 2_001L, now))
        assertFalse(MarketDataFreshness.isTimestampFresh(0L, now))
    }

    @Test fun rejectsStaleAndFutureCandles() {
        val now = 1_000_000L
        assertTrue(MarketDataFreshness.isFresh(now - 60_000L, now, 60_000L))
        assertFalse(MarketDataFreshness.isFresh(now - 180_001L, now, 60_000L))
        assertFalse(MarketDataFreshness.isFresh(now + 1L, now, 60_000L))
    }
}
