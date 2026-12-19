package com.zamir.bybitaitrader

import org.junit.Assert.*
import org.junit.Test

class CrossExchangeArbitrageTest {
    private fun book(bid: Double, ask: Double, time: Long = 10_000L) = OrderBookMetrics(
        bestBid = bid, bestAsk = ask, spreadPct = (ask - bid) / ((ask + bid) / 2.0) * 100.0,
        bidDepth = 100.0, askDepth = 100.0, imbalance = 0.0, microprice = (bid + ask) / 2.0,
        updateId = 1L, sequence = 1L, updatedAtMs = time
    )

    @Test fun findsOnlyExecutableNetPositiveDirection() {
        val signal = CrossExchangeArbitrage.evaluate(
            "ABCUSDT", bybit = book(100.0, 100.1), binance = book(101.0, 101.1),
            nowMs = 10_500L, feeBpsPerLeg = 2.0, slippageBpsPerLeg = 1.0,
            minNetEdgePct = 0.05
        )
        assertNotNull(signal)
        assertEquals("BYBIT", signal!!.buyExchange)
        assertEquals("BINANCE", signal.sellExchange)
        assertTrue(signal.netEdgePct > 0.05)
    }

    @Test fun rejectsSpreadThatDisappearsAfterFeesAndSlippage() {
        assertNull(CrossExchangeArbitrage.evaluate(
            "ABCUSDT", book(100.0, 100.0 + 0.02), book(100.03, 100.05),
            10_500L, feeBpsPerLeg = 5.0, slippageBpsPerLeg = 3.0,
            minNetEdgePct = 0.08
        ))
    }

    @Test fun rejectsStaleOrMissingBooks() {
        assertNull(CrossExchangeArbitrage.evaluate("ABCUSDT", book(100.0, 100.1, 7_000L), book(101.0, 101.1), 10_000L))
        assertNull(CrossExchangeArbitrage.evaluate("ABCUSDT", book(100.0, 100.1), null, 10_000L))
    }

    @Test fun rejectsInvalidSymbolAndCrossedBook() {
        assertNull(CrossExchangeArbitrage.evaluate("BTC", book(100.0, 100.1), book(101.0, 101.1), 10_000L))
        assertNull(CrossExchangeArbitrage.evaluate("ABCUSDT", book(101.0, 100.0), book(101.0, 101.1), 10_000L))
    }
}
