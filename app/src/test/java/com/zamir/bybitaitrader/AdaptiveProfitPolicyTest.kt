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

    @Test fun noFixedTargetAndInitialStopRemainUntilPointThreePercent() {
        val result = AdaptiveProfitPolicy.evaluate(100.0, 100.29, 100.29, null, null, null, null, now)
        assertFalse(result.active)
        assertEquals(99.0, result.stopPrice, 1e-8)
    }

    @Test fun profitProtectionActivatesAtPointThreePercentAndLocksProfit() {
        val result = AdaptiveProfitPolicy.evaluate(100.0, 100.31, 100.31, 99.0, null, null, null, now)
        assertTrue(result.active)
        assertEquals(100.21, result.stopPrice, 1e-8)
    }

    @Test fun stopNeverMovesDown() {
        val result = AdaptiveProfitPolicy.evaluate(100.0, 105.0, 105.0, 103.0, candles(), null, null, now)
        assertTrue(result.stopPrice >= 103.0)
    }

    @Test fun everyAdditionalFullPercentRaisesLockedFloor() {
        val atTwo = AdaptiveProfitPolicy.evaluate(100.0, 102.0, 102.0, 98.0, null, null, null, now)
        val atThree = AdaptiveProfitPolicy.evaluate(100.0, 103.0, 103.0, atTwo.stopPrice, null, null, null, now)
        val atFourHalf = AdaptiveProfitPolicy.evaluate(100.0, 104.5, 104.5, atThree.stopPrice, null, null, null, now)
        assertEquals(101.9, atTwo.stopPrice, 1e-8)
        assertEquals(102.9, atThree.stopPrice, 1e-8)
        assertEquals(104.4, atFourHalf.stopPrice, 1e-8)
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

    @Test fun shortProfitProtectionActivatesAndLocksGain() {
        val result = AdaptiveProfitPolicy.evaluate(100.0, 99.69, 99.69, 101.0, null, null, null, now, "SHORT")
        assertTrue(result.active)
        assertTrue(result.stopPrice < 100.0)
        assertTrue(result.stopPrice > 99.69)
        assertEquals(0.21, result.stopGainPct, 0.02)
    }

    @Test fun shortTrailingStopOnlyMovesDown() {
        val result = AdaptiveProfitPolicy.evaluate(100.0, 95.0, 95.0, 96.0, null, null, null, now, "SHORT")
        assertTrue(result.stopPrice <= 96.0)
    }

    @Test fun invalidMarketDataDoesNotBreakPolicy() {
        val result = AdaptiveProfitPolicy.evaluate(100.0, 102.0, 102.0, null, null, null, null, now)
        assertTrue(result.stopPrice.isFinite())
        assertTrue(result.stopPrice > 0.0)
    }
}
