package com.zamir.bybitaitrader

import org.junit.Assert.assertEquals
import org.junit.Test

class DemoTradeConfigTest {
    @Test fun defaultTargetsAreOnePointFivePercentForBothDirections() {
        assertEquals(101.5, DemoTradeConfig.takeProfitPrice(100.0, "LONG"), 1e-9)
        assertEquals(98.5, DemoTradeConfig.takeProfitPrice(100.0, "SHORT"), 1e-9)
    }

    @Test fun stopLossIsOnePercentForBothDirections() {
        assertEquals(99.0, DemoTradeConfig.stopPrice(100.0, "LONG"), 1e-9)
        assertEquals(101.0, DemoTradeConfig.stopPrice(100.0, "SHORT"), 1e-9)
        assertEquals(1.0, DemoTradeConfig.stopDistance(100.0), 1e-9)
    }

    @Test fun positionSizingMatchesFortyMarginTimesFiveLeverage() {
        assertEquals(40.0, DemoTradeConfig.MARGIN_USD, 1e-9)
        assertEquals(5.0, DemoTradeConfig.LEVERAGE, 1e-9)
        assertEquals(200.0, DemoTradeConfig.POSITION_NOTIONAL_USD, 1e-9)
        assertEquals(30, DemoTradeConfig.MAX_OPEN_POSITIONS)
        assertEquals(1200.0, DemoTradeConfig.MARGIN_USD * DemoTradeConfig.MAX_OPEN_POSITIONS, 1e-9)
        assertEquals(6000.0, DemoTradeConfig.POSITION_NOTIONAL_USD * DemoTradeConfig.MAX_OPEN_POSITIONS, 1e-9)
    }
}