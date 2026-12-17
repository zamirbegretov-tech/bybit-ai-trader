package com.zamir.bybitaitrader

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max

/**
 * Tick-driven paper-position guardian. It is called directly from the existing public
 * Bybit WebSocket callbacks; it does not wait for the next TOP-200 scan and never
 * sends an exchange order.
 */
object PaperPositionGuardian {
    private const val INITIAL_TARGET_PCT = 5.0
    private const val INITIAL_STOP_PCT = 2.0
    private const val POSITION_USD = 300.0
    private const val PERSIST_INTERVAL_MS = 250L
    private val lastPersistAt = ConcurrentHashMap<String, Long>()

    fun onMarketPrice(
        context: Context?,
        symbol: String,
        price: Double,
        exchangeTimestampMs: Long,
        source: String
    ) {
        val app = context?.applicationContext ?: return
        val now = System.currentTimeMillis()
        if (!symbol.matches(Regex("[A-Z0-9]{2,20}USDT")) ||
            !price.isFinite() || price <= 0.0 ||
            !MarketDataFreshness.isTimestampFresh(exchangeTimestampMs, now)) return
        // A delayed ticker/trade event must never roll the mark price backwards.
        if (!MarketEventOrderGuard.accept(symbol, exchangeTimestampMs)) return

        // Share only the short portfolio read/write critical section with the scanner.
        // Network-heavy candidate analysis never blocks live WebSocket protection.
        synchronized(EarlyReversalEngine.portfolioLock) {
            val prefs = app.getSharedPreferences("paper", Context.MODE_PRIVATE)
            val positions = try { JSONArray(prefs.getString("positions", "[]") ?: "[]") }
                catch (_: Exception) { JSONArray() }
            val remaining = JSONArray()
            val history = try { JSONArray(prefs.getString("history", "[]") ?: "[]") }
                catch (_: Exception) { JSONArray() }
            var balance = prefs.getFloat("balance", 3000f).toDouble()
            var daily = prefs.getFloat("daily", 0f).toDouble()
            var found = false
            var changedTrail = false
            var closed = false

            for (i in 0 until positions.length()) {
                val position = positions.optJSONObject(i) ?: continue
                if (position.optString("sym") != symbol) {
                    remaining.put(position)
                    continue
                }
                found = true
                val side = position.optString("side", "LONG")
                val entry = position.optDouble("entry", 0.0)
                if (entry <= 0.0 || side != "LONG") {
                    remaining.put(position)
                    continue
                }

                val currentGain = (price / entry - 1.0) * 100.0
                val previousPeak = position.optDouble("peakGainPct", 0.0)
                val peak = max(previousPeak, currentGain)
                val levels = TrailingProfitPolicy.levels(peak)
                val target = levels?.takeProfitPct ?: INITIAL_TARGET_PCT
                val protected = levels?.stopGainPct ?: -INITIAL_STOP_PCT
                val stopPrice = entry * (1.0 + protected / 100.0)
                val targetPrice = entry * (1.0 + target / 100.0)
                if (levels != null &&
                    (position.optInt("trailingStep", -1) != levels.step ||
                     kotlin.math.abs(position.optDouble("sl") - stopPrice) > entry * 1e-10)) {
                    changedTrail = true
                }

                val exitReason = PaperExitPolicy.exitReason(
                    currentGainPct = currentGain,
                    takeProfitPct = INITIAL_TARGET_PCT,
                    stopLossPct = INITIAL_STOP_PCT,
                    trailingFloorPct = levels?.stopGainPct
                )
                val notional = position.optDouble("notional", POSITION_USD)
                    .takeIf { it.isFinite() && it > 0.0 } ?: POSITION_USD
                val unrealized = notional * currentGain / 100.0
                position.put("peakGainPct", peak)
                    .put("trailingActive", levels != null)
                    .put("trailingStep", levels?.step ?: 0)
                    .put("protectedProfitPct", protected)
                    .put("sl", stopPrice)
                    .put("tp", targetPrice)
                    .put("markPrice", price)
                    .put("markUpdatedAt", now)
                    .put("unrealizedPnl", unrealized)
                    .put("unrealizedPnlPct", currentGain)
                    .put("priceStatus", "LIVE • WebSocket")
                    .put("guardianSource", source)

                if (exitReason != null) {
                    val pnl = unrealized
                    balance += pnl
                    daily += pnl
                    history.put(JSONObject()
                        .put("event", "CLOSE")
                        .put("symbol", symbol)
                        .put("side", side)
                        .put("entry", entry)
                        .put("exit", price)
                        .put("qty", position.optDouble("qty", notional / entry))
                        .put("notional", notional)
                        .put("pnl", pnl)
                        .put("pnlPct", currentGain)
                        .put("exitPct", currentGain)
                        .put("reason", "$exitReason • выход по свежему WebSocket-тику")
                        .put("entryPhase", position.optInt("entryPhase", 0))
                        .put("entryScore", position.optInt("entryScore", 0))
                        .put("entryVolumeRatio", position.optDouble("entryVolumeRatio", 0.0))
                        .put("entryMove5m", position.optDouble("entryMove5m", 0.0))
                        .put("entryMove15m", position.optDouble("entryMove15m", 0.0))
                        .put("source", source)
                        .put("time", now))
                    closed = true
                } else {
                    remaining.put(position)
                }
            }

            if (!found) return
            val previousPersist = lastPersistAt[symbol] ?: 0L
            val shouldPersist = closed || changedTrail || now - previousPersist >= PERSIST_INTERVAL_MS
            if (!shouldPersist) return

            val tickCount = prefs.getLong("guardianTickCount", 0L) + 1L
            val editor = prefs.edit()
                .putString("positions", remaining.toString())
                .putString("history", history.toString())
                .putFloat("balance", balance.toFloat())
                .putFloat("daily", daily.toFloat())
                .putLong("guardianLastTickAt", now)
                .putLong("guardianTickCount", tickCount)
                .putString("guardianLastSymbol", symbol)
                .putString("guardianLastPrice", price.toString())
                .putString("guardianLastSource", source)
                .putString("guardianStatus", if (closed) "Демо-позиция закрыта по защитному уровню" else "LIVE • сопровождение по WebSocket")
            editor.apply()
            lastPersistAt[symbol] = now
        }
    }
}
