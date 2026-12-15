package com.zamir.bybitaitrader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PaperExitPolicyTest {
    @Test fun closesAtFivePercentTakeProfit() {
        assertEquals("Цель прибыли +5.0%", PaperExitPolicy.exitReason(5.0))
    }

    @Test fun closesAtTwoPercentStopLoss() {
        assertEquals("Стоп-лосс -2.0%", PaperExitPolicy.exitReason(-2.0))
    }

    @Test fun doesNotCloseInsideRiskBand() {
        assertNull(PaperExitPolicy.exitReason(1.5))
        assertNull(PaperExitPolicy.exitReason(-1.99))
    }

    @Test fun trailingProtectionCanCloseAfterProfitWasMade() {
        assertEquals("Защита прибыли: уровень +5.0%", PaperExitPolicy.exitReason(4.999999, trailingFloorPct = 5.0))
    }

    @Test fun invalidSettingsDoNotTriggerAnExit() {
        assertNull(PaperExitPolicy.exitReason(Double.NaN))
        assertNull(PaperExitPolicy.exitReason(10.0, takeProfitPct = 0.0))
    }
}
