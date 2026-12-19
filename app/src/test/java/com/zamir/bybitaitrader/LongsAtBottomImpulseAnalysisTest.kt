package com.zamir.bybitaitrader

import org.junit.Assert.*
import org.junit.Test

class LongsAtBottomImpulseAnalysisTest {
    private fun candidate(
        stage: Int = 3,
        score: Int = 70,
        executionReady: Boolean = true,
        spreadPct: Double = 0.04
    ) = LongsAtBottomImpulseEvidence(
        symbol = "ALTUSDT",
        price = 1.25,
        stage = stage,
        score = score,
        move1mPct = 0.2,
        move3mPct = 0.4,
        move5mPct = 0.7,
        move30mPct = 0.3,
        volumeRatio = 1.6,
        buyImbalance1m = 0.2,
        bookImbalance = 0.15,
        spreadPct = spreadPct,
        executionReady = executionReady,
        reason = "test"
    )

    @Test fun onlyConfirmedLaunchCanOpenDemoPosition() {
        assertTrue(LongsAtBottomImpulseAnalysis.isAutoEntryEligible(candidate()))
        assertFalse(LongsAtBottomImpulseAnalysis.isAutoEntryEligible(candidate(stage = 2)))
        assertFalse(LongsAtBottomImpulseAnalysis.isAutoEntryEligible(candidate(score = 64)))
    }

    @Test fun staleExecutionConditionsBlockAutomaticEntry() {
        assertFalse(LongsAtBottomImpulseAnalysis.isAutoEntryEligible(candidate(executionReady = false)))
        assertFalse(LongsAtBottomImpulseAnalysis.isAutoEntryEligible(candidate(spreadPct = 0.20)))
    }
}
