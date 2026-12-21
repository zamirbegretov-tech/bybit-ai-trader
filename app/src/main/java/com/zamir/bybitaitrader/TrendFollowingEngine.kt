package com.zamir.bybitaitrader

import android.content.Context
import org.json.JSONObject
import java.util.Locale

/** BTC market-regime filter shared by foreground scanning and the paper entry engine. */
object TrendFollowingEngine {
    data class Snapshot(
        val direction: String, val strength: Int, val price: Double,
        val ema15Fast: Double, val ema15Slow: Double, val ema1hFast: Double, val ema1hSlow: Double,
        val ema4hFast: Double, val ema4hSlow: Double, val rsi15: Double,
        val updatedAt: Long, val reason: String, val error: String = ""
    )

    private fun closes(symbol: String, interval: String): List<Double> {
        val rows = MarketDataRouter.publicKlineRows(symbol, interval, 100)
        val out = ArrayList<Double>(rows.length())
        for (i in rows.length() - 1 downTo 0) {
            val close = rows.getJSONArray(i).getString(4).toDoubleOrNull() ?: continue
            if (close.isFinite() && close > 0.0) out.add(close)
        }
        return out
    }

    private fun ema(values: List<Double>, period: Int): Double {
        if (values.size < period) return Double.NaN
        val k = 2.0 / (period + 1.0)
        var value = values.take(period).average()
        values.drop(period).forEach { value = it * k + value * (1.0 - k) }
        return value
    }

    private fun rsi(values: List<Double>, period: Int = 14): Double {
        if (values.size <= period) return Double.NaN
        var gain = 0.0; var loss = 0.0
        for (i in values.size - period until values.size) {
            val delta = values[i] - values[i - 1]
            if (delta > 0.0) gain += delta else loss -= delta
        }
        if (loss <= 0.0) return 100.0
        return 100.0 - 100.0 / (1.0 + gain / loss)
    }

    @Synchronized
    fun refresh(context: Context): Snapshot {
        val prefs = context.applicationContext.getSharedPreferences("paper", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        return try {
            val c15 = closes("BTCUSDT", "15m")
            val c1h = closes("BTCUSDT", "1h")
            val c4h = closes("BTCUSDT", "4h")
            require(c15.size >= 30 && c1h.size >= 30 && c4h.size >= 30) { "Недостаточно свечей BTC для подтверждения" }
            val f15 = ema(c15, 9); val s15 = ema(c15, 21)
            val f1h = ema(c1h, 9); val s1h = ema(c1h, 21)
            val f4h = ema(c4h, 9); val s4h = ema(c4h, 21)
            val last = c15.last(); val rsi15 = rsi(c15)
            val up15 = f15 > s15 && last > s15; val down15 = f15 < s15 && last < s15
            val up1h = f1h > s1h; val down1h = f1h < s1h
            val up4h = f4h > s4h; val down4h = f4h < s4h
            val direction = when { up15 && up1h -> "LONG"; down15 && down1h -> "SHORT"; else -> "WAIT" }
            val strength = when (direction) {
                "LONG" -> (55 + (if (up4h) 25 else 0) + (if (rsi15 in 50.0..72.0) 20 else 8)).coerceAtMost(100)
                "SHORT" -> (55 + (if (down4h) 25 else 0) + (if (rsi15 in 28.0..50.0) 20 else 8)).coerceAtMost(100)
                else -> 35
            }
            val reason = when (direction) {
                "LONG" -> "15м и 1ч подтверждают рост; 4ч " + (if (up4h) "поддерживает" else "пока не подтверждает") + " направление. RSI 15м " + String.format(Locale.US, "%.1f", rsi15) + "."
                "SHORT" -> "15м и 1ч подтверждают снижение; 4ч " + (if (down4h) "поддерживает" else "пока не подтверждает") + " направление. RSI 15м " + String.format(Locale.US, "%.1f", rsi15) + "."
                else -> "15м и 1ч не согласованы. Направление не подтверждено — новые входы по тренду приостановлены."
            }
            val snapshot = Snapshot(direction, strength, last, f15, s15, f1h, s1h, f4h, s4h, rsi15, now, reason)
            save(prefs, snapshot); snapshot
        } catch (e: Exception) {
            val previous = read(context)
            val failed = previous.copy(error = e.message ?: e.javaClass.simpleName)
            prefs.edit().putString("btcTrendError", failed.error).putLong("btcTrendLastAttempt", now).apply()
            failed
        }
    }

    fun read(context: Context): Snapshot {
        val prefs = context.applicationContext.getSharedPreferences("paper", Context.MODE_PRIVATE)
        val raw = try { JSONObject(prefs.getString("btcTrendSnapshot", "{}") ?: "{}") } catch (_: Exception) { JSONObject() }
        return Snapshot(raw.optString("direction", "WAIT"), raw.optInt("strength", 0), raw.optDouble("price", 0.0),
            raw.optDouble("ema15Fast", 0.0), raw.optDouble("ema15Slow", 0.0), raw.optDouble("ema1hFast", 0.0),
            raw.optDouble("ema1hSlow", 0.0), raw.optDouble("ema4hFast", 0.0), raw.optDouble("ema4hSlow", 0.0),
            raw.optDouble("rsi15", 0.0), raw.optLong("updatedAt", 0L), raw.optString("reason", "Ожидаем анализа BTC"),
            prefs.getString("btcTrendError", "") ?: "")
    }

    fun isFresh(snapshot: Snapshot, nowMs: Long = System.currentTimeMillis()): Boolean =
        snapshot.updatedAt > 0L && nowMs >= snapshot.updatedAt && nowMs - snapshot.updatedAt <= 180_000L

    private fun save(prefs: android.content.SharedPreferences, s: Snapshot) {
        prefs.edit().putString("btcTrendSnapshot", JSONObject()
            .put("direction", s.direction).put("strength", s.strength).put("price", s.price)
            .put("ema15Fast", s.ema15Fast).put("ema15Slow", s.ema15Slow)
            .put("ema1hFast", s.ema1hFast).put("ema1hSlow", s.ema1hSlow)
            .put("ema4hFast", s.ema4hFast).put("ema4hSlow", s.ema4hSlow)
            .put("rsi15", s.rsi15).put("updatedAt", s.updatedAt).put("reason", s.reason).toString())
            .putString("btcTrendError", "").apply()
    }
}
