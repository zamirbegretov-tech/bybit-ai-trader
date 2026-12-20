package com.zamir.aiarbitrage

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

class MainActivity : Activity() {
    private val worker = Executors.newSingleThreadScheduledExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val engine = ArbitrageEngine()
    private lateinit var status: TextView
    private lateinit var equity: TextView
    private lateinit var pnl: TextView
    private lateinit var tradeCount: TextView
    private lateinit var results: LinearLayout
    private lateinit var toggle: Button
    private lateinit var radarTab: Button
    private lateinit var historyTab: Button
    private lateinit var portfolio: PaperPortfolio
    private var running = false
    private var scanJob: ScheduledFuture<*>? = null
    private var latestSignals: List<ArbitrageSignal> = emptyList()
    private var showingHistory = false

    private val bg = Color.rgb(8, 13, 23)
    private val panel = Color.rgb(17, 26, 42)
    private val panel2 = Color.rgb(22, 34, 53)
    private val muted = Color.rgb(139, 158, 185)
    private val mint = Color.rgb(76, 230, 177)
    private val amber = Color.rgb(255, 190, 92)
    private val red = Color.rgb(255, 112, 125)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        portfolio = PaperPortfolio(this)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        setContentView(buildUi())
        updateMetrics()
        renderRadar()
    }

    private fun buildUi(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(8))
            setBackgroundColor(bg)
        }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val brand = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        brand.addView(label("AI  /  ARBITRAGE", 22f, Color.WHITE, true).apply { letterSpacing = 0.07f })
        brand.addView(label("CROSS-EXCHANGE INTELLIGENCE", 9f, muted, true).apply {
            letterSpacing = 0.13f; setPadding(0, dp(3), 0, 0)
        })
        header.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(pill("PAPER", mint, Color.rgb(17, 52, 48)))
        root.addView(header)

        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(17), dp(16), dp(17), dp(15))
            background = rounded(intArrayOf(Color.rgb(20, 54, 65), Color.rgb(20, 34, 54)), dp(20))
        }
        hero.addView(label("DEMO PORTFOLIO  •  VIRTUAL CAPITAL", 9f, Color.rgb(170, 207, 211), true))
        equity = label("\$3,000.00", 30f, Color.WHITE, true).apply { setPadding(0, dp(5), 0, dp(2)) }
        hero.addView(equity)
        val metrics = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        pnl = label("REALIZED  +\$0.00", 11f, mint, true)
        tradeCount = label("0 / 20 TRADES", 10f, Color.rgb(190, 204, 222), true).apply { gravity = Gravity.RIGHT }
        metrics.addView(pnl, LinearLayout.LayoutParams(0, -2, 1f))
        metrics.addView(tradeCount, LinearLayout.LayoutParams(0, -2, 1f))
        hero.addView(metrics)
        root.addView(hero, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18) })

        val venues = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        venues.addView(venueChip("BINANCE", "SPOT  •  LIVE"))
        venues.addView(venueChip("BYBIT", "SPOT  •  LIVE").apply { setPadding(dp(8), 0, 0, 0) })
        venues.addView(venueChip("OKX", "SPOT  •  LIVE").apply { setPadding(dp(8), 0, 0, 0) })
        root.addView(venues, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(7) })

        status = label("●  Сканер ожидает запуска", 11f, muted, false).apply { setPadding(dp(2), dp(6), 0, dp(9)) }
        root.addView(status)
        toggle = Button(this).apply {
            text = "▶   ЗАПУСТИТЬ РАДАР"
            isAllCaps = false
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(7, 24, 28))
            background = rounded(intArrayOf(mint, Color.rgb(50, 196, 171)), dp(13))
            setOnClickListener { if (running) stopScanner() else startScanner() }
        }
        root.addView(toggle, LinearLayout.LayoutParams(-1, dp(50)))

        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(14), 0, dp(8)) }
        radarTab = tab("◈  РАДАР", true)
        historyTab = tab("▤  ИСТОРИЯ", false)
        radarTab.setOnClickListener { showingHistory = false; updateTabs(); renderRadar() }
        historyTab.setOnClickListener { showingHistory = true; updateTabs(); renderHistory() }
        tabs.addView(radarTab, LinearLayout.LayoutParams(0, dp(42), 1f).apply { rightMargin = dp(5) })
        tabs.addView(historyTab, LinearLayout.LayoutParams(0, dp(42), 1f).apply { leftMargin = dp(5) })
        root.addView(tabs)

        val scroll = ScrollView(this).apply { isFillViewport = true }
        results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(2), 0, dp(16)) }
        scroll.addView(results)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(label("MARKET DATA ONLY  •  NO API KEYS  •  NO REAL ORDERS", 8f, Color.rgb(91, 112, 139), true).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(8), 0, dp(3)); letterSpacing = 0.08f
        })
        return root
    }

    private fun venueChip(name: String, subtitle: String): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(10), 0, dp(8), 0) }
        box.addView(label("●  " + name, 10f, Color.WHITE, true))
        box.addView(label(subtitle, 8f, muted, false).apply { setPadding(dp(12), dp(2), 0, 0) })
        return box
    }

    private fun tab(text: String, selected: Boolean) = Button(this).apply {
        this.text = text; isAllCaps = false; textSize = 10f; typeface = Typeface.DEFAULT_BOLD
        setTextColor(if (selected) mint else muted)
        background = rounded(intArrayOf(if (selected) Color.rgb(24, 54, 59) else panel), dp(12))
    }

    private fun updateTabs() {
        radarTab.setTextColor(if (!showingHistory) mint else muted)
        historyTab.setTextColor(if (showingHistory) mint else muted)
        radarTab.background = rounded(intArrayOf(if (!showingHistory) Color.rgb(24,54,59) else panel), dp(12))
        historyTab.background = rounded(intArrayOf(if (showingHistory) Color.rgb(24,54,59) else panel), dp(12))
    }

    private fun startScanner() {
        if (running) return
        running = true
        toggle.text = "Ⅱ   ОСТАНОВИТЬ РАДАР"
        toggle.setTextColor(Color.WHITE)
        toggle.background = rounded(intArrayOf(Color.rgb(140, 62, 70), Color.rgb(100, 43, 58)), dp(13))
        status.text = "●  Подключаем публичные потоки Binance и Bybit…"
        status.setTextColor(amber)
        scanJob = worker.scheduleWithFixedDelay({
            try {
                val found = engine.scan()
                val executed = found.mapNotNull { portfolio.tryExecute(it) }
                main.post {
                    latestSignals = found
                    val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
                    status.text = "●  LIVE  •  обновлено " + time + "  •  " + found.size + " возможностей  •  " + executed.size + " paper fills"
                    status.setTextColor(mint)
                    updateMetrics()
                    if (!showingHistory) renderRadar()
                }
            } catch (e: Exception) {
                main.post { status.text = "●  DATA WARNING  •  " + (e.message ?: "нет ответа"); status.setTextColor(red) }
            }
        }, 0, 60, TimeUnit.SECONDS)
    }

    private fun stopScanner() {
        running = false
        scanJob?.cancel(true)
        scanJob = null
        toggle.text = "▶   ЗАПУСТИТЬ РАДАР"
        toggle.setTextColor(Color.rgb(7, 24, 28))
        toggle.background = rounded(intArrayOf(mint, Color.rgb(50, 196, 171)), dp(13))
        status.text = "●  Сканер остановлен"
        status.setTextColor(muted)
    }

    private fun renderRadar() {
        results.removeAllViews()
        results.addView(sectionHeading("LIVE OPPORTUNITIES", "СНАЧАЛА NET PNL"))
        if (latestSignals.isEmpty()) {
            results.addView(emptyPanel("РАДАР ГОТОВ", "Запусти сканирование. Система проверит общие ликвидные USDT-рынки и покажет расчёт после комиссий и глубины стакана."))
            return
        }
        latestSignals.take(30).forEachIndexed { index, signal ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(13), dp(14), dp(13))
                background = rounded(intArrayOf(panel2, panel), dp(16))
                isClickable = true
                isFocusable = true
                setOnClickListener { showSignalDetails(signal, index + 1) }
            }
            val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            top.addView(label("#" + (index + 1) + "  " + signal.symbol, 16f, Color.WHITE, true), LinearLayout.LayoutParams(0, -2, 1f))
            top.addView(pill("+" + fmt(signal.netEdgePct, 3) + "%", mint, Color.rgb(17, 54, 47)))
            card.addView(top)
            card.addView(label(signal.buyExchange + "  →  " + signal.sellExchange, 11f, Color.rgb(183, 199, 219), true).apply {
                setPadding(0, dp(7), 0, dp(8))
            })
            val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            line.addView(label("NET ESTIMATE", 8f, muted, true), LinearLayout.LayoutParams(0, -2, 1f))
            line.addView(label("+$" + fmt(signal.netPnlUsd, 4), 17f, mint, true))
            card.addView(line)
            card.addView(label("VWAP  " + fmt(signal.buyVwap, 6) + "  /  " + fmt(signal.sellVwap, 6), 9f, muted, false).apply {
                setPadding(0, dp(5), 0, 0)
            })
            card.addView(label("Стакан " + signal.bookAgeMs + " мс  •  $" + fmt(signal.buyCost, 2) + " объём  •  нажми для деталей", 9f, Color.rgb(105, 130, 158), false).apply {
                setPadding(0, dp(5), 0, 0)
            })
            results.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(9) })
        }
    }

    private fun showSignalDetails(s: ArbitrageSignal, rank: Int) {
        val details = s.symbol + "  •  #" + rank +
            "\n\nМАРШРУТ\nКупить: " + s.buyExchange + "\nПродать: " + s.sellExchange +
            "\n\nИСПОЛНЯЕМЫЙ РАСЧЁТ\nBuy VWAP: " + fmt(s.buyVwap, 8) +
            "\nSell VWAP: " + fmt(s.sellVwap, 8) +
            "\nОбъём покупки: $" + fmt(s.buyCost, 4) +
            "\nВыручка продажи: $" + fmt(s.sellProceeds, 4) +
            "\nКомиссии двух ног: $" + fmt(s.fees, 5) +
            "\n\nОЖИДАЕМЫЙ NET\n+$" + fmt(s.netPnlUsd, 5) + "  (" + fmt(s.netEdgePct, 4) + "%)" +
            "\n\nКачество данных\nВозраст стакана: " + s.bookAgeMs + " мс\nРазмер виртуального теста: $25"
        AlertDialog.Builder(this).setTitle("◈  TRADE INTELLIGENCE").setMessage(details)
            .setPositiveButton("ПОНЯТНО", null).show()
    }

    private fun renderHistory() {
        results.removeAllViews()
        val snapshot = portfolio.snapshot()
        results.addView(sectionHeading("PAPER JOURNAL", "ПОСЛЕДНИЕ 100"))
        results.addView(emptyPanel("REALIZED  " + (if (snapshot.realizedPnlUsd >= 0) "+" else "") + "$" + fmt(snapshot.realizedPnlUsd, 4),
            "Демо-сделок за сегодня: " + snapshot.tradesToday + " из 20. Дневной лимит убытка: $40."))
        if (snapshot.recentTrades.isEmpty()) {
            results.addView(emptyPanel("ПОКА ПУСТО", "История появится после первой успешной парной демо-сделки."))
        } else snapshot.recentTrades.forEach { trade ->
            val positive = trade.netPnlUsd >= 0.0
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(13), dp(11), dp(13), dp(11))
                background = rounded(intArrayOf(panel2, panel), dp(14))
            }
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(label(trade.symbol, 14f, Color.WHITE, true), LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(label((if (positive) "+" else "") + "$" + fmt(trade.netPnlUsd, 4), 14f, if (positive) mint else red, true))
            card.addView(row)
            card.addView(label(trade.buyExchange + " → " + trade.sellExchange + "  •  " + fmt(trade.netEdgePct, 3) + "%  •  $" + fmt(trade.notionalUsd, 2), 10f, muted, false).apply {
                setPadding(0, dp(5), 0, 0)
            })
            card.addView(label(SimpleDateFormat("dd MMM  HH:mm:ss", Locale.getDefault()).format(Date(trade.timestampMs)), 9f, Color.rgb(100, 124, 151), false).apply {
                setPadding(0, dp(4), 0, 0)
            })
            results.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        }
    }

    private fun updateMetrics() {
        val s = portfolio.snapshot()
        equity.text = "$" + fmt(s.equityUsd, 2)
        pnl.text = "REALIZED  " + (if (s.realizedPnlUsd >= 0) "+" else "") + "$" + fmt(s.realizedPnlUsd, 2)
        pnl.setTextColor(if (s.realizedPnlUsd >= 0) mint else red)
        tradeCount.text = s.tradesToday.toString() + " / 20 TRADES"
    }

    private fun sectionHeading(title: String, subtitle: String): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(7), dp(2), dp(10))
        }
        row.addView(label(title, 12f, Color.WHITE, true), LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(label(subtitle, 8f, amber, true))
        return row
    }

    private fun emptyPanel(title: String, description: String): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(16), dp(16), dp(16))
            background = rounded(intArrayOf(panel2, panel), dp(15))
        }
        box.addView(label(title, 13f, mint, true))
        box.addView(label(description, 11f, muted, false).apply {
            setPadding(0, dp(7), 0, 0); setLineSpacing(dp(3).toFloat(), 1f)
        })
        return box.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(9) } }
    }

    private fun pill(text: String, textColor: Int, fill: Int): TextView =
        label(text, 9f, textColor, true).apply {
            setPadding(dp(10), dp(7), dp(10), dp(7))
            background = rounded(intArrayOf(fill), dp(20))
        }

    private fun label(text: String, size: Float, color: Int, bold: Boolean): TextView =
        TextView(this).apply {
            this.text = text; textSize = size; setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }

    private fun rounded(colors: IntArray, radius: Int): GradientDrawable =
        GradientDrawable(if (colors.size > 1) GradientDrawable.Orientation.TL_BR else GradientDrawable.Orientation.LEFT_RIGHT, colors).apply {
            cornerRadius = radius.toFloat()
        }

    private fun fmt(value: Double, digits: Int): String = String.format(Locale.US, "%." + digits + "f", value)
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        scanJob?.cancel(true)
        worker.shutdownNow()
        super.onDestroy()
    }
}
