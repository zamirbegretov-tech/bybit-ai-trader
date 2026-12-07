package com.zamir.bybitaitrader

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class RestOrderBookSnapshot(
    val symbol: String,
    val bids: List<BookLevel>,
    val asks: List<BookLevel>,
    val updateId: Long,
    val sequence: Long,
    val receivedAtMs: Long
)

/** Public Bybit V5 REST snapshot bootstrap. No credentials or private endpoints. */
internal object BybitRestOrderBookRecovery {
    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .callTimeout(8, TimeUnit.SECONDS)
        .build()

    fun fetch(symbol: String): RestOrderBookSnapshot? {
        if (!symbol.matches(Regex("[A-Z0-9]{2,20}USDT"))) return null
        val request = Request.Builder()
            .url("https://api.bybit.com/v5/market/orderbook?category=linear&symbol=$symbol&limit=50")
            .get()
            .build()
        return try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val body = response.body?.string() ?: return null
                parse(body, symbol, System.currentTimeMillis())
            }
        } catch (_: Exception) {
            null
        }
    }

    internal fun parse(json: String, expectedSymbol: String, receivedAtMs: Long): RestOrderBookSnapshot? {
        if (receivedAtMs <= 0L) return null
        return try {
            val root = JSONObject(json)
            if (root.opt("retCode")?.toString()?.toIntOrNull() != 0) return null
            val result = root.optJSONObject("result") ?: return null
            if (result.optString("s") != expectedSymbol) return null
            val updateId = result.opt("u")?.toString()?.toLongOrNull() ?: -1L
            val sequence = result.opt("seq")?.toString()?.toLongOrNull() ?: -1L
            if (updateId < 0L || sequence < 0L) return null
            val bids = parseLevels(result.optJSONArray("b")) ?: return null
            val asks = parseLevels(result.optJSONArray("a")) ?: return null
            if (bids.isEmpty() || asks.isEmpty()) return null
            RestOrderBookSnapshot(expectedSymbol, bids, asks, updateId, sequence, receivedAtMs)
        } catch (_: Exception) {
            null
        }
    }

    private fun parseLevels(array: org.json.JSONArray?): List<BookLevel>? {
        if (array == null) return null
        val levels = ArrayList<BookLevel>(array.length())
        for (i in 0 until array.length()) {
            val row = array.optJSONArray(i) ?: return null
            if (row.length() < 2) return null
            val price = row.opt(0)?.toString()?.toDoubleOrNull() ?: return null
            val size = row.opt(1)?.toString()?.toDoubleOrNull() ?: return null
            if (!price.isFinite() || price <= 0.0 || !size.isFinite() || size < 0.0) return null
            levels.add(BookLevel(price, size))
        }
        return levels
    }
}
