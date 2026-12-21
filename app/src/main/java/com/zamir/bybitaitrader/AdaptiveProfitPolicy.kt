package com.zamir.bybitaitrader

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.floor

/**
 * Paper-only adaptive trailing policy. No fixed profit target.
 * The stop is monotonic: once raised, it can never be lowered.
 */
object AdaptiveProfitPolicy {
    const val ACTIVATION_GAIN_PCT = 0.3
    private const val MIN_LOCKED_GAIN_PCT = 0.1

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
        nowMs: Long,
        side: String = "LONG"
    ): Decision {
        require(entryPrice.isFinite() && entryPrice > 0.0)
        require(currentPrice.isFinite() && currentPrice > 0.0)
        require(peakPrice.isFinite() && peakPrice > 0.0)

        val isShort = side == "SHORT"
        val initialStop = entryPrice * (if (isShort) 1.01 else 0.99)
        val peakGainPct = if (isShort) (entryPrice / peakPrice - 1.0) * 100.0 else (peakPrice / entryPrice - 1.0) * 100.0
        val previous = previousStopPrice?.takeIf { it.isFinite() && it > 0.0 }
        if (peakGainPct < ACTIVATION_GAIN_PCT) {
            val stop = if (isShort) minOf(initialStop, previous ?: initialStop) else max(initialStop, previous ?: initialStop)
            val stopGain = if (isShort) (entryPrice / stop - 1.0) * 100.0 else (stop / entryPrice - 1.0) * 100.0
            return Decision(false, stop, stopGain,
                null, 2.0, false, "Начальная защита −1%; защита прибыли включится после +0,3%", 0)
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
        val positiveBook = validBook != null && validBook.imbalance >= 0.10
        val oneMinuteBuy = validFlow != null && validFlow.oneMinute.buyVolume > validFlow.oneMinute.sellVolume * 1.10
        val fiveMinuteBuy = validFlow != null && validFlow.fiveMinutes.buyVolume > validFlow.fiveMinutes.sellVolume * 1.05
        val flowWeak = if (isShort) oneMinuteBuy && positiveBook else oneMinuteSell && negativeBook
        val flowStronglyWeak = flowWeak && if (isShort) fiveMinuteBuy else fiveMinuteSell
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
        // Exact 0.1 percentage-point trailing gap from the best observed gain.
        // ATR and order-flow remain diagnostics only; they cannot tighten this user-defined gap.
        val lockedFloorPct = (peakGainPct - MIN_LOCKED_GAIN_PCT).coerceAtLeast(MIN_LOCKED_GAIN_PCT)
        val candidate = entryPrice * (if (isShort) 1.0 - lockedFloorPct / 100.0 else 1.0 + lockedFloorPct / 100.0)
        // Monotonic stop: tighten only, in the favorable direction for either side.
        val stop = if (isShort) minOf(previous ?: Double.POSITIVE_INFINITY, candidate) else max(previous ?: 0.0, candidate)
        val stopGain = if (isShort) (entryPrice / stop - 1.0) * 100.0 else (stop / entryPrice - 1.0) * 100.0
        val step = floor((peakGainPct - ACTIVATION_GAIN_PCT + 1e-9).coerceAtLeast(0.0)).toInt()
        val reason = when {
            flowStronglyWeak && isShort -> "Покупатели усилились в 1м/5м и стакан развернулся вверх — стоп SHORT подтянут"
            flowWeak && isShort -> "Покупательский поток усилился и стакан стал положительным — защита SHORT ускорена"
            flowStronglyWeak -> "Поток продавцов подтверждён в 1м/5м и стакан ослаб — стоп подтянут"
            flowWeak -> "Покупательский поток ослаб и дисбаланс стакана отрицательный — защита ускорена"
            else -> "Трейлинг: защита на 0,1 п.п. ниже максимальной прибыли; текущий минимум +${String.format(java.util.Locale.US, "%.2f", lockedFloorPct)}%"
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
