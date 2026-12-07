package com.zamir.bybitaitrader

import org.junit.Assert.assertEquals
import org.junit.Test

class HybridScoreTest {
    @Test fun noEvidenceProducesZeroInsteadOfArtificialBasePoints() {
        assertEquals(0, HybridScore.calculate(false, false, false, false))
    }

    @Test fun completeEvidenceProducesOneHundred() {
        assertEquals(100, HybridScore.calculate(true, true, true, true))
    }

    @Test fun penaltiesReduceTheNormalizedScore() {
        assertEquals(75, HybridScore.calculate(true, true, false, false, 5))
    }

    @Test fun scoreNeverLeavesZeroToOneHundredRange() {
        assertEquals(0, HybridScore.calculate(false, false, false, false, 100))
        assertEquals(100, HybridScore.calculate(true, true, true, true, -10))
    }
}
