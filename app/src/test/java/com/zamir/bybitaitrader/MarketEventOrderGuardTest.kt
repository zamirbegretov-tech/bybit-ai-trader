package com.zamir.bybitaitrader

import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class MarketEventOrderGuardTest {
    @Before fun reset() {
        MarketEventOrderGuard.clearForTests()
    }

    @Test fun acceptsNewerAndEqualTimestampButRejectsOlderEvent() {
        assertTrue(MarketEventOrderGuard.accept("BTCUSDT", 1_000L))
        assertTrue(MarketEventOrderGuard.accept("BTCUSDT", 1_000L))
        assertTrue(MarketEventOrderGuard.accept("BTCUSDT", 1_010L))
        assertFalse(MarketEventOrderGuard.accept("BTCUSDT", 1_005L))
    }

    @Test fun tracksSymbolsIndependently() {
        assertTrue(MarketEventOrderGuard.accept("BTCUSDT", 5_000L))
        assertTrue(MarketEventOrderGuard.accept("ETHUSDT", 4_000L))
        assertFalse(MarketEventOrderGuard.accept("BTCUSDT", 4_999L))
        assertTrue(MarketEventOrderGuard.accept("ETHUSDT", 4_001L))
    }

    @Test fun rejectsInvalidSymbolsAndTimestamps() {
        assertFalse(MarketEventOrderGuard.accept("BTC", 1_000L))
        assertFalse(MarketEventOrderGuard.accept("ETHUSDT", 0L))
    }
}
