package com.zamir.bybitaitrader

import android.content.Context
import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.random.Random

/** Public Binance USD-M perpetual market data. No keys and no order endpoints. */
object BinanceMarketData {
    private val hosts = listOf("https://fapi.binance.com", "https://fapi1.binance.com", "https://fapi2.binance.com", "https://fapi3.binance.com")

    fun get(path: String): String {
        var last: Exception? = null
        for (host in hosts) {
            var connection: HttpURLConnection? = null
            try {
                connection = URL(host + path).openConnection() as HttpURLConnection
                connection.connectTimeout = 7_000
                connection.readTimeout = 12_000
                connection.requestMethod = "GET"
                connection.setRequestProperty("User-Agent", "BybitAITrader-BinanceFallback/0.10.26")
                connection.setRequestProperty("Accept", "application/json")
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code in 200..299) return body
                last = java.io.IOException("Binance HTTP $code: ${body.take(120)}")
                if (code == 429 || code == 418) throw last!!
            } catch (error: Exception) {
                last = error
            } finally { connection?.disconnect() }
        }
        throw IllegalStateException("Binance USD-M API unavailable: ${last?.message ?: "no response"}", last)
    }

    fun universe(): List<Pair<String, Double>> {
        val info = JSONObject(get("/fapi/v1/exchangeInfo")).getJSONArray("symbols")
        val allowed = (0 until info.length()).mapNotNull { i ->
            val x = info.getJSONObject(i)
            val symbol = x.optString("symbol")
            if (x.optString("status") == "TRADING" && x.optString("contractType") == "PERPETUAL" &&
                x.optString("quoteAsset") == "USDT" && x.optString("marginAsset") == "USDT" &&
                symbol.endsWith("USDT")) symbol else null
        }.toSet()
        val tickers = JSONArray(get("/fapi/v1/ticker/24hr"))
        return (0 until tickers.length()).mapNotNull { i ->
            val x = tickers.getJSONObject(i)
            val symbol = x.optString("symbol")
            val quoteVolume = x.optString("quoteVolume").toDoubleOrNull() ?: 0.0
            val change = (x.optString("priceChangePercent").toDoubleOrNull() ?: 0.0) / 100.0
            val bid = x.optString("bidPrice").toDoubleOrNull() ?: 0.0
            val ask = x.optString("askPrice").toDoubleOrNull() ?: 0.0
            if (symbol in allowed && ActiveAltcoinUniverse.isEligible(symbol, quoteVolume, bid, ask))
                symbol to ActiveAltcoinUniverse.activityScore(quoteVolume, change) else null
        }.sortedByDescending { it.second }.take(200)
    }

    fun klines(symbol: String, interval: String, limit: Int): JSONArray =
        JSONArray(get("/fapi/v1/klines?symbol=$symbol&interval=$interval&limit=$limit"))
}

/** Binance Futures WebSocket adapter normalized to the same market-data snapshots as Bybit. */
object BinancePublicStream {
    private const val TAG = "BinancePublicStream"
    private val running = AtomicBoolean(false)
    private val scheduler = Executors.newSingleThreadScheduledExecutor()
    private val seedPool = Executors.newFixedThreadPool(3)
    private val client = OkHttpClient.Builder().readTimeout(0, TimeUnit.MILLISECONDS).build()
    private val books = ConcurrentHashMap<String, BybitOrderBook>()
    private val flows = ConcurrentHashMap<String, MarketIntelligence>()
    private val candles = ConcurrentHashMap<String, MarketCandleStore>()
    private val seedInFlight = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var socket: WebSocket? = null
    @Volatile private var context: Context? = null
    @Volatile private var connected = false
    @Volatile private var symbols: List<String> = emptyList()
    @Volatile private var reconnectTask: ScheduledFuture<*>? = null
    @Volatile private var reconnectAttempt = 0

    fun start(ctx: Context) {
        context = ctx.applicationContext
        if (running.compareAndSet(false, true)) connect()
    }

    fun isConnected(): Boolean = running.get() && connected
    fun activeSymbols(): List<String> = symbols

