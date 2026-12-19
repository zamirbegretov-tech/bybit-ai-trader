package com.zamir.bybitaitrader

data class DemoOpenPosition(val symbol: String, val notionalUsd: Double)

data class PortfolioRiskInput(
    val equityUsd: Double,
    val dailyPnlUsd: Double,
    val proposedSymbol: String,
    val proposedNotionalUsd: Double,
    val openPositions: List<DemoOpenPosition>,
    val maxPositions: Int = 5,
    val maxPositionUsd: Double = 300.0,
    val maxPortfolioExposurePct: Double = 50.0,
    val maxDailyLossPct: Double = 1.0
)

data class PortfolioRiskDecision(
    val approved: Boolean,
    val reason: String,
    val currentExposureUsd: Double,
    val projectedExposureUsd: Double,
    val projectedExposurePct: Double
)

/** Independent pre-trade guard for the virtual portfolio. No exchange order methods exist here. */
object PortfolioRiskGuard {
    fun evaluate(input: PortfolioRiskInput): PortfolioRiskDecision {
        val numbers = listOf(input.equityUsd, input.dailyPnlUsd, input.proposedNotionalUsd, input.maxPositionUsd, input.maxPortfolioExposurePct, input.maxDailyLossPct)
        val current = input.openPositions.sumOf { it.notionalUsd.takeIf { n -> n.isFinite() && n > 0.0 } ?: 0.0 }
        val projected = current + input.proposedNotionalUsd.takeIf { it.isFinite() && it > 0.0 } .orZero()
        val pct = if (input.equityUsd.isFinite() && input.equityUsd > 0.0) projected / input.equityUsd * 100.0 else Double.POSITIVE_INFINITY
        fun reject(reason: String) = PortfolioRiskDecision(false, reason, current, projected, pct)
        if (numbers.any { !it.isFinite() } || input.openPositions.any { !it.notionalUsd.isFinite() || it.notionalUsd <= 0.0 }) return reject("Некорректные значения риска")
        if (input.equityUsd <= 0.0 || input.proposedNotionalUsd <= 0.0 || input.maxPositionUsd <= 0.0 || input.maxPortfolioExposurePct <= 0.0 || input.maxDailyLossPct <= 0.0) return reject("Риск-параметры должны быть положительными")
        if (input.maxPositions < 1) return reject("Лимит позиций должен быть не меньше одной")
        if (input.proposedSymbol.isBlank()) return reject("Не указан символ позиции")
        if (input.openPositions.any { it.symbol.equals(input.proposedSymbol, ignoreCase = true) }) return reject("Позиция по этой монете уже открыта")
        if (input.openPositions.size >= input.maxPositions) return reject("Достигнут лимит открытых позиций")
        if (input.proposedNotionalUsd > input.maxPositionUsd) return reject("Размер позиции превышает лимит $${input.maxPositionUsd}")
        if (input.dailyPnlUsd <= -input.equityUsd * input.maxDailyLossPct / 100.0) return reject("Достигнут дневной лимит убытка")
        if (pct > input.maxPortfolioExposurePct) return reject("Превышен лимит общей экспозиции ${input.maxPortfolioExposurePct}%")
        return PortfolioRiskDecision(true, "Портфельные ограничения соблюдены", current, projected, pct)
    }

    private fun Double?.orZero() = this ?: 0.0
}
