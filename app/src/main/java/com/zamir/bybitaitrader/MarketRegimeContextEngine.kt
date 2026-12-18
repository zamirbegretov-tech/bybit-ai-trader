package com.zamir.bybitaitrader

import android.content.SharedPreferences
import org.json.JSONObject
import kotlin.math.ln
import kotlin.math.sqrt

data class MarketRegimeContextSnapshot(
    val decision: MarketRegimeDecision,
    val btcChangePct: Double?,
    val ethChangePct: Double?,
    val advancingAltcoinPct: Double?,
    val realizedVolatilityPct: Double?,
    val updatedAtMs: Long
)

/** One shared, freshness-checked market regime source for UI and entry execution. */
object MarketRegimeContextEngine {
    fun evaluate(prefs: SharedPreferences, nowMs: Long = System.currentTimeMillis()): MarketRegimeContextSnapshot {
        val tickers = try { JSONObject(prefs.getString("liveMarketTickers", "{}") ?: "{}") } catch (_: Exception) { JSONObject() }
        fun freshChange(symbol: String): Double? {
            val item = tickers.optJSONObject(symbol) ?: return null
            val age = nowMs - item.optLong("_receivedAt", 0L)
            if (age !in 0L..15_000L) return null
            return item.optString("price24hPcnt").toDoubleOrNull()?.times(100.0)
                ?.takeIf { it.isFinite() }
        }
        val altChanges = mutableListOf<Double>()
        val keys = tickers.keys()
        while (keys.hasNext()) {
            val symbol = keys.next()
            if (!symbol.endsWith("USDT") || symbol in setOf("BTCUSDT", "ETHUSDT", "BNBUSDT", "SOLUSDT")) continue
            val item = tickers.optJSONObject(symbol) ?: continue
            val age = nowMs - item.optLong("_receivedAt", 0L)
            if (age !in 0L..15_000L) continue
            item.optString("price24hPcnt").toDoubleOrNull()?.times(100.0)
                ?.takeIf { it.isFinite() }?.let { altChanges.add(it) }
        }
        val snapshots = try { org.json.JSONArray(prefs.getString("marketSnapshots", "[]")) } catch (_: Exception) { org.json.JSONArray() }
        val volSamples = mutableListOf<Double>()
        for (i in 0 until snapshots.length()) {
            val item = snapshots.optJSONObject(i) ?: continue
            val snapshotAge = nowMs - item.optLong("time", 0L)
            if (snapshotAge !in 0L..7_200_000L) continue
            val closes = item.optJSONArray("closes") ?: continue
            if (closes.length() < 20) continue
            val returns = (1 until closes.length()).mapNotNull { idx ->
                val previous = closes.optDouble(idx - 1)
                val current = closes.optDouble(idx)
                if (previous > 0.0 && current > 0.0) ln(current / previous) else null
            }
            if (returns.size < 18) continue
            val mean = returns.average()
            val variance = returns.map { (it - mean) * (it - mean) }.average()
            val estimate24hPct = sqrt(variance.coerceAtLeast(0.0)) * sqrt(96.0) * 100.0
            if (estimate24hPct.isFinite()) volSamples.add(estimate24hPct)
        }
        val realizedVol = volSamples.sorted().let { if (it.isEmpty()) null else it[it.size / 2] }
        val breadth = if (altChanges.isEmpty()) null else altChanges.count { it > 0.0 }.toDouble() / altChanges.size * 100.0
        val btc = freshChange("BTCUSDT")
        val eth = freshChange("ETHUSDT")
        val decision = MarketRegimeClassifier.classify(MarketRegimeInput(btc, eth, breadth, realizedVol))
        return MarketRegimeContextSnapshot(decision, btc, eth, breadth, realizedVol, nowMs)
    }
}
