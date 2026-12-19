package com.zamir.bybitaitrader

import android.content.Context
import org.json.JSONArray
import java.util.concurrent.atomic.AtomicReference

/** Selects one exchange consistently for scanner, impulse radar and paper-position marks. */
object MarketDataRouter {
    private val selected = AtomicReference("BYBIT")

    fun currentExchange(): String = selected.get()

    fun start(context: Context) {
        BybitPublicStream.start(context)
        BinancePublicStream.start(context)
    }

    /** Keep both public feeds subscribed for cross-exchange spread discovery. */
    fun updateArbitrageSymbols(context: Context, symbols: List<String>) {
        BybitPublicStream.start(context)
        BinancePublicStream.start(context)
        BybitPublicStream.updateSymbols(context, symbols)
        BinancePublicStream.updateSymbols(context, symbols)
    }

    fun selectBybit(context: Context, symbols: List<String>) {
        selected.set("BYBIT")
        BybitPublicStream.start(context)
        BybitPublicStream.updateSymbols(context, symbols)
    }

    fun selectBinance(context: Context, symbols: List<String>) {
        selected.set("BINANCE")
        BinancePublicStream.start(context)
        BinancePublicStream.updateSymbols(context, symbols)
    }

    fun activeSymbols(): List<String> = if (currentExchange() == "BINANCE")
        BinancePublicStream.activeSymbols() else BybitPublicStream.activeSymbols()

    fun liveOrderBookMetrics(symbol: String, nowMs: Long = System.currentTimeMillis()): OrderBookMetrics? =
        liveOrderBookMetricsFor(currentExchange(), symbol, nowMs)

    fun liveMarketIntelligence(symbol: String, nowMs: Long = System.currentTimeMillis()): MarketIntelligenceSnapshot? =
        liveMarketIntelligenceFor(currentExchange(), symbol, nowMs)

    fun liveCandleSeries(symbol: String, nowMs: Long = System.currentTimeMillis()): CandleSeriesSnapshot? =
        liveCandleSeriesFor(currentExchange(), symbol, nowMs)

    fun liveOrderBookMetricsFor(exchange: String, symbol: String, nowMs: Long = System.currentTimeMillis()): OrderBookMetrics? =
        if (exchange == "BINANCE") BinancePublicStream.liveOrderBookMetrics(symbol, nowMs)
        else BybitPublicStream.liveOrderBookMetrics(symbol, nowMs)

    fun liveMarketIntelligenceFor(exchange: String, symbol: String, nowMs: Long = System.currentTimeMillis()): MarketIntelligenceSnapshot? =
        if (exchange == "BINANCE") BinancePublicStream.liveMarketIntelligence(symbol, nowMs)
        else BybitPublicStream.liveMarketIntelligence(symbol, nowMs)

    fun liveCandleSeriesFor(exchange: String, symbol: String, nowMs: Long = System.currentTimeMillis()): CandleSeriesSnapshot? =
        if (exchange == "BINANCE") BinancePublicStream.liveCandleSeries(symbol, nowMs)
        else BybitPublicStream.liveCandleSeries(symbol, nowMs)

    fun stop() {
        BybitPublicStream.stop()
        BinancePublicStream.stop()
    }

    fun publicKlineRows(symbol: String, interval: String, limit: Int): JSONArray {
        if (currentExchange() != "BINANCE") {
            val bybitInterval = when (interval) { "1m" -> "1"; "3m" -> "3"; "5m" -> "5"; "15m" -> "15"; "30m" -> "30"; else -> error("Unsupported interval $interval") }
            return MarketEngine.getPublicApiJson(
                "/v5/market/kline?category=linear&symbol=$symbol&interval=$bybitInterval&limit=$limit"
            ).getJSONObject("result").getJSONArray("list")
        }
        val ascending = BinanceMarketData.klines(symbol, interval, limit)
        return JSONArray().also { out -> for (i in ascending.length() - 1 downTo 0) out.put(ascending.getJSONArray(i)) }
    }
}
