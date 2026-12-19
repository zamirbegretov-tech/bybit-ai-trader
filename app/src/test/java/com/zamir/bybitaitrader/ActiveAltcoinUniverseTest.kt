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
