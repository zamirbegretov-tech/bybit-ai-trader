package com.zamir.bybitaitrader

import kotlin.math.roundToInt

data class ReversalFlowEvidence(
    val score: Int,
    val isComplete: Boolean,
    val reason: String
)

/** Read-only confirmation layer. It never changes entry phases or opens positions. */
object ReversalFlowEvidenceScorer {
    fun evaluate(book: OrderBookMetrics?, flow: MarketIntelligenceSnapshot?, price: Double, nowMs: Long): ReversalFlowEvidence {
        var score = 0
        val notes = mutableListOf<String>()
        val bookFresh = book != null && nowMs >= book.updatedAtMs && nowMs - book.updatedAtMs <= 5_000L &&
            book.spreadPct.isFinite() && book.spreadPct >= 0.0 && book.imbalance.isFinite() && book.imbalance in -1.0..1.0
        val flowFresh = flow != null && flow.isFresh && flow.ageMs != null && flow.ageMs in 0L..15_000L
        var enoughTrades = false

        if (flowFresh && flow != null) {
            val selected = if (flow.oneMinute.tradeCount >= 5) flow.oneMinute else flow.fiveMinutes
            val total = selected.buyVolume + selected.sellVolume
            enoughTrades = selected.tradeCount >= 5 && total.isFinite() && total > 0.0
            if (enoughTrades) {
                val imbalance = ((selected.buyVolume - selected.sellVolume) / total).coerceIn(-1.0, 1.0)
                val fiveTotal = flow.fiveMinutes.buyVolume + flow.fiveMinutes.sellVolume
                val fiveImbalance = if (flow.fiveMinutes.tradeCount >= 5 && fiveTotal > 0.0)
                    ((flow.fiveMinutes.buyVolume - flow.fiveMinutes.sellVolume) / fiveTotal).coerceIn(-1.0, 1.0)
                else imbalance
                score += (((imbalance.coerceAtLeast(0.0) + fiveImbalance.coerceAtLeast(0.0)) / 2.0) * 10.0).roundToInt()
                notes += "поток покупок ${fmt(imbalance)}"
            } else notes += "мало свежих сделок"

            if (price.isFinite() && price > 0.0) {
                if (flow.fiveMinutes.vwap.isFinite() && flow.fiveMinutes.vwap > 0.0 && price >= flow.fiveMinutes.vwap) {
                    score += 3
                    notes += "выше VWAP 5m"
                }
                if (flow.fifteenMinutes.vwap.isFinite() && flow.fifteenMinutes.vwap > 0.0 && price >= flow.fifteenMinutes.vwap) {
                    score += 2
                    notes += "выше VWAP 15m"
                }
            }
        } else notes += "нет свежего CVD/VWAP"

        if (bookFresh && book != null) {
            score += (book.imbalance.coerceAtLeast(0.0) * 8.0).roundToInt()
            when {
                book.spreadPct <= 0.12 -> score += 2
                book.spreadPct <= 0.20 -> score += 1
            }
            notes += "дисбаланс стакана ${fmt(book.imbalance)}"
            notes += "спред ${fmt(book.spreadPct)}%"
        } else notes += "нет свежего стакана"

        val complete = bookFresh && flowFresh && enoughTrades
        val status = if (complete) "LIVE подтверждение" else "неполные LIVE-данные"
        return ReversalFlowEvidence(score.coerceIn(0, 25), complete, status + ": " + notes.joinToString(" • "))
    }

    private fun fmt(value: Double) = String.format(java.util.Locale.US, "%.2f", value)
}
