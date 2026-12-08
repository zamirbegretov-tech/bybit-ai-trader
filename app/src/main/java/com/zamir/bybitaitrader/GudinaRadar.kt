package com.zamir.bybitaitrader

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Gudina is an independent, read-only market radar.
 * It never creates demo or exchange orders and never calls private endpoints.
 */
object GudinaRadar {
    private data class Candle(
        val time: Long, val open: Double, val high: Double,
        val low: Double, val close: Double, val volume: Double
    )

    private data class UniverseItem(
        val symbol: String, val change24h: Double,
        val binanceQuoteVolume: Double, val bybitTurnover: Double
    )

    private fun binance(path: String): String {
        var last: Exception? = null
        for (host in listOf("https://api.binance.com", "https://api1.binance.com", "https://api2.binance.com")) {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(host + path).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 7000
                    readTimeout = 10000
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("User-Agent", "BybitAITrader-Gudina/0.10.6")
                }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code in 200..299) return body
                last = java.io.IOException("Binance HTTP $code: ${body.take(100)}")
                if (code in listOf(403, 404, 451) || code >= 500) continue
                throw last!!
            } catch (e: Exception) {
                last = e
            } finally {
                connection?.disconnect()
            }
        }
        throw IllegalStateException("Нет доступа к публичным данным Binance: ${last?.message ?: "нет ответа"}", last)
    }

    private fun rows(json: JSONObject): JSONArray =
        json.optJSONObject("result")?.optJSONArray("list") ?: JSONArray()

    private fun value(row: JSONArray, index: Int): Double =
        row.optString(index).toDoubleOrNull() ?: 0.0

    private fun ema(values: List<Double>, period: Int): Double {
        if (values.size < period) return values.lastOrNull() ?: 0.0
        val k = 2.0 / (period + 1.0)
        var result = values.take(period).average()
        values.drop(period).forEach { result = it * k + result * (1.0 - k) }
        return result
    }

    private fun rsi(values: List<Double>, period: Int = 14): Double {
        if (values.size <= period) return 50.0
        var gains = 0.0
        var losses = 0.0
        for (i in values.size - period until values.size) {
            val delta = values[i] - values[i - 1]
            if (delta > 0) gains += delta else losses -= delta
        }
        if (losses <= 0.0) return if (gains > 0.0) 100.0 else 50.0
        return 100.0 - 100.0 / (1.0 + gains / losses)
    }

    private fun parseCandles(array: JSONArray): List<Candle> {
        val result = mutableListOf<Candle>()
        // Bybit returns newest first. Exclude index 0 because it may still be forming.
        for (i in array.length() - 1 downTo 1) {
            val row = array.optJSONArray(i) ?: continue
            val candle = Candle(
                row.optString(0).toLongOrNull() ?: 0L,
                value(row, 1), value(row, 2), value(row, 3), value(row, 4), value(row, 5)
            )
            if (candle.time > 0L && candle.close > 0.0 && candle.high >= candle.low) result.add(candle)
        }
        return result
    }

    private fun depth(levels: JSONArray): Double {
        var total = 0.0
        for (i in 0 until min(10, levels.length())) {
            val row = levels.optJSONArray(i) ?: continue
            total += value(row, 1)
        }
        return total
    }

    private fun analyze(item: UniverseItem): JSONObject? {
        val symbol = item.symbol
        val fiveMinute = parseCandles(rows(MarketEngine.getPublicApiJson(
            "/v5/market/kline?category=linear&symbol=$symbol&interval=5&limit=80"
        )))
        if (fiveMinute.size < 35) return null
        if (!MarketDataFreshness.isFresh(
                fiveMinute.last().time, System.currentTimeMillis(), 5L * 60L * 1000L, 2
            )) return null

        val fifteenMinute = parseCandles(rows(MarketEngine.getPublicApiJson(
            "/v5/market/kline?category=linear&symbol=$symbol&interval=15&limit=60"
        )))
        if (fifteenMinute.size < 25 || !MarketDataFreshness.isFresh(
                fifteenMinute.last().time, System.currentTimeMillis(), 15L * 60L * 1000L, 2
            )) return null

        val closes = fiveMinute.map { it.close }
        val price = closes.last()
        val rsiNow = rsi(closes)
        val local = fiveMinute.takeLast(12)
        val swingLow = local.minOf { it.low }
        val swingHigh = local.maxOf { it.high }
        val latest = fiveMinute.last()
        val candleRange = (latest.high - latest.low).coerceAtLeast(price * 0.000001)
        val lowerWickRatio = (min(latest.open, latest.close) - latest.low).coerceAtLeast(0.0) / candleRange
        val reclaim = price >= swingLow * 1.003 && price > closes[closes.lastIndex - 1] && lowerWickRatio >= 0.20
        val volumeBase = fiveMinute.dropLast(3).takeLast(20).map { it.volume }.average().coerceAtLeast(0.000001)
        val volumeRecent = fiveMinute.takeLast(3).map { it.volume }.average()
        val volumeRatio = volumeRecent / volumeBase
        val oneHourAgo = closes.getOrNull((closes.size - 13).coerceAtLeast(0)) ?: price
        val fourHoursAgo = closes.getOrNull((closes.size - 49).coerceAtLeast(0)) ?: price
        val change1h = if (oneHourAgo > 0.0) (price / oneHourAgo - 1.0) * 100.0 else 0.0
        val change4h = if (fourHoursAgo > 0.0) (price / fourHoursAgo - 1.0) * 100.0 else 0.0

        val fifteenCloses = fifteenMinute.map { it.close }
        val emaFast15 = ema(fifteenCloses, 9)
        val emaSlow15 = ema(fifteenCloses, 21)
        val recovering15m = emaFast15 > emaSlow15 && fifteenCloses.last() >= emaFast15

        var bookImbalance = 0.0
        var spreadPct = 99.0
        try {
            val book = MarketEngine.getPublicApiJson(
                "/v5/market/orderbook?category=linear&symbol=$symbol&limit=50"
            ).optJSONObject("result") ?: JSONObject()
            val bids = book.optJSONArray("b") ?: JSONArray()
            val asks = book.optJSONArray("a") ?: JSONArray()
            val bidDepth = depth(bids)
            val askDepth = depth(asks)
            val bid = value(bids.optJSONArray(0) ?: JSONArray(), 0)
            val ask = value(asks.optJSONArray(0) ?: JSONArray(), 0)
            val mid = (bid + ask) / 2.0
            if (mid > 0.0 && bidDepth + askDepth > 0.0) {
                bookImbalance = (bidDepth - askDepth) / (bidDepth + askDepth)
                spreadPct = (ask - bid) / mid * 100.0
            }
        } catch (_: Exception) { }

        var tradeImbalance = 0.0
        try {
            val trades = rows(MarketEngine.getPublicApiJson(
                "/v5/market/recent-trade?category=linear&symbol=$symbol&limit=100"
            ))
            var buys = 0.0
            var sells = 0.0
            for (i in 0 until trades.length()) {
                val trade = trades.optJSONObject(i) ?: continue
                val quantity = trade.optString("size").toDoubleOrNull() ?: 0.0
                if (trade.optString("side") == "Buy") buys += quantity else sells += quantity
            }
            if (buys + sells > 0.0) tradeImbalance = (buys - sells) / (buys + sells)
        } catch (_: Exception) { }

        var oiChangePct = 0.0
        try {
            val oi = rows(MarketEngine.getPublicApiJson(
                "/v5/market/open-interest?category=linear&symbol=$symbol&intervalTime=5min&limit=2"
            ))
            if (oi.length() >= 2) {
                val newest = oi.optJSONObject(0)?.optString("openInterest")?.toDoubleOrNull() ?: 0.0
                val older = oi.optJSONObject(1)?.optString("openInterest")?.toDoubleOrNull() ?: 0.0
                if (older > 0.0) oiChangePct = (newest / older - 1.0) * 100.0
            }
        } catch (_: Exception) { }

        var funding = 0.0
        try {
            val fundingRows = rows(MarketEngine.getPublicApiJson(
                "/v5/market/funding/history?category=linear&symbol=$symbol&limit=1"
            ))
            funding = fundingRows.optJSONObject(0)?.optString("fundingRate")?.toDoubleOrNull() ?: 0.0
        } catch (_: Exception) { }

        val falling = item.change24h <= -6.0 || change1h <= -3.0 || change4h <= -5.0
        val rising = item.change24h >= 8.0 || change1h >= 3.0 || change4h >= 5.0
        var score = 0
        val reasons = mutableListOf<String>()
        if (item.change24h <= -10.0) { score += 20; reasons.add("Сильное падение за 24 часа") }
        else if (item.change24h <= -6.0) { score += 15; reasons.add("Заметное падение за 24 часа") }
        if (rsiNow <= 30.0) { score += 15; reasons.add("RSI в зоне сильной перепроданности") }
        else if (rsiNow <= 35.0) { score += 10; reasons.add("RSI показывает перепроданность") }
        if (volumeRatio >= 2.5) { score += 15; reasons.add("Объём вырос более чем в 2,5 раза") }
        else if (volumeRatio >= 1.7) { score += 10; reasons.add("Объём заметно выше среднего") }
        if (reclaim) { score += 15; reasons.add("Появился откуп от локального минимума") }
        if (bookImbalance >= 0.12) { score += 10; reasons.add("В стакане перевес заявок покупателей") }
        if (tradeImbalance >= 0.10) { score += 10; reasons.add("В последних сделках преобладают покупки") }
        if (falling && oiChangePct <= -1.5) { score += 10; reasons.add("Открытый интерес снижается вместе с падением цены") }
        if (funding < 0.0) { score += 5; reasons.add("Funding отрицательный") }
        if (recovering15m) { score += 10; reasons.add("Структура 15m начала восстанавливаться") }
        if (spreadPct > 0.15) { score -= 15; reasons.add("Широкий спред снижает качество сигнала") }
        score = score.coerceIn(0, 100)

        val status = classifyStatus(falling, score, reclaim, recovering15m, bookImbalance, tradeImbalance, spreadPct)
        val kind = when {
            falling -> "BOTTOM"
            rising -> "MOMENTUM_UP"
            else -> "VOLATILITY"
        }
        if (reasons.isEmpty()) reasons.add("Резкое движение замечено, но разворот пока не подтверждён")
        if (oiChangePct <= -1.5 && falling) reasons.add("Возможное сокращение плечевых позиций; это не доказывает ликвидацию LONG")
        if (kind == "MOMENTUM_UP") reasons.add("Сильное движение вверх: не рекомендуется догонять цену без нового сетапа")

        return JSONObject()
            .put("symbol", symbol)
            .put("kind", kind)
            .put("status", status)
            .put("score", score)
            .put("price", price)
            .put("change24h", item.change24h)
            .put("change1h", change1h)
            .put("change4h", change4h)
            .put("rsi", rsiNow)
            .put("volumeRatio", volumeRatio)
            .put("openInterestChange", oiChangePct)
            .put("funding", funding)
            .put("bookImbalance", bookImbalance)
            .put("tradeImbalance", tradeImbalance)
            .put("spreadPct", spreadPct)
            .put("swingLow", swingLow)
            .put("swingHigh", swingHigh)
            .put("confirmationPrice", swingHigh * 1.001)
            .put("invalidationPrice", swingLow * 0.995)
            .put("target10", price * 1.10)
            .put("target30", price * 1.30)
            .put("target50", price * 1.50)
            .put("reasons", JSONArray(reasons.distinct()))
            .put("closes", JSONArray(closes.takeLast(48)))
            .put("scannedAt", System.currentTimeMillis())
            .put("sources", "Binance Spot + Bybit Linear public market data")
    }

    fun classifyStatus(
        falling: Boolean,
        score: Int,
        reclaim: Boolean,
        recovering15m: Boolean,
        bookImbalance: Double,
        tradeImbalance: Double,
        spreadPct: Double
    ): String = when {
        falling && score >= 70 && reclaim && recovering15m &&
            (bookImbalance >= 0.08 || tradeImbalance >= 0.08) && spreadPct <= 0.15 -> "STRONG"
        falling && score >= 45 && reclaim -> "CONFIRMING"
        else -> "OBSERVE"
    }

    fun scan(): JSONObject {
        val startedAt = System.currentTimeMillis()
        return try {
            val binanceRows = JSONArray(binance("/api/v3/ticker/24hr"))
            val binanceMap = HashMap<String, Pair<Double, Double>>()
            for (i in 0 until binanceRows.length()) {
                val row = binanceRows.optJSONObject(i) ?: continue
                val symbol = row.optString("symbol")
                if (!symbol.endsWith("USDT")) continue
                val base = symbol.removeSuffix("USDT")
                if (base in setOf("USDC", "BUSD", "FDUSD", "TUSD", "USDP", "DAI", "USDE", "USDS")) continue
                val quoteVolume = row.optString("quoteVolume").toDoubleOrNull() ?: 0.0
                val change = row.optString("priceChangePercent").toDoubleOrNull() ?: 0.0
                if (quoteVolume >= 1_000_000.0) binanceMap[symbol] = change to quoteVolume
            }

            val bybitRows = rows(MarketEngine.getPublicApiJson("/v5/market/tickers?category=linear"))
            val candidates = mutableListOf<UniverseItem>()
            for (i in 0 until bybitRows.length()) {
                val row = bybitRows.optJSONObject(i) ?: continue
                val symbol = row.optString("symbol")
                val binance = binanceMap[symbol] ?: continue
                val turnover = row.optString("turnover24h").toDoubleOrNull() ?: 0.0
                if (!symbol.endsWith("USDT") || turnover < 1_000_000.0) continue
                val change = row.optString("price24hPcnt").toDoubleOrNull()?.times(100.0) ?: binance.first
                val rangeHigh = row.optString("highPrice24h").toDoubleOrNull() ?: 0.0
                val rangeLow = row.optString("lowPrice24h").toDoubleOrNull() ?: 0.0
                val rangePct = if (rangeLow > 0.0) (rangeHigh / rangeLow - 1.0) * 100.0 else 0.0
                if (change <= -6.0 || change >= 8.0 || rangePct >= 12.0) {
                    candidates.add(UniverseItem(symbol, change, binance.second, turnover))
                }
            }

            val selected = candidates.sortedByDescending {
                max(it.binanceQuoteVolume, it.bybitTurnover)
            }.take(15)
            val pool = Executors.newFixedThreadPool(3)
            val futures = selected.map { item -> pool.submit<JSONObject?> { try { analyze(item) } catch (_: Exception) { null } } }
            val results = futures.mapNotNull { try { it.get() } catch (_: Exception) { null } }
            pool.shutdown()
            val sorted = results.sortedWith(
                compareByDescending<JSONObject> { it.optString("status") == "STRONG" }
                    .thenByDescending { it.optInt("score") }
                    .thenBy { it.optDouble("change24h") }
            )
            val array = JSONArray()
            sorted.forEach { array.put(it) }
            JSONObject()
                .put("scannedAt", System.currentTimeMillis())
                .put("durationMs", System.currentTimeMillis() - startedAt)
                .put("universeSize", candidates.size)
                .put("analyzed", results.size)
                .put("candidates", array)
                .put("error", if (selected.isNotEmpty() && results.isEmpty()) "Не удалось получить свежие свечи и подтверждающие данные по кандидатам" else "")
        } catch (e: Exception) {
            JSONObject()
                .put("scannedAt", System.currentTimeMillis())
                .put("durationMs", System.currentTimeMillis() - startedAt)
                .put("universeSize", 0)
                .put("analyzed", 0)
                .put("candidates", JSONArray())
                .put("error", e.message ?: "Не удалось обновить Gudina")
        }
    }
}
