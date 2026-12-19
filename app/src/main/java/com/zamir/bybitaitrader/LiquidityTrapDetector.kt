package com.zamir.bybitaitrader

/**
 * Conservative anomaly screen for visible order-book liquidity.
 * It detects disagreement between displayed depth and executed aggressor flow;
 * it does not claim to prove spoofing or identify a trader's intent.
 */
data class LiquidityTrapAssessment(
    val penalty: Int,
    val suspected: Boolean,
    val approved: Boolean,
    val tradeImbalance1m: Double?,
    val tradeImbalance5m: Double?,
    val bookImbalance: Double?,
    val spreadPct: Double?,
    val priceAboveVwap: Boolean,
    val reason: String
)

object LiquidityTrapDetector {
    fun evaluate(book: OrderBookMetrics?, flow: MarketIntelligenceSnapshot?, price: Double, nowMs: Long): LiquidityTrapAssessment {
        val bookFresh = book != null && nowMs >= book.updatedAtMs &&
            nowMs - book.updatedAtMs <= 5_000L &&
            book.imbalance.isFinite() && book.imbalance in -1.0..1.0 &&
            book.spreadPct.isFinite() && book.spreadPct >= 0.0
        val flowFresh = flow != null && flow.isFresh && flow.ageMs != null &&
            flow.ageMs in 0L..15_000L && flow.oneMinute.tradeCount >= 5 &&
            flow.fiveMinutes.tradeCount >= 5
        if (!bookFresh || !flowFresh || book == null || flow == null) {
            val missing = buildList {
                if (!bookFresh) add("нет свежего стакана")
                if (!flowFresh) add("нет достаточной свежей выборки исполненных сделок")
            }.joinToString(" • ")
            return LiquidityTrapAssessment(100, true, false, null, null,
                book?.imbalance, book?.spreadPct, false, "БЛОК: $missing")
        }

        val oneTotal = flow.oneMinute.buyVolume + flow.oneMinute.sellVolume
        val fiveTotal = flow.fiveMinutes.buyVolume + flow.fiveMinutes.sellVolume
        if (!oneTotal.isFinite() || !fiveTotal.isFinite() || oneTotal <= 0.0 || fiveTotal <= 0.0) {
            return LiquidityTrapAssessment(100, true, false, null, null,
                book.imbalance, book.spreadPct, false, "БЛОК: некорректный объём исполненных сделок")
        }
        val oneImbalance = ((flow.oneMinute.buyVolume - flow.oneMinute.sellVolume) / oneTotal).coerceIn(-1.0, 1.0)
        val fiveImbalance = ((flow.fiveMinutes.buyVolume - flow.fiveMinutes.sellVolume) / fiveTotal).coerceIn(-1.0, 1.0)
        val priceAboveVwap = price.isFinite() && price > 0.0 &&
            flow.fiveMinutes.vwap.isFinite() && flow.fiveMinutes.vwap > 0.0 &&
            price >= flow.fiveMinutes.vwap
        var penalty = 0
        val notes = mutableListOf<String>()

        if (book.imbalance >= 0.55 && oneImbalance <= 0.05) {
            penalty += 20
            notes += "крупный перевес BID не подтверждён покупательскими сделками"
        }
        if (book.imbalance <= -0.55 && oneImbalance >= -0.05) {
            penalty += 20
            notes += "крупный перевес ASK не подтверждён продавцовскими сделками"
        }
        if ((book.imbalance > 0.15 && oneImbalance < -0.10) ||
            (book.imbalance < -0.15 && oneImbalance > 0.10)) {
            penalty += 25
            notes += "стакан и фактический поток сделок направлены противоположно"
        }
        if (oneImbalance > 0.10 && !priceAboveVwap) {
            penalty += 10
            notes += "покупки не удерживают цену выше VWAP 5m"
        }
        if (book.spreadPct > 0.12) {
            penalty += 15
            notes += "спред слишком широкий"
        }
        val suspected = penalty >= 15
        val approved = !suspected && book.imbalance > 0.08 &&
            oneImbalance > 0.08 && fiveImbalance > 0.03 &&
            book.spreadPct <= 0.12 && priceAboveVwap
        if (notes.isEmpty()) notes += "явного конфликта стакана и исполнений не выявлено"
        notes += "imbalance стакана ${fmt(book.imbalance)}; CVD imbalance 1m ${fmt(oneImbalance)}, 5m ${fmt(fiveImbalance)}"
        return LiquidityTrapAssessment(penalty, suspected, approved, oneImbalance,
            fiveImbalance, book.imbalance, book.spreadPct, priceAboveVwap,
            (if (approved) "LIVE-поток согласован: " else "БЛОК: ") + notes.joinToString(" • "))
    }

    private fun fmt(value: Double) = String.format(java.util.Locale.US, "%.2f", value)
}

data class LongEntryQualityDecision(val approved: Boolean, val reason: String)

object LongEntryQualityGate {
    fun evaluate(
        phase: Int,
        flowEvidence: ReversalFlowEvidence,
        liquidity: LiquidityTrapAssessment,
        alternativeData: AlternativeDataAssessment? = null
    ): LongEntryQualityDecision {
        if (phase < 2) return reject("Нет подтверждённой свечной фазы разворота")
        if (!flowEvidence.isComplete) return reject("Нет полного LIVE Order Flow: ${flowEvidence.reason}")
        if (flowEvidence.score < 12) return reject("Недостаточная оценка LIVE-подтверждения: ${flowEvidence.score}/25")
        if (liquidity.suspected || liquidity.penalty >= 15) return reject("Подозрительная ликвидность: ${liquidity.reason}")
        if (!liquidity.approved) return reject("Не пройдены проверки стакана, CVD, VWAP или спреда: ${liquidity.reason}")
        if (alternativeData != null) {
            if (!alternativeData.isComplete) return reject("Альтернативные данные неполные: ${alternativeData.reason}")
            if (alternativeData.distributionRisk) return reject("Риск распределения: ${alternativeData.reason}")
            if (!alternativeData.entryApproved) return reject("Нет подтверждения перехода контроля к покупателям: ${alternativeData.reason}")
        }
        return LongEntryQualityDecision(true, "Свежий LIVE Order Flow + контроль покупателей + подтверждение альтернативных данных + отсутствие конфликта ликвидности")
    }

    private fun reject(reason: String) = LongEntryQualityDecision(false, reason)
}
