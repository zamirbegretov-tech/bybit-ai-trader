package com.zamir.bybitaitrader

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.widget.*
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private data class Signal(val symbol:String,val price:Double,val change:Double,val rsi:Double,val fast:Double,val slow:Double,val atr:Double,val side:String,val score:Int)
private data class Position(val symbol:String,val side:String,val entry:Double,val stop:Double,val target:Double,val qty:Double)

class MainActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var status:TextView
    private lateinit var summary:TextView
    private lateinit var positionView:TextView
    private lateinit var signalsView:TextView
    private lateinit var paperButton:Button
    private var paperEnabled=false
    private var balance=1000.0
    private var dailyPnl=0.0
    private var tradesToday=0
    private var dayKey=""
    private var position:Position?=null

    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        refresh()
    }

    private fun buildUi() {
        val root=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(10,14,22))
            setPadding(20,24,20,20)
        }
        root.addView(label("BYBIT AI TRADER",25f,Color.WHITE))
        root.addView(label("USDT Perpetual • 15m • демо-режим",14f,Color.LTGRAY))
        status=label("Подключение к Bybit…",14f,Color.rgb(80,200,150))
        status.setPadding(0,18,0,8); root.addView(status)
        summary=label("",18f,Color.WHITE); root.addView(summary)
        positionView=label("",14f,Color.LTGRAY); positionView.setPadding(0,8,0,8); root.addView(positionView)
        paperButton=Button(this).apply {
            text="Включить демо-торговлю"
            setOnClickListener {
                paperEnabled=!paperEnabled
                text=if(paperEnabled) "Остановить демо-торговлю" else "Включить демо-торговлю"
                updateSummary()
            }
        }
        root.addView(paperButton)
        root.addView(Button(this).apply { text="Обновить рынок"; setOnClickListener { refresh() } })
        val title=label("Сканер рынка",20f,Color.WHITE); title.setPadding(0,18,0,8); root.addView(title)
        signalsView=label("Загружаю котировки…",14f,Color.LTGRAY); root.addView(signalsView)
        val warning=label("Защита демо-режима: риск 0,25% на сделку • дневной стоп 1% • максимум 10 входов в день • одна позиция одновременно. Приложение не отправляет реальные ордера. Сигналы не гарантируют прибыль.",12f,Color.rgb(170,180,195))
        warning.setPadding(0,22,0,0); root.addView(warning)
        setContentView(ScrollView(this).apply { addView(root) })
        updateSummary()
    }

    private fun label(s:String,size:Float,color:Int)=TextView(this).apply {
        text=s; textSize=size; setTextColor(color)
    }

    private fun refresh() {
        status.text="Получаю публичные данные Bybit…"
        signalsView.text="Сканирую до 10 наиболее ликвидных USDT-контрактов…"
        worker.execute {
            try {
                val tickers=getJson("https://api.bybit.com/v5/market/tickers?category=linear")
                    .getJSONObject("result").getJSONArray("list")
                val candidates=(0 until tickers.length()).mapNotNull { i ->
                    val t=tickers.getJSONObject(i)
                    val sym=t.optString("symbol")
                    val turnover=t.optString("turnover24h").toDoubleOrNull() ?: 0.0
                    if(sym.endsWith("USDT") && turnover>5_000_000.0)
                        Triple(sym,turnover,t.optString("price24hPcnt").toDoubleOrNull() ?: 0.0)
                    else null
                }.sortedByDescending { it.second }.take(10)
                val found=candidates.mapNotNull { c -> try { analyze(c.first,c.third) } catch(_:Exception){ null } }
                    .sortedByDescending { it.score }
                runOnUiThread {
                    status.text="Bybit подключён • ${found.size} рынков • обновлено сейчас"
                    render(found)
                    if(paperEnabled) processPaper(found)
                    updateSummary()
                }
            } catch(e:Exception) {
                runOnUiThread {
                    status.text="Ошибка: ${e.message ?: "нет соединения"}"
                    signalsView.text="Не удалось загрузить данные. Проверь интернет и повтори."
                }
            }
        }
    }

    private fun getJson(address:String):JSONObject {
        val c=URL(address).openConnection() as HttpURLConnection
        c.requestMethod="GET"; c.connectTimeout=12000; c.readTimeout=12000
        c.setRequestProperty("User-Agent","BybitAiTrader-Android/0.1")
        try {
            val body=c.inputStream.bufferedReader().use { it.readText() }
            val j=JSONObject(body)
            if(j.optInt("retCode",-1)!=0) throw IllegalStateException(j.optString("retMsg","Bybit API error"))
            return j
        } finally { c.disconnect() }
    }

    private fun analyze(symbol:String,change:Double):Signal {
        val j=getJson("https://api.bybit.com/v5/market/kline?category=linear&symbol=$symbol&interval=15&limit=100")
        val rows=j.getJSONObject("result").getJSONArray("list")
        val closes=mutableListOf<Double>(); val highs=mutableListOf<Double>(); val lows=mutableListOf<Double>()
        for(i in rows.length()-1 downTo 0) {
            val row=rows.getJSONArray(i)
            closes.add(row.getString(4).toDouble()); highs.add(row.getString(2).toDouble()); lows.add(row.getString(3).toDouble())
        }
        if(closes.size<30) throw IllegalStateException("Недостаточно свечей")
        val f=ema(closes,9); val s=ema(closes,21); val r=rsi(closes,14); val a=atr(highs,lows,closes,14)
        val side=when { f>s && r in 48.0..68.0 -> "LONG"; f<s && r in 32.0..52.0 -> "SHORT"; else -> "ОЖИДАНИЕ" }
        val strength=if(closes.last()>0) min(30.0,abs(f-s)/closes.last()*1500.0) else 0.0
        val score=(50+strength+abs(r-50)*0.35).toInt().coerceIn(0,99)
        return Signal(symbol,closes.last(),change*100,r,f,s,a,side,score)
    }

    private fun ema(v:List<Double>,p:Int):Double {
        val k=2.0/(p+1.0); var x=v.take(p).average()
        for(n in v.drop(p)) x=n*k+x*(1-k)
        return x
    }
    private fun rsi(v:List<Double>,p:Int):Double {
        var g=0.0; var l=0.0
        for(i in v.size-p until v.size) { val d=v[i]-v[i-1]; if(d>0) g+=d else l-=d }
        if(l==0.0) return 100.0
        val rs=(g/p)/(l/p); return 100.0-100.0/(1.0+rs)
    }
    private fun atr(h:List<Double>,l:List<Double>,c:List<Double>,p:Int):Double {
        val tr=(1 until h.size).map { i -> max(h[i]-l[i],max(abs(h[i]-c[i-1]),abs(l[i]-c[i-1]))) }
        return tr.takeLast(p).average()
    }

    private fun processPaper(list:List<Signal>) {
        val today=java.text.SimpleDateFormat("yyyy-MM-dd",java.util.Locale.US).format(java.util.Date())
        if(today!=dayKey) { dayKey=today; dailyPnl=0.0; tradesToday=0 }
        val old=position
        if(old!=null) {
            val m=list.firstOrNull { it.symbol==old.symbol }
            if(m!=null) {
                val exit=when {
                    old.side=="LONG" && m.price<=old.stop -> old.stop
                    old.side=="LONG" && m.price>=old.target -> old.target
                    old.side=="SHORT" && m.price>=old.stop -> old.stop
                    old.side=="SHORT" && m.price<=old.target -> old.target
                    else -> null
                }
                if(exit!=null) {
                    val pnl=if(old.side=="LONG") (exit-old.entry)*old.qty else (old.entry-exit)*old.qty
                    balance+=pnl; dailyPnl+=pnl; position=null
                }
            }
        }
        if(position==null && dailyPnl > -10.0 && tradesToday<10) {
            val pick=list.firstOrNull { it.side!="ОЖИДАНИЕ" && it.score>=65 && it.atr>0 }
            if(pick!=null) {
                val risk=balance*0.0025; val distance=pick.atr*1.5; val qty=if(distance>0) risk/distance else 0.0
                if(qty*pick.price<=balance) {
                    val stop=if(pick.side=="LONG") pick.price-distance else pick.price+distance
                    val target=if(pick.side=="LONG") pick.price+distance*2 else pick.price-distance*2
                    position=Position(pick.symbol,pick.side,pick.price,stop,target,qty); tradesToday++
                }
            }
        }
    }

    private fun render(list:List<Signal>) {
        if(list.isEmpty()) { signalsView.text="Нет результатов. Возможен временный лимит API или отсутствие подходящих рынков."; return }
        signalsView.text=list.joinToString("\n\n") { s ->
            val tag=if(s.side=="LONG") "▲ LONG" else if(s.side=="SHORT") "▼ SHORT" else "• WAIT"
            "${s.symbol}   $tag\nЦена: ${fmt(s.price)}   24ч: ${"%.2f".format(s.change)}%\nRSI: ${"%.1f".format(s.rsi)}   EMA9/21: ${fmt(s.fast)} / ${fmt(s.slow)}\nОценка алгоритма: ${s.score}/99"
        }
    }
    private fun updateSummary() {
        summary.text="Демо-баланс: $ ${"%.2f".format(balance)}   Сегодня: $ ${"%.2f".format(dailyPnl)}"
        val p=position
        positionView.text=if(p==null) "Открытая демо-позиция: нет • Сделок сегодня: $tradesToday"
        else "Демо: ${p.side} ${p.symbol}\nВход ${fmt(p.entry)} • SL ${fmt(p.stop)} • TP ${fmt(p.target)}\nСделок сегодня: $tradesToday"
    }
    private fun fmt(v:Double)=if(v>=100) "%.3f".format(v) else "%.6f".format(v)

    override fun onDestroy() { worker.shutdownNow(); super.onDestroy() }
}
