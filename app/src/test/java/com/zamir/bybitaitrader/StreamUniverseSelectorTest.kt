package com.zamir.bybitaitrader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamUniverseSelectorTest {
    @Test fun combinesLiquidNamesAndFastMoversOutsideLiquidityTop() {
        val candidates = (1..40).map { index ->
            StreamCandidate(
                symbol = "ALT${index}USDT",
                turnover24h = if (index <= 12) 100_000_000.0 - index else 2_000_000.0,
                absoluteChange24h = if (index == 40) 0.45 else 0.01
            )
        }
        val selected = StreamUniverseSelector.select(candidates)
        assertEquals(25, selected.size)
        assertTrue(selected.contains("ALT1USDT"))
        assertTrue(selected.contains("ALT40USDT"))
    }

    @Test fun deduplicatesAndRespectsConfiguredLimit() {
        val candidate = StreamCandidate("ABCUSDT", 5_000_000.0, 0.2)
        assertEquals(listOf("ABCUSDT"), StreamUniverseSelector.select(listOf(candidate, candidate), 1, 1))
    }

    @Test fun rejectsInvalidAndIlliquidSymbols() {
        val selected = StreamUniverseSelector.select(listOf(
            StreamCandidate("BAD", 10_000_000.0, 0.5),
            StreamCandidate("LOWUSDT", 999_999.0, 0.8)
        ))
        assertTrue(selected.isEmpty())
    }
}
