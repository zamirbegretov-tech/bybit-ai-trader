package com.zamir.bybitaitrader

import org.junit.Assert.*
import org.junit.Test

class LiquidityTrapDetectorTest {
    private fun book(now: Long, imbalance: Double = 0.35, spread: Double = 0.04) =
        OrderBookMetrics(100.0, 100.04, spread, 15.0, 5.0, imbalance, 100.03, 10L, 10L, now)

    private fun flow(now: Long, buy1: Double = 80.0, sell1: Double = 20.0,
                     buy5: Double = 70.0, sell5: Double = 30.0): MarketIntelligenceSnapshot {
        fun w(b: Double, s: Double, count: Int) = WindowFlow(b - s, b, s, 99.0, count)
        return MarketIntelligenceSnapshot(w(buy1, sell1, 12), w(buy5, sell5, 40),
            w(buy5, sell5, 80), 100.0, 0.05, now, 500L, true, true)
    }

    @Test fun alignedBookAndExecutedBuyingPass() {
        val now = 100_000L
        val result = LiquidityTrapDetector.evaluate(book(now), flow(now), 100.0, now)
        assertTrue(result.approved)
        assertFalse(result.suspected)
        assertTrue(LongEntryQualityGate.evaluate(2, ReversalFlowEvidence(18, true, "LIVE"), result).approved)
    }

    @Test fun largeBidWallWithoutExecutedBuyingIsBlocked() {
        val now = 100_000L
        val result = LiquidityTrapDetector.evaluate(book(now, 0.80), flow(now, 51.0, 49.0), 100.0, now)
        assertTrue(result.suspected)
        assertFalse(result.approved)
        assertTrue(result.penalty >= 15)
    }

    @Test fun opposingBookAndTradeFlowIsBlocked() {
        val now = 100_000L
        val result = LiquidityTrapDetector.evaluate(book(now, 0.40), flow(now, 20.0, 80.0, 30.0, 70.0), 100.0, now)
        assertTrue(result.suspected)
        assertFalse(result.approved)
    }

    @Test fun staleOrMissingDataIsBlocked() {
        val now = 100_000L
        assertFalse(LiquidityTrapDetector.evaluate(null, flow(now), 100.0, now).approved)
        assertFalse(LiquidityTrapDetector.evaluate(book(now - 6_000L), flow(now), 100.0, now).approved)
        assertFalse(LiquidityTrapDetector.evaluate(book(now), null, 100.0, now).approved)
    }

    @Test fun belowVwapAndWideSpreadAreBlocked() {
        val now = 100_000L
        assertFalse(LiquidityTrapDetector.evaluate(book(now), flow(now), 98.0, now).approved)
        assertFalse(LiquidityTrapDetector.evaluate(book(now, 0.35, 0.20), flow(now), 100.0, now).approved)
    }

    @Test fun phaseAndWeakFlowCannotPassQualityGate() {
        val liquidity = LiquidityTrapDetector.evaluate(book(100_000L), flow(100_000L), 100.0, 100_000L)
        assertFalse(LongEntryQualityGate.evaluate(1, ReversalFlowEvidence(18, true, "LIVE"), liquidity).approved)
        assertFalse(LongEntryQualityGate.evaluate(2, ReversalFlowEvidence(8, true, "LIVE"), liquidity).approved)
        assertFalse(LongEntryQualityGate.evaluate(2, ReversalFlowEvidence(18, false, "stale"), liquidity).approved)
    }
}
