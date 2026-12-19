package com.zamir.bybitaitrader

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Public-data hybrid signal engine: impulse, pullback, order flow and trap filter. */
data class HybridDecision(
    val symbol: String, val price: Double, val side: String, val score: Int,
    val rsi: Double, val atr: Double, val closes: List<Double>,
    val impulseScore: Int, val pullbackScore: Int, val orderFlowScore: Int,
    val trapPenalty: Int, val spreadPct: Double, val reason: String
)

object HybridScalpingEngine {
    private fun ema(v: List<Double>, p: Int): Double {
        if (v.size < p) return v.lastOrNull() ?: 0.0
        val k = 2.0 / (p + 1.0)
        var x = v.take(p).average()
        v.drop(p).forEach { x = it * k + x * (1.0 - k) }
        return x
    }
    private fun rsi(v: List<Double>): Double {
        if (v.size < 15) return 50.0
        var gain = 0.0
        var loss = 0.0
        for (i in v.size - 14 until v.size) {
            val d = v[i] - v[i - 1]
            if (d > 0) gain += d else loss -= d
        }
        if (loss <= 0.0) return 100.0
        return 100.0 - 100.0 / (1.0 + gain / loss)
    }
    private fun rows(j: JSONObject, key: String): JSONArray =
        j.optJSONObject("result")?.optJSONArray(key) ?: JSONArray()
    private fun n(a: JSONArray, i: Int): Double = a.optString(i).toDoubleOrNull() ?: 0.0

