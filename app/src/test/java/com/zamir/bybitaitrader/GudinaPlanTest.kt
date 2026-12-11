package com.zamir.bybitaitrader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GudinaPlanTest {
    @Test fun plannedPositionUsesTwentyPercentOfReferenceCapital() {
        assertEquals(200.0, GudinaPlan.POSITION_NOTIONAL_USD, 0.000001)
        assertEquals(20.0, GudinaPlan.POSITION_NOTIONAL_USD / GudinaPlan.REFERENCE_CAPITAL_USD * 100.0, 0.000001)
    }

    @Test fun quantityIsBasedOnFixedNotional() {
        assertEquals(2.0, GudinaPlan.quantity(100.0), 0.000001)
        assertEquals(0.0, GudinaPlan.quantity(0.0), 0.000001)
    }

    @Test fun profitLockMovesInFivePercentSteps() {
        assertTrue(GudinaPlan.protectedProfitPct(4.99).isNaN())
        assertEquals(0.0, GudinaPlan.protectedProfitPct(5.0), 0.000001)
        assertEquals(5.0, GudinaPlan.protectedProfitPct(10.0), 0.000001)
        assertEquals(10.0, GudinaPlan.protectedProfitPct(15.0), 0.000001)
    }

    @Test fun targetsRespectTenAndTwentyPercentPlan() {
        assertEquals(110.0, GudinaPlan.targetPrice(100.0, GudinaPlan.BASE_TARGET_PCT), 0.000001)
        assertEquals(120.0, GudinaPlan.targetPrice(100.0, GudinaPlan.MAX_TARGET_PCT), 0.000001)
    }
}
