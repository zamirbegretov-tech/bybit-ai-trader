package com.zamir.bybitaitrader
import android.content.Context
import android.text.Html
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/** Free RSS news cache. Keyword sentiment is heuristic, not an AI model. */
object NewsFeedManager {
    private const val CACHE_MS = 10 * 60 * 1000L
    private const val MAX_ITEMS_PER_FEED = 12
    private const val MAX_CARDS = 16
    private data class RawNews(val source: String, val title: String, val description: String, val date: String, val url: String)
    private val assetNames = linkedMapOf(
        "BTC" to listOf("bitcoin", "btc"), "ETH" to listOf("ethereum", "ether", "eth"),
        "XRP" to listOf("xrp", "ripple"), "SOL" to listOf("solana", "sol"),
        "BNB" to listOf("bnb", "binance coin"), "DOGE" to listOf("dogecoin", "doge"),
        "ADA" to listOf("cardano", "ada"), "AVAX" to listOf("avalanche", "avax"),
        "LINK" to listOf("chainlink", "link"), "DOT" to listOf("polkadot", "dot"),
        "LTC" to listOf("litecoin", "ltc"), "BCH" to listOf("bitcoin cash", "bch"),
        "TON" to listOf("toncoin", "ton"), "TRX" to listOf("tron", "trx"),
        "SUI" to listOf("sui"), "XLM" to listOf("stellar", "xlm"),
        "UNI" to listOf("uniswap", "uni"), "APT" to listOf("aptos", "apt"),
        "NEAR" to listOf("near protocol", "near"), "ARB" to listOf("arbitrum", "arb"),
        "OP" to listOf("optimism"), "SHIB" to listOf("shiba inu", "shib"),
        "AAVE" to listOf("aave"), "ETC" to listOf("ethereum classic", "etc"),
        "FIL" to listOf("filecoin", "fil"), "INJ" to listOf("injective", "inj"),
        "RENDER" to listOf("render", "rndr"), "ICP" to listOf("internet computer", "icp"),
        "HBAR" to listOf("hedera", "hbar"), "MKR" to listOf("makerdao", "mkr")
    )
    private fun request(url: String, timeout: Int = 7000): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = timeout; c.readTimeout = timeout
        c.setRequestProperty("User-Agent", "Mozilla/5.0 BybitAITrader/0.9.5")
        return try {
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IllegalStateException("HTTP " + code)
            body
        } finally { c.disconnect() }
    }
    private fun clean(value: String): String = Html.fromHtml(value, Html.FROM_HTML_MODE_COMPACT).toString().replace(Regex("\\s+"), " ").trim().take(1200)
    private fun parseFeed(feedUrl: String, source: String): List<RawNews> {
        val parser = XmlPullParserFactory.newInstance().newPullParser()
        parser.setInput(request(feedUrl).reader())
        val result = mutableListOf<RawNews>()
        var inside = false; var title = ""; var description = ""; var date = ""; var link = ""
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT && result.size < MAX_ITEMS_PER_FEED) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val tag = parser.name.lowercase(Locale.ROOT)
                    if (tag == "item" || tag == "entry") { inside = true; title = ""; description = ""; date = ""; link = "" }
                    else if (inside) when (tag) {
                        "title" -> title = parser.nextText()
                        "description", "summary", "content", "encoded" -> { val value = parser.nextText(); if (value.length > description.length) description = value }
                        "pubdate", "published", "updated" -> date = parser.nextText()
                        "link" -> { val href = parser.getAttributeValue(null, "href"); if (!href.isNullOrBlank()) link = href else { val value = parser.nextText(); if (value.startsWith("http")) link = value } }
                    }
                }
                XmlPullParser.END_TAG -> {
                    val tag = parser.name.lowercase(Locale.ROOT)
                    if (inside && (tag == "item" || tag == "entry")) { val t = clean(title); if (t.isNotBlank()) result.add(RawNews(source, t, clean(description), clean(date), link)); inside = false }
                }
            }
            event = parser.next()
        }
        return result
    }
    private fun translate(text: String): String {
        if (text.isBlank()) return ""
        val q = URLEncoder.encode(text.take(700), "UTF-8")
        val response = JSONArray(request("https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=ru&dt=t&q=" + q, 3500))
        val segments = response.optJSONArray(0) ?: return text
        val translated = buildString { for (i in 0 until segments.length()) append(segments.optJSONArray(i)?.optString(0).orEmpty()) }.trim()
        return translated.ifBlank { text }
    }
    private fun sentiment(text: String): Int {
        val t = text.lowercase(Locale.ROOT)
        val positive = listOf("surge", "rally", "approval", "adoption", "inflow", "bullish", "рост", "одобр", "приток", "быч", "partnership", "integration", "record high")
        val negative = listOf("crash", "hack", "lawsuit", "ban", "outflow", "bearish", "liquidation", "обвал", "взлом", "запрет", "отток", "медвеж", "exploit", "bankruptcy", "банкрот")
        return (positive.count { t.contains(it) } - negative.count { t.contains(it) }).coerceIn(-4, 4)
    }
    private fun mentionedAssets(text: String): List<String> {
        val normalized = " " + text.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9$]+"), " ") + " "
        return assetNames.filter { (_, aliases) -> aliases.any { alias ->
            val token = alias.lowercase(Locale.ROOT)
            if (token.length <= 4 && token.all { it.isLetter() }) Regex("(^|\\s|\\$)" + Regex.escape(token) + "($|\\s|/|\\$)").containsMatchIn(normalized)
            else normalized.contains(" " + token + " ")
        } }.keys.toList()
    }
    fun refresh(context: Context, force: Boolean = false): Pair<Int, Int> {
        val prefs = context.getSharedPreferences("paper", 0)
        val cached = prefs.getString("newsCards", "[]") ?: "[]"
        if (!force && System.currentTimeMillis() - prefs.getLong("newsUpdated", 0L) < CACHE_MS) return prefs.getInt("newsScore", 0) to JSONArray(cached).length()
        val raw = mutableListOf<RawNews>()
        listOf("https://www.coindesk.com/arc/outboundfeeds/rss/" to "CoinDesk", "https://cointelegraph.com/rss" to "Cointelegraph").forEach { (url, source) -> try { raw.addAll(parseFeed(url, source)) } catch (_: Exception) { } }
        val unique = raw.distinctBy { it.title.lowercase(Locale.ROOT) }.sortedByDescending { it.date }.take(MAX_CARDS)
        val cards = JSONArray(); var weightedTotal = 0; var weightedCount = 0
        val assetScores = mutableMapOf<String, Int>(); val assetCounts = mutableMapOf<String, Int>()
        for (item in unique) {
            val translatedTitle = try { translate(item.title) } catch (_: Exception) { item.title }
            val translatedDescription = try { if (item.description.isBlank()) "" else translate(item.description) } catch (_: Exception) { item.description }
            val combined = item.title + " " + item.description + " " + translatedTitle + " " + translatedDescription
            val tone = sentiment(combined); val assets = mentionedAssets(combined); val weight = if (assets.isEmpty()) 1 else 2
            weightedTotal += tone * weight; weightedCount += weight
            assets.forEach { asset -> assetScores[asset] = ((assetScores[asset] ?: 0) + tone).coerceIn(-8, 8); assetCounts[asset] = (assetCounts[asset] ?: 0) + 1 }
            val impact = when { tone >= 2 -> "Позитивный тон"; tone <= -2 -> "Негативный тон"; else -> "Нейтрально / неоднозначно" }
            cards.put(JSONObject().put("source", item.source).put("title", translatedTitle)
                .put("summary", translatedDescription.ifBlank { "Краткое описание в RSS-ленте не предоставлено." })
                .put("date", item.date).put("url", item.url).put("originalTitle", item.title)
                .put("assets", JSONArray(assets)).put("sentimentScore", tone).put("impact", impact))
        }
        val score = if (weightedCount == 0) 0 else (weightedTotal.toDouble() / weightedCount * 2.0).toInt().coerceIn(-5, 5)
        val assetJson = JSONObject()
        assetScores.forEach { (symbol, value) -> assetJson.put(symbol, JSONObject().put("score", value).put("mentions", assetCounts[symbol] ?: 0)) }
        prefs.edit().putString("newsCards", cards.toString()).putString("newsAssetScores", assetJson.toString())
            .putString("news", unique.joinToString("\\n") { "• " + it.title }).putInt("newsScore", score)
            .putLong("newsUpdated", System.currentTimeMillis()).apply()
        return score to cards.length()
    }

    /** Returns only the news score explicitly tagged to this asset; stale feeds are neutral. */
    fun scoreForAsset(context: Context, symbol: String, maxAgeMs: Long = 60 * 60 * 1000L): Int {
        val prefs = context.getSharedPreferences("paper", 0)
        val updatedAt = prefs.getLong("newsUpdated", 0L)
        if (updatedAt <= 0L || System.currentTimeMillis() - updatedAt > maxAgeMs) return 0
        val asset = symbol.uppercase(Locale.ROOT)
            .removeSuffix("USDT").removeSuffix("USDC").removeSuffix("USD")
        if (asset.isBlank()) return 0
        val scores = try { JSONObject(prefs.getString("newsAssetScores", "{}") ?: "{}") }
            catch (_: Exception) { JSONObject() }
        return scores.optJSONObject(asset)?.optInt("score", 0)?.coerceIn(-8, 8) ?: 0
    }

    fun summary(context: Context): String {
        val prefs = context.getSharedPreferences("paper", 0)
        val cards = JSONArray(prefs.getString("newsCards", "[]") ?: "[]")
        val assets = JSONObject(prefs.getString("newsAssetScores", "{}") ?: "{}")
        val top = (0 until assets.length()).mapNotNull { i ->
            val key = assets.names()?.optString(i) ?: return@mapNotNull null
            val value = assets.optJSONObject(key)?.optInt("score") ?: 0
            if (value == 0) null else key + " " + (if (value > 0) "+" else "") + value
        }.take(5)
        return if (cards.length() == 0) "Новостная лента пока недоступна."
            else "Загружено новостей: " + cards.length() + " • активы с упоминаниями: " + assets.length() +
                (if (top.isEmpty()) "" else "\\nТональность по активам: " + top.joinToString(" • "))
    }
}