package com.zamir.bybitaitrader

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.floor

/**
 * Paper-only adaptive trailing policy. No fixed profit target.
 * The stop is monotonic: once raised, it can never be lowered.
 */
object AdaptiveProfitPolicy {
    const val ACTIVATION_GAIN_PCT = 3.0
    private const val MIN_LOCKED_GAIN_PCT = 0.10

    data class Decision(
        val active: Boolean,
        val stopPrice: Double,
        val stopGainPct: Double,
        val atrPct: Double?,
        val multiplier: Double,
        val flowWeak: Boolean,
        val reason: String,
        val step: Int
    )

    fun evaluate(
        entryPrice: Double,
        currentPrice: Double,
        peakPrice: Double,
        previousStopPrice: Double?,
        candles: CandleSeriesSnapshot?,
        book: OrderBookMetrics?,
        flow: MarketIntelligenceSnapshot?,
        nowMs: Long
    ): Decision {
        require(entryPrice.isFinite() && entryPrice > 0.0)
        require(currentPrice.isFinite() && currentPrice > 0.0)
        require(peakPrice.isFinite() && peakPrice > 0.0)

        val initialStop = entryPrice * 0.98
        val peakGainPct = (peakPrice / entryPrice - 1.0) * 100.0
        val previous = previousStopPrice?.takeIf { it.isFinite() && it > 0.0 }
        if (peakGainPct < ACTIVATION_GAIN_PCT) {
            val stop = max(initialStop, previous ?: initialStop)
            return Decision(false, stop, (stop / entryPrice - 1.0) * 100.0,
                null, 2.0, false, "Начальная защита −2%; фиксация прибыли включится после +3%", 0)
        }

        val validFlow = flow?.takeIf {
            it.isFresh && it.ageMs != null && it.ageMs <= 15_000L &&
                it.oneMinute.tradeCount >= 5 && it.fiveMinutes.tradeCount >= 10
        }
        val validBook = book?.takeIf {
            nowMs >= it.updatedAtMs && nowMs - it.updatedAtMs <= 5_000L &&
                it.imbalance.isFinite() && it.spreadPct.isFinite()
        }
        val oneMinuteSell = validFlow != null &&
            validFlow.oneMinute.sellVolume > validFlow.oneMinute.buyVolume * 1.10
        val fiveMinuteSell = validFlow != null &&
            validFlow.fiveMinutes.sellVolume > validFlow.fiveMinutes.buyVolume * 1.05
        val negativeBook = validBook != null && validBook.imbalance <= -0.10
        val flowWeak = oneMinuteSell && negativeBook
        val flowStronglyWeak = flowWeak && fiveMinuteSell
        val multiplier = when {
            flowStronglyWeak -> 1.35
            flowWeak -> 1.65
            else -> 2.0
        }

        val confirmed = candles?.takeIf { it.isFresh && !it.hasGap }
            ?.candles?.filter { it.confirmed && it.updatedAtMs <= nowMs }
            .orEmpty()
        val atr = calculateAtr(confirmed)
        val atrPct = atr?.let { it / peakPrice * 100.0 }
        val atrStop = if (atr != null) peakPrice - atr * multiplier else null
        val swingLow = confirmed.takeLast(5).takeIf { it.size >= 3 }?.minOfOrNull { it.low }
        // Keep a small buffer below the confirmed swing low to avoid exiting on a single touch.
        val structureStop = swingLow?.let { it * 0.998 }?.takeIf { it > entryPrice * (1.0 + MIN_LOCKED_GAIN_PCT / 100.0) }

        // At +3% peak lock +2%; each additional full +1 percentage point
        // raises the guaranteed floor by another +1 point. The floor is monotonic.
        val lockedFloorPct = floor(peakGainPct - 1.0 + 1e-9).coerceAtLeast(2.0)
        var candidate = entryPrice * (1.0 + lockedFloorPct / 100.0)
        if (atrStop != null && atrStop.isFinite()) candidate = max(candidate, atrStop)
        if (structureStop != null && structureStop.isFinite()) candidate = max(candidate, structureStop)
        // Do not place a newly calculated stop above the current quote; retain the old stop
        // instead, which may legitimately trigger if price has already crossed it.
        if (candidate > currentPrice && (previous == null || previous <= currentPrice)) {
            candidate = currentPrice * 0.999
        }
        val stop = max(previous ?: 0.0, candidate)
        val stopGain = (stop / entryPrice - 1.0) * 100.0
        val step = floor((peakGainPct - ACTIVATION_GAIN_PCT + 1e-9).coerceAtLeast(0.0)).toInt()
        val reason = when {
            flowStronglyWeak -> "Поток продавцов подтверждён в 1м/5м и стакан ослаб — стоп подтянут"
            flowWeak -> "Покупательский поток ослаб и дисбаланс стакана отрицательный — защита ускорена"
            atrPct != null && structureStop != null -> "Стоп по ATR + подтверждённой структуре; поток не требует ускорения"
            atrPct != null -> "Стоп по ATR; структура ещё не подтверждена"
            else -> "Прибыль защищена на +${String.format(java.util.Locale.US, "%.2f", lockedFloorPct)}%; ждём свежие свечи для ATR и структуры"
        }
        return Decision(true, stop, stopGain, atrPct, multiplier, flowWeak, reason, step)
    }

    private fun calculateAtr(candles: List<MarketCandle>): Double? {
        if (candles.size < 15) return null
        val sample = candles.takeLast(15)
        val ranges = sample.drop(1).mapIndexed { index, candle ->
            val previousClose = sample[index].close
            max(candle.high - candle.low,
                max(abs(candle.high - previousClose), abs(candle.low - previousClose)))
        }.filter { it.isFinite() && it > 0.0 }
        return ranges.takeLast(14).takeIf { it.size == 14 }?.average()
            ?.takeIf { it.isFinite() && it > 0.0 }
    }
}
