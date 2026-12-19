package com.zamir.bybitaitrader

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Multi-window impulse detector with paper-only execution. Never sends exchange orders. */
data class ImpulseCandidate(
    val symbol: String, val price: Double, val stage: Int, val score: Int,
    val move1mPct: Double, val move3mPct: Double, val move5mPct: Double, val move30mPct: Double,
    val buyImbalance1m: Double, val bookImbalance: Double, val spreadPct: Double,
    val executionReady: Boolean, val reason: String
)

object ImpulseHunterEngine {
    private const val PAPER_POSITION_USD = 300.0
    private const val MAX_OPEN_POSITIONS = 5
    private const val MAX_EXPOSURE_PCT = 50.0
    private const val ENTRY_COOLDOWN_MS = 15 * 60_000L

    internal data class AggregatedCandle(val open: Double, val high: Double, val low: Double,
        val close: Double, val volume: Double, val startTimeMs: Long)

    /** Builds exact 3m/5m/30m OHLCV bars from contiguous confirmed 1m exchange candles. */
    internal fun aggregateCandles(candles: List<MarketCandle>, minutes: Int): List<AggregatedCandle> {
        val intervalMs = minutes * 60_000L
        val confirmed = candles.filter { it.confirmed }.sortedBy { it.startTimeMs }
        return confirmed.groupBy { it.startTimeMs / intervalMs * intervalMs }
            .toSortedMap().mapNotNull { (bucketStart, group) ->
                val bars = group.sortedBy { it.startTimeMs }
                if (bars.size != minutes || bars.first().startTimeMs != bucketStart) return@mapNotNull null
                if (bars.zipWithNext().any { (a, b) -> b.startTimeMs - a.startTimeMs != 60_000L }) return@mapNotNull null
                AggregatedCandle(bars.first().open, bars.maxOf { it.high }, bars.minOf { it.low },
                    bars.last().close, bars.sumOf { it.volume }, bucketStart)
            }
    }

    fun isAutoEntryEligible(candidate: ImpulseCandidate): Boolean =
        candidate.stage == 3 && candidate.score >= 65 && candidate.executionReady &&
            candidate.price.isFinite() && candidate.price > 0.0 &&
            candidate.spreadPct.isFinite() && candidate.spreadPct in 0.0..ActiveAltcoinUniverse.MAX_ENTRY_SPREAD_PCT

