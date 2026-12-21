package com.zamir.bybitaitrader

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min

/**
 * Descriptive impulse/retracement study for the 30 most active eligible Bybit USDT altcoin perps.
 * Uses completed 5m candles only. Results are historical observations, not a profit guarantee.
 */
object ImpulseStatisticsEngine {
    private const val CACHE_TTL_MS = 30L * 60L * 1000L
    private const val ROUND_TRIP_COST_PCT = 0.20

    data class Bar(val time: Long, val high: Double, val low: Double, val close: Double)
    data class DirectionStats(
        val count: Int,
        val avgImpulse: Double,
        val medianImpulse: Double,
        val p75Impulse: Double,
        val medianRetrace: Double,
        val medianMinutesToPeak: Double,
        val medianMinutesToRetrace: Double
    )
    data class CoinStats(
        val symbol: String,
        val turnover: Double,
        val bars: Int,
        val up: DirectionStats,
        val down: DirectionStats,
        val spreadPct: Double
    )

    private data class Event(val impulse: Double, val retrace: Double, val toPeak: Double, val toRetrace: Double)

    private fun percentile(values: List<Double>, p: Double): Double {
        if (values.isEmpty()) return 0.0
        val sorted = values.sorted()
        val index = ((sorted.size - 1) * p).toInt().coerceIn(0, sorted.lastIndex)
        return sorted[index]
    }

    private fun summarize(events: List<Event>): DirectionStats = DirectionStats(
        count = events.size,
        avgImpulse = events.map { it.impulse }.average().takeIf { it.isFinite() } ?: 0.0,
        medianImpulse = percentile(events.map { it.impulse }, 0.50),
        p75Impulse = percentile(events.map { it.impulse }, 0.75),
        medianRetrace = percentile(events.map { it.retrace }, 0.50),
        medianMinutesToPeak = percentile(events.map { it.toPeak }, 0.50) * 5.0,
        medianMinutesToRetrace = percentile(events.map { it.toRetrace }, 0.50) * 5.0
    )

    private fun analyzeBars(symbol: String, turnover: Double, spreadPct: Double, bars: List<Bar>): CoinStats {
        val upEvents = ArrayList<Event>()
        val downEvents = ArrayList<Event>()
        var i = 3
        while (i < bars.size - 13) {
            val baseLow = bars.subList(i - 3, i + 1).minOf { it.low }
            val baseHigh = bars.subList(i - 3, i + 1).maxOf { it.high }
            val forwardEnd = min(bars.lastIndex, i + 6)
            val future = bars.subList(i + 1, forwardEnd + 1)

            val peakBar = future.indices.maxByOrNull { future[it].high } ?: 0
            val peak = future[peakBar].high
            val upImpulse = (peak / baseLow - 1.0) * 100.0
            if (upImpulse >= 0.40) {
                val peakIndex = i + 1 + peakBar
                val retraceEnd = min(bars.lastIndex, peakIndex + 6)
                val afterPeak = bars.subList(peakIndex, retraceEnd + 1)
                val troughOffset = afterPeak.indices.minByOrNull { afterPeak[it].low } ?: 0
                val trough = afterPeak[troughOffset].low
                val retrace = (peak - trough) / peak * 100.0
                upEvents.add(Event(upImpulse, retrace, (peakIndex - i).toDouble(), troughOffset.toDouble()))
            }

            val troughBar = future.indices.minByOrNull { future[it].low } ?: 0
            val trough = future[troughBar].low
            val downImpulse = (baseHigh / trough - 1.0) * 100.0
            if (downImpulse >= 0.40) {
                val troughIndex = i + 1 + troughBar
                val retraceEnd = min(bars.lastIndex, troughIndex + 6)
                val afterTrough = bars.subList(troughIndex, retraceEnd + 1)
                val reboundOffset = afterTrough.indices.maxByOrNull { afterTrough[it].high } ?: 0
                val rebound = afterTrough[reboundOffset].high
                val retrace = (rebound / trough - 1.0) * 100.0
                downEvents.add(Event(downImpulse, retrace, (troughIndex - i).toDouble(), reboundOffset.toDouble()))
            }
            // Avoid counting every adjacent candle as a separate impulse.
            i += 6
        }
        return CoinStats(symbol, turnover, bars.size, summarize(upEvents), summarize(downEvents), spreadPct)
    }

    private fun fetchBars(symbol: String): List<Bar> {
        val rows = MarketEngine.getPublicApiJson(
            "/v5/market/kline?category=linear&symbol=$symbol&interval=5&limit=1000"
        ).getJSONObject("result").getJSONArray("list")
        val out = ArrayList<Bar>(rows.length())
        // Bybit returns newest first. Reverse to chronological order and omit the still-forming newest bar.
        for (i in rows.length() - 1 downTo 1) {
            val row = rows.getJSONArray(i)
            val time = row.optString(0).toLongOrNull() ?: continue
            val high = row.optString(2).toDoubleOrNull() ?: continue
            val low = row.optString(3).toDoubleOrNull() ?: continue
            val close = row.optString(4).toDoubleOrNull() ?: continue
            if (high > 0.0 && low > 0.0 && close > 0.0 && high >= low) out.add(Bar(time, high, low, close))
        }
        return out
    }

