package com.zamir.bybitaitrader

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.work.*
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.Locale

class MainActivity : Activity() {
    private val executor = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var root: LinearLayout
    private lateinit var content: LinearLayout
    private lateinit var header: LinearLayout
    private lateinit var backButton: TextView
    private lateinit var headerTitle: TextView
    private lateinit var status: TextView
    private lateinit var account: TextView
    private lateinit var position: TextView
    private lateinit var signals: TextView
    private lateinit var news: TextView
    private lateinit var tests: TextView
    private lateinit var journal: TextView
    private lateinit var listingRadar: TextView
    private lateinit var moverRadar: TextView
    private var currentTab = "Обзор"

    private val bg = Color.rgb(10, 14, 22)
    private val panel = Color.rgb(20, 27, 39)
    private val panel2 = Color.rgb(26, 35, 49)
    private val white = Color.rgb(242, 246, 250)
    private val muted = Color.rgb(145, 158, 176)
    private val green = Color.rgb(20, 190, 130)
    private val red = Color.rgb(245, 91, 100)
    private val blue = Color.rgb(73, 142, 255)

    private val loop = object : Runnable {
        override fun run() { refresh(false); handler.postDelayed(this, 60_000) }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        val req = PeriodicWorkRequestBuilder<MarketWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork("bybit-scanner", ExistingPeriodicWorkPolicy.KEEP, req)
        buildShell()
        refresh(true)
        handler.postDelayed(loop, 60_000)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun cardBg(color: Int = panel, radius: Float = 18f) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius.toInt()).toFloat()
    }
    private fun label(value: String, size: Float = 14f, color: Int = white, bold: Boolean = false): TextView =
        TextView(this).apply {
            text = value; textSize = size; setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(3), 0, dp(3))
        }

    private fun buildShell() {
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(bg) }
        header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(10))
            setBackgroundColor(bg)
        }
        val toolbar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; orientation = LinearLayout.HORIZONTAL }
        backButton = label("‹  МЕНЮ", 14f, green, true).apply {
            setPadding(dp(8), dp(10), dp(14), dp(10))
            background = cardBg(panel2, 12f)
            visibility = View.GONE
            setOnClickListener { showTab("Меню") }
        }
        toolbar.addView(backButton)
        headerTitle = label("BYBIT  AI TRADER", 20f, white, true)
        val titleLp = LinearLayout.LayoutParams(0, -2, 1f)
        titleLp.leftMargin = dp(8)
        toolbar.addView(headerTitle, titleLp)
        val demo = label("● DEMO", 11f, green, true).apply {
            setPadding(dp(10), dp(7), dp(10), dp(7)); background = cardBg(panel2, 20f)
        }
        toolbar.addView(demo)
        header.addView(toolbar)
        status = label("Подключение к рынку…", 12f, muted)
        header.addView(status)
        root.addView(header)

        val scroll = ScrollView(this).apply { isFillViewport = true; isVerticalScrollBarEnabled = false }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(24))
        }
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        showTab("Меню")
    }

    private fun section(title: String, subtitle: String? = null) {
        content.addView(label(title, 21f, white, true).apply { setPadding(0, dp(10), 0, dp(2)) })
        if (subtitle != null) content.addView(label(subtitle, 12f, muted))
    }

    private fun card(title: String, body: View, accent: Int? = null) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(15), dp(13), dp(15), dp(13))
            background = cardBg()
        }
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(label(title, 14f, accent ?: white, true))
        box.addView(head)
        val lp = LinearLayout.LayoutParams(-1, -2); lp.topMargin = dp(8)
        box.addView(body, lp)
        val outer = LinearLayout.LayoutParams(-1, -2); outer.bottomMargin = dp(10)
        content.addView(box, outer)
    }

    private fun valueCard(title: String, value: String, note: String, color: Int = white): View {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(12), dp(12), dp(12))
            background = cardBg(panel2, 14f)
            addView(label(title, 11f, muted))
            addView(label(value, 20f, color, true))
            addView(label(note, 10f, muted))
        }
    }

    private fun action(textValue: String, onClick: () -> Unit): Button =
        Button(this).apply {
            text = textValue; textSize = 12f; isAllCaps = false
            setTextColor(white); background = cardBg(panel2, 12f)
            setOnClickListener { onClick() }
        }

    private fun bodyText(text: String): TextView = label(text, 13f, Color.rgb(205, 215, 227))

    private fun showTab(tab: String) {
        currentTab = tab
        content.removeAllViews()
        val isMenu = tab == "Меню"
        backButton.visibility = if (isMenu) View.GONE else View.VISIBLE
        headerTitle.text = if (isMenu) "BYBIT  AI TRADER" else tab.uppercase(Locale.getDefault())
        when (tab) {
            "Меню" -> showMenu()
            "Обзор" -> showOverview()
            "Рынок" -> showMarket()
            "AI-трейдер" -> showAi()
            "Сканер" -> showScanner()
            "Новости" -> showNews()
            "История" -> showHistory()
            "Риск-контроль" -> showRisk()
            "Настройки" -> showSettings()
            else -> showMenu()
        }
    }

    private fun menuItem(icon: String, title: String, description: String, target: String, tint: Int = white) {
        val item = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(15), dp(14), dp(14), dp(14))
            background = cardBg(panel, 16f)
            isClickable = true
            isFocusable = true
            setOnClickListener { showTab(target) }
        }
        val glyph = label(icon, 23f, tint, true).apply { gravity = Gravity.CENTER; background = cardBg(panel2, 12f); setPadding(dp(10), dp(8), dp(10), dp(8)) }
        item.addView(glyph)
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(4), 0) }
        texts.addView(label(title, 15f, white, true))
        texts.addView(label(description, 11f, muted))
        item.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        item.addView(label("›", 26f, muted, true))
        val lp = LinearLayout.LayoutParams(-1, -2); lp.bottomMargin = dp(9)
        content.addView(item, lp)
    }

    private fun showMenu() {
        section("Главное меню", "Выберите раздел — он откроется на отдельном экране")
        val welcome = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = cardBg(panel2, 18f)
        }
        welcome.addView(label("ТОРГОВЫЙ ТЕРМИНАЛ", 11f, green, true))
        welcome.addView(label("Всё под контролем", 21f, white, true))
        welcome.addView(label("Рынок, аналитика и демо-сделки в одном приложении.", 12f, muted))
        val lp = LinearLayout.LayoutParams(-1, -2); lp.bottomMargin = dp(15)
        content.addView(welcome, lp)
        menuItem("⌂", "Обзор", "Баланс, состояние системы и сводка", "Обзор", green)
        menuItem("⌁", "Рынок", "Котировки и торговые сигналы Bybit", "Рынок", blue)
        menuItem("✦", "AI-трейдер", "Автоматические виртуальные сделки и стратегии", "AI-трейдер", green)
        menuItem("⌕", "Сканер рынка", "Новые листинги, пампы и резкие падения", "Сканер", red)
        menuItem("▤", "Новости", "Новостная лента и оценка влияния", "Новости", blue)
        menuItem("◷", "История сделок", "Журнал и результаты демо-торговли", "История")
        menuItem("盾", "Риск-контроль", "Лимиты, защита баланса и остановка", "Риск-контроль", green)
        menuItem("⚙", "Настройки и информация", "Источники данных и возможности приложения", "Настройки")
        card("СТАТУС ПОДКЛЮЧЕНИЯ", bodyText(status.text.toString()))
        content.addView(action("↻  Обновить данные рынка") { refresh(true) })
    }

    private fun showOverview() {
        section("Добро пожаловать", "Ваш торговый терминал • данные Bybit")
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(valueCard("ДЕМО-БАЛАНС", "$1,000.00", "Виртуальный счёт", green),
            LinearLayout.LayoutParams(0, -2, 1f))
        val pnl = valueCard("РЕЗУЛЬТАТ СЕГОДНЯ", "$0.00", "Закрытая прибыль", white)
        val lp = LinearLayout.LayoutParams(0, -2, 1f); lp.leftMargin = dp(8); row.addView(pnl, lp)
        val rowLp = LinearLayout.LayoutParams(-1, -2); rowLp.bottomMargin = dp(10); content.addView(row, rowLp)
        card("СОСТОЯНИЕ СИСТЕМЫ", bodyText(status.text.toString()))
        card("ДЕМО-СЧЁТ", account)
        card("ОТКРЫТАЯ ПОЗИЦИЯ", position)
        section("Быстрый доступ")
        val quick = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("Рынок", "AI-трейдер", "Сканер", "История").forEach { name ->
            val b = action(name) { showTab(name) }
            val p = LinearLayout.LayoutParams(0, dp(46), 1f); p.setMargins(dp(2), 0, dp(2), 0)
            quick.addView(b, p)
        }
        content.addView(quick)
        section("Последние сигналы")
        card("СИГНАЛЫ РЫНКА", signals, green)
        card("АКТИВНОСТЬ AI", bodyText("Автоматический анализ рынка включён. Сделки выполняются только на виртуальном демо-счёте."))
        card("РИСК-КОНТРОЛЬ", bodyText("Риск на сделку 0,25% • дневной стоп 1% • максимум 10 входов в день • пауза после серии убытков."))
    }

    private fun showMarket() {
        section("Рынок", "Мониторинг Bybit • USDT-контракты")
        content.addView(action("↻  Обновить рынок") { refresh(true) })
        card("СТАТУС СКАНИРОВАНИЯ", bodyText(status.text.toString()))
        card("ТОРГОВЫЕ СИГНАЛЫ", signals, green)
        card("ОТКРЫТАЯ ДЕМО-ПОЗИЦИЯ", position)
        card("ВАЖНО", bodyText("Сканер анализирует доступные ликвидные USDT-контракты. Сигналы основаны на технических правилах и не являются гарантией движения цены."))
    }

    private fun showAi() {
        section("AI-трейдер", "Автоматическая торговля на виртуальном счёте")
        val state = label("● ДЕМО-РЕЖИМ АКТИВЕН", 14f, green, true)
        card("СТАТУС АВТОТРЕЙДЕРА", state)
        card("БАЛАНС И РЕЗУЛЬТАТ", account)
        card("ТЕКУЩАЯ ПОЗИЦИЯ", position)
        card("СТРАТЕГИИ И ТЕСТИРОВАНИЕ", tests)
        card("ПРАВИЛА РАБОТЫ", bodyText("AI-модуль использует индикаторные правила и адаптивное сравнение стратегий. Это пока не обученная нейросеть. Все входы и выходы виртуальные; реальные ордера отключены."))
    }

    private fun showScanner() {
        section("Сканер рынка", "Новые монеты и необычная волатильность")
        card("НОВЫЕ ЛИСТИНГИ • 30 ДНЕЙ", listingRadar, blue)
        card("РЕЗКИЕ ДВИЖЕНИЯ / PUMP-DUMP", moverRadar, red)
        card("КАК ЭТО РАБОТАЕТ", bodyText("Радар отслеживает новые USDT-инструменты и сильные изменения цены/диапазона за 24 часа. Это список наблюдения и предупреждений, а не автоматический вход в сделку."))
    }

    private fun showNews() {
        section("Новости", "Ключевые новости и оценка рыночного фона")
        card("НОВОСТНОЙ ИНДЕКС", news, blue)
        card("ИНТЕРПРЕТАЦИЯ", bodyText("Новостной модуль использует RSS-источники и ключевые слова. Это вспомогательный индикатор, а не полноценная оценка новостей нейросетью."))
    }

    private fun showHistory() {
        section("История сделок", "Все записи виртуального торгового журнала")
        card("ДЕМО-СЧЁТ", account)
        card("ЖУРНАЛ СОБЫТИЙ", journal)
        card("ТЕСТИРОВАНИЕ СТРАТЕГИЙ", tests)
    }

    private fun showRisk() {
        section("Риск-контроль", "Защита виртуального капитала")
        card("ТЕКУЩИЙ СЧЁТ", account)
        card("ОГРАНИЧЕНИЯ", bodyText("• Риск на сделку: 0,25%\n• Максимальная экспозиция: 1x баланса\n• Дневной стоп: 1%\n• Не более 10 входов в день\n• Пауза 30 минут после убытка\n• Остановка после 3 убытков подряд"))
        card("АКТИВНАЯ ПОЗИЦИЯ", position)
        card("ВАЖНО", bodyText("Режим только демонстрационный. Реальные ордера на биржу не отправляются."))
    }

    private fun showSettings() {
        section("Настройки и информация", "Источники данных и ограничения")
        card("ИСТОЧНИКИ", bodyText("Бесплатные публичные данные Bybit и RSS. Частный API-ключ не требуется."))
        card("ВОЗМОЖНОСТИ", bodyText("Подключены технические сигналы, тестирование стратегий, новостной индекс и радар новых листингов/резких движений."))
        card("ЧТО ЕЩЁ НЕ ПОДКЛЮЧЕНО", bodyText("Графики TradingView, полноценный order flow, лидерборд трейдеров и настоящий LLM пока не подключены."))
        card("ФОНОВАЯ РАБОТА", bodyText("Android может задерживать фоновые обновления. При открытом приложении данные обновляются примерно раз в минуту."))
    }

    private fun refresh(show: Boolean) {
        if (show) status.text = "Сканирую ликвидные USDT-контракты…"
        executor.execute {
            try {
                val result = MarketEngine.scan(this)
                runOnUiThread {
                    status.text = result
                    render()
                }
            } catch (e: Exception) {
                runOnUiThread { status.text = "Ошибка обновления: ${e.message}"; render() }
            }
        }
    }

    private fun render() {
        val p = getSharedPreferences("paper", 0)
        val balance = p.getFloat("balance", 1000f)
        val daily = p.getFloat("daily", 0f)
        val trades = p.getInt("trades", 0)
        account.text = "Баланс: $ ${"%.2f".format(Locale.US, balance)}   •   Сегодня: $ ${"%.2f".format(Locale.US, daily)}   •   Входов: $trades"
        val raw = p.getString("pos", "") ?: ""
        position.text = if (raw.isBlank()) "Открытых позиций нет" else try {
            val j = org.json.JSONObject(raw)
            "${j.optString("side")}  ${j.optString("sym")}\nВход: ${j.optDouble("entry")}   •   SL: ${j.optDouble("sl")}   •   TP: ${j.optDouble("tp")}"
        } catch (_: Exception) { "Демо-позиция открыта" }
        signals.text = p.getString("signals", "Пока нет сигналов") ?: ""
        news.text = "Новостной индекс: ${p.getInt("newsScore", 0)}\n" + (p.getString("news", "Новостей пока нет") ?: "")
        tests.text = p.getString("backtest", "Исторический тест ещё не готов") ?: ""
        val history = org.json.JSONArray(p.getString("history", "[]"))
        val lines = mutableListOf<String>()
        for (i in history.length() - 1 downTo 0) {
            val x = history.optJSONObject(i) ?: continue
            lines.add("${x.optString("event")}  ${x.optString("symbol")}  ${x.optString("side")}\nЦена: ${"%.5f".format(Locale.US, x.optDouble("entry"))} • ${x.optString("reason")} • PnL: ${"%.2f".format(Locale.US, x.optDouble("pnl"))}")
            if (lines.size >= 10) break
        }
        journal.text = if (lines.isEmpty()) "История пока пуста — ожидаем первые демо-сделки." else lines.joinToString("\n\n")
        listingRadar.text = p.getString("newListings", "Загрузка списка…") ?: ""
        moverRadar.text = p.getString("abnormalMoves", "Загрузка радара…") ?: ""
        if (content.childCount > 0) showTab(currentTab)
    }

    @Suppress("DEPRECATION")\n    override fun onBackPressed() { if (currentTab != "Меню") showTab("Меню") else super.onBackPressed() }\n\n    override fun onResume() { super.onResume(); if (::content.isInitialized) render() }
    override fun onDestroy() {
        handler.removeCallbacks(loop)
        executor.shutdownNow()
        super.onDestroy()
    }
}
