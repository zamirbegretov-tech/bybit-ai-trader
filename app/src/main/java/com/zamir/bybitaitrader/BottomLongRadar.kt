package com.zamir.bybitaitrader

import android.content.Context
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
 * Informational reversal radar. It never creates or submits orders.
 * Binance USD-M public market data only; all unavailable fields remain explicitly unavailable.
 */
object BottomLongRadar {
    private const val BASE = "https://fapi.binance.com"

    data class Candidate(
        val symbol: String,
        val price: Double,
        val change24h: Double,
        val score: Int,
        val status: String,
        val rsi: Double,
        val funding: Double?,
        val oiChangePct: Double?,
        val bidAskRatio: Double?,
        val trigger: Double,
        val invalidation: Double,
        val closes: List<Double>,
        val reasons: List<String>,
        val risks: List<String>
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("symbol", symbol).put("price", price).put("change24h", change24h)
            .put("score", score).put("status", status).put("rsi", rsi)
            .put("funding", funding ?: JSONObject.NULL)
            .put("oiChangePct", oiChangePct ?: JSONObject.NULL)
            .put("bidAskRatio", bidAskRatio ?: JSONObject.NULL)
            .put("trigger", trigger).put("invalidation", invalidation)
            .put("closes", JSONArray(closes))
            .put("reasons", JSONArray(reasons)).put("risks", JSONArray(risks))
            .put("updatedAt", System.currentTimeMillis())
    }

