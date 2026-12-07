package com.zamir.bybitaitrader

import org.junit.Assert.*
import org.junit.Test

class MarketIntelligenceTest {
    @Test fun computesRollingCvdAndVwapForEachWindow() {
        val engine = MarketIntelligence()
        val now = 1_000_000L
        assertTrue(engine.add(MarketTrade("a", now - 30_000, 100.0, 2.0, true), now))
        assertTrue(engine.add(MarketTrade("b", now - 90_000, 90.0, 3.0, false), now))
        assertTrue(engine.add(MarketTrade("c", now - 6 * 60_000, 80.0, 4.0, true), now))
        val s = engine.snapshot(now, 1.0)!!
        assertEquals(2.0, s.oneMinute.cvd, 1e-9)
        assertEquals(100.0, s.oneMinute.vwap, 1e-9)
        assertEquals(-1.0, s.fiveMinutes.cvd, 1e-9)
        assertEquals((2.0 * 100.0 + 3.0 * 90.0) / 5.0, s.fiveMinutes.vwap, 1e-9)
        assertEquals(3, s.fifteenMinutes.tradeCount)
        assertEquals(3.0, s.fifteenMinutes.cvd, 1e-9)
        assertFalse(s.isComplete) // the full 15-minute window has not warmed up yet
    }

    @Test fun rejectsInvalidFutureAndDuplicateTrades() {
        val engine = MarketIntelligence()
        val now = 100_000L
        assertFalse(engine.add(MarketTrade("x", now, 0.0, 1.0, true), now))
        assertFalse(engine.add(MarketTrade("y", now + 5_000, 10.0, 1.0, true), now))
        val valid = MarketTrade("z", now, 10.0, 1.0, true)
        assertTrue(engine.add(valid, now))
        assertFalse(engine.add(valid, now))
        assertEquals(1, engine.size())
    }

    @Test fun marksOldDataStaleAndHandlesEmptyWindows() {
        val engine = MarketIntelligence()
        val now = 2_000_000L
        engine.add(MarketTrade("old", now - 20 * 60_000, 10.0, 1.0, true), now)
        val s = engine.snapshot(now, 0.1)!!
        assertFalse(s.isFresh)
        assertEquals(0, s.fifteenMinutes.tradeCount)
        assertEquals(0.0, s.fifteenMinutes.vwap, 0.0)
        assertNull(s.pointOfControl)
    }

    @Test fun profilePocUsesHighestQuantityBucket() {
        val engine = MarketIntelligence()
        val now = 500_000L
        engine.add(MarketTrade("a", now - 1_000, 100.1, 1.0, true), now)
        engine.add(MarketTrade("b", now - 2_000, 100.2, 4.0, false), now)
        engine.add(MarketTrade("c", now - 3_000, 102.1, 2.0, true), now)
        assertEquals(100.5, engine.snapshot(now, 1.0)!!.pointOfControl!!, 1e-9)
    }

    @Test fun marksRollingMetricsIncompleteAfterCapacityEviction() {
        val engine = MarketIntelligence(capacity = 100)
        val now = 2_000_000L
        repeat(101) { index ->
            assertTrue(engine.add(MarketTrade("id-$index", now - 1_000 + index, 100.0, 1.0, true), now))
        }
        assertFalse(engine.snapshot(now, 0.1)!!.isComplete)
        assertTrue(engine.snapshot(now + 16 * 60_000L, 0.1)!!.isComplete)
    }

    @Test fun candleStoreReplacesLiveCandleAndFreezesConfirmedOne() {
        val store = MarketCandleStore(60_000L)
        val now = 1_000_000L
        val live = MarketCandle(900_000, 959_999, 10.0, 12.0, 9.0, 11.0, 5.0, 55.0, false)
        assertTrue(store.upsert(live, now))
        assertTrue(store.upsert(live.copy(close = 11.5, high = 12.0, confirmed = true), now))
        assertFalse(store.upsert(live.copy(close = 10.5), now))
        assertEquals(11.5, store.snapshot(now)!!.candles.last().close, 0.0)
    }

    @Test fun candleStoreDetectsGapsAndRejectsBadValues() {
        val store = MarketCandleStore(60_000L)
        val now = 1_000_000L
        fun c(start: Long) = MarketCandle(start, start + 59_999, 10.0, 11.0, 9.0, 10.5, 1.0, 10.5, true)
        assertTrue(store.upsert(c(600_000), now))
        assertTrue(store.upsert(c(720_000), now))
        assertFalse(store.upsert(c(840_000).copy(volume = -1.0), now))
        assertTrue(store.snapshot(now)!!.hasGap)
    }
}
