package com.zamir.bybitaitrader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PaperExitPolicyTest {
    @Test fun stillSupportsExplicitFixedTargetForOtherCallers() {
        assertEquals("Цель прибыли +5.0%", PaperExitPolicy.exitReason(5.0))
    }

    @Test fun adaptiveTrailTakesPriorityWhenFixedTargetDisabled() {
        assertEquals("Адаптивная защита прибыли: уровень +2.00%",
            PaperExitPolicy.exitReason(2.0, takeProfitPct = null, trailingFloorPct = 2.0))
    }

    @Test fun closesAtTwoPercentStopLossBeforeTrailActivation() {
        assertEquals("Стоп-лосс -2.0%", PaperExitPolicy.exitReason(-2.0, takeProfitPct = null))
    }

    @Test fun doesNotCloseAtTheOldTwoPointFivePercentTarget() {
        assertNull(PaperExitPolicy.exitReason(2.5, takeProfitPct = null, trailingFloorPct = 2.0))
        assertNull(PaperExitPolicy.exitReason(7.0, takeProfitPct = null, trailingFloorPct = 6.5))
    }

    @Test fun closesWhenPriceFallsBackToTheMovingFloor() {
        assertEquals("Адаптивная защита прибыли: уровень +6.50%",
            PaperExitPolicy.exitReason(6.49, takeProfitPct = null, trailingFloorPct = 6.5))
    }

    @Test fun invalidSettingsDoNotTriggerAnExit() {
        assertNull(PaperExitPolicy.exitReason(Double.NaN))
        assertNull(PaperExitPolicy.exitReason(10.0, takeProfitPct = 0.0))
    }
}