    fun updateSymbols(ctx: Context, nextSymbols: List<String>) {
        context = ctx.applicationContext
        val next = (openPositionSymbols(ctx) + nextSymbols).map { it.uppercase() }
            .filter { it.matches(Regex("[A-Z0-9]{2,20}USDT")) }
            .distinct().take(205)
        val old = symbols
        if (old == next) return
        symbols = next
        val added = next.filterNot(old::contains)
        val removed = old.filterNot(next::contains)
        val ws = socket
        if (connected && ws != null) {
            if (removed.isNotEmpty()) sendOperation(ws, "UNSUBSCRIBE", topics(removed))
            if (added.isNotEmpty()) {
                sendOperation(ws, "SUBSCRIBE", topics(added))
                added.forEach(::seedHistory)
            }
        }
        removed.forEach { symbol ->
            books.remove(symbol); flows.remove(symbol); candles.remove("$symbol:1m")
        }
    }

    fun liveOrderBookMetrics(symbol: String, nowMs: Long = System.currentTimeMillis()): OrderBookMetrics? =
        if (connected) books[symbol]?.metrics(nowMs = nowMs) else null

    fun liveMarketIntelligence(symbol: String, nowMs: Long = System.currentTimeMillis()): MarketIntelligenceSnapshot? {
        if (!connected) return null
        val price = books[symbol]?.metrics(nowMs = nowMs)?.bestAsk ?: return null
        return flows[symbol]?.snapshot(nowMs, (price * 0.0005).coerceAtLeast(1e-8))
    }

    fun liveCandleSeries(symbol: String, nowMs: Long = System.currentTimeMillis()): CandleSeriesSnapshot? {
        if (!connected) return null
        val snapshot = candles["$symbol:1m"]?.snapshot(nowMs, 120_000L) ?: return null
        return snapshot.takeIf { it.isFresh && !it.hasGap }
    }

    fun stop() {
        running.set(false); connected = false
        reconnectTask?.cancel(false); reconnectTask = null
        socket?.close(1000, "service stopped"); socket = null
    }

    private fun topics(list: List<String>): List<String> = list.flatMap { s ->
        listOf("${s.lowercase()}@trade", "${s.lowercase()}@depth10@100ms", "${s.lowercase()}@kline_1m")
    }

    private fun sendOperation(ws: WebSocket, method: String, params: List<String>) {
        params.chunked(200).forEachIndexed { index, chunk ->
            scheduler.schedule({
                if (connected && socket === ws) {
                    ws.send(JSONObject().put("method", method).put("params", JSONArray(chunk))
                        .put("id", System.currentTimeMillis().toInt() + index).toString())
                }
            }, index * 300L, TimeUnit.MILLISECONDS)
        }
    }

