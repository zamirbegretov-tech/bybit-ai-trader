package com.zamir.bybitaitrader

import org.junit.Assert.*
import org.junit.Test

class BybitRestOrderBookRecoveryTest {
    @Test fun parsesValidLinearSnapshot() {
        val json = """{"retCode":0,"result":{"s":"BTCUSDT","u":123,"seq":456,"b":[["100.0","2.0"]],"a":[["101.0","3.0"]]}}"""
        val snapshot = BybitRestOrderBookRecovery.parse(json, "BTCUSDT", 10_000L)!!
        assertEquals(123L, snapshot.updateId)
        assertEquals(456L, snapshot.sequence)
        assertEquals(100.0, snapshot.bids.first().price, 0.0)
        assertEquals(101.0, snapshot.asks.first().price, 0.0)
    }

    @Test fun rejectsWrongSymbolAndExchangeErrors() {
        val wrongSymbol = """{"retCode":0,"result":{"s":"ETHUSDT","u":1,"seq":1,"b":[["100","1"]],"a":[["101","1"]]}}"""
        val exchangeError = """{"retCode":10001,"result":{}}"""
        assertNull(BybitRestOrderBookRecovery.parse(wrongSymbol, "BTCUSDT", 10_000L))
        assertNull(BybitRestOrderBookRecovery.parse(exchangeError, "BTCUSDT", 10_000L))
    }

    @Test fun rejectsMalformedOrCrossedSnapshot() {
        val malformed = """{"retCode":0,"result":{"s":"BTCUSDT","u":1,"seq":1,"b":[["bad","1"]],"a":[["101","1"]]}}"""
        assertNull(BybitRestOrderBookRecovery.parse(malformed, "BTCUSDT", 10_000L))
    }
}
