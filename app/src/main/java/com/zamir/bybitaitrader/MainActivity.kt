package com.zamir.bybitaitrader

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.graphics.Color
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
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
    private lateinit var bottomNav: LinearLayout
    private lateinit var mainScroll: ScrollView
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
    private val gudinaInProgress = AtomicBoolean(false)

    // NEON QUANTUM visual system: deep-space surfaces with restrained electric accents.
    private val bg = Color.rgb(5, 8, 20)
    private val panel = Color.rgb(13, 19, 38)
    private val panel2 = Color.rgb(20, 29, 55)
    private val white = Color.rgb(240, 247, 255)
    private val muted = Color.rgb(139, 158, 190)
    private val green = Color.rgb(0, 245, 174)
    private val red = Color.rgb(255, 75, 112)
    private val blue = Color.rgb(0, 207, 255)
    private val bybitGold = Color.rgb(255, 190, 65)
    private val violet = Color.rgb(174, 112, 255)
    private val cyan = Color.rgb(91, 240, 255)
    private val border = Color.rgb(42, 66, 104)

    // The foreground service owns the 5-minute market scan. The Activity only refreshes its UI,
    // avoiding a duplicate API-heavy scan while the app is visible.
    private val loop = object : Runnable {
        override fun run() {
            if (!isFinishing && !isDestroyed) {
                val updatedAt = getSharedPreferences("paper", MODE_PRIVATE).getLong("updated", 0L)
                if (updatedAt > 0L) {
                    val time = java.text.SimpleDateFormat("HH:mm", Locale.getDefault()).format(java.util.Date(updatedAt))
                    status.text = "ТОП-200 альткоинов • последнее сканирование $time"
                }
                render()
                val liveTab = currentTab == "Ордер флоу" || currentTab == "AI Sentinel" ||
                    currentTab == "AI-трейдер" || currentTab == "Риск-контроль" || currentTab == "История" ||
                    currentTab == "Диагностика сети" || currentTab == "Торговля по тренду"
                val delay = if (liveTab) 2_000L else 60_000L
                handler.postDelayed(this, delay)
            }
        }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        installCrashLogger()
        getSharedPreferences("paper", MODE_PRIVATE).edit()
            .also { prefs -> if (!getSharedPreferences("paper", MODE_PRIVATE).getBoolean("earlyDemoConfigured", false)) prefs.putFloat("balance", 3000f).putBoolean("demoTradingEnabled", true).putBoolean("earlyDemoConfigured", true) }
            .apply()
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7108)
        }
        try {
            val serviceIntent = android.content.Intent(this, MarketForegroundService::class.java)
            if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(serviceIntent) else startService(serviceIntent)
        } catch (e: Exception) {
            Log.e("BybitAITrader", "Не удалось запустить фоновый сервис", e)
        }
        window.statusBarColor = bg
        window.navigationBarColor = bg
        val req = PeriodicWorkRequestBuilder<MarketWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork("bybit-scanner", ExistingPeriodicWorkPolicy.KEEP, req)
        buildShell()
        refresh(true)
    }

    private fun installCrashLogger() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                getSharedPreferences("paper", MODE_PRIVATE).edit()
                    .putString("lastCrash", Log.getStackTraceString(error).take(12000))
                    .commit()
            } catch (_: Throwable) { }
            if (previous != null) previous.uncaughtException(thread, error)
            else android.os.Process.killProcess(android.os.Process.myPid())
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun cardBg(color: Int = panel, radius: Float = 18f, stroke: Int = border) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius.toInt()).toFloat(); setStroke(dp(1), stroke)
    }
    private fun heroBg() = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        intArrayOf(Color.rgb(17, 26, 61), Color.rgb(31, 24, 76), Color.rgb(8, 48, 69))
    ).apply {
        cornerRadius = dp(24).toFloat()
        setStroke(dp(1), Color.rgb(69, 133, 190))
    }
    private fun label(value: String, size: Float = 14f, color: Int = white, bold: Boolean = false): TextView =
        TextView(this).apply {
            text = value; textSize = size; setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(3), 0, dp(3))
        }

    private fun buildShell() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.rgb(8, 12, 31), bg, Color.rgb(5, 9, 22)))
        }
        header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.rgb(12, 24, 54), Color.rgb(22, 18, 54), bg)).apply {
                cornerRadius = dp(20).toFloat()
                setStroke(dp(1), Color.rgb(47, 86, 137))
            }
        }
        val toolbar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; orientation = LinearLayout.HORIZONTAL }
        backButton = label("‹  МЕНЮ", 14f, bybitGold, true).apply {
            setPadding(dp(8), dp(10), dp(14), dp(10))
            background = cardBg(panel2, 12f)
            visibility = View.GONE
            setOnClickListener { showTab("Обзор") }
        }
        toolbar.addView(backButton)
        headerTitle = label("✦  LONGS UDNO", 19f, cyan, true)
        val titleLp = LinearLayout.LayoutParams(0, -2, 1f)
        titleLp.leftMargin = dp(8)
        toolbar.addView(headerTitle, titleLp)
        val mode = label("● DEMO LIVE", 10f, green, true).apply {
            setPadding(dp(10), dp(7), dp(10), dp(7)); background = cardBg(panel2, 20f, green)
        }
        toolbar.addView(mode)
        header.addView(toolbar)
        status = label("Подключение к рынку…", 12f, muted)
        // Initialize every view read by render() before onResume or background refresh can run.
        account = label("Демо-баланс: $3 000 • позиция: $300 • максимум 3 позиции", 13f, white)
        position = label("Автоматических и демо-позиций нет", 13f, white)
        signals = label("Сканируем рынок…", 13f, white)
        news = label("Новости загружаются…", 13f, white)
        tests = label("Тестирование стратегий загружается…", 13f, white)
        journal = label("История сделок загружается…", 13f, white)
        listingRadar = label("Радар листингов загружается…", 13f, white)
        moverRadar = label("Радар движений загружается…", 13f, white)
        decisions = label("Решения AI загружаются…", 13f, white)
        header.addView(status)
        root.addView(header)

        mainScroll = ScrollView(this).apply { isFillViewport = true; isVerticalScrollBarEnabled = false }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(24))
        }
        mainScroll.addView(content)
        root.addView(mainScroll, LinearLayout.LayoutParams(-1, 0, 1f))
        bottomNav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(6), dp(7), dp(6), dp(7))
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(Color.rgb(10, 17, 38), Color.rgb(22, 17, 49), Color.rgb(9, 22, 39))).apply { setStroke(dp(1), border); cornerRadius = dp(18).toFloat() }
            elevation = dp(12).toFloat()
        }
        root.addView(bottomNav, LinearLayout.LayoutParams(-1, dp(64)))
        setContentView(root)
        showTab("Обзор")
    }

    private fun section(title: String, subtitle: String? = null) {
        content.addView(label(title, 21f, white, true).apply { setPadding(0, dp(10), 0, dp(2)) })
        if (subtitle != null) content.addView(label(subtitle, 12f, muted))
    }

    private fun card(title: String, body: View, accent: Int? = null) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(15), dp(13), dp(15), dp(13))
            background = cardBg(panel, 18f, accent ?: border)
        }
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(label(title, 14f, accent ?: white, true))
        box.addView(head)
        val lp = LinearLayout.LayoutParams(-1, -2); lp.topMargin = dp(8)
        // Reusable dashboard TextViews may still belong to a card from the previous tab.
        // Detach them before attaching to the newly rendered card to avoid
        // IllegalStateException: "The specified child already has a parent".
        (body.parent as? android.view.ViewGroup)?.removeView(body)
        box.addView(body, lp)
        val outer = LinearLayout.LayoutParams(-1, -2); outer.bottomMargin = dp(10)
        content.addView(box, outer)
    }

    private fun clickableCard(title: String, subtitle: String, accent: Int, onClick: () -> Unit) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(15), dp(14), dp(15), dp(14))
            background = cardBg(panel2, 16f, accent)
            isClickable = true
            isFocusable = true
            setOnClickListener { safeUi("Нажатие") { onClick() } }
        }
        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(label(title, 15f, accent, true), LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(label("›", 25f, muted, true))
        box.addView(top)
        box.addView(label(subtitle, 12f, Color.rgb(205, 215, 227)))
        content.addView(box, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(9) })
    }

    private fun priceChart(values: List<Double>, entry: Double = 0.0, stop: Double = 0.0, target: Double = 0.0): View {
        return object : View(this) {
            private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = blue; strokeWidth = dp(2).toFloat(); style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND }
            private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(43, 51, 59); strokeWidth = dp(1).toFloat() }
            private val guide = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = muted; strokeWidth = dp(1).toFloat(); style = Paint.Style.STROKE; pathEffect = android.graphics.DashPathEffect(floatArrayOf(7f, 6f), 0f) }
            private val entryPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = green; strokeWidth = dp(1).toFloat(); pathEffect = android.graphics.DashPathEffect(floatArrayOf(8f, 6f), 0f) }
            private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = blue; style = Paint.Style.FILL }
            private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = muted; textSize = dp(9).toFloat(); typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
            override fun onDraw(canvas: Canvas) {
                super.onDraw(canvas)
                if (values.size < 2) {
                    canvas.drawText("Недостаточно свечей для графика", dp(8).toFloat(), height / 2f, textPaint)
                    return
                }
                val left = dp(8).toFloat(); val right = width - dp(8).toFloat()
                val top = dp(13).toFloat(); val bottom = height - dp(17).toFloat()
                val levels = listOf(entry, stop, target).filter { it.isFinite() && it > 0.0 }
                val rawLo = minOf(values.minOrNull() ?: 0.0, levels.minOrNull() ?: Double.MAX_VALUE)
                val rawHi = maxOf(values.maxOrNull() ?: 1.0, levels.maxOrNull() ?: 0.0)
                val padding = ((rawHi - rawLo) * 0.08).coerceAtLeast(kotlin.math.abs(rawHi) * 0.0005).coerceAtLeast(0.00000001)
                val lo = rawLo - padding; val hi = rawHi + padding
                val span = (hi - lo).takeIf { it > 0.0 } ?: 1.0
                fun y(v: Double) = bottom - (((v - lo) / span).toFloat() * (bottom - top))
                for (i in 0..4) {
                    val gy = top + (bottom - top) * i / 4f
                    canvas.drawLine(left, gy, right, gy, grid)
                }
                if (entry > 0) canvas.drawLine(left, y(entry), right, y(entry), entryPaint)
                if (stop > 0) canvas.drawLine(left, y(stop), right, y(stop), guide)
                if (target > 0) canvas.drawLine(left, y(target), right, y(target), guide)
                val path = Path()
                values.forEachIndexed { index, value ->
                    val x = left + (right - left) * index / (values.size - 1).toFloat()
                    if (index == 0) path.moveTo(x, y(value)) else path.lineTo(x, y(value))
                }
                val fill = Path(path).apply { lineTo(right, bottom); lineTo(left, bottom); close() }
                val areaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.FILL
                    shader = android.graphics.LinearGradient(0f, top, 0f, bottom, Color.argb(65, 73, 142, 255), Color.argb(0, 73, 142, 255), android.graphics.Shader.TileMode.CLAMP)
                }
                canvas.drawPath(fill, areaPaint)
                canvas.drawPath(path, line)
                val lastX = right; val lastY = y(values.last())
                canvas.drawCircle(lastX, lastY, dp(4).toFloat(), dot)
                canvas.drawText("ПОСЛЕДНЯЯ", left, dp(9).toFloat(), textPaint)
                canvas.drawText(String.format(Locale.US, "%.7g", values.last()), left, height - dp(2).toFloat(), textPaint)
            }
        }.apply { layoutParams = LinearLayout.LayoutParams(-1, dp(190)) }
    }

    private fun jsonValues(array: org.json.JSONArray?): List<Double> =
        if (array == null) emptyList() else (0 until array.length()).map { array.optDouble(it) }.filter { it > 0.0 }

    private fun showTradeDetail(trade: org.json.JSONObject) {
        content.removeAllViews()
        val symbol = trade.optString("symbol", "Инструмент")
        val side = trade.optString("side", "—")
        val event = trade.optString("event", "TRADE")
        val closed = event == "CLOSE"
        val entry = trade.optDouble("entry")
        val exit = trade.optDouble("exit")
        val qty = trade.optDouble("qty")
        val amount = entry * qty
        val pnl = trade.optDouble("pnl")
        val pct = if (amount > 0) pnl / amount * 100.0 else 0.0
        val status = when {
            !closed -> "В РАБОТЕ"
            pnl > 0.0000001 -> "УСПЕШНАЯ СДЕЛКА"
            pnl < -0.0000001 -> "УБЫТОЧНАЯ СДЕЛКА"
            else -> "ЗАКРЫТА В НОЛЬ"
        }
        val tint = when {
            !closed -> blue
            pnl > 0.0000001 -> green
            pnl < -0.0000001 -> red
            else -> muted
        }
        val date = java.text.SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.getDefault()).format(java.util.Date(trade.optLong("time")))
        section("Подробности сделки", symbol + " • " + side)
        card("СТАТУС: $status", bodyText(
            "Дата записи: $date\nНаправление: $side\nИнструмент: $symbol"
        ), tint)
        card("СУММА И ОБЪЁМ", bodyText(
            "Количество: " + "%.8f".format(Locale.US, qty) +
            "\nЦена входа: " + "%.8f".format(Locale.US, entry) +
            "\nНоминальная сумма позиции: " + "%.2f".format(Locale.US, amount) + " USDT" +
            "\nРасчёт: цена входа × количество. Это виртуальный объём позиции, не сумма реального списания или маржа."
        ))
        card("ФИНАНСОВЫЙ РЕЗУЛЬТАТ", bodyText(
            if (closed) {
                "Цена выхода: " + "%.8f".format(Locale.US, exit) +
                "\n" + (if (pnl >= 0) "Прибыль: +" else "Убыток: ") + "%.4f".format(Locale.US, pnl) + " USDT" +
                "\nИзменение от номинальной суммы: " + (if (pct >= 0) "+" else "") + "%.2f".format(Locale.US, pct) + "%" +
                "\nРезультат учитывает расчётную комиссию открытия и закрытия."
            } else {
                "Позиция ещё открыта. Итоговая прибыль или убыток будут рассчитаны при виртуальном закрытии по стопу или тейк-профиту."
            }
        ), tint)
        val closes = jsonValues(trade.optJSONArray("closes"))
        if (closes.size > 1) card("ГРАФИК ЦЕНЫ • 15 МИН", priceChart(closes, entry, trade.optDouble("sl"), trade.optDouble("tp")))
        card("ТОЧКИ ВХОДА И ВЫХОДА", bodyText(
            "Вход: " + "%.8f".format(Locale.US, entry) +
            (if (closed) "\nВыход: " + "%.8f".format(Locale.US, exit) else "\nВыход: ещё не выполнен") +
            "\nСтоп-лосс: " + "%.8f".format(Locale.US, trade.optDouble("sl")) +
            "\nТейк-профит: " + "%.8f".format(Locale.US, trade.optDouble("tp"))
        ))
        card("ПОЧЕМУ АЛГОРИТМ ВОШЁЛ", bodyText(trade.optString("reason", "Для старой записи подробная причина не сохранялась.")))
        card("ТЕХНИЧЕСКИЕ ПОКАЗАТЕЛИ", bodyText(
            "Оценка: " + trade.optInt("score") + "/99\nRSI 14: " + "%.1f".format(Locale.US, trade.optDouble("rsi")) +
            "\nEMA 9: " + "%.6f".format(Locale.US, trade.optDouble("ema9")) +
            "\nEMA 21: " + "%.6f".format(Locale.US, trade.optDouble("ema21")) +
            "\nATR 14: " + "%.6f".format(Locale.US, trade.optDouble("atr")) +
            "\nНовостной индекс: " + trade.optInt("newsScore")
        ))
        card("НОВОСТНОЙ ФОН", bodyText("Новостной индекс на момент решения: " + trade.optInt("newsScore") +
            ". Отдельная привязка публикаций к монете пока не выполняется; общая RSS-лента доступна в разделе «Новости»."))
        content.addView(action("‹  Назад к истории") { showTab("История") })
    }

    private fun showDecisionDetail(d: org.json.JSONObject) {
        content.removeAllViews()
        val symbol = d.optString("symbol", "Инструмент")
        val side = d.optString("side", "WAIT")
        section("Подробный анализ", symbol + " • " + side + " • " + d.optInt("score") + "/99")
        card("ГРАФИК ПОСЛЕДНИХ СВЕЧЕЙ • 15 МИН", priceChart(jsonValues(d.optJSONArray("closes"))))
        card("РЕШЕНИЕ АЛГОРИТМА", bodyText(d.optString("reason", "Причина не сохранена.")), if (side == "LONG") green else if (side == "SHORT") red else blue)
        card("ИНДИКАТОРЫ", bodyText(
            "Цена: " + d.optDouble("price") + "\nRSI 14: " + "%.1f".format(Locale.US, d.optDouble("rsi")) +
            "\nEMA 9: " + "%.6f".format(Locale.US, d.optDouble("ema9")) +
            "\nEMA 21: " + "%.6f".format(Locale.US, d.optDouble("ema21")) +
            "\nATR 14: " + "%.6f".format(Locale.US, d.optDouble("atr")) + "\nОценка: " + d.optInt("score") + "/99"
        ))
        card("НОВОСТИ И РЫНОЧНЫЙ ФОН", bodyText("Новостной индекс на момент снимка: " + d.optInt("newsScore") +
            ". Индекс формируется по ключевым словам в общей RSS-ленте и не является анализом конкретной монеты."))
        card("ЧТО МОЖЕТ ИЗМЕНИТЬ РЕШЕНИЕ", bodyText("Для LONG требуется EMA 9 выше EMA 21 и RSI 48–68. Для SHORT — EMA 9 ниже EMA 21 и RSI 32–52. Если условия исчезают, алгоритм должен перейти в ожидание."))
        content.addView(action("‹  Назад к журналу") { showTab("Журнал решений AI") })
    }

    private fun showInstrumentDetail(symbol: String, heading: String, raw: String) {
        content.removeAllViews()
        section(heading, symbol)
        card("ОБНАРУЖЕННОЕ ДВИЖЕНИЕ", bodyText(raw))
        val log = org.json.JSONArray(getSharedPreferences("paper", 0).getString("marketSnapshots", "[]"))
        var latest: org.json.JSONObject? = null
        for (i in log.length() - 1 downTo 0) {
            val item = log.optJSONObject(i) ?: continue
            if (item.optString("symbol") == symbol) { latest = item; break }
        }
        if (latest != null) {
            val d = latest!!
            card("ГРАФИК И ТЕХНИЧЕСКИЙ СНИМОК", priceChart(jsonValues(d.optJSONArray("closes"))))
            card("АНАЛИЗ АЛГОРИТМА", bodyText(d.optString("reason") + "\nRSI: " + d.optDouble("rsi") +
                " • EMA9: " + d.optDouble("ema9") + " • EMA21: " + d.optDouble("ema21")))
            val base = symbol.removeSuffix("USDT").lowercase(Locale.ROOT)
            val newsItems = org.json.JSONArray(getSharedPreferences("paper", 0).getString("newsCards", "[]"))
            val matched = mutableListOf<String>()
            for (i in 0 until newsItems.length()) {
                val n = newsItems.optJSONObject(i) ?: continue
                val text = (n.optString("title") + " " + n.optString("summary")).lowercase(Locale.ROOT)
                if (base.length >= 3 && text.contains(base)) matched.add("• " + n.optString("title") + "\n" + n.optString("summary"))
            }
            card("НОВОСТНОЙ ФОН", bodyText("Общий новостной индекс: " + d.optInt("newsScore") +
                if (matched.isEmpty()) "\nВ загруженной ленте не найдено публикаций с тикером " + base.uppercase(Locale.ROOT) + "." else "\nУпоминания в ленте:\n" + matched.take(3).joinToString("\n\n")))
        } else card("АНАЛИЗ", bodyText("Для этого инструмента ещё нет сохранённого снимка индикаторов. Следующее сканирование добавит технические данные, если инструмент попадёт в список анализа."))
        card("РИСКИ", bodyText("Резкий рост или падение не означает, что движение продолжится. Возможны резкий откат, низкая ликвидность и расширение спреда. Радар только обнаруживает активность и сам по себе не открывает сделку."))
        content.addView(action("‹  Назад к сканеру") { showTab("Сканер") })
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
            setTextColor(white); background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.rgb(24, 48, 92), Color.rgb(54, 35, 105))).apply {
                cornerRadius = dp(12).toFloat(); setStroke(dp(1), cyan)
            }
            setOnClickListener { onClick() }
        }

    private fun bodyText(text: String): TextView = label(text, 13f, Color.rgb(205, 215, 227))

    // Keep a malformed/old saved record or a screen-specific UI error from closing the whole app.
    private fun safeUi(actionName: String, action: () -> Unit) {
        try {
            action()
        } catch (t: Throwable) {
            Log.e("BybitAiTrader", "UI failure in $actionName", t)
            try {
                getSharedPreferences("paper", 0).edit()
                    .putString("lastUiError", "${actionName}: ${t.javaClass.simpleName}: ${t.message}")
                    .apply()
                content.removeAllViews()
                val message = TextView(this).apply {
                    text = "Не удалось открыть этот экран. Приложение продолжает работать.\n\nРаздел: ${actionName}\nОшибка: ${t.javaClass.simpleName}\\n${t.message ?: "Без описания"}"
                    textSize = 14f
                    setTextColor(white)
                    setPadding(dp(16), dp(18), dp(16), dp(18))
                }
                content.addView(message)
                val back = Button(this).apply {
                    text = "‹  Вернуться в меню"
                    setOnClickListener { safeUi("Меню") { showTab("Меню") } }
                }
                content.addView(back)
            } catch (fallback: Throwable) {
                Log.e("BybitAiTrader", "Could not render UI fallback", fallback)
            }
        }
    }

    private fun showTab(tab: String) = safeUi("Раздел: $tab") {
        currentTab = tab
        content.removeAllViews()
        val isHome = tab == "Обзор"
        backButton.visibility = if (isHome) View.GONE else View.VISIBLE
        headerTitle.text = if (isHome) "BYBIT  |  AI TRADER" else tab.uppercase(Locale.getDefault())
        renderBottomNav()
        when (tab) {
            "Меню" -> showMenu()
            "Обзор" -> showOverview()
            "Рынок" -> showMarket()
            "Тепловая карта" -> showHeatmap()
            "Ликвидации" -> showLiquidations()
            "Стакан" -> showOrderBook()
            "Ордер флоу" -> showOrderFlow()
            "AI Sentinel" -> showSentinel()
            "Микроструктура" -> showMarketStructure()
            "AI-трейдер" -> showAi()
            "Гибридный скальпинг" -> showHybrid()
            "Сканер" -> showScanner()
            "ЛонгиУДНО" -> showGudina()
            "Новости" -> showNews()
            "История" -> showHistory()
            "Журнал решений AI" -> showDecisions()
            "Риск-контроль" -> showRisk()
            "Диагностика сети" -> showStreamDiagnostics()
            "Торговля по тренду" -> showTrendFollowing()
            "Сканер импульсов TOP 30" -> showImpulseStatistics()
            "Настройки" -> showSettings()
            "Профиль" -> showProfile()
            else -> showMenu()
        }
    }

    private fun renderBottomNav() {
        if (!::bottomNav.isInitialized) return
        bottomNav.removeAllViews()
        val items = listOf(
            Triple("⌂", "Главная", "Обзор"),
            Triple("⌕", "Сканер", "Сканер"),
            Triple("◉", "Лонги", "ЛонгиУДНО"),
            Triple("▣", "Портфель", "AI-трейдер"),
            Triple("⚙", "Настройки", "Настройки")
        )
        items.forEach { (glyph, title, target) ->
            val selected = currentTab == target || (target == "AI-трейдер" && currentTab == "История")
            val tint = if (selected) cyan else muted
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                setPadding(dp(3), dp(2), dp(3), dp(2))
                setOnClickListener { showTab(target) }
            }
            item.addView(label(glyph, 19f, tint, true).apply { gravity = Gravity.CENTER })
            item.addView(label(title, 10f, tint, selected).apply { gravity = Gravity.CENTER })
            bottomNav.addView(item, LinearLayout.LayoutParams(0, -1, 1f))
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
            setOnClickListener { safeUi("Переход: $target") { showTab(target) } }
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
        section("ЛонгиУДНО", "Сигнальная система поиска разворотов • ручное подтверждение входа")
        val welcome = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = cardBg(panel2, 18f)
        }
        welcome.addView(label("BTC TREND + LONGS UDNO", 11f, green, true))
        welcome.addView(label("ЛОНГИ У ДНА", 27f, white, true))
        welcome.addView(label("ОХОТА ЗА РАЗВОРОТОМ ДО ИМПУЛЬСА", 12f, green, true))
        welcome.addView(label("Только виртуальные демо-позиции. Реальные биржевые ордера не отправляются.", 12f, muted))
        content.addView(welcome, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(15) })
        menuItem("◉", "ЛонгиУДНО", "Фаза 1 → подтверждение разворота → сильный сигнал", "ЛонгиУДНО", green)
        menuItem("⌁", "Рынок", "Публичные котировки и структура Bybit", "Рынок", blue)
        menuItem("▦", "Тепловая карта", "Сила и динамика ликвидных USDT-альткоинов", "Тепловая карта", green)
        menuItem("⇵", "Ликвидации", "Публичные потоки ликвидаций LONG и SHORT", "Ликвидации", red)
        menuItem("≋", "Order Flow", "Стакан, агрессивные сделки, CVD и дисбаланс в LIVE", "Ордер флоу", blue)
        menuItem("◈", "AI Trading Sentinel", "Онлайн-защита позиций, журнал и статистическое обучение", "AI Sentinel", green)
        menuItem("≋", "Микроструктура", "CVD, открытый интерес, funding и VWAP", "Микроструктура", blue)
        menuItem("⌕", "Сканер рынка", "Новые листинги, пампы и резкие падения", "Сканер", red)
        menuItem("▤", "Новости", "Новостная лента и оценка влияния", "Новости", blue)
        menuItem("◎", "Журнал сигналов", "История наблюдений и аргументы алгоритма", "Журнал решений AI", blue)
        menuItem("↗", "Торговля по тренду", "BTC 15м + 1ч + 4ч • автоматический выбор LONG / SHORT", "Торговля по тренду", green)
        menuItem("⌁", "Сканер импульсов TOP 30", "Статистика роста, падения, откатов и расчётного скальп-диапазона", "Сканер импульсов TOP 30", violet)
        menuItem("⌁", "Диагностика сети", "Ping, задержка рынка, обработка, обрывы и свежесть стакана", "Диагностика сети", cyan)
        menuItem("⚙", "Настройки и информация", "Источники данных и ограничения системы", "Настройки")
        card("РЕЖИМ РАБОТЫ", bodyText("Автономная демоторговля по направлению BTC: LONG при восходящем тренде, SHORT при нисходящем; при неопределённости новые входы ждут подтверждения. Демо-баланс $3 000 • позиция $300 • максимум 3 одновременные позиции • TP 5% • SL 2%. Реальные биржевые ордера не отправляются."))
        card("СТАТУС ПОДКЛЮЧЕНИЯ", bodyText(status.text.toString()))
        content.addView(action("↻  Обновить данные рынка") { refresh(true) })
    }

    private fun liveStreamText(key: String): String {
        val prefs = getSharedPreferences("paper", MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val updated = prefs.getLong("liveMarketUpdatedAt", 0L)
        if (updated <= 0L || now < updated || now - updated > 15_000L) return "НЕТ СВЕЖИХ ДАННЫХ • соединение не подтверждено или поток устарел."
        val data = try { org.json.JSONObject(prefs.getString(key, "{}") ?: "{}") } catch (_: Exception) { org.json.JSONObject() }
        val tickerData = try { org.json.JSONObject(prefs.getString("liveMarketTickers", "{}") ?: "{}") } catch (_: Exception) { org.json.JSONObject() }
        val rows = mutableListOf<String>()
        val keys = data.keys()
        while (keys.hasNext()) {
            val symbol = keys.next()
            if (key == "liveLiquidations") {
                val events = data.optJSONArray(symbol) ?: continue
                for (i in events.length() - 1 downTo 0) {
                    val event = events.optJSONObject(i) ?: continue
                    val age = now - event.optLong("time", 0L)
                    if (age !in 0..3_600_000L) continue
                    rows.add(symbol + " • ликвидирована позиция " + event.optString("positionSide", "—") + " (сторона " + event.optString("side") + ")" +
                        " • объём " + event.optDouble("quantity") + " • цена банкротства " + event.optDouble("price") +
                        " • номинал по этой цене ≈ " + String.format(Locale.US, "$%.0f", event.optDouble("value")))
                }
                continue
            }
            val item = data.optJSONObject(symbol) ?: continue
            when (key) {
                "liveMarketTickers" -> {
                    val tickerAge = now - item.optLong("_receivedAt", 0L)
                    if (tickerAge !in 0..15_000L) continue
                    val change = (item.optString("price24hPcnt").toDoubleOrNull() ?: 0.0) * 100.0
                    rows.add(symbol + " • " + item.optString("lastPrice") + " • 24ч " + String.format(Locale.US, "%.2f%%", change))
                }
                "liveOrderBookMetrics" -> {
                    val age = now - item.optLong("updatedAt", 0L)
                    if (age in 0..5_000L) rows.add(symbol + " • Bid " + item.optDouble("bestBid") + " / Ask " + item.optDouble("bestAsk") +
                        " • спред " + String.format(Locale.US, "%.4f%%", item.optDouble("spreadPct")) +
                        " • дисбаланс " + String.format(Locale.US, "%.1f%%", item.optDouble("imbalance") * 100.0) +
                        " • microprice " + item.optDouble("microprice"))
                }
                "liveTradeFlow" -> {
                    val tradeAge = now - item.optLong("lastTradeAt", 0L)
                    val ticker = tickerData.optJSONObject(symbol) ?: org.json.JSONObject()
                    val tickerAge = now - ticker.optLong("_receivedAt", 0L)
                    val derivatives = if (tickerAge in 0..15_000L) " • OI: " + ticker.optString("openInterest", "—") +
                        " • Funding: " + ticker.optString("fundingRate", "—") else " • OI/Funding: нет свежего тикера"
                    val tradeFreshness = if (tradeAge >= 0L) (tradeAge / 1000L).toString() + "с назад" else "время некорректно"
                    rows.add(symbol + " • CVD с начала сессии: " + String.format(Locale.US, "%.4f", item.optDouble("cvd")) +
                        " • последняя сделка " + tradeFreshness + derivatives)
                }
            }
        }
        val header = "LIVE • обновлено " + ((now - updated) / 1000L) + " сек. назад"
        return header + if (rows.isEmpty()) "\nПоток активен, ожидаем данные выбранного раздела." else "\n" + rows.joinToString("\n")
    }
    private fun showOrderFlow() {
        section("ORDER FLOW • LIVE", "Стакан + реальные агрессивные сделки + ликвидации • публичный поток Bybit")
        val prefs = getSharedPreferences("paper", MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val streamStatus = prefs.getString("liveMarketStreamStatus", "Поток ещё не запущен") ?: "Поток ещё не запущен"
        val streamAt = prefs.getLong("liveMarketUpdatedAt", 0L)
        val streamAge = if (streamAt > 0L && now >= streamAt) ((now - streamAt) / 1000L).toString() + " сек. назад" else "нет времени обновления"
        card("СОСТОЯНИЕ ПОТОКА", bodyText("$streamStatus\nПоследнее сообщение: $streamAge\nПодписано инструментов: ${BybitPublicStream.activeSymbols().size}"), blue)

        fun readObject(key: String) = try { org.json.JSONObject(prefs.getString(key, "{}") ?: "{}") }
            catch (_: Exception) { org.json.JSONObject() }
        val books = readObject("liveOrderBookMetrics")
        val tickers = readObject("liveMarketTickers")
        val flows = readObject("liveTradeFlow")
        val intelligence = readObject("liveMarketIntelligence")
        val liquidations = readObject("liveLiquidations")
        val symbols = (BybitPublicStream.activeSymbols() + run {
            val positions = try { org.json.JSONArray(prefs.getString("positions", "[]") ?: "[]") } catch (_: Exception) { org.json.JSONArray() }
            (0 until positions.length()).mapNotNull { positions.optJSONObject(it)?.optString("sym")?.takeIf { value -> value.isNotBlank() } }
        }).distinct().take(25)
        var rendered = 0
        symbols.forEach { symbol ->
            val book = books.optJSONObject(symbol) ?: org.json.JSONObject()
            val ticker = tickers.optJSONObject(symbol) ?: org.json.JSONObject()
            val flow = flows.optJSONObject(symbol) ?: org.json.JSONObject()
            val intel = intelligence.optJSONObject(symbol) ?: org.json.JSONObject()
            val tickerAge = now - ticker.optLong("_receivedAt", 0L)
            val bookAge = now - book.optLong("updatedAt", 0L)
            val tradeAge = now - flow.optLong("lastTradeAt", 0L)
            val price = ticker.optString("lastPrice", flow.optString("lastPrice", "—"))
            val freshTicker = tickerAge in 0..15_000L
            val freshBook = bookAge in 0..5_000L
            val freshTrades = tradeAge in 0..15_000L
            val bookLine = if (freshBook) {
                "Bid/Ask: ${"%.8g".format(Locale.US, book.optDouble("bestBid"))} / ${"%.8g".format(Locale.US, book.optDouble("bestAsk"))}\n" +
                    "Спред: ${"%.4f".format(Locale.US, book.optDouble("spreadPct"))}% • дисбаланс: ${"%+.1f".format(Locale.US, book.optDouble("imbalance") * 100.0)}%\n" +
                    "Глубина Bid/Ask: ${"%.2f".format(Locale.US, book.optDouble("bidDepth"))} / ${"%.2f".format(Locale.US, book.optDouble("askDepth"))} • microprice: ${"%.8g".format(Locale.US, book.optDouble("microprice"))}"
            } else "Стакан: НЕТ СВЕЖЕГО SNAPSHOT"
            val tradeLine = if (freshTrades || intel.optBoolean("fresh")) {
                "CVD 1m/5m/15m: ${"%.3f".format(Locale.US, intel.optDouble("cvd1m"))} / ${"%.3f".format(Locale.US, intel.optDouble("cvd5m"))} / ${"%.3f".format(Locale.US, intel.optDouble("cvd15m"))}\n" +
                    "Buy/Sell 1m: ${"%.2f".format(Locale.US, intel.optDouble("buy1m"))} / ${"%.2f".format(Locale.US, intel.optDouble("sell1m"))} • 5m: ${"%.2f".format(Locale.US, intel.optDouble("buy5m"))} / ${"%.2f".format(Locale.US, intel.optDouble("sell5m"))}\n" +
                    "VWAP 1m/5m: ${"%.8g".format(Locale.US, intel.optDouble("vwap1m"))} / ${"%.8g".format(Locale.US, intel.optDouble("vwap5m"))}"
            } else "Поток сделок: нет свежих агрессивных сделок"
            val events = liquidations.optJSONArray(symbol) ?: org.json.JSONArray()
            var longLiquidations = 0.0
            var shortLiquidations = 0.0
            var recentEvents = 0
            for (i in 0 until events.length()) {
                val event = events.optJSONObject(i) ?: continue
                if (now - event.optLong("time", 0L) !in 0..900_000L) continue
                recentEvents++
                if (event.optString("positionSide") == "LONG") longLiquidations += event.optDouble("value")
                if (event.optString("positionSide") == "SHORT") shortLiquidations += event.optDouble("value")
            }
            val liveTag = if (freshTicker && (freshBook || freshTrades)) "LIVE" else "ЧАСТИЧНО / STALE"
            val body = "Цена: $price • ${if (freshTicker) "тикер LIVE" else "тикер устарел"}\n$bookLine\n$tradeLine\n" +
                "Ликвидации 15m: LONG ≈ ${"%.0f".format(Locale.US, longLiquidations)} • SHORT ≈ ${"%.0f".format(Locale.US, shortLiquidations)} • событий $recentEvents"
            card("$symbol • $liveTag", bodyText(body), if (liveTag == "LIVE") green else muted)
            rendered++
        }
        if (rendered == 0) card("ОЖИДАНИЕ ПОТОКА", bodyText("Подключаем публичный поток. Открой приложение и дождись подписки Bybit."))
        card("КАК ИСПОЛЬЗУЕТСЯ ORDER FLOW", bodyText(
            "Стакан показывает видимые лимитные заявки, а publicTrade — уже исполненные сделки. CVD считает перевес агрессивных покупок и продаж. Для оценки импульса мы сопоставляем стакан с фактическим потоком сделок и изменением цены. Отображаемая глубина не доказывает намерения участников: заявки могут быть сняты."
        ))
        content.addView(action("↻  ОБНОВИТЬ ЭКРАН") { showTab("Ордер флоу") })
    }

    private fun showSentinel() {
        section("AI TRADING SENTINEL", "Онлайн-сопровождение демо-позиций • контроль риска • журнал обучения")
        val prefs = getSharedPreferences("paper", MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val streamStatus = prefs.getString("liveMarketStreamStatus", "Поток не запущен") ?: "Поток не запущен"
        val lastTick = prefs.getLong("guardianLastTickAt", 0L)
        val guardianFresh = lastTick > 0L && now - lastTick in 0..15_000L
        val lastTickText = if (lastTick > 0L) java.text.SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(java.util.Date(lastTick)) else "пока не было"
        val guardianText = "Состояние: ${prefs.getString("guardianStatus", "Ожидает открытых позиций") ?: "Ожидает открытых позиций"}\n" +
            "WebSocket: $streamStatus\n" +
            "Последний тик по позиции: $lastTickText • ${if (guardianFresh) "СВЕЖИЙ" else "нет свежего тика"}\n" +
            "Последний инструмент: ${prefs.getString("guardianLastSymbol", "—") ?: "—"} • цена ${prefs.getString("guardianLastPrice", "—") ?: "—"}\n" +
            "Обработано обновлений: ${prefs.getLong("guardianTickCount", 0L)} • источник: ${prefs.getString("guardianLastSource", "—") ?: "—"}"
        card("POSITION GUARDIAN", bodyText(guardianText), if (guardianFresh) green else blue)

        val positions = try { org.json.JSONArray(prefs.getString("positions", "[]") ?: "[]") } catch (_: Exception) { org.json.JSONArray() }
        if (positions.length() == 0) card("ОТКРЫТЫЕ ДЕМО-ПОЗИЦИИ", bodyText("Сейчас открытых виртуальных позиций нет. Guardian будет сопровождать каждую позицию сразу после её открытия."))
        for (i in 0 until positions.length()) {
            val p = positions.optJSONObject(i) ?: continue
            val gain = p.optDouble("unrealizedPnlPct", 0.0)
            val trail = p.optBoolean("trailingActive", false)
            val body = "Вход: ${"%.8g".format(Locale.US, p.optDouble("entry"))} • цена: ${"%.8g".format(Locale.US, p.optDouble("markPrice", p.optDouble("entry")))}\n" +
                "P/L: ${"%+.2f".format(Locale.US, gain)}% • пик: ${"%+.2f".format(Locale.US, p.optDouble("peakGainPct"))}%\n" +
                "Защитный SL: ${"%.8g".format(Locale.US, p.optDouble("sl"))} • тейк: динамический, без фиксированного потолка\n" +
                "Трейлинг: ${if (trail) "АКТИВЕН • шаг ${p.optInt("trailingStep")}" else "ожидает +1.5%"} • ${p.optString("priceStatus", "нет статуса")}\n" +
                "Защитник: ${p.optString("adaptiveReason", "Ожидает активации")}"
            card("${p.optString("sym")} • ${p.optString("side")}", bodyText(body), if (gain >= 0.0) green else red)
        }

        val history = try { org.json.JSONArray(prefs.getString("history", "[]") ?: "[]") } catch (_: Exception) { org.json.JSONArray() }
        var closed = 0
        var wins = 0
        var losses = 0
        var net = 0.0
        var totalPct = 0.0
        val phaseResults = linkedMapOf<Int, MutableList<Double>>()
        val symbolResults = linkedMapOf<String, Double>()
        for (i in 0 until history.length()) {
            val item = history.optJSONObject(i) ?: continue
            if (item.optString("event") != "CLOSE") continue
            closed++
            val pnl = item.optDouble("pnl")
            net += pnl
            totalPct += item.optDouble("pnlPct")
            val phase = item.optInt("entryPhase", 0)
            if (phase > 0) phaseResults.getOrPut(phase) { mutableListOf() }.add(pnl)
            val symbol = item.optString("symbol", "—")
            symbolResults[symbol] = (symbolResults[symbol] ?: 0.0) + pnl
            if (pnl > 0.000001) wins++ else if (pnl < -0.000001) losses++
        }
        val winRate = if (closed > 0) wins * 100.0 / closed else 0.0
        val avgPct = if (closed > 0) totalPct / closed else 0.0
        card("СТАТИСТИЧЕСКОЕ ОБУЧЕНИЕ", bodyText(
            "Закрытых демо-сделок: $closed • прибыльных: $wins • убыточных: $losses\n" +
            "Win rate: ${"%.1f".format(Locale.US, winRate)}% • суммарный P/L: ${if (net >= 0) "+" else ""}${"%.2f".format(Locale.US, net)} USDT\n" +
            "Среднее движение на сделку: ${"%+.2f".format(Locale.US, avgPct)}%\n" +
            "Агент собирает исходы и причины входа, чтобы оценивать фильтры на фактической демо-выборке."
        ), blue)
        val phaseReport = phaseResults.entries.sortedBy { it.key }.joinToString("\n") { entry ->
            val count = entry.value.size
            val phaseWins = entry.value.count { it > 0.000001 }
            val rate = if (count > 0) phaseWins * 100.0 / count else 0.0
            "Этап ${entry.key}: ${phaseWins}/$count прибыльных • win rate ${"%.1f".format(Locale.US, rate)}%"
        }.ifBlank { "Новые записи уже будут сохранять этап и силу сигнала; старые сделки не содержат этих полей." }
        val coinReport = symbolResults.entries.sortedByDescending { it.value }.take(3).joinToString("\n") { entry ->
            "${entry.key}: ${if (entry.value >= 0) "+" else ""}${"%.2f".format(Locale.US, entry.value)} USDT"
        }.ifBlank { "Недостаточно закрытых сделок для рейтинга монет." }
        card("ОБУЧЕНИЕ ПО ЭТАПАМ ВХОДА", bodyText("$phaseReport\n\nСуммарный результат по монетам:\n$coinReport"), blue)

        val recommendation = when {
            closed < 10 -> "Пока мало закрытых сделок ($closed/10). Продолжаем собирать статистику; менять правила по маленькой выборке опасно."
            winRate < 40.0 -> "Есть гипотеза для проверки: усилить подтверждение потока покупок и исключить входы при широком спреде. Сначала сравнить на истории и в демо, не менять правила автоматически."
            net > 0.0 -> "Текущая выборка положительная. Следующий шаг — проверить устойчивость по разным рыночным режимам и на новых демо-сделках."
            else -> "Результат выборки пока слабый. Разделить сделки по рыночному режиму, спреду и CVD, затем проверить фильтры отдельно в Strategy Lab."
        }
        card("РЕКОМЕНДАЦИЯ SENTINEL", bodyText(recommendation), green)
        card("КАК ИМЕННО ОН «УЧИТСЯ»", bodyText(
            "Это бесплатный локальный агент статистики и правил, а не облачная нейросеть с автоматическим обучением весов. Он анализирует журнал входов/выходов, прибыльность и условия рынка, формирует проверяемые гипотезы и предлагает доработки. Он не меняет стратегию и не снимает защитные ограничения без твоего решения."
        ))
        card("ЗАЩИТНЫЕ ПРАВИЛА", bodyText(
            "До +3%: начальный SL −2%. При достижении +3% стоп переносится на +2%. Каждый следующий полный +1 п.п. роста пика поднимает SL ещё на +1 п.п. Лестница TP остаётся прежней: +5%, затем ориентир +7% и далее по существующим правилам. Стоп только подтягивается вверх; контроль идёт на каждом свежем WebSocket-событии."
        ), green)
        content.addView(action("↻  ОБНОВИТЬ SENTINEL") { showTab("AI Sentinel") })
    }

    private fun showHeatmap() {
        section("Тепловая карта рынка", "Относительная сила и активность USDT-контрактов Bybit")
        card("СТАТУС МОДУЛЯ", bodyText(liveStreamText("liveMarketTickers")))
        card("ЧТО БУДЕТ ПОКАЗАНО", bodyText("• Изменение цены за 1ч и 24ч\n• Оборот и относительный всплеск объёма\n• Сила монеты относительно рынка\n• Зелёная/красная интенсивность движения\n• Фильтры по ликвидности и таймфрейму"))
        card("ПРАВИЛО ДОСТОВЕРНОСТИ", bodyText("Каждая ячейка будет иметь время последнего обновления. Устаревшие данные будут помечаться отдельно, а не отображаться как текущие."))
        content.addView(action("Открыть рынок") { showTab("Рынок") })
    }

    private fun showLiquidations() {
        section("Ликвидации", "Публичная аналитика ликвидаций Bybit")
        card("СТАТУС МОДУЛЯ", bodyText(liveStreamText("liveLiquidations")))
        card("ПЛАН АНАЛИТИКИ", bodyText("• Поток ликвидаций LONG и SHORT с отметками времени\n• Суммарный объём за выбранный интервал\n• Крупные события и всплески потока\n• Разделение фактических событий и расчётных уровней"))
        card("ВАЖНО", bodyText("Публичный поток отражает доступные события, а не гарантированную полную картину всех биржевых ликвидаций. Расчётные зоны не будут выдаваться за подтверждённые уровни."))
    }

    private fun showOrderBook() {
        section("Стакан заявок", "Bybit V5 • публичная глубина рынка")
        card("СТАТУС МОДУЛЯ", bodyText(liveStreamText("liveOrderBookMetrics")))
        card("МЕТРИКИ", bodyText("• Лучшие Bid / Ask и спред\n• Глубина заявок на нескольких уровнях\n• Дисбаланс Bid/Ask\n• Microprice\n• Контроль последовательности и свежести обновлений"))
        card("ЗАЩИТА ДАННЫХ", bodyText("При потере snapshot, нарушении последовательности или устаревании поток будет помечен как недостоверный до восстановления."))
    }

    private fun showMarketStructure() {
        section("Микроструктура рынка", "Публичные сделки и свечи Bybit • показатели пока информационные")
        val prefs = getSharedPreferences("paper", 0)
        card("СТАТУС ПОТОКА", bodyText(liveStreamText("liveTradeFlow")))
        val intelligence = org.json.JSONObject(prefs.getString("liveMarketIntelligence", "{}") ?: "{}")
        val candleMetrics = org.json.JSONObject(prefs.getString("liveKlineMetrics", "{}") ?: "{}")
        val symbols = BybitPublicStream.activeSymbols().take(12)
        val rows = symbols.mapNotNull { symbol ->
            val item = intelligence.optJSONObject(symbol) ?: return@mapNotNull null
            val age = item.optLong("ageMs", -1L)
            val fresh = item.optBoolean("fresh", false)
            val poc = if (item.isNull("poc")) "—" else "%.6f".format(Locale.US, item.optDouble("poc"))
            val one = candleMetrics.optJSONObject(symbol + ":1")
            val five = candleMetrics.optJSONObject(symbol + ":5")
            val candleText = listOfNotNull(
                one?.let { "1m " + (if (it.optBoolean("fresh")) "OK" else "STALE") + (if (it.optBoolean("gap")) " GAP" else "") },
                five?.let { "5m " + (if (it.optBoolean("fresh")) "OK" else "STALE") + (if (it.optBoolean("gap")) " GAP" else "") }
            ).joinToString(" • ").ifBlank { "Свечи ожидаются" }
            symbol + " • " + (if (!fresh) "УСТАРЕЛО" else if (!item.optBoolean("complete", false)) "НЕПОЛНАЯ ИСТОРИЯ" else "АКТУАЛЬНО") + " (" + (if (age >= 0) (age / 1000).toString() else "—") + "с)\n" +
                "CVD 1/5/15m: " + "%.4f".format(Locale.US, item.optDouble("cvd1m")) + " / " + "%.4f".format(Locale.US, item.optDouble("cvd5m")) + " / " + "%.4f".format(Locale.US, item.optDouble("cvd15m")) + "\n" +
                "VWAP 1/5/15m: " + "%.6f".format(Locale.US, item.optDouble("vwap1m")) + " / " + "%.6f".format(Locale.US, item.optDouble("vwap5m")) + " / " + "%.6f".format(Locale.US, item.optDouble("vwap15m")) + "\n" +
                "POC ≈ " + poc + " • " + candleText
        }
        card("ROLLING CVD • VWAP • POC", bodyText(
            if (rows.isEmpty()) "Ожидаем новые сделки и свечи после подключения потока." else rows.joinToString("\n\n")
        ))
        card("КАК ЧИТАТЬ ПОКАЗАТЕЛИ", bodyText(
            "CVD = объём агрессивных покупок минус продаж в единицах количества контракта. VWAP рассчитан по публичным сделкам. POC — приблизительный центр ценового интервала с наибольшим объёмом; ширина интервала около 0,05% цены.\n\n" +
            "Свечи 1m/5m показывают свежесть и пропуски. GAP означает, что в последовательности свечей есть разрыв. После переподключения накопительные окна собираются заново."
        ))
        card("ВАЖНО", bodyText("Эти данные пока не меняют LONG/SHORT и не открывают сделки. Нет свежих сделок — метрика помечается как устаревшая. Свечной OHLCV не используется как точный профиль объёма."))
    }

    private fun marketTickerStrip(): View {
        val prefs = getSharedPreferences("paper", MODE_PRIVATE)
        val tickers = try { org.json.JSONObject(prefs.getString("liveMarketTickers", "{}") ?: "{}") }
            catch (_: Exception) { org.json.JSONObject() }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("BTCUSDT", "ETHUSDT", "SOLUSDT").forEach { symbol ->
            val item = tickers.optJSONObject(symbol)
            val receivedAt = item?.optLong("_receivedAt", 0L) ?: 0L
            val fresh = receivedAt > 0L && System.currentTimeMillis() - receivedAt in 0..15_000L
            val price = if (fresh) item?.optString("lastPrice", "—") ?: "—" else "—"
            val change = if (fresh) (item?.optString("price24hPcnt", "0")?.toDoubleOrNull() ?: 0.0) * 100.0 else 0.0
            val tint = if (!fresh) muted else if (change >= 0.0) green else red
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(11), dp(10), dp(8), dp(10))
                background = cardBg(panel2, 13f, if (fresh) (if (change >= 0.0) green else red) else border)
                addView(label(symbol.removeSuffix("USDT"), 11f, muted, true))
                addView(label(price, 14f, white, true))
                addView(label(if (fresh) (if (change >= 0) "+" else "") + "%.2f%%".format(Locale.US, change) else "нет LIVE", 10f, tint, true))
            }
            row.addView(tile, LinearLayout.LayoutParams(0, -2, 1f).apply {
                if (symbol != "BTCUSDT") leftMargin = dp(6)
            })
        }
        return row
    }

    private fun marketRegimeCard(): View {
        val prefs = getSharedPreferences("paper", MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val tickers = try { org.json.JSONObject(prefs.getString("liveMarketTickers", "{}") ?: "{}") } catch (_: Exception) { org.json.JSONObject() }
        fun freshChange(symbol: String): Double? {
            val item = tickers.optJSONObject(symbol) ?: return null
            val age = now - item.optLong("_receivedAt", 0L)
            if (age !in 0..15_000L) return null
            return item.optString("price24hPcnt").toDoubleOrNull()?.times(100.0)
        }
        val altChanges = mutableListOf<Double>()
        val keys = tickers.keys()
        while (keys.hasNext()) {
            val symbol = keys.next()
            if (!symbol.endsWith("USDT") || symbol in setOf("BTCUSDT", "ETHUSDT", "BNBUSDT", "SOLUSDT")) continue
            val item = tickers.optJSONObject(symbol) ?: continue
            val age = now - item.optLong("_receivedAt", 0L)
            if (age !in 0..15_000L) continue
            item.optString("price24hPcnt").toDoubleOrNull()?.let { altChanges.add(it * 100.0) }
        }
        val snapshots = try { org.json.JSONArray(prefs.getString("marketSnapshots", "[]")) } catch (_: Exception) { org.json.JSONArray() }
        val volSamples = mutableListOf<Double>()
        for (i in 0 until snapshots.length()) {
            val item = snapshots.optJSONObject(i) ?: continue
            val snapshotAge = now - item.optLong("time", 0L)
            if (snapshotAge !in 0..7_200_000L) continue
            val closes = item.optJSONArray("closes") ?: continue
            if (closes.length() < 20) continue
            val returns = (1 until closes.length()).mapNotNull { idx ->
                val previous = closes.optDouble(idx - 1); val current = closes.optDouble(idx)
                if (previous > 0.0 && current > 0.0) kotlin.math.ln(current / previous) else null
            }
            if (returns.size < 18) continue
            val mean = returns.average()
            val variance = returns.map { (it - mean) * (it - mean) }.average()
            val estimate24hPct = kotlin.math.sqrt(variance.coerceAtLeast(0.0)) * kotlin.math.sqrt(96.0) * 100.0
            if (estimate24hPct.isFinite()) volSamples.add(estimate24hPct)
        }
        val realizedVol = volSamples.sorted().let { sorted -> if (sorted.isEmpty()) null else sorted[sorted.size / 2] }
        val breadth = if (altChanges.isEmpty()) null else altChanges.count { it > 0.0 }.toDouble() / altChanges.size * 100.0
        val decision = MarketRegimeClassifier.classify(MarketRegimeInput(freshChange("BTCUSDT"), freshChange("ETHUSDT"), breadth, realizedVol))
        val labelText = when (decision.regime) {
            MarketRegime.RISK_ON -> "RISK ON • БЫЧИЙ РЕЖИМ"
            MarketRegime.RISK_OFF -> "RISK OFF • ЗАЩИТНЫЙ РЕЖИМ"
            MarketRegime.MIXED -> "MIXED • СМЕШАННЫЙ РЫНОК"
            MarketRegime.HIGH_VOLATILITY -> "HIGH VOLATILITY • ВЫСОКАЯ ВОЛАТИЛЬНОСТЬ"
            MarketRegime.INSUFFICIENT_DATA -> "НЕДОСТАТОЧНО ДАННЫХ"
        }
        val tint = when (decision.regime) {
            MarketRegime.RISK_ON -> green
            MarketRegime.RISK_OFF, MarketRegime.HIGH_VOLATILITY -> red
            MarketRegime.MIXED -> bybitGold
            MarketRegime.INSUFFICIENT_DATA -> muted
        }
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(label(labelText, 14f, tint, true))
        body.addView(scoreMeter("УВЕРЕННОСТЬ КЛАССИФИКАЦИИ", decision.confidencePct, 100, tint))
        body.addView(label(decision.reason, 12f, Color.rgb(205, 215, 227)))
        val btc = freshChange("BTCUSDT")?.let { String.format(Locale.US, "%+.2f%%", it) } ?: "нет LIVE"
        val eth = freshChange("ETHUSDT")?.let { String.format(Locale.US, "%+.2f%%", it) } ?: "нет LIVE"
        val breadthText = breadth?.let { String.format(Locale.US, "%.1f%%", it) } ?: "нет LIVE"
        val volText = realizedVol?.let { String.format(Locale.US, "%.2f%%", it) } ?: "нет расчёта"
        body.addView(label("BTC 24ч: $btc  •  ETH 24ч: $eth", 11f, muted))
        body.addView(label("Растущие альткоины: $breadthText  •  Оценка волатильности 24ч: $volText", 11f, muted))
        body.addView(label("Это контекст рынка, не прогноз цены и пока не блокирует/разрешает демо-входы.", 10f, muted))
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(15), dp(13), dp(15), dp(13))
            background = cardBg(panel, 16f)
            addView(label("РЫНОЧНЫЙ РЕЖИМ", 12f, bybitGold, true))
            addView(body)
        }
    }

    private fun portfolioExposureCard(): View {
        val prefs = getSharedPreferences("paper", MODE_PRIVATE)
        val balance = prefs.getFloat("balance", 3000f).toDouble().coerceAtLeast(0.0)
        val positions = try { org.json.JSONArray(prefs.getString("positions", "[]")) } catch (_: Exception) { org.json.JSONArray() }
        var exposure = 0.0
        var floating = 0.0
        for (i in 0 until positions.length()) {
            val p = positions.optJSONObject(i) ?: continue
            val notional = p.optDouble("notional", 300.0).takeIf { it.isFinite() && it > 0.0 } ?: 0.0
            val entry = p.optDouble("entry")
            val mark = p.optDouble("markPrice", entry)
            exposure += notional
            if (entry > 0.0 && mark > 0.0) floating += notional * (mark / entry - 1.0)
        }
        val pct = if (balance > 0.0) exposure / balance * 100.0 else 0.0
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(label("Экспозиция: $" + "%.2f".format(Locale.US, exposure) + " / $" + "%.2f".format(Locale.US, balance), 13f, white, true))
        body.addView(scoreMeter("ИСПОЛЬЗОВАНО ЛИМИТА 30%", pct.toInt(), 30, if (pct >= 30.0) red else bybitGold))
        body.addView(label("Открытых позиций: " + positions.length() + "/3  •  Плавающий P/L: " + (if (floating >= 0) "+$" else "-$") + "%.2f".format(Locale.US, kotlin.math.abs(floating)), 12f, if (floating >= 0) green else red))
        body.addView(label("Свободный лимит экспозиции: $" + "%.2f".format(Locale.US, (balance * 0.30 - exposure).coerceAtLeast(0.0)), 11f, muted))
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(15), dp(13), dp(15), dp(13))
            background = cardBg(panel, 16f)
            addView(label("ЭКСПОЗИЦИЯ И РИСК ПОРТФЕЛЯ", 12f, bybitGold, true))
            addView(body)
        }
    }

    private fun showOverview() {
        section("NEON QUANTUM TERMINAL", "ЛОНГИ У ДНА  •  INSTITUTIONAL MARKET INTELLIGENCE")
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(18))
            background = heroBg()
        }
        hero.addView(label("✦  СИСТЕМА АКТИВНА", 11f, cyan, true))
        hero.addView(label("ОХОТА НА РАЗВОРОТЫ", 23f, white, true))
        hero.addView(label("TOP-200 ALTCOINS  •  LIVE ORDER FLOW  •  AI SENTINEL", 10f, green, true))
        hero.addView(label("Демо-счёт под защитой алгоритма. Только виртуальные сделки.", 11f, Color.rgb(194, 211, 240)))
        content.addView(hero, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        content.addView(marketTickerStrip(), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val currentBalance = getSharedPreferences("paper", MODE_PRIVATE).getFloat("balance", 3000f)
        val todayPnl = getSharedPreferences("paper", MODE_PRIVATE).getFloat("daily", 0f)
        row.addView(valueCard("ДЕМО-БАЛАНС", "$" + "%.2f".format(Locale.US, currentBalance), "Виртуальный счёт", green),
            LinearLayout.LayoutParams(0, -2, 1f))
        val pnl = valueCard("РЕЗУЛЬТАТ СЕГОДНЯ", (if (todayPnl >= 0) "+$" else "-$") + "%.2f".format(Locale.US, kotlin.math.abs(todayPnl)), "Закрытая прибыль", if (todayPnl >= 0) green else red)
        val lp = LinearLayout.LayoutParams(0, -2, 1f); lp.leftMargin = dp(8); row.addView(pnl, lp)
        val rowLp = LinearLayout.LayoutParams(-1, -2); rowLp.bottomMargin = dp(10); content.addView(row, rowLp)
        card("●  СОСТОЯНИЕ РЫНКА", bodyText(status.text.toString()), bybitGold)
        content.addView(marketRegimeCard(), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        content.addView(portfolioExposureCard(), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        card("ДЕМО-СЧЁТ", account)
        card("ОТКРЫТЫЕ ПОЗИЦИИ (ДО 3)", position)
        section("ИНСТРУМЕНТЫ РЫНКА")
        val quick = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("Рынок", "ЛонгиУДНО", "Сканер", "История").forEach { name ->
            val b = action(name) { showTab(name) }
            val p = LinearLayout.LayoutParams(0, dp(46), 1f); p.setMargins(dp(2), 0, dp(2), 0)
            quick.addView(b, p)
        }
        content.addView(quick)
        section("Последние сигналы")
        card("СИГНАЛЫ И ВОЗМОЖНОСТИ", signals, bybitGold)
        card("AI MARKET INTELLIGENCE", bodyText("Система анализирует до 200 активных альткоинов, отслеживает фазы разворота и показывает подтверждение сигнала. Все позиции виртуальные; реальные биржевые ордера отключены."), bybitGold)
        card("РИСК-КОНТРОЛЬ", bodyText("Для «Лонги у дна»: Take Profit 5% • Stop Loss 2% • позиция $300 • максимум 3 позиции. Входы только после подтверждения разворота; все сделки виртуальные."))
    }

    private fun showMarket() {
        section("Рынок", "Мониторинг Bybit • USDT-контракты")
        content.addView(action("↻  Обновить рынок") { refresh(true) })
        card("СТАТУС СКАНИРОВАНИЯ", bodyText(status.text.toString()))
        card("ТОРГОВЫЕ СИГНАЛЫ", signals, green)
        card("ОТКРЫТЫЕ ДЕМО-ПОЗИЦИИ (ДО 3)", position)
        card("ВАЖНО", bodyText("Сканер анализирует доступные ликвидные USDT-контракты. Сигналы основаны на технических правилах и не являются гарантией движения цены."))
    }

    private fun showAi() {
        section("AI-трейдер", "Автоматическая торговля на виртуальном счёте")
        val state = label("● ДЕМО-РЕЖИМ АКТИВЕН", 14f, green, true)
        card("СТАТУС АВТОТРЕЙДЕРА", state)
        card("БАЛАНС И РЕЗУЛЬТАТ", account)
        val openPositions = org.json.JSONArray(getSharedPreferences("paper", 0).getString("positions", "[]"))
        if (openPositions.length() == 0) card("ТЕКУЩИЕ ПОЗИЦИИ", position)
        else for (i in 0 until openPositions.length()) {
            val open = openPositions.optJSONObject(i) ?: continue
            clickableCard("ПОЗИЦИЯ ${i + 1}/${openPositions.length()} • " + open.optString("sym") + " • " + open.optString("side"),
                "Вход: " + open.optDouble("entry") + " | SL: " + open.optDouble("sl") + " | TP: " + open.optDouble("tp") + "\nНажмите для полного разбора.",
                if (open.optString("side") == "LONG") green else red) { showTradeDetail(open.put("event", "OPEN").put("symbol", open.optString("sym"))) }
        }
        card("СТРАТЕГИИ И ТЕСТИРОВАНИЕ", tests)
        content.addView(action("⚡  Открыть гибридный скальпинг") { showTab("Гибридный скальпинг") })
        card("ПРАВИЛА РАБОТЫ", bodyText("AI-модуль использует индикаторные правила и адаптивное сравнение стратегий. Это пока не обученная нейросеть. Все входы и выходы виртуальные; реальные ордера отключены."))
    }

    private fun scoreMeter(title: String, value: Int, maxValue: Int, tint: Int): View {
        val safeMax = maxValue.coerceAtLeast(1)
        val score = value.coerceIn(0, safeMax)
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(5), 0, dp(5))
        }
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        row.addView(label(title, 12f, muted, true), LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(label("$score/$safeMax", 12f, tint, true))
        wrap.addView(row)
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = safeMax
            progress = score
            progressTintList = android.content.res.ColorStateList.valueOf(tint)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(panel2)
            minimumHeight = dp(7)
        }
        wrap.addView(bar, LinearLayout.LayoutParams(-1, dp(7)).apply { topMargin = dp(5) })
        return wrap
    }

    private fun hybridMetricCard(item: org.json.JSONObject) {
        val symbol = item.optString("symbol", "—")
        val side = item.optString("side", "WAIT")
        val score = item.optInt("score")
        val tint = if (side == "LONG") green else if (side == "SHORT") red else blue
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val headline = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        headline.addView(label(side, 13f, tint, true), LinearLayout.LayoutParams(0, -2, 1f))
        headline.addView(label("$score/100", 20f, tint, true))
        body.addView(headline)
        body.addView(scoreMeter("Импульс • ускорение цены", item.optInt("impulse"), 20, blue))
        body.addView(scoreMeter("Откат • вход по тренду", item.optInt("pullback"), 20, Color.rgb(174, 112, 255)))
        body.addView(scoreMeter("Стакан и поток сделок", item.optInt("flow"), 25, green))
        val trapPenalty = item.optInt("trapPenalty").coerceIn(0, 50)
        body.addView(scoreMeter("Фильтр ловушек • остаток доверия", 100 - trapPenalty * 2, 100, if (trapPenalty >= 20) red else Color.rgb(235, 177, 64)))
        val closes = item.optJSONArray("closes") ?: org.json.JSONArray()
        val values = (0 until closes.length()).map { closes.optDouble(it) }.filter { it > 0.0 }
        if (values.size >= 2) {
            val low = values.minOrNull() ?: 0.0
            val high = values.maxOrNull() ?: low
            val spark = values.joinToString("") { v ->
                val blocks = "▁▂▃▄▅▆▇█"
                blocks[if (high <= low) 3 else (((v - low) / (high - low) * 7).toInt().coerceIn(0, 7))]
                    .toString()
            }
            body.addView(label("ГРАФИК ЦЕНЫ  •  5М", 10f, muted, true).apply { setPadding(0, dp(9), 0, dp(2)) })
            body.addView(label(spark, 22f, if (values.last() >= values.first()) green else red, true))
        }
        body.addView(label("Спред: %.3f%%  •  Цена: %s".format(Locale.US, item.optDouble("spread"), "%.6f".format(Locale.US, item.optDouble("price"))), 11f, muted))
        body.addView(label(item.optString("reason"), 11f, muted).apply { setPadding(0, dp(7), 0, 0) })
        card("$symbol  •  ГИБРИДНЫЙ СИГНАЛ", body, tint)
    }

    private fun showHybrid() {
        val prefs = getSharedPreferences("paper", MODE_PRIVATE)
        val active = prefs.getString("strategyMode", "hybrid") == "hybrid"
        section("Гибридный скальпинг", "Биржевая панель сигналов • 5-минутный анализ • демосделки")
        card("РЕЖИМ", bodyText(if (active) "● ГИБРИДНЫЙ СКАЛЬПИНГ АКТИВЕН" else "○ Классический режим активен"), if (active) green else muted)
        content.addView(action(if (active) "ОТКЛЮЧИТЬ ГИБРИДНЫЙ РЕЖИМ" else "ВКЛЮЧИТЬ ГИБРИДНЫЙ РЕЖИМ") {
            prefs.edit().putString("strategyMode", if (active) "classic" else "hybrid").apply()
            Toast.makeText(this, if (active) "Включён классический режим" else "Включён гибридный скальпинг", Toast.LENGTH_SHORT).show()
            refresh(true)
            showTab("Гибридный скальпинг")
        })
        section("4 КЛЮЧЕВЫХ МЕХАНИЗМА", "Цветные шкалы показывают вклад каждого фильтра")
        val mechanism = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        mechanism.addView(scoreMeter("① Импульс • ускорение цены и агрессивные сделки", 20, 20, blue))
        mechanism.addView(scoreMeter("② Откат • коррекция к тренду", 20, 20, Color.rgb(174, 112, 255)))
        mechanism.addView(scoreMeter("③ Стакан и поток • дисбаланс сторон", 25, 25, green))
        mechanism.addView(scoreMeter("④ Фильтр ловушек • штраф за конфликт сигналов", 0, 30, red))
        card("КАК ЧИТАТЬ ПАНЕЛЬ", mechanism)
        val metrics = org.json.JSONArray(prefs.getString("hybridMetrics", "[]"))
        section("РЫНОЧНЫЕ СИГНАЛЫ", "Сначала самые сильные подтверждённые комбинации")
        if (metrics.length() == 0) {
            card("ОЖИДАНИЕ ДАННЫХ", bodyText("После сканирования здесь появятся карточки монет с графиком цены, оценками четырёх механизмов и объяснением решения."))
        } else {
            for (i in 0 until minOf(metrics.length(), 8)) {
                val item = metrics.optJSONObject(i) ?: continue
                hybridMetricCard(item)
            }
        }
        card("РИСК-МЕНЕДЖМЕНТ", bodyText("Take Profit: 5% от цены входа • Stop Loss: 2% от цены входа • риск: не более 0,25% демобаланса на сделку. Размер позиции уменьшается автоматически, чтобы широкий стоп не увеличивал денежный риск. Максимум 3 позиции, дневной стоп 1%, до 10 входов в день, пауза 30 минут после убытка, остановка после 3 убытков подряд."), green)
        card("ОГРАНИЧЕНИЯ", bodyText("Сканируются до 10 наиболее ликвидных контрактов дополнительными публичными REST-запросами. Вход — только при оценке от 65/100. При неполных данных или широком спреде бот пропускает сделку. График — мини-график последних 5-минутных свечей, обновляется при сканировании. Фильтр выявляет наблюдаемые противоречия, но не доказывает манипуляции."))
        card("ТЕКУЩИЕ ДЕМО-ПОЗИЦИИ", position)
        content.addView(action("↻  ОБНОВИТЬ РЫНОК И ГРАФИКИ") { refresh(true) })
    }

    private fun showScanner() {
        section("Сканер рынка", "Каждый листинг и резкое движение — отдельная карточка")
        val prefs = getSharedPreferences("paper", 0)
        val fresh = (prefs.getString("newListings", "") ?: "").lines().filter { it.isNotBlank() && !it.startsWith("Новых USDT") }
        val movers = (prefs.getString("abnormalMoves", "") ?: "").lines().filter { it.isNotBlank() && !it.startsWith("Экстремальных") }
        section("НОВЫЕ ЛИСТИНГИ • 30 ДНЕЙ")
        if (fresh.isEmpty()) card("НЕТ НОВЫХ ЛИСТИНГОВ", bodyText("Новые инструменты появятся здесь после обновления радара."))
        fresh.forEach { raw ->
            val symbol = raw.substringBefore(" ").substringBefore(":")
            clickableCard("✦  " + symbol, raw + "\nОткройте карточку для технического разбора и оценки рисков.", blue) {
                showInstrumentDetail(symbol, "Новый листинг", raw)
            }
        }
        section("РЕЗКИЕ ДВИЖЕНИЯ / PUMP-DUMP")
        if (movers.isEmpty()) card("НЕТ ЭКСТРЕМАЛЬНЫХ ДВИЖЕНИЙ", bodyText("Радар пока не обнаружил движения, соответствующие фильтрам."))
        movers.forEach { raw ->
            val symbol = raw.substringBefore(":").trim()
            clickableCard("⚡  " + symbol, raw + "\nНажмите, чтобы открыть подробности движения.", red) {
                showInstrumentDetail(symbol, "Резкое движение", raw)
            }
        }
        card("ПРАВИЛА РАДАРА", bodyText("Отслеживаются листинги за 30 дней и движения от 20% за 24 часа или диапазон от 30%, при обороте от 2 млн USDT. Сигнал не означает, что нужно немедленно входить в сделку."))
    }

    private fun refreshGudina() {
        if (!gudinaInProgress.compareAndSet(false, true)) {
            status.text = "ЛонгиУДНО: сканирование уже выполняется…"
            return
        }
        status.text = "ЛонгиУДНО: анализирую Binance и Bybit…"
        executor.execute {
            val result = GudinaRadar.scan()
            getSharedPreferences("paper", 0).edit()
                .putString("gudinaData", result.toString())
                .apply()
            runOnUiThread {
                gudinaInProgress.set(false)
                val error = result.optString("error")
                status.text = if (error.isNotBlank()) "ЛонгиУДНО: $error"
                    else "ЛонгиУДНО: проверено ${result.optInt("analyzed")} монет"
                if (currentTab == "ЛонгиУДНО" && !isFinishing && !isDestroyed) showTab("ЛонгиУДНО")
            }
        }
    }

    private fun gudinaStatusLabel(status: String): String = when (status) {
        "STRONG" -> "СИЛЬНЫЙ СИГНАЛ"
        "CONFIRMING" -> "РАЗВОРОТ ПОДТВЕРЖДАЕТСЯ"
        else -> "НАБЛЮДАЕМ"
    }

    private fun gudinaKindLabel(kind: String): String = when (kind) {
        "BOTTOM" -> "Возможное дно после снижения"
        "MOMENTUM_UP" -> "Сильное движение вверх"
        else -> "Повышенная волатильность"
    }

    private fun signalCard(
        symbol: String, status: String, subtitle: String, price: Double, change24h: Double,
        score: Int, rsi: Double, volumeRatio: Double, accent: Int, onClick: () -> Unit
    ) {
        val shell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(13), dp(14), dp(13))
            background = cardBg(panel, 17f)
            isClickable = true
            isFocusable = true
            setOnClickListener { safeUi("Карточка сигнала $symbol") { onClick() } }
        }
        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(label(symbol, 17f, white, true), LinearLayout.LayoutParams(0, -2, 1f))
        val tag = label(status, 10f, accent, true).apply {
            setPadding(dp(8), dp(5), dp(8), dp(5)); background = cardBg(panel2, 12f)
        }
        top.addView(tag)
        shell.addView(top)
        shell.addView(label(subtitle, 11f, muted).apply { setPadding(0, dp(3), 0, dp(7)) })
        val metrics = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun metric(name: String, value: String, tint: Int = white): View = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(7), dp(5), dp(7))
            background = cardBg(panel2, 11f)
            addView(label(name, 9f, muted, true))
            addView(label(value, 13f, tint, true))
        }
        val priceText = if (price > 0.0) String.format(Locale.US, "%.7g", price) else "—"
        metrics.addView(metric("ЦЕНА", priceText), LinearLayout.LayoutParams(0, -2, 1.15f))
        metrics.addView(metric("24Ч", String.format(Locale.US, "%+.2f%%", change24h), if (change24h >= 0) green else red), LinearLayout.LayoutParams(0, -2, 0.8f).apply { leftMargin = dp(6) })
        metrics.addView(metric("RSI", String.format(Locale.US, "%.1f", rsi)), LinearLayout.LayoutParams(0, -2, 0.65f).apply { leftMargin = dp(6) })
        metrics.addView(metric("ОБЪЁМ", String.format(Locale.US, "x%.1f", volumeRatio)), LinearLayout.LayoutParams(0, -2, 0.75f).apply { leftMargin = dp(6) })
        shell.addView(metrics)
        shell.addView(scoreMeter("СИЛА ПОДТВЕРЖДЕНИЯ", score, 100, accent))
        shell.addView(label("Открыть полный разбор  ›", 11f, accent, true).apply { gravity = Gravity.END; setPadding(0, dp(4), 0, 0) })
        content.addView(shell, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(9) })
    }

    private fun showGudina() {
        section("ЛОНГИ У ДНА", "Поиск разворота до импульса • автоматические виртуальные LONG-входы")
        card("ПЛАН ПОЗИЦИИ", bodyText(
            "Демо-счёт: $3 000 • размер одной позиции: $300 • лимиты количества позиций и сделок отключены.\n" +
            "До +3% начальный SL −2%. При +3% стоп переносится на +2%; за каждый следующий полный +1 п.п. роста пика SL повышается ещё на +1 п.п.\n" +
            "Лестница TP сохраняется: +5%, затем ориентир +7% и далее по прежним правилам. Стоп не опускается.\n" +
            "Позиция закрывается виртуально при касании защитного SL. Контроль идёт по свежим WebSocket-ценам, а не только по очередному сканированию."
        ), blue)
        val early = try { org.json.JSONArray(getSharedPreferences("paper", 0).getString("earlyReversalCandidates", "[]")) } catch (_: Exception) { org.json.JSONArray() }
        section("РАННИЙ РАЗВОРОТ • АВТОДЕМО")
        card("ПРАВИЛО ВХОДА", bodyText("Этап 1 — наблюдаем. Этап 2 — разворот подтверждается: виртуальный вход $300. Этап 3 — сильный сигнал: дополнительное подтверждение. До 3 одновременных LONG-позиций."), green)
        if (early.length() == 0) card("ОЖИДАЕМ ДАННЫЕ", bodyText("Кандидаты появятся после сканирования 200 активных альткоинов Bybit."))
        for (phase in 3 downTo 1) {
            val matches = (0 until early.length()).mapNotNull { early.optJSONObject(it) }.filter { it.optInt("phase") == phase }
            if (matches.isNotEmpty()) section(when (phase) { 3 -> "ЭТАП 3 • СИЛЬНЫЙ СИГНАЛ"; 2 -> "ЭТАП 2 • РАЗВОРОТ ПОДТВЕРЖДАЕТСЯ"; else -> "ЭТАП 1 • НАБЛЮДАЕМ" })
            matches.forEach { item ->
                val title = item.optString("symbol") + " • " + item.optInt("score") + "/100"
                val detail = "Цена: " + String.format(Locale.US, "%.8f", item.optDouble("price")) +
                    " USDT\n5m: " + String.format(Locale.US, "%+.2f%%", item.optDouble("move5m")) +
                    " • 15m: " + String.format(Locale.US, "%+.2f%%", item.optDouble("move15m")) +
                    " • объём x" + String.format(Locale.US, "%.2f", item.optDouble("volumeRatio")) +
                    "\n" + item.optString("reason") +
                    "\nLIVE Order Flow: " + item.optInt("flowEvidenceScore") + "/25 • " +
                    (if (item.optBoolean("flowEvidenceComplete")) "полные данные" else "данные неполные") +
                    "\n" + item.optString("flowEvidenceReason", "LIVE Order Flow ещё не собран для этой монеты.") +
                    if (phase >= 2) "\nДемо-вход: $300, только виртуально." else "\nВхода нет: ждём подтверждение."
                card(title, bodyText(detail), if (phase >= 2) green else muted)
            }
        }
        content.addView(action("↻  СКАНИРОВАТЬ BINANCE + BYBIT") { refreshGudina() })
        val data = try {
            org.json.JSONObject(getSharedPreferences("paper", 0).getString("gudinaData", "{}") ?: "{}")
        } catch (_: Exception) { org.json.JSONObject() }
        val scannedAt = data.optLong("scannedAt", 0L)
        if (scannedAt <= 0L) {
            card("ОЖИДАЕМ ПЕРВОЕ СКАНИРОВАНИЕ", bodyText("Нажми «Сканировать». «ЛонгиУДНО» проверит ликвидные USDT-монеты, присутствующие на Binance Spot и Bybit Linear, затем отберёт резкие падения и сильные движения вверх."))
        } else {
            card("РЕЗУЛЬТАТ СКАНИРОВАНИЯ", bodyText(
                "Кандидатов в выборке: ${data.optInt("universeSize")} • разобрано: ${data.optInt("analyzed")}\n" +
                "Время: ${java.text.SimpleDateFormat("dd.MM HH:mm:ss", Locale.getDefault()).format(java.util.Date(scannedAt))} • данные публичных рынков"
            ), blue)
        }
        val error = data.optString("error")
        if (error.isNotBlank()) card("ПРЕДУПРЕЖДЕНИЕ", bodyText(error + "\nЕсли Binance недоступен в сети, повтори сканирование позже."), red)
        val candidates = data.optJSONArray("candidates") ?: org.json.JSONArray()
        if (candidates.length() == 0 && scannedAt > 0L && error.isBlank()) {
            card("ПОКА НЕТ ПОДХОДЯЩИХ КАНДИДАТОВ", bodyText("Это нормально: «ЛонгиУДНО» не будет придумывать сигналы, если данные неполные или фильтры не нашли подходящих монет."))
        }
        val groups = listOf(
            Triple("СИЛЬНЫЕ СИГНАЛЫ", "STRONG", green),
            Triple("РАЗВОРОТ ПОДТВЕРЖДАЕТСЯ", "CONFIRMING", blue),
            Triple("НАБЛЮДАЕМ", "OBSERVE", muted)
        )
        for ((title, statusKey, tint) in groups) {
            val matches = (0 until candidates.length()).mapNotNull { candidates.optJSONObject(it) }
                .filter { it.optString("status") == statusKey && (statusKey != "OBSERVE" || it.optString("kind") != "MOMENTUM_UP") }
            if (matches.isNotEmpty()) section(title)
            matches.forEach { item ->
                val symbol = item.optString("symbol")
                val kind = gudinaKindLabel(item.optString("kind"))
                val price = item.optDouble("price")
                val change = item.optDouble("change24h")
                val subtitle = "${"%.8f".format(Locale.US, price)} USDT • 24ч ${"%+.2f".format(Locale.US, change)}% • оценка ${item.optInt("score")}/100\n$kind • RSI ${"%.1f".format(Locale.US, item.optDouble("rsi"))}"
                signalCard(
                    symbol = symbol,
                    status = gudinaStatusLabel(statusKey),
                    subtitle = kind,
                    price = price,
                    change24h = change,
                    score = item.optInt("score"),
                    rsi = item.optDouble("rsi"),
                    volumeRatio = item.optDouble("volumeRatio"),
                    accent = tint
                ) { showGudinaDetail(item) }
            }
        }
        val upward = (0 until candidates.length()).mapNotNull { candidates.optJSONObject(it) }
            .filter { it.optString("kind") == "MOMENTUM_UP" }
        if (upward.isNotEmpty()) {
            section("СИЛЬНЫЕ ДВИЖЕНИЯ ВВЕРХ")
            upward.forEach { item ->
                val subtitle = "24ч ${"%+.2f".format(Locale.US, item.optDouble("change24h"))}% • объём x${"%.1f".format(Locale.US, item.optDouble("volumeRatio"))} • не догонять без нового сетапа"
                signalCard(
                    symbol = item.optString("symbol"), status = "ИМПУЛЬС", subtitle = "Сильное движение вверх • не догонять без нового сетапа",
                    price = item.optDouble("price"), change24h = item.optDouble("change24h"), score = item.optInt("score"),
                    rsi = item.optDouble("rsi"), volumeRatio = item.optDouble("volumeRatio"), accent = green
                ) { showGudinaDetail(item) }
            }
        }
        card("КАК ЧИТАТЬ РАДАР", bodyText(
            "«Наблюдаем» — только кандидат. «Разворот подтверждается» — появился откуп от локального минимума. «Сильный сигнал» — одновременно совпали структура 15m, поток покупок и приемлемый спред. Даже сильный сигнал не гарантирует рост."
        ))
    }

    private fun showGudinaDetail(item: org.json.JSONObject) {
        content.removeAllViews()
        val symbol = item.optString("symbol", "Монета")
        val status = gudinaStatusLabel(item.optString("status"))
        section(symbol, status + " • " + gudinaKindLabel(item.optString("kind")))
        val price = item.optDouble("price")
        card("ТЕКУЩИЕ ДАННЫЕ", bodyText(
            "Цена: ${"%.8f".format(Locale.US, price)} USDT\n" +
            "Изменение: 1ч ${"%+.2f".format(Locale.US, item.optDouble("change1h"))}% • 4ч ${"%+.2f".format(Locale.US, item.optDouble("change4h"))}% • 24ч ${"%+.2f".format(Locale.US, item.optDouble("change24h"))}%\n" +
            "Оценка доказательств: ${item.optInt("score")}/100 • RSI: ${"%.1f".format(Locale.US, item.optDouble("rsi"))}"
        ), blue)
        val closes = item.optJSONArray("closes") ?: org.json.JSONArray()
        val chartValues = (0 until closes.length()).map { closes.optDouble(it) }.filter { it > 0.0 }
        if (chartValues.size >= 2) card("ГРАФИК 5M • ЗАКРЫТЫЕ СВЕЧИ", priceChart(chartValues))
        val reasons = item.optJSONArray("reasons") ?: org.json.JSONArray()
        val reasonText = (0 until reasons.length()).map { "• " + reasons.optString(it) }.joinToString("\n")
        card("ПОЧЕМУ МОНЕТА ПОПАЛА В РАДАР", bodyText(reasonText.ifBlank { "Недостаточно подтверждающих факторов." }))
        val plannedQty = GudinaPlan.quantity(price)
        card("ПЛАН РУЧНОГО ВХОДА", bodyText(
            "Расчётный объём: $300 • ориентировочное количество: ${"%.6f".format(Locale.US, plannedQty)} монет.\n" +
            "Условие подтверждения: закрепление выше ${"%.8f".format(Locale.US, item.optDouble("confirmationPrice"))} USDT.\n" +
            "Уровень отмены сценария: ниже ${"%.8f".format(Locale.US, item.optDouble("invalidationPrice"))} USDT.\n" +
            "Это ориентиры для твоего ручного решения, а не команда на вход и не биржевой ордер."
        ), green)
        card("СЦЕНАРИИ ПОТЕНЦИАЛЬНОГО ДВИЖЕНИЯ", bodyText(
            "От текущей цены, если рынок даст отдельное подтверждение:\n" +
            "+10% → ${"%.8f".format(Locale.US, item.optDouble("target10"))} USDT\n" +
            "+30% → ${"%.8f".format(Locale.US, item.optDouble("target30"))} USDT\n" +
            "+50% → ${"%.8f".format(Locale.US, item.optDouble("target50"))} USDT\n" +
            "Это сценарные ориентиры, а не прогноз вероятности и не обещание доходности."
        ), blue)
        card("ЛИКВИДНОСТЬ И ДЕРИВАТИВЫ", bodyText(
            "Объём к среднему: x${"%.2f".format(Locale.US, item.optDouble("volumeRatio"))}\n" +
            "Изменение OI: ${"%+.2f".format(Locale.US, item.optDouble("openInterestChange"))}% • funding: ${"%.5f".format(Locale.US, item.optDouble("funding"))}\n" +
            "Дисбаланс стакана: ${"%+.2f".format(Locale.US, item.optDouble("bookImbalance"))} • поток сделок: ${"%+.2f".format(Locale.US, item.optDouble("tradeImbalance"))}\n" +
            "Спред: ${"%.3f".format(Locale.US, item.optDouble("spreadPct"))}%"
        ))
        card("ВАЖНО", bodyText(
            "Снижение открытого интереса может указывать на закрытие плечевых позиций, но само по себе не доказывает ликвидацию LONG. Публичный поток не показывает все позиции рынка. «ЛонгиУДНО» не отправляет ордера и не подключается к приватному API."
        ), red)
        content.addView(action("‹  НАЗАД К СПИСКУ") { showTab("ЛонгиУДНО") })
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
            val assets = item.optJSONArray("assets")?.let { a -> (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() } }.orEmpty()
            val impact = item.optString("impact", "Тональность не определена")
            val url = item.optString("url", "")
            val body = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(label("🇷🇺 ПЕРЕВОД НА РУССКИЙ", 10f, green, true))
                addView(label(title, 16f, white, true))
                addView(label(summary, 13f, Color.rgb(205, 215, 227)))
                addView(label("Оценка тональности: " + impact, 12f, if (item.optInt("sentimentScore") > 0) green else if (item.optInt("sentimentScore") < 0) red else muted, true))
                addView(label("Связанные активы: " + if (assets.isEmpty()) "не определены" else assets.joinToString(", "), 12f, blue))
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
        section("История сделок", "Каждая сделка отдельно: статус, сумма, вход, выход и финансовый результат")
        card("ДЕМО-СЧЁТ", account)
        val items = org.json.JSONArray(getSharedPreferences("paper", 0).getString("history", "[]"))
        val latestByTrade = linkedMapOf<String, org.json.JSONObject>()
        for (i in 0 until items.length()) {
            val trade = items.optJSONObject(i) ?: continue
            val key = listOf(
                trade.optString("symbol"),
                trade.optString("side"),
                "%.8f".format(Locale.US, trade.optDouble("entry")),
                "%.8f".format(Locale.US, trade.optDouble("qty"))
            ).joinToString("|")
            val previous = latestByTrade[key]
            if (previous == null || trade.optLong("time") >= previous.optLong("time")) latestByTrade[key] = trade
        }
        val trades = latestByTrade.values.sortedByDescending { it.optLong("time") }
        if (trades.isEmpty()) card("ИСТОРИЯ ПОКА ПУСТА", bodyText("Когда появятся виртуальные сделки, каждая будет доступна отдельной карточкой."))
        trades.forEach { trade ->
            val closed = trade.optString("event") == "CLOSE"
            val symbol = trade.optString("symbol", "—")
            val side = trade.optString("side", "—")
            val entry = trade.optDouble("entry")
            val exit = trade.optDouble("exit")
            val qty = trade.optDouble("qty")
            val notional = entry * qty
            val pnl = trade.optDouble("pnl")
            val status = when {
                !closed -> "В РАБОТЕ"
                pnl > 0.0000001 -> "УСПЕШНАЯ СДЕЛКА"
                pnl < -0.0000001 -> "УБЫТОЧНАЯ СДЕЛКА"
                else -> "ЗАКРЫТА В НОЛЬ"
            }
            val result = if (closed) {
                val pct = if (notional > 0) pnl / notional * 100.0 else 0.0
                (if (pnl > 0) "+" else "") + "%.2f".format(Locale.US, pnl) + " USDT (" +
                    (if (pct > 0) "+" else "") + "%.2f".format(Locale.US, pct) + "% от суммы позиции)"
            } else "Результат ещё не зафиксирован"
            val date = java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(java.util.Date(trade.optLong("time")))
            val title = "$status • $symbol • $side"
            val detail = "Сумма позиции: " + "%.2f".format(Locale.US, notional) + " USDT" +
                " | Количество: " + "%.6f".format(Locale.US, qty) +
                "\nВход: " + "%.6f".format(Locale.US, entry) +
                (if (closed) " | Выход: " + "%.6f".format(Locale.US, exit) else " | Ожидает закрытия") +
                "\nРезультат: $result\n$date • Нажмите, чтобы открыть подробный разбор и график"
            val tint = when {
                !closed -> blue
                pnl > 0.0000001 -> green
                pnl < -0.0000001 -> red
                else -> muted
            }
            clickableCard(title, detail, tint) { showTradeDetail(trade) }
        }
        section("ТЕСТИРОВАНИЕ СТРАТЕГИЙ")
        card("РЕЗУЛЬТАТЫ", tests)
    }

    private fun showDecisions() {
        section("Журнал решений AI", "Каждый сигнал — отдельная карточка с подробным разбором")
        val items = org.json.JSONArray(getSharedPreferences("paper", 0).getString("decisionLog", "[]"))
        if (items.length() == 0) card("ОЖИДАНИЕ СИГНАЛОВ", bodyText("После сканирования здесь появятся снимки рынка и объяснения алгоритма."))
        for (i in items.length() - 1 downTo 0) {
            val d = items.optJSONObject(i) ?: continue
            val date = java.text.SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()).format(java.util.Date(d.optLong("time")))
            val side = d.optString("side", "WAIT")
            clickableCard(d.optString("symbol") + " • " + side,
                date + " | Оценка " + d.optInt("score") + "/99 | RSI " + "%.1f".format(Locale.US, d.optDouble("rsi")) + "\\n" + d.optString("reason"),
                if (side == "LONG") green else if (side == "SHORT") red else blue) { showDecisionDetail(d) }
        }
        content.addView(action("↻  Обновить анализ и журнал") { refresh(true) })
    }

    private fun showRisk() {
        section("Риск-контроль", "Защита виртуального капитала")
        val prefs = getSharedPreferences("paper", MODE_PRIVATE)
        val tpPercent = prefs.getFloat("tpPercent", 5.0f)
        card("ТЕКУЩИЙ СЧЁТ", account)
        content.addView(marketRegimeCard(), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        content.addView(portfolioExposureCard(), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        card("TAKE PROFIT", bodyText(
            "Начальный SL −2%. При +3% стоп переносится на +2%; каждый следующий полный +1 п.п. роста пика повышает SL на +1 п.п. Лестница TP +5% / +7% и далее остаётся без изменений. " +
            "Позиция закрывается по защитному уровню на свежем WebSocket-тике."
        ), green)
        content.addView(action(if (kotlin.math.abs(tpPercent - 5.0f) < 0.001f) "✓ TAKE PROFIT 5% • АКТИВЕН" else "УСТАНОВИТЬ TAKE PROFIT 5%") {
            setTakeProfitPercent(5.0f)
        })
        card("STOP LOSS", bodyText("Начальный стоп: −2% от цены входа. При достижении +3% стоп переносится в прибыль на +2%; затем повышается на +1 п.п. за каждый следующий полный +1 п.п. роста пика. Стоп не отодвигается назад. Это виртуальное исполнение по поступающим публичным ценам, а не биржевой stop-order."), red)
        val lastRisk = try { org.json.JSONObject(prefs.getString("lastPortfolioRiskDecision", "{}") ?: "{}") } catch (_: Exception) { org.json.JSONObject() }
        val riskStatus = if (lastRisk.has("approved")) {
            val state = if (lastRisk.optBoolean("approved")) "ВХОД РАЗРЕШЁН" else "ВХОД ЗАБЛОКИРОВАН"
            "$state\\n${lastRisk.optString("reason")}\\nЭкспозиция после входа: $ ${"%.2f".format(Locale.US, lastRisk.optDouble("projectedExposureUsd"))} (${"%.1f".format(Locale.US, lastRisk.optDouble("projectedExposurePct"))}%)"
        } else "Проверка портфеля появится после первого подходящего сигнала."
        card("ПОСЛЕДНЯЯ ПРОВЕРКА ПОРТФЕЛЯ", bodyText(riskStatus), if (lastRisk.optBoolean("approved")) green else blue)
        card("ОСТАЛЬНЫЕ ОГРАНИЧЕНИЯ", bodyText("• Риск на сделку: максимум 0,25% виртуального баланса\n• Stop Loss: 2% движения цены\n• Максимальная экспозиция: 1x баланса\n• Дневной стоп: 1% реализованного PnL\n• До 3 одновременных позиций\n• Не более 10 входов в день\n• Пауза 30 минут после убытка\n• Остановка после 3 убытков подряд"))
        card("ОТКРЫТЫЕ ПОЗИЦИИ (ДО 3)", position)
        card("ВАЖНО", bodyText("Только деморежим. Реальные ордера на биржу не отправляются. Контроль TP/SL происходит при обновлении рыночных данных; при резком движении и задержке сети фактическая виртуальная цена выхода может отличаться от уровня стопа или цели."))
    }

    private fun setTakeProfitPercent(percent: Float) {
        val prefs = getSharedPreferences("paper", MODE_PRIVATE)
        try {
            val positions = org.json.JSONArray(prefs.getString("positions", "[]"))
            for (i in 0 until positions.length()) {
                val pos = positions.optJSONObject(i) ?: continue
                val entry = pos.optDouble("entry")
                if (entry > 0.0 && !pos.optBoolean("trailingActive", false)) {
                    pos.put("tp", DemoTradeConfig.takeProfitPrice(entry, pos.optString("side"), percent.toDouble()))
                }
            }
            prefs.edit().putFloat("tpPercent", percent).putString("positions", positions.toString()).apply()
        } catch (e: Exception) {
            Toast.makeText(this, "Не удалось обновить цели открытых позиций: ${e.message}", Toast.LENGTH_LONG).show()
            return
        }
        Toast.makeText(this, "Take Profit установлен: ${"%.1f".format(Locale.US, percent)}%", Toast.LENGTH_SHORT).show()
        showRisk()
        renderContent()
    }

    private fun migrateRiskProfile() {
        val prefs = getSharedPreferences("paper", MODE_PRIVATE)
        if (prefs.getInt("riskProfileVersion", 0) >= 3) return
        try {
            val positions = org.json.JSONArray(prefs.getString("positions", "[]"))
            for (i in 0 until positions.length()) {
                val pos = positions.optJSONObject(i) ?: continue
                val entry = pos.optDouble("entry")
                if (entry <= 0.0) continue
                val isLong = pos.optString("side") == "LONG"
                pos.put("sl", DemoTradeConfig.stopPrice(entry, if (isLong) "LONG" else "SHORT"))
                pos.put("sl", DemoTradeConfig.stopPrice(entry, if (isLong) "LONG" else "SHORT"))
                pos.put("tp", entry * if (isLong) 1.05 else 0.95)
            }
            prefs.edit()
                .putFloat("tpPercent", 5.0f)
                .putInt("riskProfileVersion", 3)
                .putString("positions", positions.toString())
                .apply()
        } catch (e: Exception) {
            Log.e("BybitAITrader", "Не удалось обновить профиль риска", e)
        }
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

    private fun showStreamDiagnostics() {
        section("STREAM DIAGNOSTICS", "Измерения на телефоне • скользящее окно 5 минут")
        val prefs = getSharedPreferences("paper", MODE_PRIVATE)
        val metrics = try { org.json.JSONObject(prefs.getString("streamDiagnostics", "{}") ?: "{}") }
            catch (_: Exception) { org.json.JSONObject() }
        val connected = BybitPublicStream.isConnected()
        val savedAge = metrics.optLong("lastMessageAgeMs", -1L)
        val snapshotAt = metrics.optLong("snapshotAtMs", 0L)
        val lastAge = if (savedAge >= 0L && snapshotAt > 0L) savedAge + (System.currentTimeMillis() - snapshotAt).coerceAtLeast(0L) else -1L
        val rtt = metrics.optJSONObject("rtt") ?: org.json.JSONObject()
        val lag = metrics.optJSONObject("eventLagApprox") ?: org.json.JSONObject()
        val processing = metrics.optJSONObject("processing") ?: org.json.JSONObject()
        val queueDelay = metrics.optJSONObject("queueDelay") ?: org.json.JSONObject()
        fun value(obj: org.json.JSONObject, key: String): String {
            val n = obj.optDouble(key, -1.0)
            return if (n < 0.0 || !n.isFinite()) "—" else "%.1f".format(Locale.US, n)
        }
        fun metricBlock(obj: org.json.JSONObject): String =
            "Среднее: ${value(obj, "avg")} ms\nP95: ${value(obj, "p95")} ms\nМаксимум: ${value(obj, "max")} ms • выборок: ${obj.optInt("count", 0)}"
        val statusColor = if (connected) green else red
        card(if (connected) "● BYBIT WEBSOCKET: CONNECTED" else "● BYBIT WEBSOCKET: DISCONNECTED",
            bodyText("Последнее сообщение: ${if (lastAge >= 0) "${lastAge} ms назад" else "пока нет данных"}\nПодписано инструментов: ${BybitPublicStream.activeSymbols().size}"),
            statusColor)
        card("PING / RTT", bodyText("Последний RTT: ${value(metrics, "lastRttMs")} ms\n${metricBlock(rtt)}"), blue)
        val clockSynced = metrics.optBoolean("clockSynced", false)
        val clockOffset = metrics.optDouble("serverClockOffsetMs", 0.0)
        val clockError = metrics.optDouble("clockUncertaintyMs", -1.0)
        card("ЗАДЕРЖКА СОБЫТИЯ БИРЖИ → ТЕЛЕФОН", bodyText(
            "${metricBlock(lag)}\nСинхронизация часов: ${if (clockSynced) "есть" else "нет"}" +
                (if (clockSynced) "\nСмещение часов Bybit − телефон: ${"%.1f".format(Locale.US, clockOffset)} ms • оценка погрешности ±${"%.1f".format(Locale.US, clockError)} ms" else "") +
                "\n\n" + if (clockSynced) "Значение рассчитано после коррекции часов по серверному времени Bybit; остаточная погрешность зависит от RTT запроса синхронизации." else "Синхронизация пока недоступна: задержка считается без коррекции часов и не является точной сетевой задержкой."
        ), bybitGold)
        card("ОЧЕРЕДЬ ВХОДЯЩИХ СООБЩЕНИЙ", bodyText(metricBlock(queueDelay)), bybitGold)
        card("ВРЕМЯ ОБРАБОТКИ В ПРИЛОЖЕНИИ", bodyText(metricBlock(processing)), violet)
        card("СТАБИЛЬНОСТЬ СОЕДИНЕНИЯ", bodyText(
            "Сообщений получено: ${metrics.optLong("messages")}\nТекущая скорость потока: ${"%.1f".format(Locale.US, metrics.optDouble("messagesPerSecond"))} сообщ./сек.\nОшибок разбора: ${metrics.optLong("malformed")}\nПереподключений: ${metrics.optLong("reconnects")}\nДоступность сессии: ${if (metrics.optDouble("uptimePercent", -1.0) >= 0.0) "%.2f".format(Locale.US, metrics.optDouble("uptimePercent")) + "%" else "сбор статистики"}\nСуммарный простой: ${"%.1f".format(Locale.US, metrics.optDouble("disconnectSeconds"))} сек."
        ), green)
        val books = try { org.json.JSONObject(prefs.getString("liveOrderBookMetrics", "{}") ?: "{}") } catch (_: Exception) { org.json.JSONObject() }
        val now = System.currentTimeMillis()
        var freshBooks = 0
        var seenBooks = 0
        val symbols = BybitPublicStream.activeSymbols()
        symbols.forEach { symbol ->
            val book = books.optJSONObject(symbol) ?: return@forEach
            seenBooks++
            val age = now - book.optLong("updatedAt", 0L)
            if (age in 0..5_000L) freshBooks++
        }
        card("СВЕЖЕСТЬ СТАКАНА", bodyText(
            "Свежие стаканы (до 5 сек): $freshBooks / ${symbols.size}\nПолучены ранее: $seenBooks\nДоля свежих среди полученных: ${if (seenBooks > 0) "%.1f".format(Locale.US, freshBooks * 100.0 / seenBooks) else "—"}%"
        ), if (freshBooks > 0) green else red)
        card("BINANCE", bodyText("В текущей сборке отдельный Binance WebSocket-поток не обнаружен. Поэтому сравнение Bybit ↔ Binance не показывается, чтобы не выдавать REST-резерв или отсутствие потока за параллельный realtime-канал."), muted)
        content.addView(action("↻  Обновить показатели") { showTab("Диагностика сети") })
    }

    private fun showTrendFollowing() {
        section("ТОРГОВЛЯ ПО ТРЕНДУ", "BTC определяет направление новых демо-входов • обновление в фоне")
        val snapshot = TrendFollowingEngine.read(this)
        val fresh = TrendFollowingEngine.isFresh(snapshot)
        val directionColor = when {
            !fresh || snapshot.direction == "WAIT" -> muted
            snapshot.direction == "LONG" -> green
            else -> red
        }
        val directionTitle = when {
            !fresh -> "НЕТ СВЕЖЕГО ПОДТВЕРЖДЕНИЯ"
            snapshot.direction == "LONG" -> "BTC TREND • LONG"
            snapshot.direction == "SHORT" -> "BTC TREND • SHORT"
            else -> "BTC TREND • WAIT"
        }
        card(directionTitle, bodyText(
            "Сила модели: ${snapshot.strength}/100\nBTC: ${if (snapshot.price > 0.0) String.format(Locale.US, "%.2f", snapshot.price) else "—"}\nRSI 15м: ${if (snapshot.rsi15 > 0.0) String.format(Locale.US, "%.1f", snapshot.rsi15) else "—"}\nПоследнее обновление: ${if (snapshot.updatedAt > 0L) java.text.SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(java.util.Date(snapshot.updatedAt)) else "нет данных"}\n\n${snapshot.reason}" +
                (if (snapshot.error.isNotBlank()) "\n\nОшибка обновления: ${snapshot.error}" else "")
        ), directionColor)
        card("ПОДТВЕРЖДЕНИЕ ТАЙМФРЕЙМОВ", bodyText(
            "15м EMA9 / EMA21: ${String.format(Locale.US, "%.2f", snapshot.ema15Fast)} / ${String.format(Locale.US, "%.2f", snapshot.ema15Slow)}\n" +
            "1ч EMA9 / EMA21: ${String.format(Locale.US, "%.2f", snapshot.ema1hFast)} / ${String.format(Locale.US, "%.2f", snapshot.ema1hSlow)}\n" +
            "4ч EMA9 / EMA21: ${String.format(Locale.US, "%.2f", snapshot.ema4hFast)} / ${String.format(Locale.US, "%.2f", snapshot.ema4hSlow)}"
        ), blue)
        card("КАК ФИЛЬТРУЮТСЯ ВХОДЫ", bodyText(
            "BTC LONG: новые лонги получают приоритет, SHORT-входы не открываются.\n" +
            "BTC SHORT: сканер ищет альткоины с EMA9 ниже EMA21, отрицательным импульсом, подтверждением объёма и свежими стаканом/потоком.\n" +
            "BTC WAIT или устаревшие данные: новые входы не открываются. Уже открытые позиции продолжают сопровождаться по своим SL/TP."
        ), bybitGold)
        card("ФОНОВЫЙ РЕЖИМ", bodyText(
            "BTC-анализ запускается вместе с общим фоновым сканированием рынка примерно раз в минуту, пока Android разрешает работу сервиса. При системных ограничениях Android резервный WorkManager выполняет сканирование реже."
        ), green)
        content.addView(action("↻  Обновить анализ BTC") {
            status.text = "Обновляю тренд Bitcoin…"
            executor.execute {
                TrendFollowingEngine.refresh(this)
                runOnUiThread { if (!isFinishing && !isDestroyed) showTab("Торговля по тренду") }
            }
        })
    }

    private fun showImpulseStatistics() {
        val report = ImpulseStatisticsEngine.read(this)
        val coins = report.optJSONArray("coins") ?: org.json.JSONArray()
        val updatedAt = report.optLong("updatedAt", 0L)
        section("СКАНЕР ИМПУЛЬСОВ • TOP 30", "Bybit USDT perpetual • альткоины без крупных benchmark-монет • свечи 5 минут")
        val stamp = if (updatedAt > 0L) java.text.SimpleDateFormat("dd.MM HH:mm:ss", Locale.getDefault()).format(java.util.Date(updatedAt)) else "ещё не запускался"
        card("СТАТУС И ВЫБОРКА", bodyText(
            "Обновлено: $stamp\nМонет в выборке: ${report.optInt("universeSize", 0)} • успешно разобрано: ${report.optInt("analyzed", 0)}\nИстория: около ${"%.1f".format(Locale.US, report.optDouble("sampleDays", 0.0))} дней на монету\nПредполагаемые суммарные издержки сделки туда-обратно: ${"%.2f".format(Locale.US, report.optDouble("assumedRoundTripCostPct", 0.20))}%"
        ), violet)
        content.addView(action("↻  ЗАПУСТИТЬ / ОБНОВИТЬ АНАЛИЗ TOP 30") {
            status.text = "Сканер импульсов: загружаю 5-минутную историю Bybit…"
            executor.execute {
                val result = try { ImpulseStatisticsEngine.scan(this, true) }
                    catch (e: Exception) { org.json.JSONObject().put("error", e.message ?: "Неизвестная ошибка") }
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        val error = result.optString("error")
                        if (error.isNotBlank()) Toast.makeText(this, "Сканер: $error", Toast.LENGTH_LONG).show()
                        else status.text = "TOP 30: проанализировано ${result.optInt("analyzed")} монет"
                        showTab("Сканер импульсов TOP 30")
                    }
                }
            }
        })
        if (coins.length() == 0) {
            card("ОЖИДАНИЕ ПЕРВОГО ЗАПУСКА", bodyText(
                "Нажми кнопку выше после того, как основной сканер загрузит список TOP-200. Модуль возьмёт 30 самых активных подходящих альткоинов по обороту 24ч и скачает до 1000 закрытых 5-минутных свечей на каждую монету."
            ), blue)
        }
        for (i in 0 until coins.length()) {
            val coin = coins.optJSONObject(i) ?: continue
            val up = coin.optJSONObject("up") ?: org.json.JSONObject()
            val down = coin.optJSONObject("down") ?: org.json.JSONObject()
            val symbol = coin.optString("symbol")
            val body = bodyText(
                "ОБОРОТ 24ч: ${"%.1f".format(Locale.US, coin.optDouble("turnover24h") / 1_000_000.0)} млн • спред сейчас: ${"%.3f".format(Locale.US, coin.optDouble("spreadPct"))}%\n" +
                "ИМПУЛЬС ВВЕРХ: медиана +${"%.2f".format(Locale.US, up.optDouble("medianImpulse"))}% • среднее +${"%.2f".format(Locale.US, up.optDouble("avgImpulse"))}% • событий ${up.optInt("count")}\n" +
                "ОТКАТ ПОСЛЕ РОСТА: медиана ${"%.2f".format(Locale.US, up.optDouble("medianRetrace"))}% • пик примерно за ${"%.0f".format(Locale.US, up.optDouble("medianMinutesToPeak"))} мин\n" +
                "ИМПУЛЬС ВНИЗ: медиана −${"%.2f".format(Locale.US, down.optDouble("medianImpulse"))}% • среднее −${"%.2f".format(Locale.US, down.optDouble("avgImpulse"))}% • событий ${down.optInt("count")}\n" +
                "ОТСКОК ПОСЛЕ ПАДЕНИЯ: медиана ${"%.2f".format(Locale.US, down.optDouble("medianRetrace"))}% • дно примерно за ${"%.0f".format(Locale.US, down.optDouble("medianMinutesToPeak"))} мин\n" +
                "МОДЕЛЬНЫЙ ЗАБОР: LONG до +${"%.2f".format(Locale.US, up.optDouble("estimatedConservativeNetCapture"))}% • SHORT до +${"%.2f".format(Locale.US, down.optDouble("estimatedConservativeNetCapture"))}% после заложенных издержек"
            )
            card("${i + 1}. $symbol • ${coin.optInt("bars")} свечей", body, if (up.optDouble("medianImpulse") >= down.optDouble("medianImpulse")) green else red)
        }
        card("КАК ЧИТАТЬ РЕЗУЛЬТАТ", bodyText(
            "Импульс — историческое движение от локального экстремума до максимума/минимума в следующих 6 свечах. Откат — обратное движение после найденного пика/дна. События прореживаются, чтобы не считать каждую соседнюю свечу отдельным импульсом. Модельный «забор» равен 45% медианного импульса минус условные 0,20% суммарных комиссий/проскальзывания. Это ориентир для проверки, а не проверенный доход стратегии: вход в реальном времени и порядок касания TP/SL здесь ещё не моделируются."
        ), bybitGold)
        card("ОГРАНИЧЕНИЯ ВЫБОРКИ", bodyText(
            report.optString("method", "Данные появятся после первого запуска.") + "\nМодуль анализирует закрытые 5м свечи, максимум 1000 баров на монету (примерно 3,5 дня). Для статистически устойчивого вывода нужно накапливать историю и отдельно провести последовательный тест входов/выходов с фактической комиссией аккаунта."
        ), muted)
        content.addView(action("‹  НАЗАД В МЕНЮ") { showTab("Меню") })
    }

    private fun showSettings() {
        section("Настройки и информация", "Источники данных и ограничения")
        card("ИСТОЧНИКИ", bodyText("Бесплатные публичные данные Bybit и RSS. Частный API-ключ не требуется."))
        card("ВОЗМОЖНОСТИ", bodyText("Подключены технические сигналы, тестирование стратегий, новостной индекс и радар новых листингов/резких движений."))
        card("ЧТО ЕЩЁ НЕ ПОДКЛЮЧЕНО", bodyText("Графики TradingView, лидерборд публичных трейдеров и облачная LLM-модель. Order Flow LIVE и локальный AI Sentinel работают на публичных данных и статистике демо-журнала."))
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
                } catch (error: Exception) {
                    Log.e("BybitAITrader", "Ошибка обновления рынка", error)
                    val details = (error.message ?: error.javaClass.simpleName).replace(Regex("\\s+"), " ").take(180)
                    if (!isFinishing && !isDestroyed) runOnUiThread {
                        if (!isFinishing && !isDestroyed) { status.text = "Ошибка рынка: $details"; render() }
                    }
                } finally { scanInProgress.set(false) }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) { scanInProgress.set(false) }
    }

    private fun render() = safeUi("Обновление данных на экране") { renderContent() }

    private fun renderContent() {
        val p = getSharedPreferences("paper", 0)
        val balance = p.getFloat("balance", 3000f)
        val daily = p.getFloat("daily", 0f)
        val trades = p.getInt("trades", 0)
        val livePositionsForPnl = org.json.JSONArray(p.getString("positions", "[]"))
        var liveUnrealized = 0.0
        var liveExposure = 0.0
        for (i in 0 until livePositionsForPnl.length()) {
            val item = livePositionsForPnl.optJSONObject(i) ?: continue
            val entryPrice = item.optDouble("entry")
            val markPrice = item.optDouble("markPrice", entryPrice)
            val notional = item.optDouble("notional", 300.0).takeIf { it > 0.0 } ?: 300.0
            if (entryPrice > 0.0 && markPrice > 0.0) liveUnrealized += notional * (markPrice / entryPrice - 1.0)
            liveExposure += notional
        }
        val unrealizedSign = if (liveUnrealized >= 0.0) "+" else "−"
        account.text = "Баланс: $ ${"%.2f".format(Locale.US, balance)}   •   Сегодня: $ ${"%.2f".format(Locale.US, daily)}   •   Открытый P/L: $unrealizedSign$ ${"%.2f".format(Locale.US, kotlin.math.abs(liveUnrealized))}   •   Входов: $trades"
        val openPositions = org.json.JSONArray(p.getString("positions", "[]"))
        var floatingPnl = 0.0
        var floatingNotional = 0.0
        val positionLines = (0 until openPositions.length()).mapNotNull { i ->
            openPositions.optJSONObject(i)?.let { j ->
                val entryPrice = j.optDouble("entry")
                val markPrice = j.optDouble("markPrice", entryPrice)
                val notional = j.optDouble("notional", 300.0).takeIf { it > 0.0 } ?: 300.0
                val gainPct = if (entryPrice > 0.0 && markPrice > 0.0) (markPrice / entryPrice - 1.0) * 100.0 else 0.0
                val pnlUsd = notional * gainPct / 100.0
                floatingPnl += pnlUsd
                floatingNotional += notional
                val sign = if (gainPct >= 0.0) "+" else ""
                "${i + 1}. ${j.optString("side")}  ${j.optString("sym")}\n" +
                    "Вход: ${"%.8f".format(Locale.US, entryPrice)} • Текущая: ${"%.8f".format(Locale.US, markPrice)}\n" +
                    "P/L: $sign${"%.2f".format(Locale.US, gainPct)}%  |  ${if (pnlUsd >= 0) "+" else "−"}${"%.2f".format(Locale.US, kotlin.math.abs(pnlUsd))}\n" +
                    "SL: ${"%.8g".format(Locale.US, j.optDouble("sl"))} • TP-ориентир: ${"%.8g".format(Locale.US, j.optDouble("tp"))} • трейлинг: ${if (j.optBoolean("trailingActive", false)) "шаг ${j.optInt("trailingStep")}" else "ожидает +5%"}"
            }
        }
        position.text = if (positionLines.isEmpty()) "Открытых позиций нет" else
            positionLines.joinToString("\n\n") + "\n\nПЛАВАЮЩИЙ РЕЗУЛЬТАТ: " +
                (if (floatingPnl >= 0) "+" else "−") + "$" + "%.2f".format(Locale.US, kotlin.math.abs(floatingPnl)) +
                " (" + (if (floatingNotional > 0.0 && floatingPnl >= 0) "+" else "") +
                "%.2f".format(Locale.US, if (floatingNotional > 0.0) floatingPnl / floatingNotional * 100.0 else 0.0) + "%)"
        signals.text = p.getString("signals", "Пока нет сигналов") ?: ""
        news.text = "Новостной индекс: ${p.getInt("newsScore", 0)}\n" + (p.getString("news", "Новостей пока нет") ?: "")
        tests.text = p.getString("backtest", "Исторический тест ещё не готов") ?: ""
        val history = org.json.JSONArray(p.getString("history", "[]"))
        val lines = mutableListOf<String>()
        for (i in history.length() - 1 downTo 0) {
            val x = history.optJSONObject(i) ?: continue
            val realizedPct = x.optDouble("pnlPct", x.optDouble("exitPct", 0.0))
            val realizedPnl = x.optDouble("pnl")
            lines.add("${if (x.optString("event") == "CLOSE") "ДЕМО ВЫХОД" else x.optString("event")}  ${x.optString("symbol")}  ${x.optString("side")}\nЦена входа: ${"%.5f".format(Locale.US, x.optDouble("entry"))}" +
                (if (x.optString("event") == "CLOSE") " • Выход: ${"%.5f".format(Locale.US, x.optDouble("exit"))}" else "") +
                " • ${x.optString("reason")}\nРезультат: ${if (realizedPnl >= 0) "+" else "−"}${"%.2f".format(Locale.US, kotlin.math.abs(realizedPnl))} (${if (realizedPct >= 0) "+" else ""}${"%.2f".format(Locale.US, realizedPct)}%)")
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
        if (content.childCount > 0) {
            val savedScroll = if (::mainScroll.isInitialized) mainScroll.scrollY else 0
            showTab(currentTab)
            if (::mainScroll.isInitialized) mainScroll.post { mainScroll.scrollTo(0, savedScroll) }
        }
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() { if (currentTab != "Меню") showTab("Меню") else super.onBackPressed() }

    override fun onStart() {
        super.onStart()
        handler.removeCallbacks(loop)
        handler.postDelayed(loop, 2_000L)
    }

    override fun onStop() {
        handler.removeCallbacks(loop)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        // A dataSync foreground service can be stopped by Android's time limits.
        // Re-request it whenever the user brings the app back to the foreground.
        try {
            val serviceIntent = android.content.Intent(this, MarketForegroundService::class.java)
            if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(serviceIntent) else startService(serviceIntent)
        } catch (e: Exception) {
            Log.e("BybitAITrader", "Не удалось восстановить фоновый сервис при возврате в приложение", e)
        }
        if (::content.isInitialized) render()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        executor.shutdownNow()
        super.onDestroy()
    }
}
