package com.zamir.bybitaitrader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PaperExitPolicyTest {
    @Test fun closesAtFivePercentTakeProfitWhenFixedTargetIsExplicitlyUsed() {
        assertEquals("Цель прибыли +5.0%", PaperExitPolicy.exitReason(5.0))
    }

    @Test fun fixedTwoPointFivePercentTargetWinsEvenWithAdaptiveTrailActive() {
        assertEquals("Цель прибыли +2.5%",
            PaperExitPolicy.exitReason(2.5, takeProfitPct = 2.5, trailingFloorPct = 1.5))
    }

    @Test fun closesAtTwoPercentStopLoss() {
        assertEquals("Стоп-лосс -2.0%", PaperExitPolicy.exitReason(-2.0))
    }

    @Test fun doesNotCloseInsideRiskBand() {
        assertNull(PaperExitPolicy.exitReason(1.5))
        assertNull(PaperExitPolicy.exitReason(-1.99))
    }

    @Test fun openEndedModeDoesNotCloseAtAnyFixedProfitPercent() {
        assertNull(PaperExitPolicy.exitReason(8.0, takeProfitPct = null))
        assertNull(PaperExitPolicy.exitReason(35.0, takeProfitPct = null))
    }

    @Test fun adaptiveProtectionClosesAtTheMovingFloor() {
        assertEquals("Адаптивная защита прибыли: уровень +5.00%",
            PaperExitPolicy.exitReason(4.99, takeProfitPct = null, trailingFloorPct = 5.0))
    }

    @Test fun invalidSettingsDoNotTriggerAnExit() {
        assertNull(PaperExitPolicy.exitReason(Double.NaN))
        assertNull(PaperExitPolicy.exitReason(10.0, takeProfitPct = 0.0))
    }
}
