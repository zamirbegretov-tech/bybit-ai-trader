package com.zamir.bybitaitrader

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Early reversal radar and paper-only LONG executor.
 * Uses public Bybit candles only; it never submits exchange orders.
 */
object EarlyReversalEngine {
    private const val START_BALANCE = 3000.0
    private const val POSITION_USD = 300.0
    private const val MAX_OPEN = 3
    private const val MAX_DAILY_TRADES = 10
    private const val BASE_TARGET = 5.0
    private const val STOP_LOSS = DemoTradeConfig.STOP_LOSS_PERCENT

    // A narrow lock shared with the tick guardian; do not make WebSocket ticks wait
    // for the scanner's network-heavy candidate analysis.
    internal val portfolioLock = Any()

    data class Candidate(
        val symbol: String,
        val price: Double,
        val phase: Int,
        val score: Int,
        val move5m: Double,
        val move15m: Double,
        val volumeRatio: Double,
        val fromLowPct: Double,
        val reason: String,
        val flowEvidenceScore: Int = 0,
        val flowEvidenceComplete: Boolean = false,
        val flowEvidenceReason: String = "LIVE Order Flow ожидается",
        val entryQualityApproved: Boolean = false,
        val entryQualityReason: String = "Ожидаем строгую проверку ликвидности",
        val liquidityTrapScore: Int = 0,
        val alternativeDataScore: Int = 0,
        val alternativeDataComplete: Boolean = false,
        val alternativeDataPhase: String = "ДАННЫХ НЕДОСТАТОЧНО",
        val alternativeDataReason: String = "Альтернативные данные ожидаются"
    )

    private data class Candle(val open: Double, val high: Double, val low: Double, val close: Double, val volume: Double)

    private fun ema(values: List<Double>, period: Int): Double {
        if (values.size < period) return values.lastOrNull() ?: 0.0
        val k = 2.0 / (period + 1.0)
        var value = values.take(period).average()
        values.drop(period).forEach { value = it * k + value * (1.0 - k) }
        return value
    }

    private fun candles(symbol: String): List<Candle> {
        val array = MarketEngine.getPublicApiJson(
            "/v5/market/kline?category=linear&symbol=$symbol&interval=5&limit=40"
        ).getJSONObject("result").getJSONArray("list")
        val out = ArrayList<Candle>()
        // Bybit returns newest first. Reverse to chronological order.
        for (i in array.length() - 1 downTo 0) {
            val x = array.getJSONArray(i)
            val c = Candle(x.getString(1).toDouble(), x.getString(2).toDouble(),
                x.getString(3).toDouble(), x.getString(4).toDouble(), x.getString(5).toDouble())
            if (listOf(c.open, c.high, c.low, c.close, c.volume).all { it.isFinite() } &&
                c.open > 0 && c.low > 0 && c.close > 0 && c.high >= c.low && c.volume >= 0) out.add(c)
        }
        return out
    }

