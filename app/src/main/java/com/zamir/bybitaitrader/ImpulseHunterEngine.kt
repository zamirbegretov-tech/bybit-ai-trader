package com.zamir.bybitaitrader

import kotlin.math.max
import kotlin.math.min

/** Early, read-only impulse radar. It never opens positions by itself. */
data class ImpulseCandidate(
    val symbol: String,
    val price: Double,
    val stage: Int,
    val score: Int,
    val move1mPct: Double,
    val move3mPct: Double,
    val move5mPct: Double,
    val buyImbalance1m: Double,
    val bookImbalance: Double,
    val reason: String
)

object ImpulseHunterEngine {
    fun evaluate(
        symbol: String,
        series: CandleSeriesSnapshot?,
        book: OrderBookMetrics?,
        flow: MarketIntelligenceSnapshot?,
        nowMs: Long = System.currentTimeMillis()
    ): ImpulseCandidate? {
        if (ActiveAltcoinUniverse.EXCLUDED_SYMBOLS.contains(symbol)) return null
        if (series == null || !series.isFresh || series.hasGap || series.candles.size < 12) return null
        if (book == null || nowMs < book.updatedAtMs || nowMs - book.updatedAtMs > 5_000L) return null
        if (flow == null || !flow.isFresh || flow.ageMs == null || flow.ageMs !in 0L..5_000L) return null

        val candles = series.candles.takeLast(20)
        val price = candles.last().close
        if (!price.isFinite() || price <= 0.0) return null
        val one = candles.last()
        val previous = candles[candles.lastIndex - 1]
        val move1 = (one.close / previous.close - 1.0) * 100.0
        val move3 = (one.close / candles[candles.lastIndex - 3].open - 1.0) * 100.0
        val move5 = (one.close / candles[candles.lastIndex - 5].open - 1.0) * 100.0

        val recent = candles.takeLast(6)
        val rangePct = ((recent.maxOf { it.high } / recent.minOf { it.low }) - 1.0) * 100.0
        val compression = rangePct <= 1.10
        val priorHigh = candles.dropLast(1).takeLast(5).maxOf { it.high }
        val breakout = one.close > priorHigh && one.close > one.open
        val baseVolume = candles.dropLast(1).takeLast(5).map { it.volume }.average().coerceAtLeast(1e-12)
        val volumeRatio = one.volume / baseVolume

        val oneTotal = flow.oneMinute.buyVolume + flow.oneMinute.sellVolume
        val fiveTotal = flow.fiveMinutes.buyVolume + flow.fiveMinutes.sellVolume
        if (flow.thirtySeconds.tradeCount < 3 || flow.oneMinute.tradeCount < 5 || oneTotal <= 0.0 || fiveTotal <= 0.0) return null
        val microImbalance = flow.thirtySeconds.buyImbalance
        val buyImbalance = (flow.oneMinute.buyVolume - flow.oneMinute.sellVolume) / oneTotal
        val fiveImbalance = (flow.fiveMinutes.buyVolume - flow.fiveMinutes.sellVolume) / fiveTotal
        val bookImbalance = book.imbalance
        val mid = (book.bestBid + book.bestAsk) / 2.0
        val micropriceBullish = mid > 0.0 && book.microprice > mid
        val vwapBullish = flow.fiveMinutes.vwap > 0.0 && price >= flow.fiveMinutes.vwap
        val spreadSafe = book.spreadPct.isFinite() && book.spreadPct in 0.0..ActiveAltcoinUniverse.MAX_ENTRY_SPREAD_PCT

        var score = 0
        if (compression) score += 12
        if (microImbalance >= 0.18) score += 18
        if (buyImbalance >= 0.12) score += 12
        if (fiveImbalance >= 0.05) score += 10
        if (bookImbalance >= 0.10) score += 15
        if (micropriceBullish) score += 8
        if (vwapBullish) score += 8
        if (move1 >= 0.05 && move1 <= 0.65) score += 8
        if (volumeRatio >= 1.25) score += 8
        if (!spreadSafe) score -= 25
        if (microImbalance < -0.08 || buyImbalance < -0.05 || fiveImbalance < -0.05) score -= 20
        score = score.coerceIn(0, 100)

        val prelaunch = compression && microImbalance >= 0.18 && buyImbalance >= 0.08 && bookImbalance >= 0.10 &&
            micropriceBullish && vwapBullish && spreadSafe
        val launch = breakout && volumeRatio >= 1.35 && microImbalance >= 0.12 && buyImbalance >= 0.12 &&
            bookImbalance >= 0.08 && spreadSafe && score >= 65
        val stage = when {
            launch -> 3
            prelaunch && score >= 55 -> 2
            score >= 35 -> 1
            else -> 0
        }
        if (stage == 0) return null

        val reason = when (stage) {
            3 -> "ЗАПУСК: пробой локального максимума + объём ${"%.2f".format(java.util.Locale.US, volumeRatio)}× и LIVE-покупки."
            2 -> "ПРЕДИМПУЛЬС: сжатие диапазона, покупательский CVD, поддержка стакана и цена выше VWAP."
            else -> "ПОДГОТОВКА: ранние признаки спроса есть, но полного подтверждения запуска нет."
        } + " CVD 30s ${"%.2f".format(java.util.Locale.US, microImbalance)}, CVD 1m ${"%.2f".format(java.util.Locale.US, buyImbalance)}, стакан ${"%.2f".format(java.util.Locale.US, bookImbalance)}, спред ${"%.3f".format(java.util.Locale.US, book.spreadPct)}%."

        return ImpulseCandidate(symbol, price, stage, score, move1, move3, move5,
            buyImbalance, bookImbalance, reason)
    }

    fun rank(candidates: List<ImpulseCandidate>): List<ImpulseCandidate> =
        candidates.sortedWith(compareByDescending<ImpulseCandidate> { it.stage }
            .thenByDescending { it.score }
            .thenByDescending { it.move1mPct })
}
