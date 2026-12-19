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

    @Test fun noFixedTargetAndInitialStopRemainUntilThreePercent() {
        val result = AdaptiveProfitPolicy.evaluate(100.0, 100.8, 100.8, null, null, null, null, now)
        assertFalse(result.active)
        assertEquals(98.0, result.stopPrice, 1e-8)
    }

    @Test fun profitProtectionActivatesAtThreePercentAndLocksTwo() {
        val result = AdaptiveProfitPolicy.evaluate(100.0, 103.0, 103.0, 98.0, null, null, null, now)
        assertTrue(result.active)
        assertTrue(result.stopPrice >= 102.0)
    }

    @Test fun stopNeverMovesDown() {
        val result = AdaptiveProfitPolicy.evaluate(100.0, 105.0, 105.0, 103.0, candles(), null, null, now)
        assertTrue(result.stopPrice >= 103.0)
    }

    @Test fun everyAdditionalFullPercentRaisesLockedFloor() {
        val atThree = AdaptiveProfitPolicy.evaluate(100.0, 103.0, 103.0, 98.0, null, null, null, now)
        val atFour = AdaptiveProfitPolicy.evaluate(100.0, 104.0, 104.0, atThree.stopPrice, null, null, null, now)
        val atFive = AdaptiveProfitPolicy.evaluate(100.0, 105.0, 105.0, atFour.stopPrice, null, null, null, now)
        assertEquals(102.0, atThree.stopPrice, 1e-8)
        assertEquals(103.0, atFour.stopPrice, 1e-8)
        assertEquals(104.0, atFive.stopPrice, 1e-8)
    }

    @Test fun negativeFlowTightensAtrMultiplier() {
        val flow = MarketIntelligenceSnapshot(
            WindowFlow(-10.0, 2.0, 12.0, 101.0, 8),
            WindowFlow(-20.0, 10.0, 30.0, 101.0, 20),
            WindowFlow(-30.0, 20.0, 50.0, 101.0, 35),
            null, 0.1, now, 0L, true, true
        )
        val book = OrderBookMetrics(99.9, 100.1, 0.2, 5.0, 10.0, -0.25, 99.95, 1L, 1L, now)
        val result = AdaptiveProfitPolicy.evaluate(100.0, 105.0, 105.0, null, candles(), book, flow, now)
        assertTrue(result.flowWeak)
        assertEquals(1.35, result.multiplier, 1e-8)
    }

    @Test fun invalidMarketDataDoesNotBreakPolicy() {
        val result = AdaptiveProfitPolicy.evaluate(100.0, 102.0, 102.0, null, null, null, null, now)
        assertTrue(result.stopPrice.isFinite())
        assertTrue(result.stopPrice > 0.0)
    }
}
