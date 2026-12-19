package com.zamir.bybitaitrader

import org.junit.Assert.*
import org.junit.Test

class TrailingProfitPolicyTest {
    @Test fun activatesAtFivePercent() {
        val x = TrailingProfitPolicy.levels(5.0)!!
        assertEquals(0, x.step)
        assertEquals(4.0, x.stopGainPct, 0.0001)
        assertEquals(7.0, x.takeProfitPct, 0.0001)
    }
    @Test fun raisesStopOneAndTargetTwoForEachAdditionalPercent() {
        val x = TrailingProfitPolicy.levels(6.0)!!
        assertEquals(5.0, x.stopGainPct, 0.0001)
        assertEquals(9.0, x.takeProfitPct, 0.0001)
        val y = TrailingProfitPolicy.levels(8.0)!!
        assertEquals(7.0, y.stopGainPct, 0.0001)
        assertEquals(13.0, y.takeProfitPct, 0.0001)
    }
    @Test fun doesNotActivateBelowFiveOrOnInvalidInput() {
        assertNull(TrailingProfitPolicy.levels(4.99))
        assertNull(TrailingProfitPolicy.levels(Double.NaN))
    }
}
