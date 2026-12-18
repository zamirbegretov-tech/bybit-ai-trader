package com.zamir.bybitaitrader

import org.junit.Assert.*
import org.junit.Test

class ReversalFlowEvidenceScorerTest {
    private fun flow(now: Long, buy: Double = 8.0, sell: Double = 2.0): MarketIntelligenceSnapshot {
        val one = WindowFlow(buy - sell, buy, sell, 101.0, 8)
        val five = WindowFlow(buy - sell, buy, sell, 100.5, 12)
        val fifteen = WindowFlow(buy - sell, buy, sell, 100.0, 20)
        return MarketIntelligenceSnapshot(one, five, fifteen, 100.0, 0.05, now, 0L, true, true)
    }
    private fun book(now: Long, imbalance: Double = 0.5, spread: Double = 0.05) =
        OrderBookMetrics(100.0, 100.05, spread, 15.0, 5.0, imbalance, 100.03, 1L, 1L, now)

    @Test fun bullishFreshFlowAndBookProduceCompleteEvidence() {
        val now = 1_000_000L
        val result = ReversalFlowEvidenceScorer.evaluate(book(now), flow(now), 101.0, now)
        assertTrue(result.isComplete)
        assertTrue(result.score in 20..25)
        assertTrue(result.reason.contains("LIVE подтверждение"))
    }
    @Test fun bearishAggressorFlowDoesNotEarnPositiveFlowPoints() {
        val now = 1_000_000L
        val result = ReversalFlowEvidenceScorer.evaluate(book(now), flow(now, 2.0, 8.0), 99.0, now)
        assertTrue(result.isComplete)
        assertTrue(result.score <= 10)
    }
    @Test fun staleBookMakesEvidenceIncomplete() {
        val now = 1_000_000L
        val result = ReversalFlowEvidenceScorer.evaluate(book(now - 6_000L), flow(now), 101.0, now)
        assertFalse(result.isComplete)
        assertTrue(result.reason.contains("нет свежего стакана"))
    }
    @Test fun missingFlowNeverPretendsToHaveFullConfirmation() {
        val now = 1_000_000L
        val result = ReversalFlowEvidenceScorer.evaluate(book(now), null, 101.0, now)
        assertFalse(result.isComplete)
        assertTrue(result.reason.contains("неполные LIVE-данные"))
    }
    @Test fun scoreIsBounded() {
        val now = 1_000_000L
        val result = ReversalFlowEvidenceScorer.evaluate(book(now, 1.0, 0.0), flow(now, 100.0, 0.0), 102.0, now)
        assertTrue(result.score in 0..25)
    }
}
