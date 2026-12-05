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

/**
 * RSS news cache with Russian translation. Uses public RSS and Google's free,
 * unofficial web translation endpoint; translation availability is not guaranteed.
 */
object NewsFeedManager {
    private const val CACHE_MS = 10 * 60 * 1000L
    private const val MAX_ITEMS = 10

    private data class RawNews(val source: String, val title: String, val description: String, val date: String, val url: String)

    private fun request(url: String, timeout: Int = 7000): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = timeout
        c.readTimeout = timeout
        c.setRequestProperty("User-Agent", "Mozilla/5.0 BybitAITrader/0.5")
        return try {
            c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }

    private fun clean(value: String): String =
        Html.fromHtml(value, Html.FROM_HTML_MODE_COMPACT).toString()
            .replace(Regex("\\\\s+"), " ").trim().take(1200)

    private fun parseFeed(feedUrl: String, source: String): List<RawNews> {
        val parser = XmlPullParserFactory.newInstance().newPullParser()
        parser.setInput(request(feedUrl).reader())
        val result = mutableListOf<RawNews>()
        var inside = false
        var title = ""
        var description = ""
        var date = ""
        var link = ""
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT && result.size < MAX_ITEMS) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val tag = parser.name.lowercase(Locale.ROOT)
                    if (tag == "item" || tag == "entry") {
                        inside = true
                        title = ""; description = ""; date = ""; link = ""
                    } else if (inside) {
                        when (tag) {
                            "title" -> title = parser.nextText()
                            "description", "summary", "content", "encoded" -> {
                                val value = parser.nextText()
                                if (value.length > description.length) description = value
                            }
                            "pubdate", "published", "updated" -> date = parser.nextText()
                            "link" -> {
                                val href = parser.getAttributeValue(null, "href")
                                if (!href.isNullOrBlank()) link = href
                                else {
                                    val value = parser.nextText()
                                    if (value.startsWith("http")) link = value
                                }
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    val tag = parser.name.lowercase(Locale.ROOT)
                    if (inside && (tag == "item" || tag == "entry")) {
                        val t = clean(title)
                        if (t.isNotBlank()) result.add(RawNews(source, t, clean(description), clean(date), link))
                        inside = false
                    }
                }
            }
            event = parser.next()
        }
        return result
    }

    private fun translate(text: String): String {
        if (text.isBlank()) return ""
        val q = URLEncoder.encode(text.take(900), "UTF-8")
        val response = JSONArray(request(
            "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=ru&dt=t&q=$q",
            5000
        ))
        val segments = response.optJSONArray(0) ?: return text
        val translated = buildString {
            for (i in 0 until segments.length()) append(segments.optJSONArray(i)?.optString(0).orEmpty())
        }.trim()
        return translated.ifBlank { text }
    }

    private fun sentiment(text: String): Int {
        val t = text.lowercase(Locale.ROOT)
        val positive = listOf("surge", "rally", "approval", "adoption", "inflow", "bullish", "рост", "одобр", "приток", "быч")
        val negative = listOf("crash", "hack", "lawsuit", "ban", "outflow", "bearish", "liquidation", "обвал", "взлом", "запрет", "отток", "медвеж")
        return positive.count { t.contains(it) } - negative.count { t.contains(it) }
    }

    fun refresh(context: Context): Pair<Int, Int> {
        val prefs = context.getSharedPreferences("paper", 0)
        val cached = prefs.getString("newsCards", "[]") ?: "[]"
        val last = prefs.getLong("newsUpdated", 0L)
        if (System.currentTimeMillis() - last < CACHE_MS) {
            return prefs.getInt("newsScore", 0) to JSONArray(cached).length()
        }

        val raw = mutableListOf<RawNews>()
        listOf(
            "https://www.coindesk.com/arc/outboundfeeds/rss/" to "CoinDesk",
            "https://cointelegraph.com/rss" to "Cointelegraph"
        ).forEach { (url, source) ->
            try { raw.addAll(parseFeed(url, source)) } catch (_: Exception) { }
        }

        val unique = raw.distinctBy { it.title.lowercase(Locale.ROOT) }.take(MAX_ITEMS)
        val cards = JSONArray()
        var score = 0
        for (item in unique) {
            val translatedTitle = try { translate(item.title) } catch (_: Exception) { item.title }
            val translatedDescription = try {
                if (item.description.isBlank()) "" else translate(item.description)
            } catch (_: Exception) { item.description }
            score += sentiment(item.title + " " + item.description + " " + translatedTitle)
            cards.put(JSONObject()
                .put("source", item.source)
                .put("title", translatedTitle)
                .put("summary", translatedDescription.ifBlank { "Краткое описание в RSS-ленте не предоставлено." })
                .put("date", item.date)
                .put("url", item.url)
                .put("originalTitle", item.title))
        }
        score = score.coerceIn(-5, 5)
        prefs.edit()
            .putString("newsCards", cards.toString())
            .putString("news", unique.joinToString("\\n") { "• " + it.title })
            .putInt("newsScore", score)
            .putLong("newsUpdated", System.currentTimeMillis())
            .apply()
        return score to cards.length()
    }

    fun summary(context: Context): String {
        val cards = JSONArray(context.getSharedPreferences("paper", 0).getString("newsCards", "[]") ?: "[]")
        return if (cards.length() == 0) "Новостная лента пока недоступна." else
            "Загружено новостей: \${cards.length()} • все заголовки и описания переводятся на русский."
    }
}
