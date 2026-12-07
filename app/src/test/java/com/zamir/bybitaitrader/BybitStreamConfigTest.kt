package com.zamir.bybitaitrader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BybitStreamConfigTest {
    @Test fun topicsContainTickerTradesAndOrderBookForEachSymbol() {
        val topics = BybitStreamConfig.topics(listOf("BTCUSDT", "ETHUSDT"))
        assertEquals(6, topics.size)
        assertTrue(topics.contains("tickers.BTCUSDT"))
        assertTrue(topics.contains("publicTrade.ETHUSDT"))
        assertTrue(topics.contains("orderbook.50.BTCUSDT"))
    }
    @Test fun reconnectBackoffIsExponentialAndBounded() {
        assertEquals(1_000L, BybitStreamConfig.reconnectDelayMs(0))
        assertEquals(2_000L, BybitStreamConfig.reconnectDelayMs(1))
        assertEquals(30_000L, BybitStreamConfig.reconnectDelayMs(5))
        assertEquals(30_000L, BybitStreamConfig.reconnectDelayMs(20))
    }
    @Test fun subscriptionUniverseIsBoundedAndUnique() {
        assertEquals(10, BybitStreamConfig.SYMBOLS.distinct().size)
        assertTrue(BybitStreamConfig.SYMBOLS.all { it.endsWith("USDT") })
        assertEquals(30, BybitStreamConfig.topics(BybitStreamConfig.SYMBOLS).size)
    }
}
