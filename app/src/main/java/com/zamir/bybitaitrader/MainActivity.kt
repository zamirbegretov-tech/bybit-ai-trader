package com.zamir.bybitaitrader
import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.graphics.Color
import android.widget.*
import androidx.work.*
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
class MainActivity:Activity(){
 private val executor=Executors.newSingleThreadExecutor();private val handler=Handler(Looper.getMainLooper())
 private lateinit var status:TextView;private lateinit var account:TextView;private lateinit var position:TextView;private lateinit var signals:TextView;private lateinit var news:TextView;private lateinit var tests:TextView;private lateinit var journal:TextView
 private val loop=object:Runnable{override fun run(){refresh(false);handler.postDelayed(this,60_000)}}
 override fun onCreate(b:Bundle?){super.onCreate(b);val req=PeriodicWorkRequestBuilder<MarketWorker>(15,TimeUnit.MINUTES).setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build();WorkManager.getInstance(this).enqueueUniquePeriodicWork("bybit-scanner",ExistingPeriodicWorkPolicy.KEEP,req);ui();refresh(true);handler.postDelayed(loop,60_000)}
 private fun text(t:String="",size:Float=14f,color:Int=Color.LTGRAY)=TextView(this).apply{text=t;textSize=size;setTextColor(color);setPadding(0,6,0,6)}
 private fun ui(){val root=LinearLayout(this).apply{orientation=1;setPadding(18,20,18,24);setBackgroundColor(Color.rgb(10,14,22))};root.addView(text("BYBIT AUTONOMOUS DEMO",25f,Color.WHITE));root.addView(text("USDT perpetual • новости • тестирование стратегий"));status=text("Подключение…",14f,Color.GREEN);root.addView(status);account=text("",18f,Color.WHITE);root.addView(account);position=text();root.addView(position);root.addView(Button(this).apply{text="Обновить рынок";setOnClickListener{refresh(true)}});root.addView(text("СИГНАЛЫ РЫНКА",19f,Color.WHITE));signals=text();root.addView(signals);root.addView(text("КРИПТОНОВОСТИ",19f,Color.WHITE));news=text();root.addView(news);root.addView(text("ИСТОРИЧЕСКИЙ ТЕСТ EMA 9/21",19f,Color.WHITE));tests=text();root.addView(tests);root.addView(text("ЖУРНАЛ ДЕМО-СДЕЛОК",19f,Color.WHITE));journal=text();root.addView(journal);root.addView(text("ТОЛЬКО ВИРТУАЛЬНЫЕ СДЕЛКИ — реальные ордера отключены. Бесплатные источники: Bybit public market API и RSS. Риск на сделку 0,25%; экспозиция не выше 1x виртуального баланса; дневной стоп 1%; пауза 30 минут после убытка; остановка после 3 убытков подряд; максимум 10 входов/день. Сканирование Android в фоне может задерживаться. Новости — ключевые слова, стратегии — правила, не нейросеть. Лидерборд трейдеров и настоящий LLM пока не подключены. Бэктест упрощённый и не гарантирует будущую доходность.",12f,Color.GRAY));setContentView(ScrollView(this).apply{addView(root)})}
 private fun refresh(show:Boolean){if(show)status.text="Сканирую все ликвидные USDT-контракты…";executor.execute{try{val s=MarketEngine.scan(this);runOnUiThread{status.text=s;render()}}catch(e:Exception){runOnUiThread{status.text="Ошибка: ${e.message}";render()}}}}
 private fun render(){val p=getSharedPreferences("paper",0);val b=p.getFloat("balance",1000f);val d=p.getFloat("daily",0f);val tr=p.getInt("trades",0);account.text="Демо-баланс: $ ${"%.2f".format(Locale.US,b)} • сегодня: $ ${"%.2f".format(Locale.US,d)} • входов: $tr";val raw=p.getString("pos","")?:"";position.text=if(raw.isBlank())"Открытая позиция: нет" else try{val j=org.json.JSONObject(raw);"Демо: ${j.optString("side")} ${j.optString("sym")} • вход ${j.optDouble("entry")} • SL ${j.optDouble("sl")} • TP ${j.optDouble("tp")}"}catch(e:Exception){"Демо-позиция"};signals.text=p.getString("signals","Нет данных")?:"";news.text="Новостной индекс: ${p.getInt("newsScore",0)}\n"+(p.getString("news","Нет новостей")?:"");tests.text=p.getString("backtest","Нет данных")?: "";val h=org.json.JSONArray(p.getString("history","[]"));val lines=mutableListOf<String>();for(i in h.length()-1 downTo 0){val x=h.optJSONObject(i)?:continue;lines.add("${x.optString("event")} ${x.optString("symbol")} ${x.optString("side")} • ${"%.4f".format(Locale.US,x.optDouble("entry"))} • ${x.optString("reason")} • PnL ${"%.2f".format(Locale.US,x.optDouble("pnl"))}");if(lines.size>=8)break};journal.text=if(lines.isEmpty())"Пока нет сделок" else lines.joinToString("\n")}
 override fun onResume(){super.onResume();render()};override fun onDestroy(){handler.removeCallbacks(loop);executor.shutdownNow();super.onDestroy()}
}
