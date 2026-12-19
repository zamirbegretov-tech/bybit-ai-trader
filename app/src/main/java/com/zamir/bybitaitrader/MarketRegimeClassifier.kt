package com.zamir.bybitaitrader

enum class MarketRegime { RISK_ON, RISK_OFF, MIXED, HIGH_VOLATILITY, INSUFFICIENT_DATA }

data class MarketRegimeInput(
    val btcChangePct24h: Double?,
    val ethChangePct24h: Double?,
    val advancingAltcoinPct: Double?,
    val realizedVolatilityPct: Double?
)

data class MarketRegimeDecision(
    val regime: MarketRegime,
    val confidencePct: Int,
    val reason: String,
    val permitsNewLongs: Boolean,
    val permitsNewShorts: Boolean
)

/** Transparent market-wide context classifier. It is context, not a price forecast. */
object MarketRegimeClassifier {
    fun classify(input: MarketRegimeInput, highVolatilityThresholdPct: Double = 4.0): MarketRegimeDecision {
        if (!highVolatilityThresholdPct.isFinite() || highVolatilityThresholdPct <= 0.0) {
            return insufficient("Некорректный порог волатильности")
        }
        val values = listOf(input.btcChangePct24h, input.ethChangePct24h, input.advancingAltcoinPct, input.realizedVolatilityPct)
        if (values.any { it != null && !it.isFinite() }) return insufficient("Некорректные рыночные данные")
        val btc = input.btcChangePct24h ?: return insufficient("Нет изменения BTC за 24 часа")
        val eth = input.ethChangePct24h ?: return insufficient("Нет изменения ETH за 24 часа")
        val breadth = input.advancingAltcoinPct ?: return insufficient("Нет ширины рынка альткоинов")
        val volatility = input.realizedVolatilityPct ?: return insufficient("Нет оценки реализованной волатильности")
        if (breadth !in 0.0..100.0 || volatility < 0.0) return insufficient("Рыночные показатели вне допустимого диапазона")
        if (volatility >= highVolatilityThresholdPct) {
            return MarketRegimeDecision(MarketRegime.HIGH_VOLATILITY, 90, "Повышенная реализованная волатильность: ${fmt(volatility)}%", false, false)
        }
        val bullishVotes = listOf(btc > 0.0, eth > 0.0, breadth >= 55.0).count { it }
        val bearishVotes = listOf(btc < 0.0, eth < 0.0, breadth <= 45.0).count { it }
        return when {
            bullishVotes == 3 -> MarketRegimeDecision(MarketRegime.RISK_ON, 85, "BTC и ETH растут, ширина рынка ${fmt(breadth)}%", true, false)
            bearishVotes == 3 -> MarketRegimeDecision(MarketRegime.RISK_OFF, 85, "BTC и ETH снижаются, ширина рынка ${fmt(breadth)}%", false, true)
            else -> MarketRegimeDecision(MarketRegime.MIXED, 55, "Направление рынка неоднородно; новые сигналы требуют дополнительного подтверждения", false, false)
        }
    }

    private fun insufficient(reason: String) = MarketRegimeDecision(
        MarketRegime.INSUFFICIENT_DATA, 0, reason, false, false
    )

    private fun fmt(value: Double) = String.format(java.util.Locale.US, "%.2f", value)
}
