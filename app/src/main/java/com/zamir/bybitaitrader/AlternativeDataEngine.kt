package com.zamir.bybitaitrader

import kotlin.math.max

/**
 * Read-only institutional-style signal fusion built from public market data.
 *
 * It does not identify a specific market maker or prove whale accumulation. It scores
 * observable evidence: seller absorption near lows, order-book support, aggressor flow,
 * VWAP reclaim and volume expansion. Missing/stale data fails closed for entry approval.
 */
data class AlternativeDataInput(
    val price: Double,
    val recentLow: Double,
    val priceChange5mPct: Double,
    val volumeRatio: Double,
    val book: OrderBookMetrics?,
    val flow: MarketIntelligenceSnapshot?,
    val nowMs: Long
)

data class AlternativeDataAssessment(
    val score: Int,
    val isComplete: Boolean,
    val accumulationEvidence: Boolean,
    val sellerAbsorption: Boolean,
    val buyersInControl: Boolean,
    val distributionRisk: Boolean,
    val entryApproved: Boolean,
    val phaseLabel: String,
    val reason: String
)

object AlternativeDataEngine {
    fun evaluate(input: AlternativeDataInput): AlternativeDataAssessment {
        if (!input.price.isFinite() || input.price <= 0.0 ||
            !input.recentLow.isFinite() || input.recentLow <= 0.0 ||
            !input.priceChange5mPct.isFinite() ||
            !input.volumeRatio.isFinite() || input.volumeRatio < 0.0 ||
            input.nowMs <= 0L) {
            return blocked("Некорректные входные данные")
        }

        val book = input.book
        val flow = input.flow
        val bookFresh = book != null && input.nowMs >= book.updatedAtMs &&
            input.nowMs - book.updatedAtMs <= 5_000L &&
            book.imbalance.isFinite() && book.imbalance in -1.0..1.0 &&
            book.spreadPct.isFinite() && book.spreadPct >= 0.0
        val flowFresh = flow != null && flow.isFresh && flow.ageMs != null &&
            flow.ageMs in 0L..15_000L &&
            flow.oneMinute.tradeCount >= 5 && flow.fiveMinutes.tradeCount >= 5
        val complete = bookFresh && flowFresh
        if (!complete || book == null || flow == null) {
            return AlternativeDataAssessment(
                score = 0, isComplete = false, accumulationEvidence = false,
                sellerAbsorption = false, buyersInControl = false,
                distributionRisk = false, entryApproved = false,
                phaseLabel = "ДАННЫХ НЕДОСТАТОЧНО",
                reason = buildList {
                    if (!bookFresh) add("нет свежего стакана")
                    if (!flowFresh) add("нет достаточной свежей выборки исполненных сделок")
                }.joinToString(" • ")
            )
        }

        val oneTotal = flow.oneMinute.buyVolume + flow.oneMinute.sellVolume
        val fiveTotal = flow.fiveMinutes.buyVolume + flow.fiveMinutes.sellVolume
        if (!oneTotal.isFinite() || !fiveTotal.isFinite() || oneTotal <= 0.0 || fiveTotal <= 0.0) {
            return blocked("Некорректный объём исполненных сделок")
        }
        val oneImbalance = (flow.oneMinute.buyVolume - flow.oneMinute.sellVolume) / oneTotal
        val fiveImbalance = (flow.fiveMinutes.buyVolume - flow.fiveMinutes.sellVolume) / fiveTotal
        val distanceFromLowPct = (input.price / input.recentLow - 1.0) * 100.0
        val nearLow = distanceFromLowPct in 0.0..1.5
        val priceAboveVwap5 = flow.fiveMinutes.vwap.isFinite() &&
            flow.fiveMinutes.vwap > 0.0 && input.price >= flow.fiveMinutes.vwap
        val priceAboveVwap15 = flow.fifteenMinutes.vwap.isFinite() &&
            flow.fifteenMinutes.vwap > 0.0 && input.price >= flow.fifteenMinutes.vwap

        // Absorption: sellers remain aggressive, but price stops making meaningful downside progress.
        val sellerAbsorption = nearLow && oneImbalance <= -0.15 &&
            input.priceChange5mPct >= -0.25
        val buyersInControl = oneImbalance > 0.10 && fiveImbalance > 0.05 &&
            book.imbalance > 0.08 && priceAboveVwap5 && book.spreadPct <= 0.12
        val bookSupport = book.imbalance >= 0.15
        val volumeExpansion = input.volumeRatio >= 1.25

        // A possible distribution warning: price rises while executed flow is still sell-dominant.
        val distributionRisk = input.priceChange5mPct >= 0.25 &&
            oneImbalance <= -0.10 && !priceAboveVwap5
        val accumulationEvidence = sellerAbsorption ||
            (nearLow && bookSupport && volumeExpansion && fiveImbalance >= -0.05)

        var score = 0
        val notes = mutableListOf<String>()
        if (nearLow) { score += 10; notes += "цена близко к локальному минимуму" }
        if (sellerAbsorption) { score += 25; notes += "поглощение продаж у минимума" }
        if (bookSupport) { score += 15; notes += "поддержка BID в стакане" }
        if (buyersInControl) { score += 25; notes += "покупатели перехватывают инициативу" }
        if (priceAboveVwap15) { score += 10; notes += "возврат выше VWAP 15m" }
        if (volumeExpansion) { score += 5; notes += "объём выше базового" }
        if (distributionRisk) { score = max(0, score - 25); notes += "риск распределения: рост не подтверждён потоком" }
        if (notes.isEmpty()) notes += "убедительного признака накопления пока нет"

        val entryApproved = complete && buyersInControl && score >= 35 && !distributionRisk
        val phase = when {
            entryApproved -> "ПОКУПАТЕЛИ ПОДТВЕРЖДЕНЫ"
            sellerAbsorption -> "ВОЗМОЖНОЕ НАКОПЛЕНИЕ"
            accumulationEvidence -> "ЗОНА НАКОПЛЕНИЯ"
            distributionRisk -> "РИСК РАСПРЕДЕЛЕНИЯ"
            else -> "НАБЛЮДЕНИЕ"
        }
        notes += "CVD 1m ${fmt(oneImbalance)}, 5m ${fmt(fiveImbalance)}"
        notes += "дисбаланс стакана ${fmt(book.imbalance)}"
        notes += "отрыв от минимума ${fmt(distanceFromLowPct)}%"
        return AlternativeDataAssessment(
            score = score.coerceIn(0, 100),
            isComplete = true,
            accumulationEvidence = accumulationEvidence,
            sellerAbsorption = sellerAbsorption,
            buyersInControl = buyersInControl,
            distributionRisk = distributionRisk,
            entryApproved = entryApproved,
            phaseLabel = phase,
            reason = notes.joinToString(" • ")
        )
    }

    private fun blocked(reason: String) = AlternativeDataAssessment(
        score = 0, isComplete = false, accumulationEvidence = false,
        sellerAbsorption = false, buyersInControl = false,
        distributionRisk = false, entryApproved = false,
        phaseLabel = "ДАННЫХ НЕДОСТАТОЧНО", reason = reason
    )

    private fun fmt(value: Double) = String.format(java.util.Locale.US, "%.2f", value)
}
