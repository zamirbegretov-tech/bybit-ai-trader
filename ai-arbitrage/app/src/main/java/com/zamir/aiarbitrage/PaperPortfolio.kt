package com.zamir.aiarbitrage

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class PaperTrade(
    val symbol: String,
    val buyExchange: String,
    val sellExchange: String,
    val notionalUsd: Double,
    val quantity: Double,
    val netPnlUsd: Double,
    val netEdgePct: Double,
    val timestampMs: Long
)

data class PaperSnapshot(
    val equityUsd: Double,
    val realizedPnlUsd: Double,
    val dailyPnlUsd: Double,
    val tradesToday: Int,
    val tradeCount: Int,
    val quoteBinance: Double,
    val quoteBybit: Double,
    val recentTrades: List<PaperTrade>
)

class PaperPortfolio(context: Context) {
    companion object {
        private const val PREFS = "ai_arbitrage_paper_v1"
        private const val STATE = "state"
        private const val STARTING_QUOTE_PER_VENUE = 1_000.0
        private const val INVENTORY_PER_ASSET_PER_VENUE = 25.0
        private const val MAX_SEEDED_ASSETS = 20
        private const val MAX_TRADES_PER_DAY = 20
        private const val MAX_DAILY_LOSS_USD = 40.0
        private const val COOLDOWN_MS = 120_000L
        private const val FEE_RATE_PER_LEG = 0.001
    }

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val quote = mutableMapOf("BINANCE" to STARTING_QUOTE_PER_VENUE, "BYBIT" to STARTING_QUOTE_PER_VENUE, "OKX" to STARTING_QUOTE_PER_VENUE)
    private val base = mutableMapOf<String, Double>()
    private val marks = mutableMapOf<String, Double>()
    private val seeded = mutableSetOf<String>()
    private val lastTradeAt = mutableMapOf<String, Long>()
    private val trades = mutableListOf<PaperTrade>()
    private var realizedPnl = 0.0
    private var dailyPnl = 0.0
    private var tradesToday = 0
    private var day = dayKey()

    init { load() }

    @Synchronized
    fun tryExecute(signal: ArbitrageSignal): PaperTrade? {
        resetDailyIfNeeded()
        val now = System.currentTimeMillis()
        if (tradesToday >= MAX_TRADES_PER_DAY || dailyPnl <= -MAX_DAILY_LOSS_USD) return null
        if (now - (lastTradeAt[signal.symbol] ?: 0L) < COOLDOWN_MS) return null

        val buyKey = balanceKey(signal.buyExchange, signal.symbol)
        val sellKey = balanceKey(signal.sellExchange, signal.symbol)

        if (signal.symbol !in seeded) {
            if (seeded.size >= MAX_SEEDED_ASSETS) return null
            val buySeed = INVENTORY_PER_ASSET_PER_VENUE
            val sellSeed = INVENTORY_PER_ASSET_PER_VENUE
            if ((quote[signal.buyExchange] ?: 0.0) < buySeed ||
                (quote[signal.sellExchange] ?: 0.0) < sellSeed ||
                signal.buyVwap <= 0.0 || signal.sellVwap <= 0.0) return null

            quote[signal.buyExchange] = (quote[signal.buyExchange] ?: 0.0) - buySeed
            quote[signal.sellExchange] = (quote[signal.sellExchange] ?: 0.0) - sellSeed
            base[buyKey] = (base[buyKey] ?: 0.0) + buySeed / signal.buyVwap
            base[sellKey] = (base[sellKey] ?: 0.0) + sellSeed / signal.sellVwap
            marks[buyKey] = signal.buyVwap
            marks[sellKey] = signal.sellVwap
            seeded.add(signal.symbol)
        }

        val buyFee = signal.buyCost * FEE_RATE_PER_LEG
        val sellFee = signal.sellProceeds * FEE_RATE_PER_LEG
        if ((quote[signal.buyExchange] ?: 0.0) < signal.buyCost + buyFee) return null
        if ((base[sellKey] ?: 0.0) + 1e-10 < signal.quantity) return null

        quote[signal.buyExchange] = (quote[signal.buyExchange] ?: 0.0) - signal.buyCost - buyFee
        base[buyKey] = (base[buyKey] ?: 0.0) + signal.quantity
        base[sellKey] = (base[sellKey] ?: 0.0) - signal.quantity
        quote[signal.sellExchange] = (quote[signal.sellExchange] ?: 0.0) + signal.sellProceeds - sellFee
        marks[buyKey] = signal.buyVwap
        marks[sellKey] = signal.sellVwap

        val pnl = signal.sellProceeds - signal.buyCost - buyFee - sellFee
        realizedPnl += pnl
        dailyPnl += pnl
        tradesToday += 1
        lastTradeAt[signal.symbol] = now
        val trade = PaperTrade(
            signal.symbol, signal.buyExchange, signal.sellExchange,
            signal.buyCost, signal.quantity, pnl, signal.netEdgePct, now
        )
        trades.add(trade)
        while (trades.size > 100) trades.removeAt(0)
        save()
        return trade
    }

