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
    private const val POSITION_USD = DemoTradeConfig.POSITION_NOTIONAL_USD
    private const val BASE_TARGET = DemoTradeConfig.TAKE_PROFIT_PERCENT
    private const val STOP_LOSS = DemoTradeConfig.STOP_LOSS_PERCENT
    private const val MAX_OPEN_POSITIONS = DemoTradeConfig.MAX_OPEN_POSITIONS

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
        val executionCostReady: Boolean = false,
        val entryEngine: String = "LONGS_UDNO",
        val side: String = "LONG"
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
        val array = MarketDataRouter.publicKlineRows(symbol, "5m", 40)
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

    fun scan(context: Context, symbols: List<String>, impulseEvidence: List<LongsAtBottomImpulseEvidence> = emptyList(), trendDirection: String = "LONG"): List<Candidate> {
        val prefs = context.getSharedPreferences("paper", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val latestPrices = java.util.concurrent.ConcurrentHashMap<String, Double>()
        val scanErrors = java.util.concurrent.atomic.AtomicInteger(0)
        // Bound REST concurrency; a parallelStream could fan out hundreds of requests and hit Bybit rate limits.
        val scanPool = java.util.concurrent.Executors.newFixedThreadPool(5)
        val scanTasks = symbols.distinct().filterNot { ActiveAltcoinUniverse.EXCLUDED_SYMBOLS.contains(it) }.map { symbol ->
            scanPool.submit<Candidate?> {
            try {
                val c = candles(symbol)
                if (c.size < 22) return@submit null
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
                if (phase == 0) return@submit null
                val score = (35 + min(25.0, volumeRatio * 8.0) +
                    min(20.0, max(0.0, fromLow) * 8.0) +
                    (if (reclaim) 15 else 0) + (if (move5 > 0) 5 else 0)).toInt().coerceIn(0, 99)
                val reason = if (phase >= 2)
                    (if (phase == 3) "Сильный сигнал: EMA9 выше EMA21, объёмное ускорение и положительный импульс. " else "Разворот подтверждается: ") + "Возврат выше EMA9 и локального максимума, объём ${"%.2f".format(Locale.US, volumeRatio)}×. Отрыв от локального минимума ${"%.2f".format(Locale.US, fromLow)}%."
                else
                    "Наблюдаем: снижение ${"%.2f".format(Locale.US, decline)}%, возможное истощение продавцов. Подтверждения входа пока нет."
                val liveBook = MarketDataRouter.liveOrderBookMetrics(symbol, now)
                val liveFlow = MarketDataRouter.liveMarketIntelligence(symbol, now)
                val flowEvidence = ReversalFlowEvidenceScorer.evaluate(liveBook, liveFlow, last.close, now)
                val executionReady = ActiveAltcoinUniverse.executionReady(liveBook, liveFlow, now)
                Candidate(
                    symbol, last.close, phase, score, move5, move15, volumeRatio, fromLow, reason,
                    flowEvidence.score, flowEvidence.isComplete, flowEvidence.reason, executionReady
                )
            } catch (_: Exception) {
                scanErrors.incrementAndGet()
                null
            }
            }
        }
        val found = scanTasks.mapNotNull { task -> try { task.get() } catch (_: Exception) { scanErrors.incrementAndGet(); null } }
            .sortedWith(compareByDescending<Candidate> { it.phase }.thenByDescending { it.score })
        scanPool.shutdown()
        val shortFound = if (trendDirection == "SHORT") {
            val shortPool = java.util.concurrent.Executors.newFixedThreadPool(5)
            val shortTasks = symbols.distinct().filterNot { ActiveAltcoinUniverse.EXCLUDED_SYMBOLS.contains(it) }.map { symbol ->
                shortPool.submit<Candidate?> {
                    try {
                        val c = candles(symbol)
                        if (c.size < 25) return@submit null
                        val closes = c.map { it.close }
                        val last = c.last()
                        val prev = c[c.lastIndex - 1]
                        val fast = ema(closes, 9); val slow = ema(closes, 21)
                        val baseVolume = c.subList(c.lastIndex - 13, c.lastIndex - 1).map { it.volume }.average().coerceAtLeast(1e-12)
                        val volumeRatio = last.volume / baseVolume
                        val move5 = (last.close / prev.close - 1.0) * 100.0
                        val move15 = (last.close / c[c.lastIndex - 3].close - 1.0) * 100.0
                        var gains = 0.0; var losses = 0.0
                        for (i in closes.size - 14 until closes.size) {
                            val delta = closes[i] - closes[i - 1]
                            if (delta > 0) gains += delta else losses -= delta
                        }
                        val rsi = if (losses <= 0.0) 100.0 else 100.0 - 100.0 / (1.0 + gains / losses)
                        val bearish = fast < slow && last.close < slow && move5 < 0.0 && move15 < -0.05 && rsi in 25.0..55.0
                        if (!bearish || volumeRatio < 1.05) return@submit null
                        val nowAt = System.currentTimeMillis()
                        val book = MarketDataRouter.liveOrderBookMetrics(symbol, nowAt)
                        val flow = MarketDataRouter.liveMarketIntelligence(symbol, nowAt)
                        val ready = ActiveAltcoinUniverse.executionReady(book, flow, nowAt)
                        val sellRatio = if (flow != null) {
                            val total = flow.oneMinute.buyVolume + flow.oneMinute.sellVolume
                            if (total > 0.0) (flow.oneMinute.sellVolume - flow.oneMinute.buyVolume) / total else 0.0
                        } else 0.0
                        val bookBearish = book != null && book.imbalance <= -0.08
                        val evidenceComplete = flow != null && book != null && flow.isFresh && flow.ageMs != null &&
                            flow.ageMs <= ActiveAltcoinUniverse.MAX_FLOW_AGE_MS
                        val score = (45 + min(20.0, volumeRatio * 8.0) +
                            (if (bookBearish) 15 else 0) + (if (sellRatio >= 0.10) 15 else 0) +
                            min(10.0, abs(move15) * 2.0)).toInt().coerceIn(0, 99)
                        Candidate(symbol, last.close, if (move5 <= -0.35 && volumeRatio >= 1.5) 3 else 2,
                            score, move5, move15, volumeRatio, 0.0,
                            "SHORT по тренду BTC: EMA9 ниже EMA21, цена ниже EMA21, RSI " +
                                String.format(Locale.US, "%.1f", rsi) + ", объём " +
                                String.format(Locale.US, "%.2f", volumeRatio) + "×.",
                            (if (bookBearish) 70 else 45) + (if (sellRatio >= 0.10) 15 else 0),
                            evidenceComplete, "Давление продавцов " + String.format(Locale.US, "%.2f", sellRatio),
                            ready, "BTC_TREND_SHORT", "SHORT")
                    } catch (_: Exception) { null }
                }
            }
            val result = shortTasks.mapNotNull { try { it.get() } catch (_: Exception) { null } }
            shortPool.shutdown()
            result
        } else emptyList()
        prefs.edit().putInt("earlyReversalSymbolsScanned", scanTasks.size)
            .putInt("earlyReversalScanErrors", scanErrors.get()).apply()
        // Merge early-confirmed 30s/1m/3m impulse signals into the SAME Longs-at-Bottom
        // candidate stream; the single portfolio manager remains the only paper executor.
        val impulseEntries = impulseEvidence
            .filter { LongsAtBottomImpulseAnalysis.isAutoEntryEligible(it) }
            .map { signal ->
                latestPrices[signal.symbol] = signal.price
                Candidate(
                    symbol = signal.symbol,
                    price = signal.price,
                    phase = 3,
                    score = signal.score,
                    move5m = signal.move5mPct,
                    move15m = signal.move30mPct,
                    volumeRatio = signal.volumeRatio,
                    fromLowPct = 0.0,
                    reason = "Лонги у дна • подтверждение импульсом: ${signal.reason}",
                    flowEvidenceScore = signal.score,
                    flowEvidenceComplete = true,
                    flowEvidenceReason = "Подтверждены 30s/1m flow, 3m/5m импульс, 30m контекст и стакан.",
                    executionCostReady = signal.executionReady,
                    entryEngine = "LONGS_UDNO_IMPULSE"
                )
            }
        val top = (found + shortFound + impulseEntries)
            .groupBy { it.symbol }
            .values.map { sameSymbol ->
                sameSymbol.maxWith(compareBy<Candidate> { it.phase }
                    .thenBy { it.score }
                    .thenBy { if (it.flowEvidenceComplete) it.flowEvidenceScore else -1 })
            }
            .sortedWith(compareByDescending<Candidate> { it.phase }
                .thenByDescending { it.score }
                .thenByDescending { it.flowEvidenceScore })
            .take(200)
        prefs.edit()
            .putString("earlyReversalCandidates", JSONArray().also { a ->
                top.forEach { x -> a.put(JSONObject()
                    .put("symbol", x.symbol).put("side", x.side).put("price", x.price).put("phase", x.phase)
                    .put("score", x.score).put("move5m", x.move5m).put("move15m", x.move15m)
                    .put("volumeRatio", x.volumeRatio).put("fromLowPct", x.fromLowPct)
                    .put("reason", x.reason).put("entryEngine", x.entryEngine)
                    .put("flowEvidenceScore", x.flowEvidenceScore)
                    .put("flowEvidenceComplete", x.flowEvidenceComplete)
                    .put("flowEvidenceReason", x.flowEvidenceReason)
                    .put("executionCostReady", x.executionCostReady)) }
            }.toString())
            .putLong("earlyReversalUpdated", now)
            .apply()
        managePaperPositions(prefs, top, latestPrices, now, trendDirection)
        // A newly opened paper position must remain subscribed in the full 200-symbol stream.
        if (MarketDataRouter.currentExchange() == "BINANCE") BinancePublicStream.updateSymbols(context, symbols) else BybitPublicStream.updateSymbols(context, symbols)
        return top
    }

    private fun managePaperPositions(prefs: android.content.SharedPreferences, candidates: List<Candidate>, latestPrices: Map<String, Double>, now: Long, trendDirection: String) = synchronized(portfolioLock) {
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
            val positionExchange = p.optString("entryExchange", "BYBIT")
            // Never value an open paper position using the other exchange's candle price.
            if (positionExchange != MarketDataRouter.currentExchange()) {
                p.put("priceStatus", "Ожидаем котировку $positionExchange")
                remaining.put(p)
                continue
            }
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
            val side = p.optString("side", "LONG")
            val current = if (side == "SHORT") (entry / price - 1.0) * 100.0 else (price / entry - 1.0) * 100.0
            val peak = max(p.optDouble("peakGainPct", 0.0), current)
            p.put("peakGainPct", peak)
            val priorPeakPrice = p.optDouble("peakPrice", entry)
            val peakPrice = if (side == "SHORT") min(priorPeakPrice, price) else max(priorPeakPrice, price)
            val adaptive = AdaptiveProfitPolicy.evaluate(
                entryPrice = entry,
                currentPrice = price,
                peakPrice = peakPrice,
                previousStopPrice = p.optDouble("sl", entry * (if (side == "SHORT") 1.0 + STOP_LOSS / 100.0 else 1.0 - STOP_LOSS / 100.0)),
                candles = MarketDataRouter.liveCandleSeriesFor(p.optString("entryExchange", "BYBIT"), symbol, now),
                book = MarketDataRouter.liveOrderBookMetricsFor(p.optString("entryExchange", "BYBIT"), symbol, now),
                flow = MarketDataRouter.liveMarketIntelligenceFor(p.optString("entryExchange", "BYBIT"), symbol, now),
                nowMs = now,
                side = side
            )
            val exitReason = PaperExitPolicy.exitReason(
                currentGainPct = current,
                takeProfitPct = BASE_TARGET,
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
                .put("takeProfitMode", "FIXED_1_5_WITH_ADAPTIVE_PROTECTION")
            p.put("tp", entry * (if (side == "SHORT") 1.0 - BASE_TARGET / 100.0 else 1.0 + BASE_TARGET / 100.0))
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
                    .put("symbol", symbol).put("side", side).put("entry", entry).put("exit", price)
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
        // Demo testing remains unrestricted by daily trade/exposure/loss rules,
        // but the hard concurrent-position cap is always enforced.
        val enabled = true
        val day = now / 86_400_000L
        val savedDay = prefs.getLong("demoDay", day)
        var tradesToday = if (savedDay == day) prefs.getInt("demoTradesToday", 0) else 0
        if (savedDay != day) editor.putLong("demoDay", day).putInt("demoTradesToday", 0)

        val openSymbols = (0 until remaining.length())
            .mapNotNull { remaining.optJSONObject(it)?.optString("sym")?.takeIf(String::isNotBlank) }
            .toMutableSet()
        val availableSlots = (MAX_OPEN_POSITIONS - remaining.length()).coerceAtLeast(0)
        val phaseReadyCount = candidates.count { it.side == trendDirection && it.phase >= 2 && it.price.isFinite() && it.price > 0.0 }
        val executionReadyCount = candidates.count {
            it.side == trendDirection && it.phase >= 2 && it.price.isFinite() && it.price > 0.0 && it.executionCostReady
        }
        val reentryEligibleCount = candidates.count { candidate ->
            candidate.side == trendDirection && candidate.phase >= 2 && candidate.price.isFinite() && candidate.price > 0.0 &&
                candidate.executionCostReady && candidate.symbol !in openSymbols
        }
        // Phase 1 is observation only. New entries require a confirmed reversal (phase 2/3).
        // Rank stronger phase first, then score and independent LIVE flow evidence.
        val selectedEntries = candidates.asSequence()
            .filter { it.side == trendDirection && trendDirection != "WAIT" && it.phase >= 2 && it.price.isFinite() && it.price > 0.0 && it.executionCostReady }
            // No artificial per-symbol cooldown in demo mode; an already-open symbol is still deduplicated.
            .filter { openSymbols.add(it.symbol) }
            .sortedWith(
                compareByDescending<Candidate> { it.phase }
                    .thenByDescending { it.score }
                    .thenByDescending { if (it.flowEvidenceComplete) it.flowEvidenceScore else -1 }
            )
            .take(availableSlots)
            .toList()
        val entryBlockReason = when {
            trendDirection == "WAIT" -> "BTC не подтвердил направление: новые демо-входы временно приостановлены."
            availableSlots == 0 -> "Все ${DemoTradeConfig.MAX_OPEN_POSITIONS} демо-слотов заняты открытыми позициями."
            phaseReadyCount == 0 -> "Нет подтверждённого разворота фазы 2/3 среди кандидатов."
            executionReadyCount == 0 -> "Сигналы есть, но ждём свежий стакан/поток и допустимый спред."
            reentryEligibleCount == 0 -> "Все подтверждённые кандидаты уже находятся в открытых позициях."
            selectedEntries.isEmpty() -> "Подтверждённые кандидаты уже находятся в открытых позициях."
            else -> "Есть подтверждённые кандидаты, демо-вход разрешён."
        }
        editor.putString("paperAutoEntryDiagnostics", JSONObject()
            .put("candidateCount", candidates.size)
            .put("phaseReadyCount", phaseReadyCount)
            .put("executionReadyCount", executionReadyCount)
            .put("reentryEligibleCount", reentryEligibleCount)
            .put("selectedEntries", selectedEntries.size)
            .put("openPositions", remaining.length())
            .put("availableSlots", availableSlots)
            .put("reason", entryBlockReason)
            .put("updatedAt", now).toString())

        selectedEntries.forEach { entry ->
            remaining.put(JSONObject().put("sym", entry.symbol).put("side", entry.side)
                .put("entry", entry.price).put("markPrice", entry.price).put("notional", POSITION_USD)
                .put("qty", POSITION_USD / entry.price).put("peakGainPct", 0.0).put("peakPrice", entry.price)
                .put("sl", entry.price * (if (entry.side == "SHORT") 1.0 + STOP_LOSS / 100.0 else 1.0 - STOP_LOSS / 100.0))
                .put("tp", entry.price * (if (entry.side == "SHORT") 1.0 - BASE_TARGET / 100.0 else 1.0 + BASE_TARGET / 100.0))
                .put("openedAt", now).put("reason", entry.reason)
                .put("entryPhase", entry.phase).put("entryScore", entry.score)
                .put("entryVolumeRatio", entry.volumeRatio)
                .put("entryMove5m", entry.move5m).put("entryMove15m", entry.move15m)
                .put("entryFlowEvidenceScore", entry.flowEvidenceScore)
                .put("entryFlowEvidenceComplete", entry.flowEvidenceComplete)
                .put("mode", "PAPER").put("status", "Открыта демо")
                .put("entryEngine", entry.entryEngine).put("entryExchange", MarketDataRouter.currentExchange()))
            tradesToday++
            val currentExposure = (remaining.length() - 1) * POSITION_USD
            editor.putString("lastPortfolioRiskDecision",
                JSONObject().put("approved", true)
                    .put("reason", "Подтверждённый разворот + свежий стакан/поток и спред не выше ${ActiveAltcoinUniverse.MAX_ENTRY_SPREAD_PCT}% • лимит одновременно открытых позиций: $MAX_OPEN_POSITIONS")
                    .put("currentExposureUsd", currentExposure)
                    .put("projectedExposureUsd", currentExposure + POSITION_USD)
                    .put("projectedExposurePct", if (balance > 0.0) (currentExposure + POSITION_USD) / balance * 100.0 else 0.0)
                    .put("time", now).toString())
            history.put(JSONObject().put("event", "ДЕМО ВХОД").put("symbol", entry.symbol)
                .put("side", entry.side).put("entry", entry.price).put("pnl", 0.0)
                .put("reason", if (entry.side == "SHORT") "Торговля по тренду BTC: подтверждённый нисходящий режим и свежие LIVE-данные. ${entry.reason}" else "Единая стратегия «Лонги у дна»: подтверждение разворота/импульса, свежие LIVE-данные. ${entry.reason}")
                .put("entryEngine", entry.entryEngine)
                .put("entryPhase", entry.phase).put("entryScore", entry.score).put("time", now))
        }
        if (availableSlots == 0) {
            editor.putString("lastPortfolioRiskDecision",
                JSONObject().put("approved", false)
                    .put("reason", "Достигнут жёсткий лимит $MAX_OPEN_POSITIONS открытых демо-позиций")
                    .put("currentExposureUsd", remaining.length() * POSITION_USD)
                    .put("projectedExposureUsd", remaining.length() * POSITION_USD)
                    .put("projectedExposurePct", if (balance > 0.0) remaining.length() * POSITION_USD / balance * 100.0 else 0.0)
                    .put("time", now).toString())
        }
        editor.putFloat("balance", balance.toFloat())
            .putString("positions", remaining.toString())
            .putString("history", history.toString())
            .putInt("demoTradesToday", tradesToday)
            .putBoolean("demoTradingEnabled", enabled)
            .apply()
    }
}
