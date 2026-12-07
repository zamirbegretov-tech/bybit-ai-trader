package com.zamir.bybitaitrader

import java.util.TreeMap

data class BookLevel(val price: Double, val size: Double)

data class OrderBookMetrics(
    val bestBid: Double,
    val bestAsk: Double,
    val spreadPct: Double,
    val bidDepth: Double,
    val askDepth: Double,
    val imbalance: Double,
    val microprice: Double,
    val updateId: Long,
    val sequence: Long,
    val updatedAtMs: Long
)

enum class BookUpdateResult { APPLIED, IGNORED_OLD, NEEDS_SNAPSHOT, INVALID }

/**
 * In-memory Bybit V5 order-book state.
 *
 * REST/WebSocket transport is deliberately kept outside this class. A transport adapter
 * must call applySnapshot for each snapshot and applyDelta for each delta message.
 * Updates are committed atomically only when the resulting book remains valid.
 */
class BybitOrderBook(private val maxDepth: Int = 50) {
    private val bids = TreeMap<Double, Double>(compareByDescending { it })
    private val asks = TreeMap<Double, Double>()
    private var initialized = false
    private var updateId = 0L
    private var sequence = 0L
    private var updatedAt = 0L

    init { require(maxDepth in 1..200) }

    @Synchronized
    fun applySnapshot(
        bidLevels: List<BookLevel>,
        askLevels: List<BookLevel>,
        newUpdateId: Long,
        newSequence: Long,
        timestampMs: Long
    ): BookUpdateResult {
        if (newUpdateId < 0L || newSequence < 0L || timestampMs <= 0L ||
            !validLevels(bidLevels) || !validLevels(askLevels)) return BookUpdateResult.INVALID
        // A late REST bootstrap must never overwrite a newer WebSocket snapshot/delta.
        if (initialized && (newSequence < sequence || (newSequence == sequence && newUpdateId < updateId))) {
            return BookUpdateResult.IGNORED_OLD
        }

        val nextBids = TreeMap<Double, Double>(compareByDescending { it })
        val nextAsks = TreeMap<Double, Double>()
        bidLevels.forEach { if (it.size > 0.0) nextBids[it.price] = it.size }
        askLevels.forEach { if (it.size > 0.0) nextAsks[it.price] = it.size }
        trim(nextBids, maxDepth)
        trim(nextAsks, maxDepth)
        if (!isValidBook(nextBids, nextAsks)) return BookUpdateResult.INVALID

        bids.clear(); bids.putAll(nextBids)
        asks.clear(); asks.putAll(nextAsks)
        updateId = newUpdateId
        sequence = newSequence
        updatedAt = timestampMs
        initialized = true
        return BookUpdateResult.APPLIED
    }

    @Synchronized
    fun applyDelta(
        bidChanges: List<BookLevel>,
        askChanges: List<BookLevel>,
        newUpdateId: Long,
        newSequence: Long,
        timestampMs: Long
    ): BookUpdateResult {
        if (!initialized) return BookUpdateResult.NEEDS_SNAPSHOT
        if (newUpdateId <= updateId || newSequence < sequence) return BookUpdateResult.IGNORED_OLD
        if (timestampMs <= 0L || !validLevels(bidChanges) || !validLevels(askChanges)) {
            return BookUpdateResult.INVALID
        }

        val nextBids = TreeMap<Double, Double>(compareByDescending { it })
        val nextAsks = TreeMap<Double, Double>()
        nextBids.putAll(bids); nextAsks.putAll(asks)
        applyChanges(nextBids, bidChanges)
        applyChanges(nextAsks, askChanges)
        trim(nextBids, maxDepth); trim(nextAsks, maxDepth)
        if (!isValidBook(nextBids, nextAsks)) return BookUpdateResult.INVALID

        bids.clear(); bids.putAll(nextBids)
        asks.clear(); asks.putAll(nextAsks)
        updateId = newUpdateId
        sequence = newSequence
        updatedAt = timestampMs
        return BookUpdateResult.APPLIED
    }

    @Synchronized
    fun metrics(depth: Int = minOf(10, maxDepth), nowMs: Long = System.currentTimeMillis()): OrderBookMetrics? {
        if (!initialized || depth !in 1..maxDepth || !isFresh(nowMs, 5_000L)) return null
        val bid = bids.firstEntry() ?: return null
        val ask = asks.firstEntry() ?: return null
        val mid = (bid.key + ask.key) / 2.0
        if (mid <= 0.0) return null
        val bidQty = bids.values.take(depth).sum()
        val askQty = asks.values.take(depth).sum()
        val total = bidQty + askQty
        if (total <= 0.0) return null
        return OrderBookMetrics(
            bestBid = bid.key,
            bestAsk = ask.key,
            spreadPct = (ask.key - bid.key) / mid * 100.0,
            bidDepth = bidQty,
            askDepth = askQty,
            imbalance = (bidQty - askQty) / total,
            microprice = (ask.key * bidQty + bid.key * askQty) / total,
            updateId = updateId,
            sequence = sequence,
            updatedAtMs = updatedAt
        )
    }

    @Synchronized
    fun isFresh(nowMs: Long = System.currentTimeMillis(), maxAgeMs: Long = 5_000L): Boolean =
        initialized && maxAgeMs > 0L && nowMs >= updatedAt && nowMs - updatedAt <= maxAgeMs

    @Synchronized
    fun clear() {
        bids.clear(); asks.clear()
        initialized = false
        updateId = 0L; sequence = 0L; updatedAt = 0L
    }

    private fun validLevels(levels: List<BookLevel>): Boolean =
        levels.all { it.price.isFinite() && it.price > 0.0 && it.size.isFinite() && it.size >= 0.0 }

    private fun applyChanges(book: TreeMap<Double, Double>, changes: List<BookLevel>) {
        changes.forEach { level ->
            if (level.size == 0.0) book.remove(level.price) else book[level.price] = level.size
        }
    }

    private fun isValidBook(bidBook: TreeMap<Double, Double>, askBook: TreeMap<Double, Double>): Boolean {
        if (bidBook.isEmpty() || askBook.isEmpty()) return false
        val bestBid = bidBook.firstKey()
        val bestAsk = askBook.firstKey()
        return bestBid < bestAsk && bidBook.values.all { it > 0.0 && it.isFinite() } &&
            askBook.values.all { it > 0.0 && it.isFinite() }
    }

    private fun <K> trim(book: TreeMap<K, Double>, limit: Int) {
        while (book.size > limit) book.pollLastEntry()
    }
}
