package com.zamir.bybitaitrader

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.floor

/**
 * Paper-only momentum trailing policy.
 * At +2.5% peak gain, lock +2.0%. Thereafter the stop follows every new
 * market-tick high with a 0.5 percentage-point gap. Confirmed sell pressure
 * plus a negative order book tightens that gap to 0.25 points.
 * The stop is monotonic and is never lowered.
 */
object AdaptiveProfitPolicy {
    const val ACTIVATION_GAIN_PCT = 2.5
    private const val INITIAL_LOCKED_GAIN_PCT = 2.0
    private const val NORMAL_TRAIL_GAP_PCT = 0.5
    private const val WEAK_FLOW_TRAIL_GAP_PCT = 0.25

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
        if (peakGainPct + 1e-9 < ACTIVATION_GAIN_PCT) {
            val stop = max(initialStop, previous ?: initialStop)
            return Decision(false, stop, (stop / entryPrice - 1.0) * 100.0,
                null, 2.0, false, "Начальная защита −2%; динамический трейлинг включится после +2,5%", 0)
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
        val trailGapPct = if (flowWeak) WEAK_FLOW_TRAIL_GAP_PCT else NORMAL_TRAIL_GAP_PCT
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

        // +2.5% activates +2.0% protection. Every new high tick moves the
        // floor up immediately; sell pressure tightens the gap, never loosens it.
        val lockedFloorPct = max(INITIAL_LOCKED_GAIN_PCT, peakGainPct - trailGapPct)
        val candidate = entryPrice * (1.0 + lockedFloorPct / 100.0)
        val stop = max(previous ?: 0.0, candidate)
        val stopGain = (stop / entryPrice - 1.0) * 100.0
        val step = floor((peakGainPct - ACTIVATION_GAIN_PCT + 1e-9).coerceAtLeast(0.0)).toInt()
        val reason = when {
            flowStronglyWeak -> "Сильный поток продавцов подтверждён в 1м/5м — трейлинг ускорен до 0,25 п.п."
            flowWeak -> "Поток продавцов и отрицательный стакан — трейлинг ускорен до 0,25 п.п."
            else -> "Импульсный трейлинг: стоп на 0,5 п.п. ниже максимума; стоп повышается на каждом новом тике"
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
