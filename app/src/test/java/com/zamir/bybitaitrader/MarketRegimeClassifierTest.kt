package com.zamir.bybitaitrader

import org.junit.Assert.*
import org.junit.Test

class MarketRegimeClassifierTest {
    @Test fun detectsRiskOnWhenMajorsAndBreadthAgree() {
        val d = MarketRegimeClassifier.classify(MarketRegimeInput(2.0, 1.5, 65.0, 1.8))
        assertEquals(MarketRegime.RISK_ON, d.regime)
        assertTrue(d.permitsNewLongs)
        assertFalse(d.permitsNewShorts)
    }

    @Test fun detectsRiskOffWhenMarketBreadthIsWeak() {
        val d = MarketRegimeClassifier.classify(MarketRegimeInput(-2.0, -1.0, 30.0, 1.5))
        assertEquals(MarketRegime.RISK_OFF, d.regime)
        assertTrue(d.permitsNewShorts)
        assertFalse(d.permitsNewLongs)
    }

    @Test fun blocksBothDirectionsDuringHighVolatility() {
        val d = MarketRegimeClassifier.classify(MarketRegimeInput(2.0, 2.0, 70.0, 4.0))
        assertEquals(MarketRegime.HIGH_VOLATILITY, d.regime)
        assertFalse(d.permitsNewLongs)
        assertFalse(d.permitsNewShorts)
    }

    @Test fun missingOrInvalidDataNeverPermitsTrading() {
        assertEquals(MarketRegime.INSUFFICIENT_DATA, MarketRegimeClassifier.classify(MarketRegimeInput(null, 1.0, 50.0, 1.0)).regime)
        assertEquals(MarketRegime.INSUFFICIENT_DATA, MarketRegimeClassifier.classify(MarketRegimeInput(1.0, 1.0, 150.0, 1.0)).regime)
    }

    @Test fun mixedMarketDoesNotGiveDirectionalPermission() {
        val d = MarketRegimeClassifier.classify(MarketRegimeInput(1.0, -1.0, 50.0, 1.0))
        assertEquals(MarketRegime.MIXED, d.regime)
        assertFalse(d.permitsNewLongs)
        assertFalse(d.permitsNewShorts)
    }
}
