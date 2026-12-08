package com.zamir.bybitaitrader

/** Strict confirmation gate. It prefers no trade over a counter-trend or weak-flow entry. */
data class InstitutionalGateInput(
    val side: String,
    val trend5mAligned: Boolean,
    val trend15mAligned: Boolean,
    val pullbackConfirmed: Boolean,
    val bookImbalance: Double,
    val tradeImbalance: Double,
    val spreadPct: Double,
    val rsi: Double,
    val trapPenalty: Int,
    val marketDataFresh: Boolean = true
)

data class InstitutionalGateDecision(
    val approved: Boolean,
    val reason: String
)

object InstitutionalEntryGate {
    fun evaluate(input: InstitutionalGateInput): InstitutionalGateDecision {
        val side = input.side.uppercase()
        if (side != "LONG" && side != "SHORT") return reject("Нет направленного сигнала")
        if (!input.marketDataFresh) return reject("Данные устарели")
        if (!input.spreadPct.isFinite() || input.spreadPct > 0.08) return reject("Спред выше допуска 0,08%")
        if (input.trapPenalty >= 15) return reject("Обнаружен конфликт рыночных факторов")
        if (!input.trend5mAligned || !input.trend15mAligned) return reject("Таймфреймы 5m и 15m не подтверждают направление")
        if (!input.pullbackConfirmed) return reject("Нет подтверждённого отката")
        if (!input.bookImbalance.isFinite() || !input.tradeImbalance.isFinite()) return reject("Некорректные данные потока")
        if (side == "LONG") {
            if (input.bookImbalance <= 0.10 || input.tradeImbalance <= 0.10) return reject("Покупательский поток не подтверждён стаканом и сделками")
            if (input.rsi !in 45.0..68.0) return reject("RSI вне безопасного диапазона LONG")
        } else {
            if (input.bookImbalance >= -0.10 || input.tradeImbalance >= -0.10) return reject("Продавцовский поток не подтверждён стаканом и сделками")
            if (input.rsi !in 32.0..55.0) return reject("RSI вне безопасного диапазона SHORT")
        }
        return InstitutionalGateDecision(true, "Все институциональные фильтры подтверждены")
    }

    private fun reject(reason: String) = InstitutionalGateDecision(false, reason)
}
