package com.zamir.bybitaitrader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class DemoTradeConfigTest {
    @Test fun defaultTargetsAreOnePointSevenPercentForBothDirections() {
        assertEquals(101.7, DemoTradeConfig.takeProfitPrice(100.0, "LONG"), 1e-9)
        assertEquals(98.3, DemoTradeConfig.takeProfitPrice(100.0, "SHORT"), 1e-9)
    }

    @Test fun stopLossIsOnePercentForBothDirections() {
        assertEquals(99.0, DemoTradeConfig.stopPrice(100.0, "LONG"), 1e-9)
        assertEquals(101.0, DemoTradeConfig.stopPrice(100.0, "SHORT"), 1e-9)
        assertEquals(1.0, DemoTradeConfig.stopDistance(100.0), 1e-9)
    }

    @Test fun riskBudgetIsQuarterPercentOfEquity() {
        assertEquals(2.5, 1000.0 * DemoTradeConfig.RISK_PER_TRADE, 1e-9)
    }

    @Test fun invalidInputsAreRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            DemoTradeConfig.takeProfitPrice(0.0, "LONG")
        }
        assertThrows(IllegalArgumentException::class.java) {
            DemoTradeConfig.stopPrice(100.0, "WAIT")
        }
    }
}