    fun evaluate(symbol: String): HybridDecision? {
      return try {
        val kl = rows(MarketEngine.getPublicApiJson(
            "/v5/market/kline?category=linear&symbol=$symbol&interval=5&limit=80"
        ), "list")
        if (kl.length() < 35) return null
        // Use the last CLOSED 5m candle for breakout confirmation; never score a forming candle.
        val latestClosedOpen = kl.optJSONArray(1)?.optString(0)?.toLongOrNull() ?: return null
        if (!MarketDataFreshness.isFresh(latestClosedOpen, System.currentTimeMillis(), 5L * 60L * 1000L)) return null
        val closes = mutableListOf<Double>()
        val highs = mutableListOf<Double>()
        val lows = mutableListOf<Double>()
        val volumes = mutableListOf<Double>()
        for (i in kl.length() - 1 downTo 1) {
            val row = kl.optJSONArray(i) ?: continue
            closes.add(n(row, 4)); highs.add(n(row, 2)); lows.add(n(row, 3)); volumes.add(n(row, 5))
        }
        if (closes.size < 35 || closes.any { it <= 0.0 }) return null
        val price = closes.last()
        val fast = ema(closes, 9)
        val slow = ema(closes, 21)
        val momentumPct = (price / closes[closes.size - 4] - 1.0) * 100.0
        val currentRsi = rsi(closes)

        // Higher-timeframe confirmation: ignore the newest potentially unfinished 15m candle.
        val htf = rows(MarketEngine.getPublicApiJson(
            "/v5/market/kline?category=linear&symbol=$symbol&interval=15&limit=80"
        ), "list")
        if (htf.length() < 36) return null
        val latestClosed15m = htf.optJSONArray(1)?.optString(0)?.toLongOrNull() ?: return null
        if (!MarketDataFreshness.isFresh(latestClosed15m, System.currentTimeMillis(), 30L * 60L * 1000L)) return null
        val htfCloses = mutableListOf<Double>()
        for (i in htf.length() - 1 downTo 1) {
            val row = htf.optJSONArray(i) ?: continue
            htfCloses.add(n(row, 4))
        }
        if (htfCloses.size < 35 || htfCloses.any { it <= 0.0 }) return null
        val htfFast = ema(htfCloses, 9)
        val htfSlow = ema(htfCloses, 21)
        val htfBull = htfFast > htfSlow && htfCloses.last() >= htfSlow
        val htfBear = htfFast < htfSlow && htfCloses.last() <= htfSlow

        val atr = (1 until highs.size).map { i ->
            max(highs[i] - lows[i], max(abs(highs[i] - closes[i - 1]), abs(lows[i] - closes[i - 1])))
        }.takeLast(14).average().coerceAtLeast(price * 0.001)

        // Entry confirmation must use the live WebSocket book and aggressor flow,
        // not REST snapshots that may already be stale by the time they are scored.
        val liveBook = BybitPublicStream.liveOrderBookMetrics(symbol) ?: return null
        val liveFlow = BybitPublicStream.liveMarketIntelligence(symbol) ?: return null
        if (!liveFlow.isFresh) return null
        val bidDepth = liveBook.bidDepth
        val askDepth = liveBook.askDepth
        if (bidDepth + askDepth <= 0.0) return null
        val spreadPct = liveBook.spreadPct
        val bookImbalance = liveBook.imbalance
        val selectedFlow = if (liveFlow.oneMinute.tradeCount >= 5) liveFlow.oneMinute else liveFlow.fiveMinutes
        val buys = selectedFlow.buyVolume
        val sells = selectedFlow.sellVolume
        val totalTrades = buys + sells
        if (selectedFlow.tradeCount < 5 || totalTrades <= 0.0) return null
        val tradeImbalance = (buys - sells) / totalTrades

        val oi = rows(MarketEngine.getPublicApiJson(
            "/v5/market/open-interest?category=linear&symbol=$symbol&intervalTime=5min&limit=2"
        ), "list")
        var oiChangePct = 0.0
        if (oi.length() >= 2) {
            val newest = oi.optJSONObject(0)?.optString("openInterest")?.toDoubleOrNull() ?: 0.0
            val older = oi.optJSONObject(1)?.optString("openInterest")?.toDoubleOrNull() ?: 0.0
            if (older > 0.0) oiChangePct = (newest / older - 1.0) * 100.0
        }
        val fundingRows = rows(MarketEngine.getPublicApiJson(
            "/v5/market/funding/history?category=linear&symbol=$symbol&limit=1"
        ), "list")
        val funding = fundingRows.optJSONObject(0)?.optString("fundingRate")?.toDoubleOrNull() ?: 0.0

        val bull = fast > slow && price >= slow
        val bear = fast < slow && price <= slow
        val priorHigh = highs.dropLast(1).takeLast(12).maxOrNull() ?: price
        val priorLow = lows.dropLast(1).takeLast(12).minOrNull() ?: price
        val localHigh = highs.takeLast(12).maxOrNull() ?: price
        val localLow = lows.takeLast(12).minOrNull() ?: price
        val fromHighAtr = (localHigh - price) / atr
        val fromLowAtr = (price - localLow) / atr
        val volumeBase = volumes.dropLast(1).takeLast(20).average().coerceAtLeast(1e-12)
        val volumeRatio = (volumes.lastOrNull() ?: 0.0) / volumeBase
        val impulseLong = momentumPct >= 0.30 && tradeImbalance >= 0.08
        val impulseShort = momentumPct <= -0.30 && tradeImbalance <= -0.08
        // Breakout path catches continuation before a deep pullback, but only on a closed candle,
        // meaningful volume expansion, aligned higher timeframe and live buyer/seller flow.
        val breakoutLong = price > priorHigh * 1.001 && volumeRatio >= 1.35 &&
            momentumPct >= 0.35 && tradeImbalance >= 0.10 && bookImbalance >= 0.10
        val breakoutShort = price < priorLow * 0.999 && volumeRatio >= 1.35 &&
            momentumPct <= -0.35 && tradeImbalance <= -0.10 && bookImbalance <= -0.10
        val pullbackLong = bull && fromHighAtr in 0.15..1.10 &&
            currentRsi in 42.0..66.0 && closes.last() >= closes[closes.size - 2]
        val pullbackShort = bear && fromLowAtr in 0.15..1.10 &&
            currentRsi in 34.0..58.0 && closes.last() <= closes[closes.size - 2]
        val longFlow = bookImbalance > 0.08 && tradeImbalance > 0.08
        val shortFlow = bookImbalance < -0.08 && tradeImbalance < -0.08
        val impulseScore = if (impulseLong || impulseShort) 20 else 0
        val pullbackScore = if (pullbackLong || pullbackShort) 20 else 0
        val flowScore = if (longFlow || shortFlow) 25 else 0

        // A warning filter detects conflicting evidence; it does not claim manipulation is proven.
        var trapPenalty = 0
        if (spreadPct > 0.12) trapPenalty += 30
        if ((momentumPct > 0.25 && tradeImbalance < -0.15) ||
            (momentumPct < -0.25 && tradeImbalance > 0.15)) trapPenalty += 15
        if (oiChangePct > 2.5 && abs(tradeImbalance) < 0.08) trapPenalty += 10
        if (funding > 0.0010 && (impulseLong || pullbackLong)) trapPenalty += 8
        if (funding < -0.0010 && (impulseShort || pullbackShort)) trapPenalty += 8

        // Independent directional scores: no synthetic +20 baseline.
        val longSetup = pullbackLong || breakoutLong
        val shortSetup = pullbackShort || breakoutShort
        val longScore = HybridScore.calculate(bull, impulseLong, longSetup, longFlow, trapPenalty)
        val shortScore = HybridScore.calculate(bear, impulseShort, shortSetup, shortFlow, trapPenalty)
        val proposedSide = when {
            longScore >= 65 && longScore >= shortScore + 5 -> "LONG"
            shortScore >= 65 && shortScore >= longScore + 5 -> "SHORT"
            else -> "WAIT"
        }
        // A score alone cannot open a trade: both timeframes, pullback and live flow must agree.
        val gate = InstitutionalEntryGate.evaluate(
            InstitutionalGateInput(
                side = proposedSide,
                trend5mAligned = if (proposedSide == "LONG") bull else if (proposedSide == "SHORT") bear else false,
                trend15mAligned = if (proposedSide == "LONG") htfBull else if (proposedSide == "SHORT") htfBear else false,
                pullbackConfirmed = if (proposedSide == "LONG") pullbackLong else if (proposedSide == "SHORT") pullbackShort else false,
                breakoutConfirmed = if (proposedSide == "LONG") breakoutLong else if (proposedSide == "SHORT") breakoutShort else false,
                bookImbalance = bookImbalance,
                tradeImbalance = tradeImbalance,
                spreadPct = spreadPct,
                rsi = currentRsi,
                trapPenalty = trapPenalty,
                marketDataFresh = liveFlow.isFresh && liveBook.updatedAtMs > 0L
            )
        )
        val side = if (gate.approved) proposedSide else "WAIT"
        val score = max(longScore, shortScore)
        val setupLabel = when {
            breakoutLong || breakoutShort -> "подтверждённый пробой"
            pullbackLong || pullbackShort -> "подтверждённый откат"
            else -> "сетап не подтверждён"
        }
        val reason = "5m гибрид • LIVE WebSocket • импульс $impulseScore/20 (движение ${"%.2f".format(Locale.US, momentumPct)}%) • " +
            "$setupLabel • объём ${"%.2f".format(Locale.US, volumeRatio)}× • стакан/сделки $flowScore/25 (дисбаланс ${"%.2f".format(Locale.US, bookImbalance)}/${"%.2f".format(Locale.US, tradeImbalance)}) • " +
            "фильтр ловушек −$trapPenalty • спред ${"%.3f".format(Locale.US, spreadPct)}% • OI ${"%.2f".format(Locale.US, oiChangePct)}% • funding ${"%.5f".format(Locale.US, funding)} • ${gate.reason}"
        HybridDecision(symbol, price, side, score, currentRsi, atr, closes,
            impulseScore, pullbackScore, flowScore, trapPenalty, spreadPct, reason)
    } catch (_: Exception) {
        null
    }
}
}
