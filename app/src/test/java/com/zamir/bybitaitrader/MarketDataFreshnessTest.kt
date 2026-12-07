package com.zamir.bybitaitrader

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarketDataFreshnessTest {
    @Test fun acceptsRecentCandleWithinConfiguredWindow() {
        assertTrue(MarketDataFreshness.isFresh(1_000_000L, 1_900_000L, 600_000L))
    }

    @Test fun rejectsCandleOlderThanTwoIntervals() {
        assertFalse(MarketDataFreshness.isFresh(1_000_000L, 2_300_001L, 600_000L))
    }

    @Test fun rejectsFutureAndInvalidTimestamps() {
        assertFalse(MarketDataFreshness.isFresh(2_000_000L, 1_900_000L, 600_000L))
        assertFalse(MarketDataFreshness.isFresh(0L, 1_900_000L, 600_000L))
    }
}
