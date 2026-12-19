package com.zamir.bybitaitrader

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActiveAltcoinUniverseTest {
    @Test fun excludesLargeBenchmarkCoins() {
        listOf("BTCUSDT", "ETHUSDT", "XRPUSDT", "DOGEUSDT").forEach { symbol ->
            assertFalse(ActiveAltcoinUniverse.isEligible(symbol, 100_000_000.0, 100.0, 100.01))
        }
    }

    @Test fun acceptsOnlyTradingUsdtLinearPerpetualContracts() {
        assertTrue(ActiveAltcoinUniverse.isUsdtLinearPerpetual("LinearPerpetual", "Trading", "USDT", "USDT"))
        assertFalse(ActiveAltcoinUniverse.isUsdtLinearPerpetual("Spot", "Trading", "USDT", "USDT"))
        assertFalse(ActiveAltcoinUniverse.isUsdtLinearPerpetual("LinearFutures", "Trading", "USDT", "USDT"))
        assertFalse(ActiveAltcoinUniverse.isUsdtLinearPerpetual("LinearPerpetual", "Settling", "USDT", "USDT"))
        assertFalse(ActiveAltcoinUniverse.isUsdtLinearPerpetual("LinearPerpetual", "Trading", "USDC", "USDC"))
    }

    @Test fun executionGateAcceptsFreshFlowUpToFifteenSecondsWithThirtySecondTrades() {
        val now = 1_000_000L
        val book = OrderBookMetrics(99.99, 100.01, 0.02, 10.0, 9.0, 0.05, 100.005, 1L, 1L, now - 1_000L)
        val flow = MarketIntelligenceSnapshot(
            WindowFlow(2.0, 6.0, 4.0, 100.0, 3),
            WindowFlow(3.0, 16.0, 13.0, 100.0, 8),
            WindowFlow(4.0, 30.0, 26.0, 100.0, 15),
            null, 0.1, now - 10_000L, 10_000L, true, true,
            ThirtySecondFlow(2.0, 3.0, 1.0, 2, 0.5)
        )
        assertTrue(ActiveAltcoinUniverse.executionReady(book, flow, now))
        assertFalse(ActiveAltcoinUniverse.executionReady(book, flow.copy(ageMs = 16_000L), now))
    }

    @Test fun acceptsLiquidAltcoinsWithTightSpread() {
        assertTrue(ActiveAltcoinUniverse.isEligible("SUIUSDT", 25_000_000.0, 1.000, 1.0005))
    }

    @Test fun rejectsLowTurnoverOrWideSpreadPairs() {
        assertFalse(ActiveAltcoinUniverse.isEligible("SUIUSDT", 4_000_000.0, 1.000, 1.0005))
        assertFalse(ActiveAltcoinUniverse.isEligible("SUIUSDT", 25_000_000.0, 1.000, 1.002))
    }

    @Test fun activityRankingRewardsTurnoverAndMovement() {
        val quiet = ActiveAltcoinUniverse.activityScore(10_000_000.0, 0.0)
        val active = ActiveAltcoinUniverse.activityScore(10_000_000.0, 0.10)
        assertTrue(active > quiet)
    }
}
