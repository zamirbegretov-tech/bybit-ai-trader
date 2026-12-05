package com.zamir.bybitaitrader

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.abs

/** Discovery-only monitor: fresh listings and abnormal moves. Never opens positions. */
object NewListingRadar {
    private fun get(path: String): JSONObject {
        val c = URL("https://api.bybit.com$path").openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 12000
        c.setRequestProperty("User-Agent", "BybitDemo/0.4")
        return try {
            val result = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            check(result.optInt("retCode", -1) == 0) { result.optString("retMsg", "Bybit API error") }
            result
        } finally { c.disconnect() }
    }

    fun scan(): Pair<String, String> {
        val now = System.currentTimeMillis()
        val cutoff = now - 30L * 24 * 60 * 60 * 1000
        val fresh = mutableSetOf<String>()
        for (category in listOf("spot", "linear")) {
            try {
                val list = get("/v5/market/instruments-info?category=$category&limit=1000")
                    .getJSONObject("result").getJSONArray("list")
                for (i in 0 until list.length()) {
                    val x = list.getJSONObject(i)
                    val symbol = x.optString("symbol")
                    val launch = x.optString("launchTime").toLongOrNull() ?: 0L
                    if (symbol.endsWith("USDT") && x.optString("status") == "Trading" && launch in cutoff..now) {
                        fresh.add(symbol + " (" + ((now - launch) / 86_400_000L) + " дн.)")
                    }
                }
            } catch (_: Exception) { }
        }
        val movers = mutableListOf<Pair<Double, String>>()
        try {
            val tickers = get("/v5/market/tickers?category=linear")
                .getJSONObject("result").getJSONArray("list")
            for (i in 0 until tickers.length()) {
                val x = tickers.getJSONObject(i)
                val symbol = x.optString("symbol")
                if (!symbol.endsWith("USDT")) continue
                val turnover = x.optString("turnover24h").toDoubleOrNull() ?: 0.0
                val change = x.optString("price24hPcnt").toDoubleOrNull() ?: 0.0
                val high = x.optString("highPrice24h").toDoubleOrNull() ?: 0.0
                val low = x.optString("lowPrice24h").toDoubleOrNull() ?: 0.0
                val range = if (low > 0.0) (high - low) / low else 0.0
                if (turnover >= 2_000_000.0 && (abs(change) >= 0.20 || range >= 0.30)) {
                    val label = if (change >= 0) "рост" else "падение"
                    movers.add(abs(change) to (symbol + ": " + label + " " + String.format(Locale.US, "%.1f", change * 100) + "%, оборот $" + String.format(Locale.US, "%.1f", turnover / 1_000_000) + "M"))
                }
            }
        } catch (_: Exception) { }
        val freshText = fresh.sorted().take(30).joinToString("\n").ifBlank {
            "Новых USDT-листингов за 30 дней не найдено или источник временно недоступен."
        }
        val moverText = movers.sortedByDescending { it.first }.take(20).joinToString("\n") { it.second }.ifBlank {
            "Экстремальных движений по заданным фильтрам сейчас нет."
        }
        return freshText to moverText
    }
}
