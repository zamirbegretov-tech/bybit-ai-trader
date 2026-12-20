package com.zamir.aiarbitrage

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.min

data class Level(val price: Double, val quantity: Double)
data class OrderBook(val bids: List<Level>, val asks: List<Level>, val receivedAtMs: Long)
data class ArbitrageSignal(
    val symbol: String,
    val buyExchange: String,
    val sellExchange: String,
    val buyVwap: Double,
    val sellVwap: Double,
    val quantity: Double,
    val buyCost: Double,
    val sellProceeds: Double,
    val fees: Double,
    val netPnlUsd: Double,
    val netEdgePct: Double,
    val bookAgeMs: Long,
    val detectedAtMs: Long
)

class ArbitrageEngine(
    private val feeRatePerLeg: Double = 0.001,
    private val tradeNotionalUsd: Double = 25.0,
    private val minimumNetEdgePct: Double = 0.05,
    private val maximumBookAgeMs: Long = 2_000L
) {
    companion object {
        private const val BINANCE = "https://api.binance.com"
        private const val BYBIT = "https://api.bybit.com"
        private const val OKX = "https://www.okx.com"
        private const val MAX_SYMBOLS = 20
    }

    fun scan(): List<ArbitrageSignal> {
        return scanFromPublicMarkets()
    }

    private fun scanFromPublicMarkets(): List<ArbitrageSignal> {
        val binanceTickers = fetchArray(BINANCE + "/api/v3/ticker/24hr")
        val bybitTickers = fetchJson(BYBIT + "/v5/market/tickers?category=spot")
            .getJSONObject("result").getJSONArray("list")
        val bybitTurnover = HashMap<String, Double>()
        for (i in 0 until bybitTickers.length()) {
            val item = bybitTickers.getJSONObject(i)
            val symbol = item.optString("symbol")
            if (symbol.endsWith("USDT")) bybitTurnover[symbol] = item.optString("turnover24h").toDoubleOrNull() ?: 0.0
        }
        val okxTurnover = HashMap<String, Double>()
        val okxTickers = runCatching {
            fetchJson(OKX + "/api/v5/market/tickers?instType=SPOT").getJSONArray("data")
        }.getOrNull()
        if (okxTickers != null) {
            for (i in 0 until okxTickers.length()) {
                val item = okxTickers.getJSONObject(i)
                val instrument = item.optString("instId")
                if (instrument.endsWith("-USDT")) {
                    val symbol = instrument.replace("-", "")
                    okxTurnover[symbol] = item.optString("volCcy24h").toDoubleOrNull() ?: 0.0
                }
            }
        }
        val universe = ArrayList<Pair<String, Double>>()
        for (i in 0 until binanceTickers.length()) {
            val item = binanceTickers.getJSONObject(i)
            val symbol = item.optString("symbol")
            if (!symbol.endsWith("USDT")) continue
            val binanceVolume = item.optString("quoteVolume").toDoubleOrNull() ?: 0.0
            val bybitVolume = bybitTurnover[symbol] ?: 0.0
            val okxVolume = okxTurnover[symbol] ?: 0.0
            val eligibleVolumes = listOf(binanceVolume, bybitVolume, okxVolume).filter { it >= 2_000_000.0 }
            if (eligibleVolumes.size >= 2) universe.add(symbol to eligibleVolumes.minOrNull()!!) 
        }
        val results = ArrayList<ArbitrageSignal>()
        for ((symbol, _) in universe.sortedByDescending { it.second }.take(MAX_SYMBOLS)) {
            try {
                val books = listOfNotNull(
                    runCatching { "BINANCE" to fetchBinanceBook(symbol) }.getOrNull(),
                    runCatching { "BYBIT" to fetchBybitBook(symbol) }.getOrNull(),
                    runCatching { "OKX" to fetchOkxBook(symbol) }.getOrNull()
                )
                if (books.size < 2) continue
                val now = System.currentTimeMillis()
                val age = books.maxOf { now - it.second.receivedAtMs }
                if (age !in 0..maximumBookAgeMs) continue
                for (buyIndex in books.indices) {
                    for (sellIndex in books.indices) {
                        if (buyIndex == sellIndex) continue
                        evaluateDirection(
                            symbol, books[buyIndex].first, books[buyIndex].second,
                            books[sellIndex].first, books[sellIndex].second, age, now
                        )?.let(results::add)
                    }
                }
            } catch (_: Exception) {
                // Unsupported or unavailable markets are skipped, never filled with guessed data.
            }
        }
        return results.sortedByDescending { it.netPnlUsd }
    }

    private fun evaluateDirection(
        symbol: String, buyExchange: String, buyBook: OrderBook,
        sellExchange: String, sellBook: OrderBook, age: Long, now: Long
    ): ArbitrageSignal? {
        val buy = buyForQuote(buyBook.asks, tradeNotionalUsd) ?: return null
        val sell = sellForBase(sellBook.bids, buy.quantity) ?: return null
        val fees = (buy.cost + sell.proceeds) * feeRatePerLeg
        val net = sell.proceeds - buy.cost - fees
        val edge = net / buy.cost * 100.0
        if (net <= 0.0 || edge < minimumNetEdgePct) return null
        return ArbitrageSignal(
            symbol, buyExchange, sellExchange, buy.vwap, sell.vwap, buy.quantity,
            buy.cost, sell.proceeds, fees, net, edge, age, now
        )
    }

    private data class Fill(val quantity: Double, val costOrProceeds: Double, val vwap: Double) {
        val cost: Double get() = costOrProceeds
        val proceeds: Double get() = costOrProceeds
    }

    private fun buyForQuote(levels: List<Level>, quoteAmount: Double): Fill? {
        var remaining = quoteAmount
        var quantity = 0.0
        var spent = 0.0
        for (level in levels) {
            if (level.price <= 0.0 || level.quantity <= 0.0) continue
            val takeValue = min(remaining, level.price * level.quantity)
            val takeQty = takeValue / level.price
            quantity += takeQty
            spent += takeValue
            remaining -= takeValue
            if (remaining <= 0.00000001) break
        }
        if (remaining > 0.00000001 || quantity <= 0.0) return null
        return Fill(quantity, spent, spent / quantity)
    }

    private fun sellForBase(levels: List<Level>, baseAmount: Double): Fill? {
        var remaining = baseAmount
        var quantity = 0.0
        var proceeds = 0.0
        for (level in levels) {
            if (level.price <= 0.0 || level.quantity <= 0.0) continue
            val takeQty = min(remaining, level.quantity)
            quantity += takeQty
            proceeds += takeQty * level.price
            remaining -= takeQty
            if (remaining <= 0.0000000001) break
        }
        if (remaining > 0.0000000001 || quantity <= 0.0) return null
        return Fill(quantity, proceeds, proceeds / quantity)
    }

    private fun fetchBinanceBook(symbol: String): OrderBook {
        val json = fetchJson(BINANCE + "/api/v3/depth?symbol=" + symbol + "&limit=20")
        return OrderBook(parseLevels(json.getJSONArray("bids")), parseLevels(json.getJSONArray("asks")), System.currentTimeMillis())
    }

    private fun fetchBybitBook(symbol: String): OrderBook {
        val json = fetchJson(BYBIT + "/v5/market/orderbook?category=spot&symbol=" + symbol + "&limit=50")
            .getJSONObject("result")
        return OrderBook(parseLevels(json.getJSONArray("b")), parseLevels(json.getJSONArray("a")), System.currentTimeMillis())
    }

    private fun fetchOkxBook(symbol: String): OrderBook {
        val instrument = symbol.removeSuffix("USDT") + "-USDT"
        val json = fetchJson(OKX + "/api/v5/market/books?instId=" + instrument + "&sz=20")
            .getJSONArray("data").getJSONObject(0)
        return OrderBook(
            parseLevels(json.getJSONArray("bids")),
            parseLevels(json.getJSONArray("asks")),
            System.currentTimeMillis()
        )
    }

    private fun parseLevels(array: JSONArray): List<Level> = (0 until array.length()).mapNotNull { i ->
        val row = array.optJSONArray(i) ?: return@mapNotNull null
        val price = row.optString(0).toDoubleOrNull() ?: return@mapNotNull null
        val quantity = row.optString(1).toDoubleOrNull() ?: return@mapNotNull null
        if (price > 0.0 && quantity > 0.0) Level(price, quantity) else null
    }

    private fun fetchArray(address: String): JSONArray {
        val connection = openConnection(address)
        try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream.bufferedReader().use { it.readText() }
            if (code !in 200..299) error("HTTP " + code)
            return JSONArray(body)
        } finally { connection.disconnect() }
    }

    private fun fetchJson(address: String): JSONObject {
        val connection = openConnection(address)
        try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream.bufferedReader().use { it.readText() }
            if (code !in 200..299) error("HTTP " + code)
            return JSONObject(body)
        } finally { connection.disconnect() }
    }

    private fun openConnection(address: String): HttpURLConnection =
        (URL(address).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 2_500
            readTimeout = 2_500
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "AI-Arbitrage-Android/0.1")
        }
}