    private fun top30(context: Context): List<Triple<String, Double, Double>> {
        val prefs = context.getSharedPreferences("paper", Context.MODE_PRIVATE)
        val allowed = try {
            val a = JSONArray(prefs.getString("marketDataSymbols", "[]") ?: "[]")
            (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() && !ActiveAltcoinUniverse.EXCLUDED_SYMBOLS.contains(it) }.toSet()
        } catch (_: Exception) { emptySet() }
        require(allowed.isNotEmpty()) { "Сначала дождись основного сканирования рынка TOP-200." }
        val tickers = MarketEngine.getPublicApiJson("/v5/market/tickers?category=linear")
            .getJSONObject("result").getJSONArray("list")
        val ranked = (0 until tickers.length()).mapNotNull { index ->
            val t = tickers.getJSONObject(index)
            val symbol = t.optString("symbol")
            if (!allowed.contains(symbol)) return@mapNotNull null
            val turnover = t.optString("turnover24h").toDoubleOrNull() ?: 0.0
            val bid = t.optString("bid1Price").toDoubleOrNull() ?: 0.0
            val ask = t.optString("ask1Price").toDoubleOrNull() ?: 0.0
            if (turnover < ActiveAltcoinUniverse.MIN_TURNOVER_24H_USDT || bid <= 0.0 || ask < bid) return@mapNotNull null
            val mid = (bid + ask) / 2.0
            val spread = if (mid > 0.0) (ask - bid) / mid * 100.0 else 999.0
            if (spread > ActiveAltcoinUniverse.MAX_UNIVERSE_SPREAD_PCT) null else Triple(symbol, turnover, spread)
        }.sortedByDescending { it.second }.take(30)
        require(ranked.size >= 5) { "Bybit вернул только ${ranked.size} подходящих активных альткоинов." }
        return ranked
    }

    fun scan(context: Context, force: Boolean = false): JSONObject {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences("paper", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val previousAt = prefs.getLong("impulseStatsUpdatedAt", 0L)
        if (!force && previousAt > 0L && now - previousAt < CACHE_TTL_MS) {
            return JSONObject(prefs.getString("impulseStatsReport", "{}") ?: "{}")
        }
        val universe = top30(app)
        val pool = Executors.newFixedThreadPool(4)
        val futures = universe.map { item ->
            pool.submit<CoinStats?> {
                try {
                    val bars = fetchBars(item.first)
                    if (bars.size < 100) null else analyzeBars(item.first, item.second, item.third, bars)
                } catch (_: Exception) { null }
            }
        }
        val results = futures.mapNotNull { try { it.get(45, TimeUnit.SECONDS) } catch (_: Exception) { null } }
        pool.shutdownNow()
        val report = JSONObject()
            .put("updatedAt", System.currentTimeMillis())
            .put("universeSize", universe.size)
            .put("analyzed", results.size)
            .put("sampleBars", results.minOfOrNull { it.bars } ?: 0)
            .put("sampleDays", (results.minOfOrNull { it.bars } ?: 0) * 5.0 / 288.0)
            .put("assumedRoundTripCostPct", ROUND_TRIP_COST_PCT)
            .put("method", "Свечи 5м; только закрытые бары; импульс от локального экстремума за 4 бара к экстремуму следующих 6 баров; откат измеряется в следующие 6 баров; соседние события прореживаются.")
        val coins = JSONArray()
        results.sortedByDescending { it.turnover }.forEach { c ->
            fun direction(s: DirectionStats) = JSONObject()
                .put("count", s.count).put("avgImpulse", s.avgImpulse)
                .put("medianImpulse", s.medianImpulse).put("p75Impulse", s.p75Impulse)
                .put("medianRetrace", s.medianRetrace)
                .put("medianMinutesToPeak", s.medianMinutesToPeak)
                .put("medianMinutesToRetrace", s.medianMinutesToRetrace)
                .put("estimatedConservativeNetCapture", max(0.0, s.medianImpulse * 0.45 - ROUND_TRIP_COST_PCT))
            coins.put(JSONObject().put("symbol", c.symbol).put("turnover24h", c.turnover)
                .put("bars", c.bars).put("spreadPct", c.spreadPct)
                .put("up", direction(c.up)).put("down", direction(c.down)))
        }
        report.put("coins", coins)
        prefs.edit().putString("impulseStatsReport", report.toString())
            .putLong("impulseStatsUpdatedAt", report.optLong("updatedAt")).apply()
        return report
    }

    fun read(context: Context): JSONObject = try {
        JSONObject(context.applicationContext.getSharedPreferences("paper", Context.MODE_PRIVATE)
            .getString("impulseStatsReport", "{}") ?: "{}")
    } catch (_: Exception) { JSONObject() }
}
