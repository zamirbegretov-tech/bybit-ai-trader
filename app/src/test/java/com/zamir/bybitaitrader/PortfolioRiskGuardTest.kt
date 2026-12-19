package com.zamir.bybitaitrader

import org.junit.Assert.*
import org.junit.Test

class PortfolioRiskGuardTest {
    private fun base() = PortfolioRiskInput(3000.0, 0.0, "SOLUSDT", 300.0, emptyList())

    @Test fun approvesOneHundredDollarRiskBudgetPosition() {
        val d = PortfolioRiskGuard.evaluate(base())
        assertTrue(d.approved)
        assertEquals(10.0, d.projectedExposurePct, 1e-9)
    }

    @Test fun allowsFivePositionsAndBlocksSixthAndDuplicateSymbol() {
        val five = base().copy(openPositions = listOf(
            DemoOpenPosition("A", 300.0), DemoOpenPosition("B", 300.0),
            DemoOpenPosition("C", 300.0), DemoOpenPosition("D", 300.0),
            DemoOpenPosition("E", 300.0)
        ))
        assertFalse(PortfolioRiskGuard.evaluate(five).approved)
        val four = base().copy(openPositions = five.openPositions.dropLast(1))
        assertTrue(PortfolioRiskGuard.evaluate(four).approved)
        val duplicate = base().copy(openPositions = listOf(DemoOpenPosition("solusdt", 300.0)))
        assertFalse(PortfolioRiskGuard.evaluate(duplicate).approved)
    }

    @Test fun blocksPositionAboveThreeHundredDollars() {
        assertFalse(PortfolioRiskGuard.evaluate(base().copy(proposedNotionalUsd = 301.0)).approved)
    }

    @Test fun blocksDailyLossAndExcessPortfolioHeat() {
        assertFalse(PortfolioRiskGuard.evaluate(base().copy(dailyPnlUsd = -30.0)).approved)
        val crowded = base().copy(openPositions = listOf(
            DemoOpenPosition("A", 300.0), DemoOpenPosition("B", 300.0),
            DemoOpenPosition("C", 300.0), DemoOpenPosition("D", 300.0),
            DemoOpenPosition("E", 300.0)
        ), proposedNotionalUsd = 300.0)
        assertFalse(PortfolioRiskGuard.evaluate(crowded).approved)
            DemoOpenPosition("C", 300.0), DemoOpenPosition("D", 300.0),
            DemoOpenPosition("E", 300.0)
        ), proposedNotionalUsd = 300.0)
        assertFalse(PortfolioRiskGuard.evaluate(crowded).approved)
    }

    @Test fun rejectsInvalidInputs() {
        assertFalse(PortfolioRiskGuard.evaluate(base().copy(equityUsd = Double.NaN)).approved)
        assertFalse(PortfolioRiskGuard.evaluate(base().copy(proposedNotionalUsd = 0.0)).approved)
    }
}