    fun evaluate(symbol: String, series: CandleSeriesSnapshot?, book: OrderBookMetrics?,
        flow: MarketIntelligenceSnapshot?, nowMs: Long = System.currentTimeMillis()): ImpulseCandidate? {
        if (ActiveAltcoinUniverse.EXCLUDED_SYMBOLS.contains(symbol)) return null
        if (series == null || !series.isFresh || series.hasGap || series.candles.size < 35) return null
        if (book == null || nowMs < book.updatedAtMs || nowMs - book.updatedAtMs > 5_000L) return null
        if (flow == null || !flow.isFresh || flow.ageMs == null || flow.ageMs !in 0L..5_000L) return null
        val candles = series.candles.takeLast(120)
        val oneMinuteBars = candles.filter { it.confirmed }
        if (oneMinuteBars.size < 30) return null
        val threeMinute = aggregateCandles(candles, 3)
        val fiveMinute = aggregateCandles(candles, 5)
        val thirtyMinute = aggregateCandles(candles, 30)
        if (threeMinute.size < 2 || fiveMinute.size < 2 || thirtyMinute.isEmpty()) return null

        val price = book.bestAsk.takeIf { it.isFinite() && it > 0.0 } ?: return null
        val last = oneMinuteBars.last()
        val previous = oneMinuteBars[oneMinuteBars.lastIndex - 1]
        val move1 = (last.close / previous.close - 1.0) * 100.0
        val threeLast = threeMinute.last()
        val move3 = (threeLast.close / threeMinute[threeMinute.lastIndex - 1].close - 1.0) * 100.0
        val fiveLast = fiveMinute.last()
        val move5 = (fiveLast.close / fiveMinute[fiveMinute.lastIndex - 1].close - 1.0) * 100.0
        val thirtyLast = thirtyMinute.last()
        val move30 = (thirtyLast.close / thirtyLast.open - 1.0) * 100.0

        val recent = oneMinuteBars.takeLast(6)
        val rangePct = ((recent.maxOf { it.high } / recent.minOf { it.low }) - 1.0) * 100.0
        val compression = rangePct <= 1.10
        val priorHigh = oneMinuteBars.dropLast(1).takeLast(5).maxOf { it.high }
        val breakout = last.close > priorHigh && last.close > last.open
        val baseVolume = oneMinuteBars.dropLast(1).takeLast(5).map { it.volume }.average().coerceAtLeast(1e-12)
        val volumeRatio = last.volume / baseVolume

        val oneTotal = flow.oneMinute.buyVolume + flow.oneMinute.sellVolume
        val fiveTotal = flow.fiveMinutes.buyVolume + flow.fiveMinutes.sellVolume
        if (flow.thirtySeconds.tradeCount < 3 || flow.oneMinute.tradeCount < 5 || oneTotal <= 0.0 || fiveTotal <= 0.0) return null
        val microImbalance = flow.thirtySeconds.buyImbalance
        val buyImbalance = (flow.oneMinute.buyVolume - flow.oneMinute.sellVolume) / oneTotal
        val fiveImbalance = (flow.fiveMinutes.buyVolume - flow.fiveMinutes.sellVolume) / fiveTotal
        val bookImbalance = book.imbalance
        val mid = (book.bestBid + book.bestAsk) / 2.0
        val micropriceBullish = mid > 0.0 && book.microprice > mid
        val vwapBullish = flow.fiveMinutes.vwap > 0.0 && price >= flow.fiveMinutes.vwap
        val spreadSafe = book.spreadPct.isFinite() && book.spreadPct in 0.0..ActiveAltcoinUniverse.MAX_ENTRY_SPREAD_PCT
        val higherTimeframeSafe = move30 >= -1.5

        var score = 0
        if (compression) score += 10
        if (microImbalance >= 0.18) score += 16
        if (buyImbalance >= 0.12) score += 12
        if (fiveImbalance >= 0.05) score += 10
        if (bookImbalance >= 0.10) score += 14
        if (micropriceBullish) score += 7
        if (vwapBullish) score += 7
        if (move1 in 0.05..0.65) score += 5
        if (move3 > 0.0) score += 5
        if (move5 > 0.0) score += 5
        if (move30 < -1.5) score -= 15
        if (volumeRatio >= 1.25) score += 8
        if (!spreadSafe) score -= 25
        if (microImbalance < -0.08 || buyImbalance < -0.05 || fiveImbalance < -0.05) score -= 20
        score = score.coerceIn(0, 100)

        val prelaunch = compression && microImbalance >= 0.18 && buyImbalance >= 0.08 &&
            bookImbalance >= 0.10 && micropriceBullish && vwapBullish && spreadSafe && higherTimeframeSafe
        val launch = breakout && volumeRatio >= 1.35 && microImbalance >= 0.12 &&
            buyImbalance >= 0.12 && fiveImbalance >= 0.02 && bookImbalance >= 0.08 &&
            spreadSafe && higherTimeframeSafe && move3 > 0.0 && move5 > 0.0 && score >= 65
        val stage = when { launch -> 3; prelaunch && score >= 55 -> 2; score >= 35 -> 1; else -> 0 }
        if (stage == 0) return null
        val reason = when (stage) {
            3 -> "ЗАПУСК: пробой максимума, ускорение 1м/3м/5м, объём и LIVE-покупки подтверждены."
            2 -> "ПРЕДИМПУЛЬС: сжатие диапазона, покупательский CVD, поддержка стакана и цена выше VWAP."
            else -> "ПОДГОТОВКА: ранний спрос замечен, но подтверждения для входа нет."
        } + " 30s=${String.format(java.util.Locale.US, "%.2f", microImbalance)}, 1m=${String.format(java.util.Locale.US, "%.2f", buyImbalance)}, " +
            "3m=${String.format(java.util.Locale.US, "%.2f", move3)}%, 5m=${String.format(java.util.Locale.US, "%.2f", move5)}%, " +
            "30m=${String.format(java.util.Locale.US, "%.2f", move30)}%, стакан=${String.format(java.util.Locale.US, "%.2f", bookImbalance)}."
        return ImpulseCandidate(symbol, price, stage, score, move1, move3, move5, move30,
            buyImbalance, bookImbalance, book.spreadPct, spreadSafe && higherTimeframeSafe, reason)
    }