    private fun get(path: String): String {
        val connection = (URL(BASE + path).openConnection() as HttpURLConnection)
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 7000
            connection.readTimeout = 9000
            connection.setRequestProperty("User-Agent", "BybitAITrader-BottomRadar/0.10.6")
            connection.setRequestProperty("Accept", "application/json")
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IllegalStateException("Binance HTTP $code: ${body.take(100)}")
            return body
        } finally {
            connection.disconnect()
        }
    }

    private fun number(value: JSONObject, key: String): Double? =
        value.optString(key).toDoubleOrNull()?.takeIf { it.isFinite() }

    private fun ema(values: List<Double>, period: Int): Double {
        if (values.isEmpty()) return 0.0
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
        if (losses == 0.0) return 100.0
        return 100.0 - 100.0 / (1.0 + gains / max(losses, 1e-12))
    }

    private fun analyze(ticker: JSONObject): Candidate? {
        val symbol = ticker.optString("symbol")
        if (!symbol.endsWith("USDT")) return null
        val price = number(ticker, "lastPrice") ?: return null
        val change = (number(ticker, "priceChangePercent") ?: return null)
        if (price <= 0.0 || change > -2.5 || change < -35.0) return null

        val candles = JSONArray(get("/fapi/v1/klines?symbol=$symbol&interval=15m&limit=80"))
        if (candles.length() < 40) return null
        val closes = mutableListOf<Double>()
        val highs = mutableListOf<Double>()
        val lows = mutableListOf<Double>()
        val volumes = mutableListOf<Double>()
        for (i in 0 until candles.length()) {
            val row = candles.optJSONArray(i) ?: continue
            closes.add(row.optString(4).toDoubleOrNull() ?: continue)
            highs.add(row.optString(2).toDoubleOrNull() ?: continue)
            lows.add(row.optString(3).toDoubleOrNull() ?: continue)
            volumes.add(row.optString(5).toDoubleOrNull() ?: 0.0)
        }
        if (closes.size < 40 || highs.size != closes.size || lows.size != closes.size) return null

        val currentRsi = rsi(closes)
        val fast = ema(closes, 9)
        val slow = ema(closes, 21)
        val recentLow = lows.takeLast(16).minOrNull() ?: price
        val recentHigh = highs.takeLast(4).maxOrNull() ?: price
        val priorHigh = highs.dropLast(1).takeLast(8).maxOrNull() ?: recentHigh
        val candleRange = max(highs.last() - lows.last(), price * 0.0001)
        val lowerWick = min(closes.last(), candles.optJSONArray(candles.length() - 1)?.optString(1)?.toDoubleOrNull() ?: closes.last()) - lows.last()
        val avgVolume = volumes.dropLast(1).takeLast(20).average().coerceAtLeast(1e-12)
        val volumeRatio = volumes.last() / avgVolume
        val low24 = number(ticker, "lowPrice") ?: recentLow
        val distanceFromLow = if (low24 > 0) (price / low24 - 1.0) * 100.0 else 99.0

        val premium = runCatching { JSONObject(get("/fapi/v1/premiumIndex?symbol=$symbol")) }.getOrNull()
        val funding = premium?.let { number(it, "lastFundingRate") }
        val oiHistory = runCatching {
            JSONArray(get("/futures/data/openInterestHist?symbol=$symbol&period=1h&limit=2"))
        }.getOrNull()
        val oiChange = if (oiHistory != null && oiHistory.length() >= 2) {
            val old = number(oiHistory.optJSONObject(0) ?: JSONObject(), "sumOpenInterestValue")
            val fresh = number(oiHistory.optJSONObject(oiHistory.length() - 1) ?: JSONObject(), "sumOpenInterestValue")
            if (old != null && fresh != null && old > 0) (fresh / old - 1.0) * 100.0 else null
        } else null
        val depth = runCatching { JSONObject(get("/fapi/v1/depth?symbol=$symbol&limit=20")) }.getOrNull()
        fun sideTotal(key: String): Double {
            val levels = depth?.optJSONArray(key) ?: return 0.0
            var total = 0.0
            for (i in 0 until levels.length()) {
                val level = levels.optJSONArray(i) ?: continue
                val p = level.optString(0).toDoubleOrNull() ?: continue
                val q = level.optString(1).toDoubleOrNull() ?: continue
                total += p * q
            }
            return total
        }
        val bids = sideTotal("bids")
        val asks = sideTotal("asks")
        val bookRatio = if (asks > 0.0 && bids > 0.0) bids / asks else null

        var score = 0
        val reasons = mutableListOf<String>()
        val risks = mutableListOf<String>()
        if (change <= -5.0) { score += 10; reasons.add("Сильное снижение за 24ч: ${"%.2f".format(Locale.US, change)}%") }
        if (currentRsi <= 32.0) { score += 15; reasons.add("RSI ${"%.1f".format(Locale.US, currentRsi)}: зона перепроданности") }
        else if (currentRsi <= 42.0) { score += 8; reasons.add("RSI ${"%.1f".format(Locale.US, currentRsi)}: давление продавцов ослабевает") }
        if (distanceFromLow in 0.0..2.0) { score += 8; reasons.add("Цена находится рядом с минимумом 24ч") }
        if (volumeRatio >= 1.7) { score += 8; reasons.add("Объём последней 15м свечи выше среднего в ${"%.1f".format(Locale.US, volumeRatio)} раза") }
        if (lowerWick / candleRange >= 0.35) { score += 6; reasons.add("На последней свече заметен нижний фитиль — возможный выкуп снижения") }
        if (closes.last() > closes[closes.lastIndex - 1] && closes.last() > fast) {
            score += 10; reasons.add("Цена вернулась выше EMA9 и последняя свеча закрылась ростом")
        } else risks.add("Разворот цены пока не подтверждён закрытием свечи выше EMA9")
        if (closes.last() > priorHigh) { score += 12; reasons.add("Цена пробила локальный максимум последних свечей") }
        if (funding != null && funding < 0.0) { score += 5; reasons.add("Отрицательный funding: перекос фьючерсного рынка в шорт") }
        if (oiChange != null && oiChange <= -2.0 && change < 0.0) {
            score += 8; reasons.add("Открытый интерес сокращается на фоне падения — возможное закрытие/вымывание позиций")
        }
        if (bookRatio != null && bookRatio >= 1.25) { score += 8; reasons.add("В снимке стакана заявок Bid больше Ask") }
        if (fast < slow) risks.add("EMA9 ниже EMA21: среднесрочная структура ещё медвежья")
        if (bookRatio == null) risks.add("Стакан не получен — дисбаланс Bid/Ask неизвестен")
        if (oiChange == null) risks.add("История открытого интереса недоступна")
        if (funding == null) risks.add("Funding недоступен")
        if (reasons.isEmpty()) reasons.add("Есть сильное снижение, но дополнительные признаки разворота пока слабые")

        val status = when {
            score >= 62 && closes.last() > fast && closes.last() > priorHigh -> "Сильный сигнал"
            score >= 38 && closes.last() > closes[closes.lastIndex - 1] -> "Разворот подтверждается"
            else -> "Наблюдаем"
        }
        val atr = (1 until highs.size).map { i ->
            max(highs[i] - lows[i], max(abs(highs[i] - closes[i - 1]), abs(lows[i] - closes[i - 1])))
        }.takeLast(14).average().coerceAtLeast(price * 0.002)
        return Candidate(
            symbol, price, change, score.coerceIn(0, 100), status, currentRsi,
            funding, oiChange, bookRatio, max(priorHigh, price), max(0.0, recentLow - atr * 0.35),
            closes.takeLast(48), reasons, risks
        )
    }

    fun scan(context: Context): String {
        val tickers = JSONArray(get("/fapi/v1/ticker/24hr"))
        val pool = Executors.newFixedThreadPool(4)
        val candidates = try {
            val tasks = (0 until tickers.length()).mapNotNull { i ->
                val ticker = tickers.optJSONObject(i) ?: return@mapNotNull null
                val turnover = number(ticker, "quoteVolume") ?: 0.0
                val change = number(ticker, "priceChangePercent") ?: 0.0
                if (ticker.optString("symbol").endsWith("USDT") && turnover >= 3_000_000.0 && change <= -2.5 && change >= -35.0) {
                    pool.submit<Candidate?> { runCatching { analyze(ticker) }.getOrNull() }
                } else null
            }
            tasks.mapNotNull { runCatching { it.get() }.getOrNull() }
                .sortedWith(compareByDescending<Candidate> { it.score }.thenBy { it.change24h })
                .take(30)
        } finally {
            pool.shutdownNow()
        }
        val array = JSONArray()
        candidates.forEach { array.put(it.toJson()) }
        context.getSharedPreferences("paper", Context.MODE_PRIVATE).edit()
            .putString("bottomLongCandidates", array.toString())
            .putLong("bottomLongUpdatedAt", System.currentTimeMillis())
            .putString("bottomLongError", "")
            .apply()
        return "Binance Futures: проверено ${tickers.length()} пар • кандидатов: ${candidates.size}"
    }
}
