package com.zamir.bybitaitrader

import java.util.ArrayDeque

/** Validated public-trade sample. quantity is the exchange-reported contract/base quantity. */
data class MarketTrade(
    val id: String,
    val timestampMs: Long,
    val price: Double,
    val quantity: Double,
    /** true when the exchange reports aggressor side Buy; false for Sell. */
    val buyerAggressor: Boolean
)

data class WindowFlow(
    val cvd: Double,
    val buyVolume: Double,
    val sellVolume: Double,
    val vwap: Double,
    val tradeCount: Int
)

data class ThirtySecondFlow(
    val cvd: Double,
    val buyVolume: Double,
    val sellVolume: Double,
    val tradeCount: Int,
    val buyImbalance: Double
)

data class MarketIntelligenceSnapshot(
    val oneMinute: WindowFlow,
    val fiveMinutes: WindowFlow,
    val fifteenMinutes: WindowFlow,
    val pointOfControl: Double?,
    val profileBucketSize: Double,
    val latestTradeAtMs: Long?,
    val ageMs: Long?,
    val isFresh: Boolean,
    val isComplete: Boolean,
    val thirtySeconds: ThirtySecondFlow = ThirtySecondFlow(0.0, 0.0, 0.0, 0, 0.0)
)

/**
 * Bounded, replayable calculations over public trades.
 * CVD is signed exchange quantity (not USDT notional); VWAP is quantity-weighted.
 * The volume profile is an approximation bucketed by caller-supplied price increment.
 */
class MarketIntelligence(private val capacity: Int = 5_000) {
    private val trades = ArrayDeque<MarketTrade>()
    private val seenIds = LinkedHashSet<String>()
    private var oldestEvictedAtMs: Long? = null
    private var firstTradeAtMs: Long? = null

    init { require(capacity in 100..100_000) }

    @Synchronized
    fun add(trade: MarketTrade, nowMs: Long): Boolean {
        if (trade.id.isBlank() || trade.timestampMs <= 0L || trade.timestampMs > nowMs + 2_000L ||
            !trade.price.isFinite() || trade.price <= 0.0 ||
            !trade.quantity.isFinite() || trade.quantity <= 0.0) return false
        while (trades.isNotEmpty() && trades.peekFirst().timestampMs <= nowMs - 15 * 60_000L) {
            seenIds.remove(trades.removeFirst().id)
        }
        if (!seenIds.add(trade.id)) return false
        if (firstTradeAtMs == null) firstTradeAtMs = trade.timestampMs
        trades.addLast(trade)
        while (trades.size > capacity) {
            val removed = trades.removeFirst()
            oldestEvictedAtMs = removed.timestampMs
            seenIds.remove(removed.id)
        }
        return true
    }

    @Synchronized
    fun snapshot(nowMs: Long, profileBucketSize: Double, freshnessMs: Long = 15_000L): MarketIntelligenceSnapshot? {
        require(profileBucketSize.isFinite() && profileBucketSize > 0.0)
        require(freshnessMs > 0L)
        if (trades.isEmpty() || nowMs <= 0L) return null
        val valid = trades.filter { it.timestampMs <= nowMs }
        if (valid.isEmpty()) return null
        val latest = valid.maxOf { it.timestampMs }
        val age = (nowMs - latest).coerceAtLeast(0L)

        fun flow(windowMs: Long): WindowFlow {
            val selected = valid.filter { it.timestampMs > nowMs - windowMs }
            var buy = 0.0
            var sell = 0.0
            var priceTimesQty = 0.0
            var totalQty = 0.0
            selected.forEach { trade ->
                if (trade.buyerAggressor) buy += trade.quantity else sell += trade.quantity
                priceTimesQty += trade.price * trade.quantity
                totalQty += trade.quantity
            }
            return WindowFlow(
                cvd = buy - sell,
                buyVolume = buy,
                sellVolume = sell,
                vwap = if (totalQty > 0.0) priceTimesQty / totalQty else 0.0,
                tradeCount = selected.size
            )
        }

        val profileTrades = valid.filter { it.timestampMs > nowMs - 15 * 60_000L }
        val profile = HashMap<Long, Double>()
        profileTrades.forEach { trade ->
            val bucket = kotlin.math.floor(trade.price / profileBucketSize).toLong()
            profile[bucket] = (profile[bucket] ?: 0.0) + trade.quantity
        }
        val poc = profile.maxByOrNull { it.value }?.key?.let { (it + 0.5) * profileBucketSize }

        val micro = valid.filter { it.timestampMs > nowMs - 30_000L }
        val microBuy = micro.filter { it.buyerAggressor }.sumOf { it.quantity }
        val microSell = micro.filterNot { it.buyerAggressor }.sumOf { it.quantity }
        val microTotal = microBuy + microSell
        val microFlow = ThirtySecondFlow(
            cvd = microBuy - microSell,
            buyVolume = microBuy,
            sellVolume = microSell,
            tradeCount = micro.size,
            buyImbalance = if (microTotal > 0.0) (microBuy - microSell) / microTotal else 0.0
        )

        return MarketIntelligenceSnapshot(
            thirtySeconds = microFlow,
            oneMinute = flow(60_000L),
            fiveMinutes = flow(5 * 60_000L),
            fifteenMinutes = flow(15 * 60_000L),
            pointOfControl = poc,
            profileBucketSize = profileBucketSize,
            latestTradeAtMs = latest,
            ageMs = age,
            isFresh = age <= freshnessMs,
            isComplete = (firstTradeAtMs ?: nowMs) <= nowMs - 15 * 60_000L &&
                (oldestEvictedAtMs == null || oldestEvictedAtMs!! <= nowMs - 15 * 60_000L)
        )
    }

