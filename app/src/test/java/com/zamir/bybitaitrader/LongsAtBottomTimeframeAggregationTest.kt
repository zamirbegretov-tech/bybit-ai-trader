package com.zamir.bybitaitrader

import org.junit.Assert.assertEquals
import org.junit.Test

class LongsAtBottomTimeframeAggregationTest {
    private fun candles(count: Int): List<MarketCandle> {
        val alignedBase = 1_800_000_000_000L
        return (0 until count).map { index ->
            val start = alignedBase + index * 60_000L
            MarketCandle(
                startTimeMs = start,
                endTimeMs = start + 59_999L,
                open = 100.0 + index,
                high = 102.0 + index,
                low = 99.0 + index,
                close = 101.0 + index,
                volume = 10.0,
                turnover = 1_000.0,
                confirmed = true,
                updatedAtMs = start + 60_000L
            )
        }
    }

    @Test fun buildsThreeMinuteBarsFromContiguousOneMinuteCandles() {
        val bars = LongsAtBottomImpulseAnalysis.aggregateCandles(candles(6), 3)
        assertEquals(2, bars.size)
        assertEquals(100.0, bars.first().open, 0.0)
        assertEquals(104.0, bars.first().close, 0.0)
        assertEquals(30.0, bars.first().volume, 0.0)
    }

    @Test fun requiresCompleteThirtyMinuteWindow() {
        assertEquals(0, LongsAtBottomImpulseAnalysis.aggregateCandles(candles(29), 30).size)
        assertEquals(1, LongsAtBottomImpulseAnalysis.aggregateCandles(candles(30), 30).size)
    }
}
