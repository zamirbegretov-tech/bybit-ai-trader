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
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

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
    private lateinit var decisions: TextView
    private var currentTab = "Обзор"
    private val scanInProgress = AtomicBoolean(false)

    private val bg = Color.rgb(10, 14, 22)
    private val panel = Color.rgb(20, 27, 39)
    private val panel2 = Color.rgb(26, 35, 49)
    private val white = Color.rgb(242, 246, 250)
    private val muted = Color.rgb(145, 158, 176)
    private val green = Color.rgb(20, 190, 130)
    private val red = Color.rgb(245, 91, 100)
    private val blue = Color.rgb(73, 142, 255)

    private val loop = object : Runnable {
        override fun run() {
            if (!isFinishing && !isDestroyed) {
                refresh(false)
                handler.postDelayed(this, 60_000)
            }
        }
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
        // Initialize every view read by render() before onResume or background refresh can run.
        account = label("Демо-счёт загружается…", 13f, white)
        position = label("Проверяем виртуальные позиции…", 13f, white)
        signals = label("Сканируем рынок…", 13f, white)
        news = label("Новости загружаются…", 13f, white)
        tests = label("Тестирование стратегий загружается…", 13f, white)
        journal = label("История сделок загружается…", 13f, white)
        listingRadar = label("Радар листингов загружается…", 13f, white)
        moverRadar = label("Радар движений загружается…", 13f, white)
        decisions = label("Решения AI загружаются…", 13f, white)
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
            "Журнал решений AI" -> showDecisions()
            "Риск-контроль" -> showRisk()
            "Настройки" -> showSettings()
            "Профиль" -> showProfile()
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
        menuItem("◎", "Журнал решений AI", "Почему выбран LONG, SHORT или ожидание • графики и аргументы", "Журнал решений AI", blue)
        menuItem("盾", "Риск-контроль", "Лимиты, защита баланса и остановка", "Риск-контроль", green)
        menuItem("♙", "Профиль и API Bybit", "Имя профиля и безопасное хранение ключей", "Профиль", blue)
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
        section("Новости рынка", "Отдельные карточки • заголовки и описания на русском языке")
        content.addView(action("↻  Обновить новости") {
            getSharedPreferences("paper", 0).edit().putLong("newsUpdated", 0L).apply()
            refresh(true)
        })
        card("НОВОСТНОЙ ИНДЕКС", news, blue)
        val items = try { org.json.JSONArray(getSharedPreferences("paper", 0).getString("newsCards", "[]") ?: "[]") }
        catch (_: Exception) { org.json.JSONArray() }
        if (items.length() == 0) card("ЛЕНТА НОВОСТЕЙ", bodyText("Пока новости не загружены. Нажмите «Обновить новости»."))
        else for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            val source = item.optString("source", "Источник")
            val date = item.optString("date", "")
            val title = item.optString("title", "Заголовок недоступен")
            val summary = item.optString("summary", "Описание недоступно")
            val url = item.optString("url", "")
            val body = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(label("🇷🇺 ПЕРЕВОД НА РУССКИЙ", 10f, green, true))
                addView(label(title, 16f, white, true))
                addView(label(summary, 13f, Color.rgb(205, 215, 227)))
                addView(label("Источник: " + source, 11f, muted))
                if (date.isNotBlank()) addView(label(date, 10f, muted))
            }
            card(source + " • НОВОСТЬ " + (i + 1), body, blue)
            if (url.startsWith("https://")) content.addView(action("Читать оригинал ↗") {
                try { startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))) }
                catch (_: Exception) { Toast.makeText(this, "Не удалось открыть источник", Toast.LENGTH_SHORT).show() }
            })
        }
        card("КАК РАБОТАЕТ АНАЛИЗ", bodyText("Новости поступают из RSS-лент CoinDesk и Cointelegraph. Приложение пытается перевести заголовок и описание на русский и оценивает ключевые слова. Это вспомогательный фильтр, не полноценное мнение нейросети."))
    }

    private fun showHistory() {
        section("История сделок", "Все записи виртуального торгового журнала")
        card("ДЕМО-СЧЁТ", account)
        card("ЖУРНАЛ СОБЫТИЙ", journal)
        card("ТЕСТИРОВАНИЕ СТРАТЕГИЙ", tests)
    }

    private fun showDecisions() {
        section("Журнал решений AI", "Разбор сигналов: почему LONG, SHORT или WAIT")
        card("КАК ЧИТАТЬ РЕШЕНИЯ", bodyText("Для каждого сохранённого сигнала показываются направление, оценка, RSI, ATR, положение EMA 9/21, новостной фильтр и график последних свечных закрытий. Это объяснение правил алгоритма, а не мнение нейросети."))
        card("ПОСЛЕДНИЕ РЕШЕНИЯ И ГРАФИКИ", decisions, blue)
        content.addView(action("↻  Обновить анализ и журнал") { refresh(true) })
    }

    private fun showRisk() {
        section("Риск-контроль", "Защита виртуального капитала")
        card("ТЕКУЩИЙ СЧЁТ", account)
        card("ОГРАНИЧЕНИЯ", bodyText("• Риск на сделку: 0,25%\n• Максимальная экспозиция: 1x баланса\n• Дневной стоп: 1%\n• Не более 10 входов в день\n• Пауза 30 минут после убытка\n• Остановка после 3 убытков подряд"))
        card("АКТИВНАЯ ПОЗИЦИЯ", position)
        card("ВАЖНО", bodyText("Режим только демонстрационный. Реальные ордера на биржу не отправляются."))
    }

    private fun credentialStore() = EncryptedSharedPreferences.create(
        this,
        "bybit_secure_profile",
        MasterKey.Builder(this).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    private fun showProfile() {
        section("Профиль", "Данные подключения к вашему аккаунту Bybit")
        val saved = try { credentialStore() } catch (e: Exception) {
            card("ЗАЩИЩЁННОЕ ХРАНИЛИЩЕ", bodyText("Не удалось открыть защищённое хранилище: ${e.message}"))
            return
        }
        val name = EditText(this).apply {
            hint = "Название профиля, например Мой Bybit"
            setTextColor(white); setHintTextColor(muted); textSize = 14f
            setSingleLine(true); setPadding(dp(12), dp(12), dp(12), dp(12))
            background = cardBg(panel2, 12f)
            setText(saved.getString("profile_name", "") ?: "")
        }
        val apiKey = EditText(this).apply {
            hint = "Bybit API Key"
            setTextColor(white); setHintTextColor(muted); textSize = 14f
            setSingleLine(true); inputType = android.text.InputType.TYPE_CLASS_TEXT
            setPadding(dp(12), dp(12), dp(12), dp(12)); background = cardBg(panel2, 12f)
        }
        val apiSecret = EditText(this).apply {
            hint = "Bybit API Secret"
            setTextColor(white); setHintTextColor(muted); textSize = 14f
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setPadding(dp(12), dp(12), dp(12), dp(12)); background = cardBg(panel2, 12f)
        }
        val gap = LinearLayout.LayoutParams(-1, dp(52)).apply { bottomMargin = dp(9) }
        card("НАЗВАНИЕ ПРОФИЛЯ", name)
        card("API KEY", apiKey)
        card("API SECRET", apiSecret)
        val savedKey = saved.getString("api_key", null)
        card("СОСТОЯНИЕ", bodyText(if (savedKey.isNullOrBlank()) "Ключи пока не сохранены" else
            "Профиль: ${saved.getString("profile_name", "Bybit") ?: "Bybit"}\nAPI Key: сохранён (••••${savedKey.takeLast(4)})\nСекрет: хранится в зашифрованном виде"))
        card("БЕЗОПАСНОСТЬ", bodyText("Публичные котировки Bybit уже подключены автоматически — API-ключ для них не нужен. Приватное подключение аккаунта в этой версии ещё не реализовано. Пока НЕ вводите API Key и Secret в эти поля. Когда приватное подключение будет готово, используем отдельный ключ только для чтения, без Trade и Withdraw."))
        content.addView(action("СОХРАНИТЬ ПРОФИЛЬ И КЛЮЧИ") {
            val key = apiKey.text.toString().trim()
            val secret = apiSecret.text.toString()
            if (key.isBlank() || secret.isBlank()) {
                Toast.makeText(this, "Введи API Key и API Secret", Toast.LENGTH_LONG).show()
            } else {
                try {
                    saved.edit()
                        .putString("profile_name", name.text.toString().trim().ifBlank { "Мой Bybit" })
                        .putString("api_key", key)
                        .putString("api_secret", secret)
                        .apply()
                    apiKey.text.clear(); apiSecret.text.clear()
                    Toast.makeText(this, "Профиль сохранён в зашифрованном виде", Toast.LENGTH_LONG).show()
                    showTab("Профиль")
                } catch (e: Exception) {
                    Toast.makeText(this, "Ошибка сохранения: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        })
        content.addView(action("УДАЛИТЬ СОХРАНЁННЫЕ КЛЮЧИ") {
            saved.edit().remove("api_key").remove("api_secret").apply()
            Toast.makeText(this, "Ключи удалены с устройства", Toast.LENGTH_LONG).show()
            showTab("Профиль")
        })
        card("ВАЖНО", bodyText("Сейчас приложение уже получает публичные данные Bybit без ключей. Поля API в профиле пока не подключены к приватным запросам — не сохраняйте здесь ключи. Реальные ордера отключены."))
    }

    private fun showSettings() {
        section("Настройки и информация", "Источники данных и ограничения")
        card("ИСТОЧНИКИ", bodyText("Бесплатные публичные данные Bybit и RSS. Частный API-ключ не требуется."))
        card("ВОЗМОЖНОСТИ", bodyText("Подключены технические сигналы, тестирование стратегий, новостной индекс и радар новых листингов/резких движений."))
        card("ЧТО ЕЩЁ НЕ ПОДКЛЮЧЕНО", bodyText("Графики TradingView, полноценный order flow, лидерборд трейдеров и настоящий LLM пока не подключены."))
        card("ФОНОВАЯ РАБОТА", bodyText("Android может задерживать фоновые обновления. При открытом приложении данные обновляются примерно раз в минуту."))
    }

    private fun refresh(show: Boolean) {
        if (!scanInProgress.compareAndSet(false, true)) {
            if (show && !isFinishing && !isDestroyed) status.text = "Обновление уже выполняется…"
            return
        }
        if (show && !isFinishing && !isDestroyed) status.text = "Сканирую ликвидные USDT-контракты…"
        try {
            executor.execute {
                try {
                    val result = MarketEngine.scan(this)
                    if (!isFinishing && !isDestroyed) runOnUiThread {
                        if (!isFinishing && !isDestroyed) { status.text = result; render() }
                    }
                } catch (_: Exception) {
                    if (!isFinishing && !isDestroyed) runOnUiThread {
                        if (!isFinishing && !isDestroyed) { status.text = "Ошибка обновления рынка"; render() }
                    }
                } finally { scanInProgress.set(false) }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) { scanInProgress.set(false) }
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
        val decisionArray = org.json.JSONArray(p.getString("decisionLog", "[]"))
        val decisionLines = mutableListOf<String>()
        for (i in decisionArray.length() - 1 downTo 0) {
            val d = decisionArray.optJSONObject(i) ?: continue
            val closes = d.optJSONArray("closes") ?: org.json.JSONArray()
            val values = (0 until closes.length()).map { closes.optDouble(it) }.filter { it > 0 }
            val levels = "▁▂▃▄▅▆▇█"
            val low = values.minOrNull() ?: 0.0
            val high = values.maxOrNull() ?: low
            val chart = if (values.isEmpty()) "График недоступен" else values.joinToString("") {
                levels[if (high == low) 3 else (((it - low) / (high - low) * 7).toInt().coerceIn(0, 7))]
                    .toString()
            }
            val side = d.optString("side", "WAIT")
            val date = java.text.SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()).format(java.util.Date(d.optLong("time")))
            decisionLines.add("$date  •  ${d.optString("symbol")}  •  $side  •  оценка ${d.optInt("score")}/99")
            decisionLines.add("Цена: ${d.optDouble("price")}  |  RSI: ${"%.1f".format(Locale.US, d.optDouble("rsi"))}  |  ATR: ${"%.5f".format(Locale.US, d.optDouble("atr"))}")
            decisionLines.add("EMA 9: ${"%.5f".format(Locale.US, d.optDouble("ema9"))}  |  EMA 21: ${"%.5f".format(Locale.US, d.optDouble("ema21"))}")
            decisionLines.add(chart)
            decisionLines.add(d.optString("reason"))
            decisionLines.add("Новостной индекс: ${d.optInt("newsScore")}  •  ─────────────────")
            if (decisionLines.size >= 48) break
        }
        decisions.text = if (decisionLines.isEmpty()) "Пока нет сохранённых решений. После сканирования здесь появятся сигналы с объяснениями и графиками." else decisionLines.joinToString("\\n")
        if (content.childCount > 0) showTab(currentTab)
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() { if (currentTab != "Меню") showTab("Меню") else super.onBackPressed() }

    override fun onStart() {
        super.onStart()
        handler.removeCallbacks(loop)
        handler.postDelayed(loop, 60_000)
    }

    override fun onStop() {
        handler.removeCallbacks(loop)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        if (::content.isInitialized) render()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        executor.shutdownNow()
        super.onDestroy()
    }
}
