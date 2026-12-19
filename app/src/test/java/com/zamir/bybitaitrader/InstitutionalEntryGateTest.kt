package com.zamir.bybitaitrader

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InstitutionalEntryGateTest {
    private fun valid(side: String = "LONG") = InstitutionalGateInput(
        side = side,
        trend5mAligned = true,
        trend15mAligned = true,
        pullbackConfirmed = true,
        bookImbalance = if (side == "LONG") 0.25 else -0.25,
        tradeImbalance = if (side == "LONG") 0.20 else -0.20,
        spreadPct = 0.03,
        rsi = if (side == "LONG") 55.0 else 45.0,
        trapPenalty = 0
    )

    @Test fun approvesFullyConfirmedLongAndShort() {
        assertTrue(InstitutionalEntryGate.evaluate(valid("LONG")).approved)
        assertTrue(InstitutionalEntryGate.evaluate(valid("SHORT")).approved)
    }

    @Test fun rejectsCounterTrendEvenWhenOtherFactorsAgree() {
        assertFalse(InstitutionalEntryGate.evaluate(valid().copy(trend15mAligned = false)).approved)
    }

    @Test fun rejectsWeakOrOpposingOrderFlow() {
        assertFalse(InstitutionalEntryGate.evaluate(valid().copy(bookImbalance = 0.02)).approved)
        assertFalse(InstitutionalEntryGate.evaluate(valid("SHORT").copy(tradeImbalance = 0.02)).approved)
    }

    @Test fun rejectsWideSpreadConflictingEvidenceAndStaleData() {
        assertFalse(InstitutionalEntryGate.evaluate(valid().copy(spreadPct = 0.10)).approved)
        assertFalse(InstitutionalEntryGate.evaluate(valid().copy(trapPenalty = 15)).approved)
        assertFalse(InstitutionalEntryGate.evaluate(valid().copy(marketDataFresh = false)).approved)
    }

    @Test fun acceptsVolumeConfirmedBreakoutWithoutWaitingForPullback() {
        val breakout = valid().copy(pullbackConfirmed = false, breakoutConfirmed = true)
        assertTrue(InstitutionalEntryGate.evaluate(breakout).approved)
    }

    @Test fun rejectsSetupWithoutPullbackOrBreakout() {
        assertFalse(InstitutionalEntryGate.evaluate(
            valid().copy(pullbackConfirmed = false, breakoutConfirmed = false)
        ).approved)
        assertFalse(InstitutionalEntryGate.evaluate(valid("WAIT")).approved)
    }

    @Test fun breakoutAllowsMomentumRsiButStillRejectsOverextendedEntry() {
        assertTrue(InstitutionalEntryGate.evaluate(
            valid().copy(pullbackConfirmed = false, breakoutConfirmed = true, rsi = 72.0)
        ).approved)
        assertFalse(InstitutionalEntryGate.evaluate(
            valid().copy(pullbackConfirmed = false, breakoutConfirmed = true, rsi = 78.0)
        ).approved)
    }
}
