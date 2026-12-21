package com.zamir.bybitaitrader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DemoRiskManagerTest {
    @Test fun positionSizeRisksQuarterPercentOfEquityAtStop() {
        val qty = DemoRiskManager.positionQty(1000.0, 100.0, 2.0)
        assertEquals(1.25, qty, 1e-9)
        assertEquals(2.5, qty * 2.0, 1e-9)
    }

    @Test fun positionSizeRespectsRemainingOneTimesExposureCap() {
        val qty = DemoRiskManager.positionQty(1000.0, 100.0, 1.0, existingNotional = 950.0)
        assertEquals(0.5, qty, 1e-9)
    }

    @Test fun rejectsInvalidSizingInputs() {
        assertEquals(0.0, DemoRiskManager.positionQty(1000.0, 0.0, 2.0), 1e-9)
        assertEquals(0.0, DemoRiskManager.positionQty(Double.NaN, 100.0, 2.0), 1e-9)
    }

    @Test fun permitsTradeWhenAllGuardrailsAreClear() {
        assertTrue(DemoRiskManager.canOpen(1000.0, 0.0, 0, 0, 0L, 10_000_000L, 0))
    }

    @Test fun blocksDailyLossTradeCountPositionCountLossStreakAndCooldown() {
        val now = 10_000_000L
        assertFalse(DemoRiskManager.canOpen(1000.0, -10.0, 0, 0, 0L, now, 0))
        assertFalse(DemoRiskManager.canOpen(1000.0, 0.0, 10, 0, 0L, now, 0))
        assertFalse(DemoRiskManager.canOpen(1000.0, 0.0, 0, 0, 0L, now, DemoTradeConfig.MAX_OPEN_POSITIONS))
        assertFalse(DemoRiskManager.canOpen(1000.0, 0.0, 0, 3, 0L, now, 0))
        assertFalse(DemoRiskManager.canOpen(1000.0, 0.0, 0, 1, now - 60_000L, now, 0))
    }
}
