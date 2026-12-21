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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random

/** Public-only Bybit V5 linear stream. No authentication or private topics. */
object BybitPublicStream {
    private const val TAG = "BybitPublicStream"
    // Bybit public connections limit the serialized args array to 21,000 characters.
    // Keep headroom and split large 200-symbol subscriptions into safe requests.
    private const val MAX_TOPIC_ARGS_CHARS = 18_000
    private val running = AtomicBoolean(false)
    private val scheduler = Executors.newSingleThreadScheduledExecutor()
    private val recoveryExecutor = Executors.newFixedThreadPool(3)
    // Keep market events ordered while isolating JSON/strategy work from OkHttp's reader callback.
    private val messageExecutor = Executors.newSingleThreadExecutor()
    private val candleSeedExecutor = Executors.newFixedThreadPool(3)
    private val recoveryInFlight = ConcurrentHashMap.newKeySet<String>()
    private val candleSeedInFlight = ConcurrentHashMap.newKeySet<String>()
    private val candleSeedRetries = ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicInteger>()
    private val recoveryGeneration = AtomicLong(0L)
    private val lastMessageAt = AtomicLong(0L)
    private val reconnectPending = AtomicBoolean(false)
    private val bookLocks = ConcurrentHashMap<String, Any>()
    private val client = OkHttpClient.Builder().readTimeout(0, TimeUnit.MILLISECONDS).build()
    private val books = ConcurrentHashMap<String, BybitOrderBook>()
    private val intelligence = ConcurrentHashMap<String, MarketIntelligence>()
    private val candleStores = ConcurrentHashMap<String, MarketCandleStore>()
    private val cvd = ConcurrentHashMap<String, Double>()
    private val lastTradeAt = ConcurrentHashMap<String, Long>()
    private val lastPrice = ConcurrentHashMap<String, Double>()
    private val lastTicker = ConcurrentHashMap<String, JSONObject>()
    private val liquidations = ConcurrentHashMap<String, MutableList<JSONObject>>()
    @Volatile private var appContext: Context? = null
    @Volatile private var socket: WebSocket? = null
    @Volatile private var connected = false
    @Volatile private var activeSymbols: List<String> = BybitStreamConfig.DEFAULT_SYMBOLS
    @Volatile private var liquidationSymbols: Set<String> = emptySet()
    @Volatile private var heartbeat: ScheduledFuture<*>? = null
    @Volatile private var reconnect: ScheduledFuture<*>? = null
    @Volatile private var reconnectAttempt = 0
    @Volatile private var lastPersistAt = 0L

    fun start(context: Context) {
        appContext = context.applicationContext
        val openSymbols = openPositionSymbols(context)
        activeSymbols = BybitStreamConfig.normalizeSymbols(openSymbols + activeSymbols)
        liquidationSymbols = openSymbols.filter { it in activeSymbols }.toSet()
        if (running.compareAndSet(false, true)) {
            setStatus("Подключение к публичному потоку Bybit…")
            connect()
        }
    }

