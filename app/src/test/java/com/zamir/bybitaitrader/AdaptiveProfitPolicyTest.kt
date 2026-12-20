package com.zamir.bybitaitrader

import org.junit.Assert.*
import org.junit.Test

class AdaptiveProfitPolicyTest {
    private val now = 1_000_000L

    private fun candles(): CandleSeriesSnapshot {
        val values = (0 until 16).map { i ->
            val close = 100.0 + i * 0.2
            MarketCandle(now - (16 - i) * 60_000L, now - (15 - i) * 60_000L,
                close - 0.1, close + 0.4, close - 0.4, close, 100.0, 1000.0,
                true, now - (15 - i) * 60_000L)
        }
        return CandleSeriesSnapshot(values, true, false, values.last().startTimeMs)
    }

    @Test fun noProtectionBeforeTwoPointFivePercent() {
        val result = AdaptiveProfitPolicy.evaluate(100.0, 102.49, 102.49, null, null, null, null, now)
        assertFalse(result.active)
        assertEquals(98.0, result.stopPrice, 1e-8)
    }

    @Test fun activatesAtTwoPointFiveAndLocksTwoPercent() {
        val result = AdaptiveProfitPolicy.evaluate(100.0, 102.5, 102.5, 98.0, null, null, null, now)
        assertTrue(result.active)
        assertEquals(102.0, result.stopPrice, 1e-8)
    }

    @Test fun trailFollowsEveryNewHighWithHalfPointGap() {
        val atFive = AdaptiveProfitPolicy.evaluate(100.0, 105.0, 105.0, 102.0, candles(), null, null, now)
        val atSix = AdaptiveProfitPolicy.evaluate(100.0, 106.0, 106.0, atFive.stopPrice, candles(), null, null, now)
        val atSeven = AdaptiveProfitPolicy.evaluate(100.0, 107.0, 107.0, atSix.stopPrice, candles(), null, null, now)
        assertEquals(104.5, atFive.stopPrice, 1e-8)
        assertEquals(105.5, atSix.stopPrice, 1e-8)
        assertEquals(106.5, atSeven.stopPrice, 1e-8)
    }

    @Test fun stopNeverMovesDownOnPullback() {
        val atSeven = AdaptiveProfitPolicy.evaluate(100.0, 107.0, 107.0, 102.0, null, null, null, now)
        val afterPullback = AdaptiveProfitPolicy.evaluate(100.0, 105.0, 107.0, atSeven.stopPrice, null, null, null, now)
        assertEquals(106.5, afterPullback.stopPrice, 1e-8)
    }

    @Test fun negativeFlowTightensTrailGap() {
        val flow = MarketIntelligenceSnapshot(
            WindowFlow(-10.0, 2.0, 12.0, 101.0, 8),
            WindowFlow(-20.0, 10.0, 30.0, 101.0, 20),
            WindowFlow(-30.0, 20.0, 50.0, 101.0, 35),
            null, 0.1, now, 0L, true, true
        )
        val book = OrderBookMetrics(99.9, 100.1, 0.2, 5.0, 10.0, -0.25, 99.95, 1L, 1L, now)
        val result = AdaptiveProfitPolicy.evaluate(100.0, 107.0, 107.0, null, candles(), book, flow, now)
        assertTrue(result.flowWeak)
        assertEquals(106.75, result.stopPrice, 1e-8)
    }

    @Test fun invalidMarketDataDoesNotBreakPolicy() {
        val result = AdaptiveProfitPolicy.evaluate(100.0, 102.5, 102.5, null, null, null, null, now)
        assertTrue(result.stopPrice.isFinite())
        assertTrue(result.stopPrice > 0.0)
    }
}
