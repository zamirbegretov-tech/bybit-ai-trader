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
    private lateinit var results: LinearLayout
    private lateinit var toggle: Button
    private var running = false
    private var scanJob: ScheduledFuture<*>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(10, 15, 25)
        window.navigationBarColor = Color.rgb(10, 15, 25)
        setContentView(buildUi())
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
            setPadding(0, 5, 0, 16)
        })
        root.addView(TextView(this).apply {
            text = "PAPER MODE  •  РЕАЛЬНЫЕ ОРДЕРА ОТКЛЮЧЕНЫ"
            textSize = 12f
            setTextColor(Color.rgb(85, 220, 160))
            setPadding(14, 14, 14, 14)
            setBackgroundColor(Color.rgb(20, 42, 43))
        })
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
                main.post {
                    val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
                    status.text = "Обновлено: " + time + "  •  Найдено связок: " + found.size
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
            text = "Запусти радар. Он проверяет общие ликвидные USDT-пары двух бирж и показывает только те направления, где расчёт остаётся положительным после комиссии и прохода по глубине стакана. Отсутствующие или устаревшие данные отбрасываются."
            textSize = 13f
            setTextColor(Color.rgb(150, 165, 185))
            setPadding(12, 20, 12, 20)
        })
    }

    private fun renderSignals(signals: List<ArbitrageSignal>) {
        results.removeAllViews()
        if (signals.isEmpty()) {
            showEmpty()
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
    }

    override fun onDestroy() {
        scanJob?.cancel(true)
        worker.shutdownNow()
        super.onDestroy()
    }
}