    /** Update the live universe from the scanner's ranked liquid contracts. */
    fun updateSymbols(context: Context, symbols: List<String>) {
        appContext = context.applicationContext
        // Keep every open paper position subscribed even if it falls outside the current
        // top-200 ranked stream selection. Five additional slots are reserved for open positions.
        val openSymbols = openPositionSymbols(context).toSet()
        val next = BybitStreamConfig.normalizeSymbols(openSymbols.toList() + symbols)
        val nextLiquidationSymbols = openSymbols.filter { it in next }.toSet()
        val previous = activeSymbols
        val previousLiquidationSymbols = liquidationSymbols
        if (next == previous && nextLiquidationSymbols == previousLiquidationSymbols) return
        activeSymbols = next
        liquidationSymbols = nextLiquidationSymbols
        val removed = previous.filterNot { next.contains(it) }
        val added = next.filterNot { previous.contains(it) }
        val removedLiquidations = previousLiquidationSymbols - nextLiquidationSymbols
        val addedLiquidations = nextLiquidationSymbols - previousLiquidationSymbols
        if (running.get() && connected) {
            val current = socket
            if (current != null) {
                val unsubscribeTopics = removed.flatMap { BybitStreamConfig.topics(listOf(it)) } +
                    removedLiquidations.map { "allLiquidation.$it" }
                val subscribeTopics = added.flatMap { BybitStreamConfig.topics(listOf(it)) } +
                    addedLiquidations.map { "allLiquidation.$it" }
                val unsubscribeOk = sendTopicOperation(current, "unsubscribe", unsubscribeTopics)
                val subscribeOk = sendTopicOperation(current, "subscribe", subscribeTopics)
                if (!unsubscribeOk || !subscribeOk) {
                    connected = false
                    current.close(1011, "subscription update failed")
                } else {
                    setStatus("Поток обновлён • ${next.size} USDT-фьючерсов • ${nextLiquidationSymbols.size} позиций с ликвидациями")
                    added.forEach { seedOneMinuteHistory(it) }
                }
            }
        }
        removed.forEach { symbol ->
            recoveryInFlight.remove(symbol)
            books.remove(symbol)
            intelligence.remove(symbol)
            candleStores.keys.filter { it.startsWith("$symbol:") }.forEach { candleStores.remove(it) }
            cvd.remove(symbol)
            lastTradeAt.remove(symbol)
            lastPrice.remove(symbol)
            lastTicker.remove(symbol)
            liquidations.remove(symbol)
        }
    }

    fun activeSymbols(): List<String> = activeSymbols

    fun isConnected(): Boolean = running.get() && connected

    fun readySymbolsCount(nowMs: Long = System.currentTimeMillis()): Int =
        activeSymbols.count { symbol ->
            liveOrderBookMetrics(symbol, nowMs) != null &&
                liveMarketIntelligence(symbol, nowMs) != null
        }

    private fun sendTopicOperation(webSocket: WebSocket, operation: String, topics: List<String>): Boolean {
        var chunk = mutableListOf<String>()
        fun flush(): Boolean {
            if (chunk.isEmpty()) return true
            val args = JSONArray().also { array -> chunk.forEach { array.put(it) } }
            val sent = webSocket.send(JSONObject().put("op", operation).put("args", args).toString())
            chunk = mutableListOf()
            return sent
        }
        for (topic in topics) {
            val candidate = JSONArray().also { array ->
                chunk.forEach { array.put(it) }
                array.put(topic)
            }
            if (candidate.toString().length > MAX_TOPIC_ARGS_CHARS && chunk.isNotEmpty()) {
                if (!flush()) return false
            }
            chunk.add(topic)
        }
        return flush()
    }

    /** Fresh in-memory WebSocket order book; returns null when the stream/book is stale. */
    fun liveOrderBookMetrics(symbol: String, nowMs: Long = System.currentTimeMillis()): OrderBookMetrics? {
        if (!running.get() || !connected) return null
        return books[symbol]?.metrics(nowMs = nowMs)
    }

    /** Rolling aggressor flow from the publicTrade WebSocket; returns null until fresh trades arrive. */
    fun liveMarketIntelligence(symbol: String, nowMs: Long = System.currentTimeMillis()): MarketIntelligenceSnapshot? {
        if (!running.get() || !connected) return null
        val price = lastPrice[symbol]?.takeIf { it.isFinite() && it > 0.0 } ?: return null
        return intelligence[symbol]?.snapshot(nowMs, (price * 0.0005).coerceAtLeast(1e-8))
    }

    /** Fresh 1-minute candle history for ATR and confirmed swing-structure calculations. */
    fun liveCandleSeries(symbol: String, nowMs: Long = System.currentTimeMillis()): CandleSeriesSnapshot? {
        if (!running.get() || !connected) return null
        val snapshot = candleStores["$symbol:1"]?.snapshot(nowMs, 120_000L) ?: return null
        if (!snapshot.isFresh || snapshot.hasGap) return null
        return snapshot
    }

