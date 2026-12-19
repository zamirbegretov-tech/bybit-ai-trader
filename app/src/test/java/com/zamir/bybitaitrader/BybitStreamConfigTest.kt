package com.zamir.bybitaitrader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BybitStreamConfigTest {
    @Test fun topicsContainTickerTradesAndOrderBookForEachSymbol() {
        val topics = BybitStreamConfig.topics(listOf("BTCUSDT", "ETHUSDT"))
        assertEquals(8, topics.size)
        assertTrue(topics.contains("tickers.BTCUSDT"))
        assertTrue(topics.contains("publicTrade.ETHUSDT"))
        assertTrue(topics.contains("orderbook.50.BTCUSDT"))
        assertTrue(!topics.contains("allLiquidation.ETHUSDT"))
        assertTrue(topics.contains("kline.1.BTCUSDT"))
        assertTrue(topics.contains("kline.1.ETHUSDT"))
    }
    @Test fun liquidationSideMapsToTheCorrectLiquidatedPosition() {
        assertEquals("LONG", BybitStreamConfig.liquidatedPositionSide("Buy"))
        assertEquals("SHORT", BybitStreamConfig.liquidatedPositionSide("Sell"))
        assertEquals(null, BybitStreamConfig.liquidatedPositionSide("unknown"))
    }
    @Test fun reconnectBackoffIsExponentialAndBounded() {
        assertEquals(1_000L, BybitStreamConfig.reconnectDelayMs(0))
        assertEquals(2_000L, BybitStreamConfig.reconnectDelayMs(1))
        assertEquals(30_000L, BybitStreamConfig.reconnectDelayMs(5))
        assertEquals(30_000L, BybitStreamConfig.reconnectDelayMs(20))
    }
    @Test fun defaultSubscriptionUniverseIsBoundedAndUnique() {
        assertEquals(10, BybitStreamConfig.SYMBOLS.distinct().size)
        assertTrue(BybitStreamConfig.SYMBOLS.all { it.endsWith("USDT") })
        assertEquals(40, BybitStreamConfig.topics(BybitStreamConfig.SYMBOLS).size)
    }
    @Test fun scannerUniverseSupportsTwoHundredSymbolsAndFivePositionSlots() {
        val symbols = (1..240).map { "coin${it}usdt" } + listOf("BTCUSDT", "BTCUSDT", "bad-symbol", "ETHBTC")
        val normalized = BybitStreamConfig.normalizeSymbols(symbols)
        assertEquals(205, normalized.size)
        assertEquals(205, normalized.distinct().size)
        assertTrue(normalized.all { it.matches(Regex("[A-Z0-9]{2,20}USDT")) })
        assertEquals(820, BybitStreamConfig.topics(normalized).size)
    }
    @Test fun liquidationTopicsAreReservedForOpenPositions() {
        val topics = BybitStreamConfig.topics(listOf("BTCUSDT", "ETHUSDT"), listOf("ETHUSDT"))
        assertTrue(topics.contains("allLiquidation.ETHUSDT"))
        assertTrue(!topics.contains("allLiquidation.BTCUSDT"))
    }
    @Test fun emptyOrInvalidUniverseFallsBackToBootstrapSymbols() {
        assertEquals(BybitStreamConfig.DEFAULT_SYMBOLS, BybitStreamConfig.normalizeSymbols(emptyList()))
        assertEquals(BybitStreamConfig.DEFAULT_SYMBOLS, BybitStreamConfig.normalizeSymbols(listOf("BTC-USD", "ETHBTC")))
    }
    @Test fun invalidSymbolsAreFilteredAndDuplicatesRemoved() {
        assertEquals(listOf("BTCUSDT", "ETHUSDT"),
            BybitStreamConfig.normalizeSymbols(listOf(" btcusdt ", "BTCUSDT", "ETHUSDT", "bad-symbol")))
    }
}
