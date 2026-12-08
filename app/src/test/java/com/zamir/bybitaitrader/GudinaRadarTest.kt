package com.zamir.bybitaitrader

import org.junit.Assert.assertEquals
import org.junit.Test

class GudinaRadarTest {
    @Test fun fallingCoinWithoutReclaimRemainsObservation() {
        assertEquals(
            "OBSERVE",
            GudinaRadar.classifyStatus(true, 90, false, true, 0.20, 0.20, 0.05)
        )
    }

    @Test fun reclaimWithoutHigherTimeframeConfirmationIsNotStrong() {
        assertEquals(
            "CONFIRMING",
            GudinaRadar.classifyStatus(true, 80, true, false, 0.20, 0.20, 0.05)
        )
    }

    @Test fun strongSignalRequiresFreshStructureAndOrderFlowGate() {
        assertEquals(
            "STRONG",
            GudinaRadar.classifyStatus(true, 75, true, true, 0.10, 0.01, 0.10)
        )
    }

    @Test fun wideSpreadBlocksStrongSignal() {
        assertEquals(
            "CONFIRMING",
            GudinaRadar.classifyStatus(true, 90, true, true, 0.20, 0.20, 0.30)
        )
    }

    @Test fun risingCoinCannotBeMarkedAsBottomLong() {
        assertEquals(
            "OBSERVE",
            GudinaRadar.classifyStatus(false, 99, true, true, 0.30, 0.30, 0.05)
        )
    }
}