    /**
     * Seed a rolling 1m candle history after each subscription/reconnect. This lets
     * derived 3m/5m/30m windows warm up immediately instead of waiting 30+ minutes.
     */
    private fun seedOneMinuteHistory(symbol: String) {
        val key = "$symbol:1"
        if (!candleSeedInFlight.add(key)) return
        candleSeedExecutor.execute {
            var seedFailed = false
            try {
                val now = System.currentTimeMillis()
                val response = MarketEngine.getPublicApiJson(
                    "/v5/market/kline?category=linear&symbol=$symbol&interval=1&limit=120"
                )
                val rows = response.getJSONObject("result").getJSONArray("list")
                val store = candleStores.getOrPut(key) { MarketCandleStore(60_000L, 300) }
                for (i in rows.length() - 1 downTo 0) {
                    val row = rows.optJSONArray(i) ?: continue
                    val start = row.optString(0).toLongOrNull() ?: continue
                    val end = start + 60_000L - 1L
                    val confirmed = start + 60_000L <= now
                    val updatedAt = if (confirmed) minOf(now, start + 60_000L) else now
                    val candle = MarketCandle(
                        startTimeMs = start, endTimeMs = end,
                        open = row.optString(1).toDoubleOrNull() ?: Double.NaN,
                        high = row.optString(2).toDoubleOrNull() ?: Double.NaN,
                        low = row.optString(3).toDoubleOrNull() ?: Double.NaN,
                        close = row.optString(4).toDoubleOrNull() ?: Double.NaN,
                        volume = row.optString(5).toDoubleOrNull() ?: Double.NaN,
                        turnover = row.optString(6).toDoubleOrNull() ?: Double.NaN,
                        confirmed = confirmed, updatedAtMs = updatedAt
                    )
                    store.upsert(candle, now)
                }
            } catch (error: Exception) {
                seedFailed = true
                Log.w(TAG, "Не удалось загрузить начальную историю 1m для $symbol", error)
            } finally {
                candleSeedInFlight.remove(key)
                if (seedFailed && running.get() && activeSymbols.contains(symbol)) {
                    val retries = candleSeedRetries.getOrPut(key) { java.util.concurrent.atomic.AtomicInteger(0) }
                    if (retries.incrementAndGet() <= 3) {
                        scheduler.schedule({ seedOneMinuteHistory(symbol) }, 10L, TimeUnit.SECONDS)
                    } else {
                        setStatus("Не удалось прогреть 1m историю $symbol после 3 попыток")
                    }
                } else {
                    candleSeedRetries.remove(key)
                }
            }
        }
    }

    private fun openPositionSymbols(context: Context): List<String> {
        return try {
            val positions = context.applicationContext.getSharedPreferences("paper", Context.MODE_PRIVATE)
                .getString("positions", "[]") ?: "[]"
            val array = JSONArray(positions)
            (0 until array.length()).mapNotNull { index ->
                array.optJSONObject(index)?.optString("sym")?.takeIf { it.isNotBlank() }
            }.distinct()
        } catch (_: Exception) { emptyList() }
    }

    fun stop() {
        recoveryGeneration.incrementAndGet()
        running.set(false)
        connected = false
        reconnectPending.set(false)
        lastMessageAt.set(0L)
        heartbeat?.cancel(false); heartbeat = null
        reconnect?.cancel(false); reconnect = null
        socket?.close(1000, "service stopped")
        socket = null
        books.values.forEach { it.clear() }
        intelligence.values.forEach { it.clear() }
        candleStores.values.forEach { it.clear() }
        cvd.clear()
        lastTradeAt.clear()
        appContext?.getSharedPreferences("paper", Context.MODE_PRIVATE)?.edit()
            ?.putString("liveMarketIntelligence", "{}")?.putString("liveKlineMetrics", "{}")
            ?.putString("liveTradeFlow", "{}")?.apply()
        setStatus("Поток остановлен")
    }

