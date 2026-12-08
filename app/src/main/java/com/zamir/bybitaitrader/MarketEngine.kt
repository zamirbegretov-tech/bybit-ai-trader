package com.zamir.bybitaitrader
import android.content.Context
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParserFactory
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.text.SimpleDateFormat
import java.util.Date
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class Signal(val symbol:String,val price:Double,val rsi:Double,val atr:Double,val side:String,val score:Int,val closes:List<Double>)
object MarketEngine {
 // Global Bybit accounts (including accounts registered on the international site).
 // Do not infer the account's API region from the phone's VPN/IP location.
 private fun apiHosts():List<String> =
  // api.bytick.com is tried first because the user's network receives a CloudFront country block on api.bybit.com.
  // Keep the standard hostname as fallback for networks where it is reachable.
  listOf("https://api.bytick.com","https://api.bybit.com")
 private fun get(u:String):String {
  val isBybit=u.startsWith("https://api.bybit.com")
  val path=if(isBybit) u.removePrefix("https://api.bybit.com") else ""
  val urls=if(isBybit) apiHosts().map{it+path} else listOf(u)
  var lastError:Exception?=null
  for(endpoint in urls){
   var retryOnNextHost=false
   for(attempt in 0..1){
    var c:HttpURLConnection?=null
    try{
     c=URL(endpoint).openConnection() as HttpURLConnection
     c.connectTimeout=10000
     c.readTimeout=16000
     c.requestMethod="GET"
     c.instanceFollowRedirects=true
     c.setRequestProperty("User-Agent","BybitAITrader/0.10.4 Android")
     c.setRequestProperty("Accept","application/json")
     c.setRequestProperty("Cache-Control","no-cache")
     val code=c.responseCode
     val stream=if(code in 200..299)c.inputStream else c.errorStream
     val body=stream?.bufferedReader()?.use{it.readText()}.orEmpty()
     if(code in 200..299)return body
     val failure=java.io.IOException("HTTP $code от ${URL(endpoint).host}: ${body.take(140)}")
     lastError=failure
     if(code==403||code==404||code>=500){
      retryOnNextHost=true
      break
     }
     if((code==408||code==429)&&attempt<1){
      Thread.sleep(900L)
      continue
     }
     throw IllegalStateException("Bybit ${URL(endpoint).host}: ${failure.message}",failure)
    }catch(ex:Exception){
     if(ex is InterruptedException){Thread.currentThread().interrupt();throw ex}
     if(ex is java.io.IOException){
      lastError=ex
      if(attempt<1){Thread.sleep(500L);continue}
      retryOnNextHost=true
      break
     }
     throw IllegalStateException("Запрос ${URL(endpoint).host}: ${ex.message?:ex.javaClass.simpleName}",ex)
    }finally{c?.disconnect()}
   }
   if(!retryOnNextHost && lastError!=null) break
  }
  throw IllegalStateException("Не удалось подключиться к глобальному публичному API Bybit (основной и резервный адреса). Последняя ошибка: ${lastError?.message?: "нет ответа"}",lastError)
 }
 fun getPublicApiJson(path:String):JSONObject = api(path)
 private fun api(u:String):JSONObject{
  var lastMessage="неизвестная ошибка"
  for(attempt in 0..2){
   val response=JSONObject(get("https://api.bybit.com$u"))
   val code=response.optInt("retCode",-1)
   if(code==0)return response
   lastMessage="Bybit API retCode=$code: ${response.optString("retMsg","без описания")}"
   if(code==10006&&attempt<2){Thread.sleep(1000L*(attempt+1));continue}
   throw IllegalStateException(lastMessage)
  }
  throw IllegalStateException(lastMessage)
 }
 private fun ema(v:List<Double>,p:Int):Double {val k=2.0/(p+1);var x=v.take(p).average();v.drop(p).forEach{x=it*k+x*(1-k)};return x}
 private fun analyze(sym:String):Signal {val a=api("/v5/market/kline?category=linear&symbol=$sym&interval=15&limit=200").getJSONObject("result").getJSONArray("list");val latestOpen=a.optJSONArray(0)?.optString(0)?.toLongOrNull()?:error("missing candle timestamp");if(!MarketDataFreshness.isFresh(latestOpen,System.currentTimeMillis(),15L*60L*1000L))error("stale market candles");val c=mutableListOf<Double>();val h=mutableListOf<Double>();val l=mutableListOf<Double>();for(i in a.length()-1 downTo 0){val x=a.getJSONArray(i);c.add(x.getString(4).toDouble());h.add(x.getString(2).toDouble());l.add(x.getString(3).toDouble())};if(c.size<40)error("candles");var g=0.0;var loss=0.0;for(i in c.size-14 until c.size){val d=c[i]-c[i-1];if(d>0)g+=d else loss-=d};val r=if(loss==0.0)100.0 else 100-100/(1+(g/14)/(loss/14));val f=ema(c,9);val s=ema(c,21);val atr=(1 until h.size).map{max(h[it]-l[it],max(abs(h[it]-c[it-1]),abs(l[it]-c[it-1])))}.takeLast(14).average();val side=when{f>s&&r in 45.0..70.0->"LONG";f<s&&r in 30.0..55.0->"SHORT";else->"WAIT"};val score=(50+min(30.0,abs(f-s)/c.last()*1500)+abs(r-50)*.35).toInt().coerceIn(0,99);return Signal(sym,c.last(),r,atr,side,score,c)}
 private fun headlines():Pair<List<String>,Int>{val out=mutableListOf<String>();var score=0;for(feed in listOf("https://www.coindesk.com/arc/outboundfeeds/rss/","https://cointelegraph.com/rss"))try{val p=XmlPullParserFactory.newInstance().newPullParser();p.setInput(get(feed).reader());var e=p.eventType;var item=false;var title="";while(e!=org.xmlpull.v1.XmlPullParser.END_DOCUMENT&&out.size<20){if(e==org.xmlpull.v1.XmlPullParser.START_TAG){if(p.name=="item"||p.name=="entry"){item=true;title=""}else if(p.name=="title"&&item)title=p.nextText().trim()}else if(e==org.xmlpull.v1.XmlPullParser.END_TAG&&(p.name=="item"||p.name=="entry")){if(title.isNotBlank()){out.add(title);val t=title.lowercase(Locale.ROOT);score+=listOf("surge","rally","approval","adoption","inflow","bullish").count{t.contains(it)};score-=listOf("crash","hack","lawsuit","ban","outflow","bearish","liquidation").count{t.contains(it)}};item=false};e=p.next()}}catch(_:Exception){};return out.distinct().take(10) to score.coerceIn(-5,5)}
 private fun backtest(c:List<Double>):String {var side=0;var entry=0.0;var wins=0;var n=0;var net=0.0;for(i in 35 until c.size){val s=if(ema(c.take(i),9)>ema(c.take(i),21))1 else -1;if(side!=0&&s!=side){val ret=if(side==1)c[i]/entry-1 else entry/c[i]-1;net+=ret-.0012;n++;if(ret>.0012)wins++;side=0};if(side==0){side=s;entry=c[i]}};return "$n сделок • побед $wins • результат ${"%.2f".format(Locale.US,net*100)}%"}
 @Synchronized fun scan(ctx:Context):String {val prefs=ctx.getSharedPreferences("paper",0);val arr=api("/v5/market/tickers?category=linear").getJSONObject("result").getJSONArray("list");val pairs=(0 until arr.length()).mapNotNull{val x=arr.getJSONObject(it);val s=x.optString("symbol");val v=x.optString("turnover24h").toDoubleOrNull()?:0.0;if(s.endsWith("USDT")&&v>=1_000_000) s to v else null}.sortedByDescending{it.second}.take(100);
 val streamSymbols=pairs.take(BybitStreamConfig.MAX_STREAM_SYMBOLS).map{it.first}
 prefs.edit().putString("streamUniverseSymbols",org.json.JSONArray(streamSymbols).toString())
  .putLong("streamUniverseUpdatedAt",System.currentTimeMillis()).apply()
 BybitPublicStream.updateSymbols(ctx,streamSymbols)
val pool=Executors.newFixedThreadPool(5);val futures=pairs.map{pair->pool.submit<Signal?>{try{analyze(pair.first)}catch(_:Exception){null}}};val data=futures.mapNotNull{try{it.get()}catch(_:Exception){null}};pool.shutdown();val hybridMode=prefs.getString("strategyMode","hybrid")=="hybrid"
 val hybridResults=if(hybridMode){
  val symbols=pairs.take(25).map{it.first}.toSet()
  val hp=Executors.newFixedThreadPool(4)
  val hf=data.filter{symbols.contains(it.symbol)}.map{signal->hp.submit<HybridDecision?>{HybridScalpingEngine.evaluate(signal.symbol)}}
  val result=hf.mapNotNull{try{it.get()}catch(_:Exception){null}}
  hp.shutdown()
  result
 }else emptyList()
 val hybridBySymbol=hybridResults.associateBy{it.symbol}
 val hybridReport=if(!hybridMode) "Классический режим выбран. Гибридный сканер выключен." else if(hybridResults.isEmpty()) "Гибридный режим активен. Пока нет полного набора данных по стакану/сделкам; новые входы не открываются." else hybridResults.sortedByDescending{it.score}.joinToString("\n\n"){h->"${h.symbol} • ${h.side} • ${h.score}/100\n${h.reason}"}
 val hybridMetrics=org.json.JSONArray()
 hybridResults.sortedByDescending{it.score}.forEach{h->hybridMetrics.put(JSONObject().put("symbol",h.symbol).put("side",h.side).put("score",h.score).put("impulse",h.impulseScore).put("pullback",h.pullbackScore).put("flow",h.orderFlowScore).put("trapPenalty",h.trapPenalty).put("spread",h.spreadPct).put("price",h.price).put("reason",h.reason).put("closes",org.json.JSONArray().also{v->h.closes.takeLast(24).forEach{v.put(it)}}))}
 prefs.edit().putString("hybridReport",hybridReport).putString("hybridMetrics",hybridMetrics.toString()).putLong("hybridUpdated",System.currentTimeMillis()).apply()
 val (newsScore,newsCount)=NewsFeedManager.refresh(ctx);val (freshListings,abnormalMoves)=NewListingRadar.scan();val decisionLog=org.json.JSONArray(prefs.getString("decisionLog","[]"));for(s in data.sortedByDescending{it.score}.take(20)){val fast=ema(s.closes,9);val slow=ema(s.closes,21);val trend=if(fast>slow)"EMA 9 выше EMA 21 — восходящий уклон" else "EMA 9 ниже EMA 21 — нисходящий уклон";val momentum=when(s.side){"LONG"->"RSI ${"%.1f".format(Locale.US,s.rsi)} находится в диапазоне подтверждения LONG (48–68)";"SHORT"->"RSI ${"%.1f".format(Locale.US,s.rsi)} находится в диапазоне подтверждения SHORT (32–52)";else->"RSI не подтвердил условия входа"};val assetNewsScore=NewsFeedManager.scoreForAsset(ctx,s.symbol);val reason=when(s.side){"LONG"->"LONG: EMA9>EMA21 и RSI в диапазоне 45–70. $trend. $momentum.";"SHORT"->"SHORT: EMA9<EMA21 и RSI в диапазоне 30–55. $trend. $momentum.";else->"WAIT: EMA/RSI не дали разрешённого входа. $trend. $momentum."};val closes=org.json.JSONArray();s.closes.takeLast(24).forEach{closes.put(it)};decisionLog.put(JSONObject().put("time",System.currentTimeMillis()).put("symbol",s.symbol).put("side",s.side).put("price",s.price).put("score",s.score).put("rsi",s.rsi).put("atr",s.atr).put("ema9",fast).put("ema21",slow).put("newsScore",NewsFeedManager.scoreForAsset(ctx,s.symbol)).put("reason",reason).put("closes",closes))};while(decisionLog.length()>100)decisionLog.remove(0);prefs.edit().putString("decisionLog",decisionLog.toString()).apply();val marketSnapshots=org.json.JSONArray();for(s in data){val closes=org.json.JSONArray();s.closes.takeLast(48).forEach{closes.put(it)};marketSnapshots.put(JSONObject().put("time",System.currentTimeMillis()).put("symbol",s.symbol).put("side",s.side).put("price",s.price).put("score",s.score).put("rsi",s.rsi).put("atr",s.atr).put("ema9",ema(s.closes,9)).put("ema21",ema(s.closes,21)).put("newsScore",NewsFeedManager.scoreForAsset(ctx,s.symbol)).put("reason","EMA9/EMA21 + RSI14 + ATR14. "+s.side+"; score "+s.score).put("closes",closes))};while(marketSnapshots.length()>250)marketSnapshots.remove(0);prefs.edit().putString("marketSnapshots",marketSnapshots.toString()).apply();val day=SimpleDateFormat("yyyy-MM-dd",Locale.US).format(Date());if(prefs.getString("day","")!=day)prefs.edit().putString("day",day).putFloat("daily",0f).putInt("trades",0).putInt("lossStreak",0).putLong("lastLossAt",0L).apply();var bal=prefs.getFloat("balance",1000f).toDouble()
 var daily=prefs.getFloat("daily",0f).toDouble()
 var trades=prefs.getInt("trades",0)
 val positions=org.json.JSONArray(prefs.getString("positions","[]"))
 // One-time migration from the previous single-position format.
 if(positions.length()==0){
  val legacy=prefs.getString("pos","")?: ""
  if(legacy.isNotBlank()) try{positions.put(JSONObject(legacy))}catch(_:Exception){}
 }
 val history=org.json.JSONArray(prefs.getString("history","[]"))
 var lossStreak=prefs.getInt("lossStreak",0)
 var lastLossAt=prefs.getLong("lastLossAt",0L)
 // Manage every open virtual position independently.
 for(i in positions.length()-1 downTo 0){
  val p=positions.optJSONObject(i)
  if(p==null){positions.remove(i);continue}
  val s=data.firstOrNull{it.symbol==p.optString("sym")}?:continue
  val long=p.optString("side")=="LONG"
  val exit=if(long&&s.price<=p.optDouble("sl"))p.optDouble("sl") else if(long&&s.price>=p.optDouble("tp"))p.optDouble("tp") else if(!long&&s.price>=p.optDouble("sl"))p.optDouble("sl") else if(!long&&s.price<=p.optDouble("tp"))p.optDouble("tp") else 0.0
  if(exit>0){
   val qty=p.optDouble("qty")
   val gross=if(long)(exit-p.optDouble("entry"))*qty else (p.optDouble("entry")-exit)*qty
   val pnl=gross-(exit+p.optDouble("entry"))*qty*.0006
   bal+=pnl;daily+=pnl
   history.put(JSONObject().put("time",System.currentTimeMillis()).put("event","CLOSE").put("symbol",s.symbol).put("side",p.optString("side")).put("entry",p.optDouble("entry")).put("exit",exit).put("pnl",pnl).put("reason","SL/TP").put("qty",qty).put("sl",p.optDouble("sl")).put("tp",p.optDouble("tp")).put("score",p.optInt("score")).put("rsi",p.optDouble("rsi")).put("atr",p.optDouble("atr")).put("ema9",p.optDouble("ema9")).put("ema21",p.optDouble("ema21")).put("newsScore",p.optInt("newsScore")).put("closes",org.json.JSONArray().also{a->s.closes.takeLast(48).forEach{a.put(it)}}))
   while(history.length()>100)history.remove(0)
   if(pnl<0){lossStreak++;lastLossAt=System.currentTimeMillis()}else{lossStreak=0}
   positions.remove(i)
  }
 }
 // Fill available slots only with distinct, confirmed signals. No forced daily trade quota.
 if(DemoRiskManager.canOpen(bal,daily,trades,lossStreak,lastLossAt,System.currentTimeMillis(),positions.length())){
  val entrySignals=if(hybridMode){
   hybridResults.mapNotNull{h->data.firstOrNull{it.symbol==h.symbol}?.copy(price=h.price,rsi=h.rsi,atr=h.atr,side=h.side,score=h.score,closes=h.closes)}
  }else data
  val candidates=entrySignals.sortedByDescending{it.score}.filter{s->
   s.side!="WAIT"&&s.score>=(if(hybridMode)65 else 58)&&s.atr>0&&
   (NewsFeedManager.scoreForAsset(ctx,s.symbol) < 2 || s.side=="LONG")&&
   (NewsFeedManager.scoreForAsset(ctx,s.symbol) > -2 || s.side=="SHORT")&&
   (0 until positions.length()).none{positions.optJSONObject(it)?.optString("sym")==s.symbol}
  }
  for(s in candidates){
   if(positions.length()>=3||trades>=10)break
   if(!DemoRiskManager.canOpen(bal,daily,trades,lossStreak,lastLossAt,System.currentTimeMillis(),positions.length()))break
   val d=DemoTradeConfig.stopDistance(s.price)
   val existingNotional=(0 until positions.length()).sumOf{idx->val p=positions.optJSONObject(idx);(p?.optDouble("entry")?:0.0)*(p?.optDouble("qty")?:0.0)}
   val qty=DemoRiskManager.positionQty(bal,s.price,d,existingNotional)
   if(qty>0){
    val p=JSONObject().put("sym",s.symbol).put("side",s.side).put("entry",s.price).put("sl",DemoTradeConfig.stopPrice(s.price,s.side)).put("tp",DemoTradeConfig.takeProfitPrice(s.price,s.side,prefs.getFloat("tpPercent",DemoTradeConfig.TAKE_PROFIT_PERCENT.toFloat()).toDouble())).put("qty",qty).put("openedAt",System.currentTimeMillis()).put("score",s.score).put("rsi",s.rsi).put("atr",s.atr).put("ema9",ema(s.closes,9)).put("ema21",ema(s.closes,21)).put("newsScore",NewsFeedManager.scoreForAsset(ctx,s.symbol)).put("closes",org.json.JSONArray().also{a->s.closes.takeLast(48).forEach{a.put(it)}}).put("strategyMode",if(hybridMode)"hybrid" else "classic").put("reason",if(hybridMode) hybridBySymbol[s.symbol]?.reason ?: "Гибридный сигнал" else "EMA9/21 + RSI (расширенный диапазон) + ATR; score ${s.score}; asset news ${NewsFeedManager.scoreForAsset(ctx,s.symbol)}")
    positions.put(p)
    history.put(JSONObject().put("time",System.currentTimeMillis()).put("event","OPEN").put("symbol",s.symbol).put("side",s.side).put("entry",s.price).put("qty",qty).put("score",s.score).put("rsi",s.rsi).put("atr",s.atr).put("ema9",ema(s.closes,9)).put("ema21",ema(s.closes,21)).put("newsScore",NewsFeedManager.scoreForAsset(ctx,s.symbol)).put("sl",p.optDouble("sl")).put("tp",p.optDouble("tp")).put("closes",p.optJSONArray("closes")?:org.json.JSONArray()).put("strategyMode",if(hybridMode)"hybrid" else "classic").put("reason",if(hybridMode) hybridBySymbol[s.symbol]?.reason ?: "Гибридный сигнал" else "EMA9/21 + RSI + ATR; asset news ${NewsFeedManager.scoreForAsset(ctx,s.symbol)}"))
    while(history.length()>100)history.remove(0)
    trades++
   }
  }
 }
 prefs.edit().putFloat("balance",bal.toFloat()).putFloat("daily",daily.toFloat()).putInt("trades",trades).putString("positions",positions.toString()).putString("pos","").putString("history",history.toString()).putInt("lossStreak",lossStreak).putLong("lastLossAt",lastLossAt).putString("day",day).putLong("updated",System.currentTimeMillis()).putInt("eligible",pairs.size).putInt("analyzed",data.size).putInt("newsScore",newsScore).putString("signals",data.sortedByDescending{it.score}.take(35).joinToString("\n\n"){"${it.symbol} • ${it.side} • ${it.score}/99 • RSI ${"%.1f".format(it.rsi)}"}).putString("news",NewsFeedManager.summary(ctx)).putString("newsCards",prefs.getString("newsCards","[]") ?: "[]").putString("newListings",freshListings).putString("abnormalMoves",abnormalMoves).putString("backtest",data.take(10).joinToString("\n"){"${it.symbol}:\n${StrategyLab.report(it.closes,ctx)}"}).putString("hybridReport",hybridReport).apply()
 return "Сканирование завершено: ${data.size}/${pairs.size} контрактов (до 100) • новостей: $newsCount"}
}
