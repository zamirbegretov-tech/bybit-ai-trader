package com.zamir.bybitaitrader

import org.junit.Assert.*
import org.junit.Test

class AlternativeDataEngineTest {
    private val now = 1_800_000_000_000L

    private fun book(imbalance: Double = 0.25, spread: Double = 0.05) = OrderBookMetrics(
        bestBid = 99.99, bestAsk = 100.01, spreadPct = spread,
        bidDepth = 125.0, askDepth = 75.0, imbalance = imbalance,
        microprice = 100.005, updateId = 10L, sequence = 10L,
        updatedAtMs = now - 1_000L
    )

    private fun flow(
        buy1: Double = 160.0, sell1: Double = 40.0,
        buy5: Double = 600.0, sell5: Double = 400.0,
        fresh: Boolean = true
    ) = MarketIntelligenceSnapshot(
        oneMinute = WindowFlow(buy1 - sell1, buy1, sell1, 100.0, 12),
        fiveMinutes = WindowFlow(buy5 - sell5, buy5, sell5, 99.9, 40),
        fifteenMinutes = WindowFlow(100.0, 700.0, 600.0, 99.8, 100),
        pointOfControl = 100.0, profileBucketSize = 0.01,
        latestTradeAtMs = now - 1_000L, ageMs = 1_000L,
        isFresh = fresh, isComplete = true
    )

    @Test fun strongBuyerControlNearLowApprovesOnlyWithFreshEvidence() {
        val result = AlternativeDataEngine.evaluate(
            AlternativeDataInput(100.0, 99.5, 0.5, 1.6, book(), flow(), now)
        )
        assertTrue(result.isComplete)
        assertTrue(result.buyersInControl)
        assertTrue(result.entryApproved)
        assertTrue(result.score >= 35)
    }

    @Test fun aggressiveSellingWithStablePriceFlagsPossibleAbsorptionButNotEntry() {
        val result = AlternativeDataEngine.evaluate(
            AlternativeDataInput(
                price = 100.0, recentLow = 99.5, priceChange5mPct = 0.05,
                volumeRatio = 1.4, book = book(imbalance = -0.05),
                flow = flow(buy1 = 35.0, sell1 = 65.0, buy5 = 450.0, sell5 = 550.0),
                nowMs = now
            )
        )
        assertTrue(result.sellerAbsorption)
        assertTrue(result.accumulationEvidence)
        assertFalse(result.entryApproved)
    }

    @Test fun staleFlowFailsClosed() {
        val result = AlternativeDataEngine.evaluate(
            AlternativeDataInput(100.0, 99.5, 0.5, 1.6, book(), flow(fresh = false), now)
        )
        assertFalse(result.isComplete)
        assertFalse(result.entryApproved)
        assertEquals("ДАННЫХ НЕДОСТАТОЧНО", result.phaseLabel)
    }

    @Test fun risingPriceWithSellFlowBelowVwapFlagsDistributionRisk() {
        val result = AlternativeDataEngine.evaluate(
            AlternativeDataInput(
                price = 99.0, recentLow = 98.8, priceChange5mPct = 0.4,
                volumeRatio = 1.3, book = book(imbalance = -0.2),
                flow = flow(buy1 = 35.0, sell1 = 65.0, buy5 = 450.0, sell5 = 550.0),
                nowMs = now
            )
        )
        assertTrue(result.distributionRisk)
        assertFalse(result.entryApproved)
    }
}