    @Synchronized
    fun clear() {
        trades.clear()
        seenIds.clear()
        oldestEvictedAtMs = null
        firstTradeAtMs = null
    }

    @Synchronized
    fun size(): Int = trades.size
}

/** Bybit kline update. Confirmed candles are immutable once accepted. */
data class MarketCandle(
    val startTimeMs: Long,
    val endTimeMs: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volume: Double,
    val turnover: Double,
    val confirmed: Boolean,
    val updatedAtMs: Long = endTimeMs
)

data class CandleSeriesSnapshot(
    val candles: List<MarketCandle>,
    val isFresh: Boolean,
    val hasGap: Boolean,
    val latestStartTimeMs: Long
)

/** Bounded candle store with in-progress candle replacement and duplicate/out-of-order protection. */
class MarketCandleStore(
    val intervalMs: Long,
    private val capacity: Int = 300
) {
    private val candles = java.util.TreeMap<Long, MarketCandle>()

    init {
        require(intervalMs > 0L)
        require(capacity in 10..5_000)
    }

    @Synchronized
    fun upsert(candle: MarketCandle, nowMs: Long): Boolean {
        if (candle.startTimeMs <= 0L || candle.endTimeMs < candle.startTimeMs ||
            candle.startTimeMs > nowMs + intervalMs || candle.updatedAtMs <= 0L || candle.updatedAtMs > nowMs + 2_000L ||
            !listOf(candle.open, candle.high, candle.low, candle.close, candle.volume, candle.turnover).all { it.isFinite() } ||
            candle.open <= 0.0 || candle.high <= 0.0 || candle.low <= 0.0 || candle.close <= 0.0 ||
            candle.volume < 0.0 || candle.turnover < 0.0 ||
            candle.high < maxOf(candle.open, candle.close, candle.low) ||
            candle.low > minOf(candle.open, candle.close, candle.high)) return false
        val existing = candles[candle.startTimeMs]
        if (existing?.confirmed == true) return false
        if (existing != null && candle.endTimeMs < existing.endTimeMs) return false
        candles[candle.startTimeMs] = candle
        while (candles.size > capacity) candles.pollFirstEntry()
        return true
    }

    @Synchronized
    fun snapshot(nowMs: Long, freshnessMs: Long = intervalMs * 2): CandleSeriesSnapshot? {
        if (candles.isEmpty()) return null
        val values = candles.values.toList()
        val latest = values.last()
        val age = nowMs - latest.updatedAtMs
        val hasGap = values.zipWithNext().any { (a, b) -> b.startTimeMs - a.startTimeMs != intervalMs }
        return CandleSeriesSnapshot(
            candles = values,
            isFresh = age >= 0L && age <= freshnessMs,
            hasGap = hasGap,
            latestStartTimeMs = latest.startTimeMs
        )
    }

    @Synchronized
    fun clear() = candles.clear()
}
