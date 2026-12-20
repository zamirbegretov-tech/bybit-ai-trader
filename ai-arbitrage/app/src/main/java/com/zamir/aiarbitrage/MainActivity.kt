package com.zamir.aiarbitrage

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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
    private lateinit var paperStats: TextView
    private lateinit var results: LinearLayout
    private lateinit var toggle: Button
    private lateinit var portfolio: PaperPortfolio
    private var running = false
    private var scanJob: ScheduledFuture<*>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        portfolio = PaperPortfolio(this)
        window.statusBarColor = Color.rgb(10, 15, 25)
        window.navigationBarColor = Color.rgb(10, 15, 25)
        setContentView(buildUi())
        updatePaperStats()
        showEmpty()
    }

    private fun buildUi(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 18, 18, 12)
            setBackgroundColor(Color.rgb(10, 15, 25))
        }
        root.addView(TextView(this).apply {
            text = "AI ARBITRAGE"
            textSize = 24f
            letterSpacing = 0.08f
            setTextColor(Color.WHITE)
        })
        root.addView(TextView(this).apply {
            text = "BINANCE  ↔  BYBIT     •     SPOT RADAR"
            textSize = 11f
            setTextColor(Color.rgb(130, 155, 185))
            setPadding(0, 5, 0, 14)
        })
        root.addView(TextView(this).apply {
            text = "PAPER MODE  •  РЕАЛЬНЫЕ ОРДЕРА ОТКЛЮЧЕНЫ"
            textSize = 12f
            setTextColor(Color.rgb(85, 220, 160))
            setPadding(14, 14, 14, 14)
            setBackgroundColor(Color.rgb(20, 42, 43))
        })
        paperStats = TextView(this).apply {
            textSize = 12f
            setTextColor(Color.WHITE)
            setPadding(14, 12, 14, 12)
            setBackgroundColor(Color.rgb(20, 31, 48))
        }
        root.addView(paperStats, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 8 })
        status = TextView(this).apply {
            text = "Сканер остановлен"
            textSize = 12f
            setTextColor(Color.rgb(145, 165, 190))
            setPadding(2, 14, 2, 8)
        }
        root.addView(status)
        toggle = Button(this).apply {
            text = "ЗАПУСТИТЬ СКАНЕР"
            setOnClickListener { if (running) stopScanner() else startScanner() }
        }
        root.addView(toggle)
        root.addView(TextView(this).apply {
            text = "РАДАР СВЯЗОК  •  ЧИСТАЯ ДОХОДНОСТЬ ПОСЛЕ КОМИССИЙ"
            textSize = 11f
            setTextColor(Color.rgb(130, 155, 185))
            setPadding(0, 18, 0, 8)
        })
        val scroll = ScrollView(this)
        results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(results)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        return root
    }

    private fun startScanner() {
        if (running) return
        running = true
        toggle.text = "ОСТАНОВИТЬ СКАНЕР"
        status.text = "Подключаем бесплатные публичные API Binance и Bybit…"
        scanJob = worker.scheduleWithFixedDelay({
            try {
                val found = engine.scan()
                val executed = found.mapNotNull { portfolio.tryExecute(it) }
                main.post {
                    val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
                    status.text = "Обновлено: " + time + "  •  Связок: " + found.size +
                        "  •  Демо-сделок в цикле: " + executed.size
                    updatePaperStats()
                    renderSignals(found)
                }
            } catch (e: Exception) {
                main.post { status.text = "Ошибка рыночных данных: " + (e.message ?: "нет ответа") }
            }
        }, 0, 60, TimeUnit.SECONDS)
    }

    private fun stopScanner() {
        running = false
        scanJob?.cancel(true)
        scanJob = null
        toggle.text = "ЗАПУСТИТЬ СКАНЕР"
        status.text = "Сканер остановлен"
    }

    private fun showEmpty() {
        results.removeAllViews()
        results.addView(TextView(this).apply {
            text = "Запусти радар. Он проверяет общие ликвидные USDT-пары двух бирж и показывает только направления, где расчёт остаётся положительным после комиссии и прохода по глубине стакана. Затем движок пытается выполнить обе ноги в локальном демо-портфеле."
            textSize = 13f
            setTextColor(Color.rgb(150, 165, 185))
            setPadding(12, 20, 12, 20)
        })
    }

    private fun renderSignals(signals: List<ArbitrageSignal>) {
        results.removeAllViews()
        if (signals.isEmpty()) {
            showEmpty()
            appendTradeHistory()
            return
        }
        signals.take(30).forEach { signal ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(14, 12, 14, 12)
                setBackgroundColor(Color.rgb(20, 31, 48))
            }
            card.addView(TextView(this).apply {
                text = signal.symbol + "     +" + String.format(Locale.US, "%.3f", signal.netEdgePct) + "%"
                textSize = 17f
                setTextColor(Color.rgb(85, 220, 160))
            })
            card.addView(TextView(this).apply {
                text = "Купить " + signal.buyExchange + "  →  продать " + signal.sellExchange
                textSize = 12f
                setTextColor(Color.WHITE)
                setPadding(0, 5, 0, 3)
            })
            card.addView(TextView(this).apply {
                text = "Расчётный net: +$" + String.format(Locale.US, "%.4f", signal.netPnlUsd) +
                    "  •  объём $" + String.format(Locale.US, "%.2f", signal.buyCost)
                textSize = 12f
                setTextColor(Color.rgb(160, 180, 205))
            })
            card.addView(TextView(this).apply {
                text = "VWAP " + String.format(Locale.US, "%.6f", signal.buyVwap) + " / " +
                    String.format(Locale.US, "%.6f", signal.sellVwap) + "  •  стаканы " + signal.bookAgeMs + " мс"
                textSize = 10f
                setTextColor(Color.rgb(120, 145, 175))
                setPadding(0, 4, 0, 0)
            })
            results.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 9 })
        }
        appendTradeHistory()
    }

    private fun appendTradeHistory() {
        val snapshot = portfolio.snapshot()
        results.addView(TextView(this).apply {
            text = "ПОСЛЕДНИЕ ДЕМО-СДЕЛКИ"
            textSize = 11f
            setTextColor(Color.rgb(130, 155, 185))
            setPadding(0, 16, 0, 8)
        })
        if (snapshot.recentTrades.isEmpty()) {
            results.addView(TextView(this).apply {
                text = "Пока нет исполненных парных демо-сделок."
                textSize = 12f
                setTextColor(Color.rgb(145, 165, 190))
                setPadding(0, 6, 0, 12)
            })
        } else {
            snapshot.recentTrades.forEach { trade ->
                val sign = if (trade.netPnlUsd >= 0.0) "+" else ""
                results.addView(TextView(this).apply {
                    text = trade.symbol + "  " + trade.buyExchange + " → " + trade.sellExchange +
                        "\n" + sign + "$" + String.format(Locale.US, "%.4f", trade.netPnlUsd) +
                        " net  •  " + String.format(Locale.US, "%.3f", trade.netEdgePct) + "%"
                    textSize = 12f
                    setTextColor(if (trade.netPnlUsd >= 0.0) Color.rgb(85, 220, 160) else Color.rgb(245, 120, 120))
                    setPadding(12, 9, 12, 9)
                    setBackgroundColor(Color.rgb(17, 26, 40))
                })
            }
        }
    }

    private fun updatePaperStats() {
        val s = portfolio.snapshot()
        val pnlSign = if (s.realizedPnlUsd >= 0.0) "+" else ""
        paperStats.text = "ДЕМО-ЭКВИТИ  $" + String.format(Locale.US, "%.2f", s.equityUsd) +
            "   •   REALIZED " + pnlSign + "$" + String.format(Locale.US, "%.2f", s.realizedPnlUsd) +
            "\nСделок сегодня: " + s.tradesToday + " / 20   •   USDT: Binance $" +
            String.format(Locale.US, "%.2f", s.quoteBinance) + " / Bybit $" +
            String.format(Locale.US, "%.2f", s.quoteBybit)
    }

    override fun onDestroy() {
        scanJob?.cancel(true)
        worker.shutdownNow()
        super.onDestroy()
    }
}