    @Synchronized
    fun snapshot(): PaperSnapshot {
        val inventoryValue = base.entries.sumOf { (key, quantity) ->
            quantity * (marks[key] ?: 0.0)
        }
        val equity = (quote.values.sum()) + inventoryValue
        return PaperSnapshot(
            equity, realizedPnl, dailyPnl, tradesToday, trades.size,
            quote["BINANCE"] ?: 0.0, quote["BYBIT"] ?: 0.0, trades.takeLast(8).reversed()
        )
    }

    private fun resetDailyIfNeeded() {
        val today = dayKey()
        if (today != day) {
            day = today
            dailyPnl = 0.0
            tradesToday = 0
            save()
        }
    }

    private fun dayKey(): String = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
    private fun balanceKey(exchange: String, symbol: String): String = exchange + "|" + symbol

    private fun load() {
        val raw = prefs.getString(STATE, null) ?: return
        try {
            val root = JSONObject(raw)
            day = root.optString("day", day)
            realizedPnl = root.optDouble("realizedPnl", 0.0)
            dailyPnl = root.optDouble("dailyPnl", 0.0)
            tradesToday = root.optInt("tradesToday", 0)
            readMap(root.optJSONObject("quote"), quote)
            readMap(root.optJSONObject("base"), base)
            readMap(root.optJSONObject("marks"), marks)
            val seededJson = root.optJSONArray("seeded") ?: JSONArray()
            for (i in 0 until seededJson.length()) seeded.add(seededJson.optString(i))
            val lastJson = root.optJSONObject("lastTradeAt")
            if (lastJson != null) {
                val keys = lastJson.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    lastTradeAt[key] = lastJson.optLong(key)
                }
            }
            val tradeJson = root.optJSONArray("trades") ?: JSONArray()
            for (i in 0 until tradeJson.length()) {
                val item = tradeJson.optJSONObject(i) ?: continue
                trades.add(PaperTrade(
                    item.optString("symbol"), item.optString("buyExchange"), item.optString("sellExchange"),
                    item.optDouble("notionalUsd"), item.optDouble("quantity"), item.optDouble("netPnlUsd"),
                    item.optDouble("netEdgePct"), item.optLong("timestampMs")
                ))
            }
        } catch (_: Exception) {
            quote["BINANCE"] = STARTING_QUOTE_PER_VENUE
            quote["BYBIT"] = STARTING_QUOTE_PER_VENUE
            quote["OKX"] = STARTING_QUOTE_PER_VENUE
            base.clear(); marks.clear(); seeded.clear(); lastTradeAt.clear(); trades.clear()
            realizedPnl = 0.0; dailyPnl = 0.0; tradesToday = 0; day = dayKey()
        }
    }

    private fun readMap(json: JSONObject?, target: MutableMap<String, Double>) {
        if (json == null) return
        val keys = json.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            target[key] = json.optDouble(key, 0.0)
        }
    }

    private fun save() {
        val root = JSONObject()
        root.put("day", day)
        root.put("realizedPnl", realizedPnl)
        root.put("dailyPnl", dailyPnl)
        root.put("tradesToday", tradesToday)
        root.put("quote", mapToJson(quote))
        root.put("base", mapToJson(base))
        root.put("marks", mapToJson(marks))
        root.put("seeded", JSONArray(seeded.toList()))
        root.put("lastTradeAt", mapToJsonLong(lastTradeAt))
        val history = JSONArray()
        trades.forEach { trade ->
            history.put(JSONObject().apply {
                put("symbol", trade.symbol); put("buyExchange", trade.buyExchange)
                put("sellExchange", trade.sellExchange); put("notionalUsd", trade.notionalUsd)
                put("quantity", trade.quantity); put("netPnlUsd", trade.netPnlUsd)
                put("netEdgePct", trade.netEdgePct); put("timestampMs", trade.timestampMs)
            })
        }
        root.put("trades", history)
        prefs.edit().putString(STATE, root.toString()).apply()
    }

    private fun mapToJson(map: Map<String, Double>): JSONObject =
        JSONObject().also { json -> map.forEach { (key, value) -> json.put(key, value) } }

    private fun mapToJsonLong(map: Map<String, Long>): JSONObject =
        JSONObject().also { json -> map.forEach { (key, value) -> json.put(key, value) } }
}