    /** Opens only fully confirmed stage-3 signals into the shared virtual portfolio. */
    fun executePaperEntries(context: Context, candidates: List<ImpulseCandidate>,
        nowMs: Long = System.currentTimeMillis()): Int = synchronized(EarlyReversalEngine.portfolioLock) {
        val prefs = context.applicationContext.getSharedPreferences("paper", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("demoTradingEnabled", true)) return@synchronized 0
        val positions = try { JSONArray(prefs.getString("positions", "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        val history = try { JSONArray(prefs.getString("history", "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        val balance = prefs.getFloat("balance", 3000f).toDouble().takeIf { it.isFinite() && it > 0.0 } ?: 3000.0
        val openSymbols = (0 until positions.length()).mapNotNull { positions.optJSONObject(it)?.optString("sym") }.toMutableSet()
        var opened = 0
        for (candidate in rank(candidates).filter(::isAutoEntryEligible)) {
            if (positions.length() >= MAX_OPEN_POSITIONS) break
            if (!openSymbols.add(candidate.symbol)) continue
            val cooldownKey = "impulseLastEntry_${candidate.symbol}"
            val lastEntry = prefs.getLong(cooldownKey, 0L)
            if (lastEntry > 0L && nowMs >= lastEntry && nowMs - lastEntry < ENTRY_COOLDOWN_MS) continue
            val exposure = (0 until positions.length()).sumOf {
                positions.optJSONObject(it)?.optDouble("notional", 0.0)?.takeIf { n -> n.isFinite() && n > 0.0 } ?: 0.0
            }
            if ((exposure + PAPER_POSITION_USD) / balance * 100.0 > MAX_EXPOSURE_PCT) break
            val entry = candidate.price
            positions.put(JSONObject().put("sym", candidate.symbol).put("side", "LONG")
                .put("entry", entry).put("markPrice", entry).put("notional", PAPER_POSITION_USD)
                .put("qty", PAPER_POSITION_USD / entry).put("peakGainPct", 0.0)
                .put("sl", entry * 0.98).put("openedAt", nowMs)
                .put("reason", "Impulse Hunter • подтверждённый запуск. ${candidate.reason}")
                .put("entryPhase", 3).put("entryScore", candidate.score)
                .put("entryVolumeRatio", 0.0).put("entryMove5m", candidate.move5mPct)
                .put("entryMove15m", candidate.move30mPct)
                .put("entryFlowEvidenceScore", candidate.score).put("entryFlowEvidenceComplete", true)
                .put("mode", "PAPER").put("status", "Открыта демо • Impulse Hunter")
                .put("entryEngine", "IMPULSE_HUNTER").put("takeProfitMode", "OPEN_ENDED_ADAPTIVE"))
            history.put(JSONObject().put("event", "ДЕМО ВХОД").put("symbol", candidate.symbol)
                .put("side", "LONG").put("entry", entry).put("notional", PAPER_POSITION_USD).put("pnl", 0.0)
                .put("reason", "Автоматический вход Impulse Hunter • стадия 3 • score ${candidate.score}/100. ${candidate.reason}")
                .put("entryPhase", 3).put("entryScore", candidate.score).put("time", nowMs))
            prefs.edit().putLong(cooldownKey, nowMs).apply()
            opened++
        }
        prefs.edit().putString("positions", positions.toString()).putString("history", history.toString())
            .putLong("impulseLastAutoEntryAt", nowMs)
            .putInt("impulseAutoEntriesTotal", prefs.getInt("impulseAutoEntriesTotal", 0) + opened)
            .putString("impulseAutoEntryStatus", if (opened > 0) "Автоматически открыто демо-позиций: ${opened}"
                else if (positions.length() >= MAX_OPEN_POSITIONS) "Ожидание свободного слота • лимит 5 демо-позиций"
                else "Ожидание подтверждённого запуска стадии 3").apply()
        opened
    }

    fun rank(candidates: List<ImpulseCandidate>): List<ImpulseCandidate> =
        candidates.sortedWith(compareByDescending<ImpulseCandidate> { it.stage }
            .thenByDescending { it.score }.thenByDescending { it.move1mPct })
}