    private fun connect() {
        if (!running.get()) return
        val request = Request.Builder().url(BybitStreamConfig.ENDPOINT).build()
        socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (!running.get()) { webSocket.close(1000, "stopped"); return }
                reconnectAttempt = 0
                reconnectPending.set(false)
                lastMessageAt.set(System.currentTimeMillis())
                StreamDiagnostics.connected()
                connected = true
                syncServerClock()
                setStatus("WebSocket подключён • подписка на ${activeSymbols.size} USDT-фьючерсов")
                val initialTopics = BybitStreamConfig.topics(activeSymbols, liquidationSymbols.toList())
                if (!sendTopicOperation(webSocket, "subscribe", initialTopics)) {
                    connected = false
                    webSocket.close(1011, "initial subscription send failed")
                    return
                }
                activeSymbols.forEach { seedOneMinuteHistory(it) }
                heartbeat?.cancel(false)
                heartbeat = scheduler.scheduleAtFixedRate({
                    if (!running.get() || !connected) return@scheduleAtFixedRate
                    val silenceMs = System.currentTimeMillis() - lastMessageAt.get()
                    if (silenceMs > 45_000L) {
                        connected = false
                        scheduleReconnect("Нет ответа на heartbeat ${silenceMs / 1000}s")
                        webSocket.cancel()
                    } else if (!webSocket.send(JSONObject().put("op", "ping").put("req_id", StreamDiagnostics.pingSent().toString()).toString())) {
                        connected = false
                        scheduleReconnect("Не удалось отправить heartbeat")
                        webSocket.cancel()
                    }
                }, BybitStreamConfig.HEARTBEAT_INTERVAL_MS, BybitStreamConfig.HEARTBEAT_INTERVAL_MS, TimeUnit.MILLISECONDS)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val receivedAtMs = System.currentTimeMillis()
                val queuedAtNanos = android.os.SystemClock.elapsedRealtimeNanos()
                lastMessageAt.set(receivedAtMs)
                messageExecutor.execute {
                    val processingStarted = android.os.SystemClock.elapsedRealtimeNanos()
                    StreamDiagnostics.queueDelayFinished(queuedAtNanos)
                    try {
                        val root = JSONObject(text)
                        if (root.optString("op") == "pong") {
                            StreamDiagnostics.pongReceived(root.optString("req_id"))
                        } else {
                            val exchangeTs = root.optLong("ts", 0L)
                            StreamDiagnostics.messageReceived(exchangeTs, receivedAtMs)
                            handleMessage(root, receivedAtMs)
                        }
                    } catch (error: Exception) {
                        StreamDiagnostics.malformedMessage()
                        Log.w(TAG, "Не удалось разобрать сообщение Bybit", error)
                    } finally {
                        StreamDiagnostics.processingFinished(processingStarted)
                    }
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                connected = false
                StreamDiagnostics.disconnected()
                appContext?.let { StreamDiagnostics.persist(it, false) }
                heartbeat?.cancel(false)
                invalidateBooks()
                if (running.get()) scheduleReconnect("Соединение закрыто ($code)")
            }

            override fun onFailure(webSocket: WebSocket, error: Throwable, response: Response?) {
                connected = false
                StreamDiagnostics.disconnected()
                appContext?.let { StreamDiagnostics.persist(it, false) }
                heartbeat?.cancel(false)
                invalidateBooks()
                Log.w(TAG, "WebSocket failure", error)
                if (running.get()) scheduleReconnect("Ошибка соединения: ${error.message ?: "network"}")
            }
        })
    }

    /** Estimate Bybit-server minus handset wall-clock offset using request midpoint. */
    private fun syncServerClock() {
        recoveryExecutor.execute {
            try {
                val before = System.currentTimeMillis()
                val request = Request.Builder().url("https://api.bybit.com/v5/market/time").get().build()
                client.newCall(request).execute().use { response ->
                    val after = System.currentTimeMillis()
                    if (!response.isSuccessful) return@use
                    val root = JSONObject(response.body?.string() ?: return@use)
                    val result = root.optJSONObject("result") ?: return@use
                    val nano = result.optString("timeNano").toLongOrNull()
                    val serverMs = if (nano != null && nano > 0L) nano / 1_000_000L
                        else result.optString("timeSecond").toLongOrNull()?.times(1_000L) ?: root.optLong("time", 0L)
                    if (serverMs > 0L) {
                        val midpoint = (before + after) / 2.0
                        StreamDiagnostics.setServerClockOffset(serverMs - midpoint, (after - before).coerceAtLeast(0L) / 2.0)
                    }
                }
            } catch (error: Exception) {
                Log.w(TAG, "Не удалось синхронизировать часы Bybit для диагностики задержки", error)
            }
        }
    }

    private fun scheduleReconnect(reason: String) {
        if (!running.get()) return
        setStatus("$reason • повторное подключение")
        if (!reconnectPending.compareAndSet(false, true)) return
        reconnect?.cancel(false)
        val base = BybitStreamConfig.reconnectDelayMs(reconnectAttempt++)
        val delay = (base + Random.nextLong(0L, (base / 4L).coerceAtLeast(1L))).coerceAtMost(BybitStreamConfig.MAX_RECONNECT_DELAY_MS)
        reconnect = scheduler.schedule({
            reconnectPending.set(false)
            connect()
        }, delay, TimeUnit.MILLISECONDS)
    }

    private fun handleMessage(root: JSONObject, receivedAtMs: Long = System.currentTimeMillis()) {
        if (root.optString("op") == "subscribe") {
            if (root.optBoolean("success")) setStatus("Подписка подтверждена • ${activeSymbols.size} USDT-фьючерсов")
            else setStatus("Ошибка подписки Bybit: ${root.optString("ret_msg", "неизвестная ошибка")}")
            return
        }
        val topic = root.optString("topic")
        if (topic.isBlank()) return
        val timestamp = root.optLong("ts", System.currentTimeMillis()).takeIf { it > 0L } ?: System.currentTimeMillis()
        when {
            topic.startsWith("orderbook.") -> handleBook(topic, root, receivedAtMs)
            topic.startsWith("publicTrade.") -> handleTrades(topic, root, timestamp)
            topic.startsWith("tickers.") -> handleTicker(topic, root, timestamp)
            topic.startsWith("allLiquidation.") -> handleLiquidations(topic, root, timestamp)
            topic.startsWith("kline.") -> handleKline(topic, root, timestamp)
        }
        persistIfDue(receivedAtMs)
    }

    private fun handleBook(topic: String, root: JSONObject, timestamp: Long) {
        val data = root.optJSONObject("data") ?: return
        val symbol = data.optString("s").ifBlank { topic.substringAfterLast('.') }
        val updateId = data.optLong("u", -1L)
        val sequence = data.optLong("seq", -1L)
        if (updateId < 0L || sequence < 0L) return
        val bids = parseLevels(data.optJSONArray("b"))
        val asks = parseLevels(data.optJSONArray("a"))
        val lock = bookLocks.getOrPut(symbol) { Any() }
        synchronized(lock) {
            val book = books.getOrPut(symbol) { BybitOrderBook(50) }
            val result = if (root.optString("type") == "snapshot") book.applySnapshot(bids, asks, updateId, sequence, timestamp)
                        else book.applyDelta(bids, asks, updateId, sequence, timestamp)
            if (result == BookUpdateResult.INVALID || result == BookUpdateResult.NEEDS_SNAPSHOT) {
                book.clear()
                requestBookRecovery(symbol)
            }
        }
    }

    /** Fetch a fresh REST snapshot when a stream delta arrives before a snapshot or the book is invalidated. */
    private fun requestBookRecovery(symbol: String) {
        if (!running.get() || !activeSymbols.contains(symbol) || !recoveryInFlight.add(symbol)) return
        val generation = recoveryGeneration.get()
        recoveryExecutor.execute {
            try {
                val snapshot = BybitRestOrderBookRecovery.fetch(symbol)
                if (snapshot == null) { scheduleBookRecoveryRetry(symbol); return@execute }
                val lock = bookLocks.getOrPut(symbol) { Any() }
                synchronized(lock) {
                    if (!running.get() || !activeSymbols.contains(symbol)) return@synchronized
                    if (generation != recoveryGeneration.get()) { scheduleBookRecoveryRetry(symbol); return@synchronized }
                    val book = books.getOrPut(symbol) { BybitOrderBook(50) }
                    val result = book.applySnapshot(snapshot.bids, snapshot.asks, snapshot.updateId, snapshot.sequence, snapshot.receivedAtMs)
                    if (result == BookUpdateResult.INVALID) { book.clear(); scheduleBookRecoveryRetry(symbol) }
                }
            } finally { recoveryInFlight.remove(symbol) }
        }
    }

    private fun scheduleBookRecoveryRetry(symbol: String) {
        if (!running.get() || !activeSymbols.contains(symbol)) return
        scheduler.schedule({ requestBookRecovery(symbol) }, 2L, TimeUnit.SECONDS)
    }

    private fun invalidateBooks() {
        recoveryGeneration.incrementAndGet()
        books.forEach { (symbol, book) -> synchronized(bookLocks.getOrPut(symbol) { Any() }) { book.clear() } }
        // A disconnect breaks rolling windows; rebuild them from fresh post-reconnect trades.
        intelligence.values.forEach { it.clear() }
        candleStores.values.forEach { it.clear() }
        cvd.clear()
        lastTradeAt.clear()
        appContext?.getSharedPreferences("paper", Context.MODE_PRIVATE)?.edit()
            ?.putString("liveOrderBookMetrics", "{}")?.putString("liveMarketIntelligence", "{}")
            ?.putString("liveKlineMetrics", "{}")?.putString("liveTradeFlow", "{}")?.apply()
    }
    private fun parseLevels(array: JSONArray?): List<BookLevel> {
        if (array == null) return emptyList()
        val levels = ArrayList<BookLevel>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONArray(i) ?: continue
            val price = item.optString(0).toDoubleOrNull() ?: continue
            val size = item.optString(1).toDoubleOrNull() ?: continue
            levels.add(BookLevel(price, size))
        }
        return levels
    }

    private fun handleTrades(topic: String, root: JSONObject, timestamp: Long) {
        val symbol = topic.substringAfterLast('.')
        val trades = root.optJSONArray("data") ?: return
        var net = cvd[symbol] ?: 0.0
        var price = lastPrice[symbol] ?: 0.0
        var tradeTime = timestamp
        val engine = intelligence.getOrPut(symbol) { MarketIntelligence() }
        for (i in 0 until trades.length()) {
            val trade = trades.optJSONObject(i) ?: continue
            val volume = trade.optString("v").toDoubleOrNull() ?: continue
            val tradePrice = trade.optString("p").toDoubleOrNull() ?: continue
            val side = trade.optString("S")
            val matchedAt = trade.optLong("T", timestamp)
            if (volume <= 0.0 || tradePrice <= 0.0 || (side != "Buy" && side != "Sell")) continue
            net += if (side == "Buy") volume else -volume
            price = tradePrice
            tradeTime = matchedAt
            val tradeId = trade.optString("i").ifBlank { "$symbol-$matchedAt-$i" }
            engine.add(MarketTrade(tradeId, matchedAt, tradePrice, volume, side == "Buy"), timestamp)
            // Direct tick-to-position path: profit protection does not wait for the next scan.
            PaperPositionGuardian.onMarketPrice(appContext, symbol, tradePrice, timestamp, "BYBIT:publicTrade")
        }
        cvd[symbol] = net
        if (price > 0.0) lastPrice[symbol] = price
        lastTradeAt[symbol] = tradeTime
    }

    private fun handleKline(topic: String, root: JSONObject, timestamp: Long) {
        val parts = topic.split('.')
        if (parts.size != 3) return
        val interval = parts[1].toLongOrNull() ?: return
        val symbol = parts[2]
        val intervalMs = interval * 60_000L
        val data = root.optJSONArray("data") ?: return
        val store = candleStores.getOrPut("$symbol:$interval") { MarketCandleStore(intervalMs) }
        for (i in 0 until data.length()) {
            val item = data.optJSONObject(i) ?: continue
            val start = item.optLong("start", -1L)
            val end = item.optLong("end", -1L)
            val updatedAt = item.optLong("timestamp", timestamp)
            val candle = MarketCandle(
                startTimeMs = start,
                endTimeMs = end,
                open = item.optString("open").toDoubleOrNull() ?: Double.NaN,
                high = item.optString("high").toDoubleOrNull() ?: Double.NaN,
                low = item.optString("low").toDoubleOrNull() ?: Double.NaN,
                close = item.optString("close").toDoubleOrNull() ?: Double.NaN,
                volume = item.optString("volume").toDoubleOrNull() ?: Double.NaN,
                turnover = item.optString("turnover").toDoubleOrNull() ?: Double.NaN,
                confirmed = item.optBoolean("confirm"),
                updatedAtMs = updatedAt
            )
            store.upsert(candle, timestamp)
        }
    }

    private fun handleTicker(topic: String, root: JSONObject, timestamp: Long) {
        val symbol = topic.substringAfterLast('.')
        val data = root.optJSONObject("data") ?: return
        val previous = lastTicker[symbol] ?: JSONObject()
        val keys = data.keys()
        while (keys.hasNext()) { val key = keys.next(); previous.put(key, data.opt(key)) }
        previous.put("_receivedAt", timestamp)
        lastTicker[symbol] = previous
        previous.optString("lastPrice").toDoubleOrNull()?.takeIf { it > 0.0 }?.let {
            lastPrice[symbol] = it
            PaperPositionGuardian.onMarketPrice(appContext, symbol, it, timestamp, "BYBIT:ticker")
        }
        lastTradeAt.putIfAbsent(symbol, timestamp)
    }

    private fun handleLiquidations(topic: String, root: JSONObject, timestamp: Long) {
        val symbol = topic.substringAfterLast(".")
        val events = root.optJSONArray("data") ?: return
        val buffer = liquidations.getOrPut(symbol) { mutableListOf() }
        synchronized(buffer) {
            for (i in 0 until events.length()) {
                val event = events.optJSONObject(i) ?: continue
                val side = event.optString("S")
                val positionSide = BybitStreamConfig.liquidatedPositionSide(side) ?: continue
                val quantity = event.optString("v").toDoubleOrNull() ?: continue
                val price = event.optString("p").toDoubleOrNull() ?: continue
                if (quantity <= 0.0 || price <= 0.0 || (side != "Buy" && side != "Sell")) continue
                buffer.add(JSONObject().put("side", side).put("positionSide", positionSide).put("quantity", quantity).put("price", price)
                    .put("value", quantity * price).put("time", event.optLong("T", timestamp)))
            }
            while (buffer.size > 20) buffer.removeAt(0)
        }
    }

    private fun liquidationJson(): JSONObject {
        val result = JSONObject()
        liquidations.forEach { (symbol, events) ->
            val array = JSONArray()
            synchronized(events) { events.forEach { array.put(it) } }
            result.put(symbol, array)
        }
        return result
    }
    private fun persistIfDue(now: Long) {
        if (now - lastPersistAt < 1_000L) return
        lastPersistAt = now
        appContext?.let { StreamDiagnostics.persist(it, connected) }
        val bookJson = JSONObject()
        books.forEach { (symbol, book) ->
            val m = book.metrics(nowMs = now) ?: return@forEach
            bookJson.put(symbol, JSONObject().put("bestBid", m.bestBid).put("bestAsk", m.bestAsk)
                .put("spreadPct", m.spreadPct).put("bidDepth", m.bidDepth).put("askDepth", m.askDepth)
                .put("imbalance", m.imbalance).put("microprice", m.microprice).put("updateId", m.updateId)
                .put("sequence", m.sequence).put("updatedAt", m.updatedAtMs))
        }
        val tickerJson = JSONObject()
        lastTicker.forEach { (symbol, data) -> tickerJson.put(symbol, data) }
        val flowJson = JSONObject()
        cvd.forEach { (symbol, value) ->
            flowJson.put(symbol, JSONObject().put("cvd", value).put("lastPrice", lastPrice[symbol] ?: 0.0)
                .put("lastTradeAt", lastTradeAt[symbol] ?: 0L))
        }
        val intelligenceJson = JSONObject()
        intelligence.forEach { (symbol, engine) ->
            val referencePrice = lastPrice[symbol] ?: return@forEach
            val bucketSize = (referencePrice * 0.0005).coerceAtLeast(1e-8)
            val snapshot = engine.snapshot(now, bucketSize) ?: return@forEach
            intelligenceJson.put(symbol, JSONObject()
                .put("cvd1m", snapshot.oneMinute.cvd).put("cvd5m", snapshot.fiveMinutes.cvd)
                .put("cvd15m", snapshot.fifteenMinutes.cvd)
                .put("buy1m", snapshot.oneMinute.buyVolume).put("sell1m", snapshot.oneMinute.sellVolume)
                .put("buy5m", snapshot.fiveMinutes.buyVolume).put("sell5m", snapshot.fiveMinutes.sellVolume)
                .put("vwap1m", snapshot.oneMinute.vwap).put("vwap5m", snapshot.fiveMinutes.vwap)
                .put("vwap15m", snapshot.fifteenMinutes.vwap)
                .put("poc", snapshot.pointOfControl ?: JSONObject.NULL)
                .put("profileBucketSize", snapshot.profileBucketSize)
                .put("latestTradeAt", snapshot.latestTradeAtMs ?: 0L)
                .put("ageMs", snapshot.ageMs ?: -1L).put("fresh", snapshot.isFresh)
                .put("complete", snapshot.isComplete))
        }
        val klineJson = JSONObject()
        candleStores.forEach { (key, store) ->
            val snapshot = store.snapshot(now) ?: return@forEach
            val latest = snapshot.candles.lastOrNull() ?: return@forEach
            klineJson.put(key, JSONObject().put("count", snapshot.candles.size)
                .put("fresh", snapshot.isFresh).put("gap", snapshot.hasGap)
                .put("latestStart", snapshot.latestStartTimeMs).put("close", latest.close)
                .put("confirmed", latest.confirmed).put("updatedAt", latest.updatedAtMs))
        }
        appContext?.getSharedPreferences("paper", Context.MODE_PRIVATE)?.edit()
            ?.putString("liveOrderBookMetrics", bookJson.toString())
            ?.putString("liveMarketTickers", tickerJson.toString())
            ?.putString("liveTradeFlow", flowJson.toString())
            ?.putString("liveMarketIntelligence", intelligenceJson.toString())
            ?.putString("liveKlineMetrics", klineJson.toString())
            ?.putString("liveLiquidations", liquidationJson().toString())
            ?.putLong("liveMarketUpdatedAt", now)
            ?.putString("liveMarketStreamStatus", "Подключено • публичные данные Bybit")?.apply()
    }

    private fun setStatus(value: String) {
        appContext?.getSharedPreferences("paper", Context.MODE_PRIVATE)?.edit()
            ?.putString("liveMarketStreamStatus", value)
            ?.putLong("liveMarketStatusAt", System.currentTimeMillis())?.apply()
    }
}