    fun scan(context: Context, symbols: List<String>): List<Candidate> {
        val prefs = context.getSharedPreferences("paper", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val latestPrices = java.util.concurrent.ConcurrentHashMap<String, Double>()
        val found = symbols.distinct().parallelStream().map { symbol ->
            try {
                val c = candles(symbol)
                if (c.size < 22) return@map null
                val closes = c.map { it.close }
                val last = c.last()
                latestPrices[symbol] = last.close
                val prev = c[c.lastIndex - 1]
                val prior = c.subList(c.lastIndex - 12, c.lastIndex)
                val recentLow = c.takeLast(8).minOf { it.low }
                val priorHigh = c[c.lastIndex - 2].high
                val volumeBase = c.subList(c.lastIndex - 13, c.lastIndex - 1).map { it.volume }.average().coerceAtLeast(1e-12)
                val volumeRatio = last.volume / volumeBase
                val move5 = (last.close / prev.close - 1.0) * 100.0
                val move15 = (last.close / c[c.lastIndex - 3].close - 1.0) * 100.0
                val decline = (last.close / c[c.lastIndex - 7].close - 1.0) * 100.0
                val fromLow = (last.close / recentLow - 1.0) * 100.0
                val fast = ema(closes, 9)
                val prevFast = ema(closes.dropLast(1), 9)
                val sellerExhaustion = decline <= -1.2 && last.low <= recentLow * 1.003 &&
                    (last.close - last.low) / (last.high - last.low).coerceAtLeast(1e-12) >= 0.55
                val reclaim = last.close > fast && prev.close <= prevFast && last.close > priorHigh
                val volumeConfirm = volumeRatio >= 1.25
                val notChasing = fromLow <= 1.5 && move15 <= 2.2
                val phase = when {
                    reclaim && volumeConfirm && notChasing && fast > ema(closes, 21) && volumeRatio >= 1.8 && move5 >= 0.4 -> 3
                    reclaim && volumeConfirm && notChasing -> 2
                    sellerExhaustion -> 1
                    else -> 0
                }
                if (phase == 0) return@map null
                val score = (35 + min(25.0, volumeRatio * 8.0) +
                    min(20.0, max(0.0, fromLow) * 8.0) +
                    (if (reclaim) 15 else 0) + (if (move5 > 0) 5 else 0)).toInt().coerceIn(0, 99)
                val reason = if (phase >= 2)
                    (if (phase == 3) "Сильный сигнал: EMA9 выше EMA21, объёмное ускорение и положительный импульс. " else "Разворот подтверждается: ") + "Возврат выше EMA9 и локального максимума, объём ${"%.2f".format(Locale.US, volumeRatio)}×. Отрыв от локального минимума ${"%.2f".format(Locale.US, fromLow)}%."
                else
                    "Наблюдаем: снижение ${"%.2f".format(Locale.US, decline)}%, возможное истощение продавцов. Подтверждения входа пока нет."
                val liveBook = BybitPublicStream.liveOrderBookMetrics(symbol, now)
                val liveFlow = BybitPublicStream.liveMarketIntelligence(symbol, now)
                val flowEvidence = ReversalFlowEvidenceScorer.evaluate(liveBook, liveFlow, last.close, now)
                val liquidity = LiquidityTrapDetector.evaluate(liveBook, liveFlow, last.close, now)
                val alternativeData = AlternativeDataEngine.evaluate(
                    AlternativeDataInput(
                        price = last.close,
                        recentLow = recentLow,
                        priceChange5mPct = move5,
                        volumeRatio = volumeRatio,
                        book = liveBook,
                        flow = liveFlow,
                        nowMs = now
                    )
                )
                val quality = LongEntryQualityGate.evaluate(phase, flowEvidence, liquidity, alternativeData)
                Candidate(
                    symbol, last.close, phase, score, move5, move15, volumeRatio, fromLow, reason,
                    flowEvidence.score, flowEvidence.isComplete,
                    flowEvidence.reason + " • " + liquidity.reason + " • " + alternativeData.reason,
                    quality.approved, quality.reason, liquidity.penalty,
                    alternativeData.score, alternativeData.isComplete,
                    alternativeData.phaseLabel, alternativeData.reason
                )
            } catch (_: Exception) { null }
        }.filter { it != null }.map { it!! }.collect(java.util.stream.Collectors.toList())
            .sortedWith(compareByDescending<Candidate> { it.phase }.thenByDescending { it.alternativeDataScore }.thenByDescending { it.score })
        val top = found.take(20)
        prefs.edit()
            .putString("earlyReversalCandidates", JSONArray().also { a ->
                top.forEach { x -> a.put(JSONObject()
                    .put("symbol", x.symbol).put("price", x.price).put("phase", x.phase)
                    .put("score", x.score).put("move5m", x.move5m).put("move15m", x.move15m)
                    .put("volumeRatio", x.volumeRatio).put("fromLowPct", x.fromLowPct)
                    .put("reason", x.reason)
                    .put("flowEvidenceScore", x.flowEvidenceScore)
                    .put("flowEvidenceComplete", x.flowEvidenceComplete)
                    .put("flowEvidenceReason", x.flowEvidenceReason)
                    .put("entryQualityApproved", x.entryQualityApproved)
                    .put("entryQualityReason", x.entryQualityReason)
                    .put("liquidityTrapScore", x.liquidityTrapScore)
                    .put("alternativeDataScore", x.alternativeDataScore)
                    .put("alternativeDataComplete", x.alternativeDataComplete)
                    .put("alternativeDataPhase", x.alternativeDataPhase)
                    .put("alternativeDataReason", x.alternativeDataReason)) }
            }.toString())
            .putLong("earlyReversalUpdated", now)
            .apply()
        managePaperPositions(prefs, top, latestPrices, now)
        // Preserve the scanner's liquidity/momentum-selected live universe.
        // updateSymbols also adds any newly opened paper positions automatically.
        val activeStreamSymbols = runCatching {
            val saved = JSONArray(prefs.getString("streamActiveSymbols", "[]"))
            (0 until saved.length()).mapNotNull { saved.optString(it).takeIf { value -> value.isNotBlank() } }
        }.getOrDefault(emptyList())
        BybitPublicStream.updateSymbols(context, activeStreamSymbols)
        return top
    }

    private fun managePaperPositions(prefs: android.content.SharedPreferences, candidates: List<Candidate>, latestPrices: Map<String, Double>, now: Long) = synchronized(portfolioLock) {
        val editor = prefs.edit()
        var balance = prefs.getFloat("balance", START_BALANCE.toFloat()).toDouble()
        var dailyPnl = prefs.getFloat("daily", 0f).toDouble()
        val positions = JSONArray(prefs.getString("positions", "[]"))
        val history = JSONArray(prefs.getString("history", "[]"))
        val prices = latestPrices
        val remaining = JSONArray()
        for (i in 0 until positions.length()) {
            val p = positions.optJSONObject(i) ?: continue
            val symbol = p.optString("sym")
            // While a WebSocket mark is fresh, the slower candle scan must not
            // overwrite it or close the position using an older candle price.
            val liveMarkAt = p.optLong("markUpdatedAt", 0L)
            val liveMarkFresh = p.optString("priceStatus").startsWith("LIVE") &&
                liveMarkAt > 0L && now >= liveMarkAt && now - liveMarkAt <= 15_000L
            if (liveMarkFresh) {
                remaining.put(p)
                continue
            }
            val price = prices[symbol]
            if (price == null || price <= 0.0) {
                // Never execute exits from a stale cached mark when this scan has no fresh candle.
                p.put("priceStatus", "Ожидаем свежую рыночную цену")
                remaining.put(p)
                continue
            }
            p.put("priceStatus", "Свежая цена получена")
            val entry = p.optDouble("entry", 0.0)
            if (entry <= 0.0) continue
            val current = (price / entry - 1.0) * 100.0
            val peak = max(p.optDouble("peakGainPct", 0.0), current)
            p.put("peakGainPct", peak)
            val peakPrice = max(p.optDouble("peakPrice", entry * (1.0 + p.optDouble("peakGainPct", 0.0) / 100.0)), price)
            val adaptive = AdaptiveProfitPolicy.evaluate(
                entryPrice = entry,
                currentPrice = price,
                peakPrice = peakPrice,
                previousStopPrice = if (p.optBoolean("trailingActive", false)) p.optDouble("sl", entry * (1.0 - STOP_LOSS / 100.0)) else entry * (1.0 - STOP_LOSS / 100.0),
                candles = BybitPublicStream.liveCandleSeries(symbol, now),
                book = BybitPublicStream.liveOrderBookMetrics(symbol, now),
                flow = BybitPublicStream.liveMarketIntelligence(symbol, now),
                nowMs = now
            )
            val exitReason = PaperExitPolicy.exitReason(
                currentGainPct = current,
                takeProfitPct = null,
                stopLossPct = STOP_LOSS,
                trailingFloorPct = if (adaptive.active) adaptive.stopGainPct else null
            )
            p.put("peakPrice", peakPrice)
                .put("trailingActive", adaptive.active)
                .put("trailingStep", adaptive.step)
                .put("protectedProfitPct", adaptive.stopGainPct)
                .put("adaptiveAtrPct", adaptive.atrPct ?: JSONObject.NULL)
                .put("adaptiveAtrMultiplier", adaptive.multiplier)
                .put("adaptiveFlowWeak", adaptive.flowWeak)
                .put("adaptiveReason", adaptive.reason)
                .put("sl", adaptive.stopPrice)
                .put("takeProfitMode", "OPEN_ENDED_ADAPTIVE")
            p.remove("tp")
            val notional = p.optDouble("notional", POSITION_USD).takeIf { it.isFinite() && it > 0.0 } ?: POSITION_USD
            val unrealized = notional * current / 100.0
            p.put("markPrice", price).put("markUpdatedAt", now)
                .put("unrealizedPnl", unrealized).put("unrealizedPnlPct", current)
            if (exitReason != null) {
                // Paper exit is booked at the first fresh scan price that confirms the threshold.
                val pnl = notional * current / 100.0
                balance += pnl
                dailyPnl += pnl
                editor.putFloat("daily", dailyPnl.toFloat())
                history.put(JSONObject().put("event", "CLOSE")
                    .put("symbol", symbol).put("side", "LONG").put("entry", entry).put("exit", price)
                    .put("qty", p.optDouble("qty", notional / entry)).put("notional", notional)
                    .put("pnl", pnl).put("pnlPct", current).put("exitPct", current)
                    .put("reason", exitReason)
                    .put("entryPhase", p.optInt("entryPhase", 0))
                    .put("entryScore", p.optInt("entryScore", 0))
                    .put("entryVolumeRatio", p.optDouble("entryVolumeRatio", 0.0))
                    .put("entryMove5m", p.optDouble("entryMove5m", 0.0))
                    .put("entryMove15m", p.optDouble("entryMove15m", 0.0))
                    .put("time", now))
            } else {
                remaining.put(p)
            }
        }
        val enabled = prefs.getBoolean("demoTradingEnabled", true)
        val day = now / 86_400_000L
        val savedDay = prefs.getLong("demoDay", day)
        var tradesToday = if (savedDay == day) prefs.getInt("demoTradesToday", 0) else 0
        if (savedDay != day) editor.putLong("demoDay", day).putInt("demoTradesToday", 0)
        val regime = MarketRegimeContextEngine.evaluate(prefs, now)
        editor.putString("lastEntryMarketRegime", regime.decision.regime.name)
            .putString("lastEntryMarketRegimeReason", regime.decision.reason)
            .putLong("lastEntryMarketRegimeUpdatedAt", regime.updatedAtMs)
        if (enabled && regime.decision.permitsNewLongs && remaining.length() < MAX_OPEN && tradesToday < MAX_DAILY_TRADES) {
            val openSymbols = (0 until remaining.length()).mapNotNull { remaining.optJSONObject(it)?.optString("sym") }.toSet()
            val entry = candidates.firstOrNull { it.phase >= 2 && it.entryQualityApproved && !openSymbols.contains(it.symbol) }
            if (entry == null) {
                val rejected = candidates.firstOrNull { it.phase >= 2 && !openSymbols.contains(it.symbol) }
                editor.putString("lastEntryBlockedReason", rejected?.entryQualityReason ?: "Нет кандидата с подтверждённым разворотом и полным LIVE Order Flow")
            }
            if (entry != null && balance >= POSITION_USD) {
                val openRiskPositions = (0 until remaining.length()).mapNotNull { index ->
                    remaining.optJSONObject(index)?.let { position ->
                        DemoOpenPosition(position.optString("sym"), position.optDouble("notional", POSITION_USD))
                    }
                }
                val riskDecision = PortfolioRiskGuard.evaluate(
                    PortfolioRiskInput(
                        equityUsd = balance,
                        dailyPnlUsd = prefs.getFloat("daily", 0f).toDouble(),
                        proposedSymbol = entry.symbol,
                        proposedNotionalUsd = POSITION_USD,
                        openPositions = openRiskPositions,
                        maxPositions = MAX_OPEN,
                        maxPositionUsd = POSITION_USD,
                        maxPortfolioExposurePct = 30.0,
                        maxDailyLossPct = 1.0
                    )
                )
                editor.putString(
                    "lastPortfolioRiskDecision",
                    JSONObject()
                        .put("approved", riskDecision.approved)
                        .put("reason", riskDecision.reason)
                        .put("currentExposureUsd", riskDecision.currentExposureUsd)
                        .put("projectedExposureUsd", riskDecision.projectedExposureUsd)
                        .put("projectedExposurePct", riskDecision.projectedExposurePct)
                        .put("time", now)
                        .toString()
                )
                if (riskDecision.approved) {
                    remaining.put(JSONObject().put("sym", entry.symbol).put("side", "LONG")
                        .put("entry", entry.price).put("markPrice", entry.price).put("notional", POSITION_USD)
                        .put("qty", POSITION_USD / entry.price).put("peakGainPct", 0.0)
                        .put("sl", entry.price * (1.0 - STOP_LOSS / 100.0))
                        .put("tp", entry.price * (1.0 + BASE_TARGET / 100.0))
                        .put("openedAt", now).put("reason", entry.reason)
                        .put("entryPhase", entry.phase).put("entryScore", entry.score)
                        .put("entryVolumeRatio", entry.volumeRatio)
                        .put("entryMove5m", entry.move5m).put("entryMove15m", entry.move15m)
                        .put("entryQualityApproved", entry.entryQualityApproved)
                        .put("entryQualityReason", entry.entryQualityReason)
                        .put("liquidityTrapScore", entry.liquidityTrapScore)
                        .put("alternativeDataScore", entry.alternativeDataScore)
                        .put("alternativeDataPhase", entry.alternativeDataPhase)
                        .put("alternativeDataReason", entry.alternativeDataReason)
                        .put("mode", "PAPER").put("status", "Открыта демо"))
                    tradesToday++
                    history.put(JSONObject().put("event", "DEMO ВХОД").put("symbol", entry.symbol)
                        .put("side", "LONG").put("entry", entry.price).put("pnl", 0.0)
                        .put("reason", "Строгий LIVE-фильтр пройден: ${entry.entryQualityReason}. Альтернативные данные: ${entry.alternativeDataPhase} (${entry.alternativeDataScore}/100). ${entry.alternativeDataReason}. Портфель: ${riskDecision.reason}. ${entry.reason}").put("time", now))
                } else {
                    editor.putString("lastEntryBlockedReason", riskDecision.reason)
                }
            }
        } else if (enabled && !regime.decision.permitsNewLongs && remaining.length() < MAX_OPEN && tradesToday < MAX_DAILY_TRADES) {
            editor.putString("lastEntryBlockedReason", "РЫНОЧНЫЙ ФИЛЬТР: ${regime.decision.regime.name} • ${regime.decision.reason}")
        }
        editor.putFloat("balance", balance.toFloat())
            .putString("positions", remaining.toString())
            .putString("history", history.toString())
            .putInt("demoTradesToday", tradesToday)
            .putBoolean("demoTradingEnabled", enabled)
            .apply()
    }
}