    private fun connect() {
        if (!running.get()) return
        connected = false
        val request = Request.Builder().url("wss://fstream.binance.com/ws").build()
        socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (!running.get()) { webSocket.close(1000, "stopped"); return }
                socket = webSocket
                connected = true
                reconnectAttempt = 0
                val current = symbols.ifEmpty { listOf("SUIUSDT", "WIFUSDT", "1000PEPEUSDT") }
                symbols = current
                sendOperation(webSocket, "SUBSCRIBE", topics(current))
                current.forEach(::seedHistory)
                context?.getSharedPreferences("paper", Context.MODE_PRIVATE)?.edit()
                    ?.putString("liveMarketStreamStatus", "Binance Futures LIVE • ${current.size} USDT perpetuals")?.apply()
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                try {
                    val root = JSONObject(text)
                    val data = root.optJSONObject("data") ?: root
                    when (data.optString("e")) {
                        "trade" -> handleTrade(data)
                        "depthUpdate" -> handleDepth(data)
                        "kline" -> handleKline(data)
                    }
                } catch (error: Exception) {
                    Log.w(TAG, "Invalid Binance stream payload", error)
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                connected = false
                scheduleReconnect()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                connected = false
                scheduleReconnect()
            }
        })
    }

    private fun scheduleReconnect() {
        if (!running.get()) return
        reconnectTask?.cancel(false)
        val delay = (1_000L shl reconnectAttempt.coerceIn(0, 5)).coerceAtMost(30_000L) +
            Random.nextLong(0L, 500L)
        reconnectAttempt++
        reconnectTask = scheduler.schedule({ connect() }, delay, TimeUnit.MILLISECONDS)
    }

    private fun handleTrade(data: JSONObject) {
        val symbol = data.optString("s")
        if (symbol !in symbols) return
        val price = data.optString("p").toDoubleOrNull() ?: return
        val qty = data.optString("q").toDoubleOrNull() ?: return
        val timestamp = data.optLong("T", System.currentTimeMillis())
        val buyerAggressor = !data.optBoolean("m", false)
        val id = data.optString("t", "$timestamp-$price-$qty")
        flows.getOrPut(symbol) { MarketIntelligence() }.add(
            MarketTrade(id, timestamp, price, qty, buyerAggressor), System.currentTimeMillis())
        PaperPositionGuardian.onMarketPrice(context, symbol, price, timestamp, "BINANCE:publicTrade")
    }

    private fun handleDepth(data: JSONObject) {
        val symbol = data.optString("s")
        if (symbol !in symbols) return
        val bids = parseLevels(data.optJSONArray("b") ?: return)
        val asks = parseLevels(data.optJSONArray("a") ?: return)
        val now = data.optLong("E", System.currentTimeMillis())
        val id = data.optLong("u", data.optLong("lastUpdateId", now))
        books.getOrPut(symbol) { BybitOrderBook(50) }
            .applySnapshot(bids, asks, id, id, now)
    }

    private fun handleKline(data: JSONObject) {
        val symbol = data.optString("s")
        if (symbol !in symbols) return
        val k = data.optJSONObject("k") ?: return
        val start = k.optLong("t", 0L)
        val closeTime = k.optLong("T", start + 59_999L)
        val now = System.currentTimeMillis()
        val candle = MarketCandle(start, closeTime,
            k.optString("o").toDoubleOrNull() ?: return,
            k.optString("h").toDoubleOrNull() ?: return,
            k.optString("l").toDoubleOrNull() ?: return,
            k.optString("c").toDoubleOrNull() ?: return,
            k.optString("v").toDoubleOrNull() ?: return,
            k.optString("q").toDoubleOrNull() ?: 0.0,
            k.optBoolean("x", false), now)
        candles.getOrPut("$symbol:1m") { MarketCandleStore(60_000L, 300) }.upsert(candle, now)
        PaperPositionGuardian.onMarketPrice(context, symbol, candle.close, now, "BINANCE:kline")
    }

    private fun parseLevels(array: JSONArray): List<BookLevel> =
        (0 until array.length()).mapNotNull { i ->
            val level = array.optJSONArray(i) ?: return@mapNotNull null
            val price = level.optString(0).toDoubleOrNull() ?: return@mapNotNull null
            val qty = level.optString(1).toDoubleOrNull() ?: return@mapNotNull null
            BookLevel(price, qty)
        }

    private fun seedHistory(symbol: String) {
        val key = "$symbol:1m"
        if (!seedInFlight.add(key)) return
        seedPool.execute {
            try {
                val rows = BinanceMarketData.klines(symbol, "1m", 120)
                val now = System.currentTimeMillis()
                val store = candles.getOrPut(key) { MarketCandleStore(60_000L, 300) }
                for (i in 0 until rows.length()) {
                    val row = rows.optJSONArray(i) ?: continue
                    val start = row.optLong(0, 0L)
                    val candle = MarketCandle(start, row.optLong(6, start + 59_999L),
                        row.optString(1).toDoubleOrNull() ?: continue,
                        row.optString(2).toDoubleOrNull() ?: continue,
                        row.optString(3).toDoubleOrNull() ?: continue,
                        row.optString(4).toDoubleOrNull() ?: continue,
                        row.optString(5).toDoubleOrNull() ?: continue,
                        row.optString(7).toDoubleOrNull() ?: 0.0,
                        start + 60_000L <= now, minOf(now, start + 60_000L))
                    store.upsert(candle, now)
                }
            } catch (error: Exception) {
                Log.w(TAG, "Binance 1m history seed failed for $symbol", error)
            } finally { seedInFlight.remove(key) }
        }
    }

    private fun openPositionSymbols(ctx: Context): List<String> = try {
        val a = JSONArray(ctx.getSharedPreferences("paper", Context.MODE_PRIVATE).getString("positions", "[]"))
        (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("sym")?.takeIf { s -> s.isNotBlank() } }
    } catch (_: Exception) { emptyList() }
}
