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
 private fun analyze(sym:String):Signal {val a=MarketDataRouter.publicKlineRows(sym,"15m",200);val latestOpen=a.optJSONArray(0)?.optString(0)?.toLongOrNull()?:error("missing candle timestamp");if(!MarketDataFreshness.isFresh(latestOpen,System.currentTimeMillis(),15L*60L*1000L))error("stale market candles");val c=mutableListOf<Double>();val h=mutableListOf<Double>();val l=mutableListOf<Double>();for(i in a.length()-1 downTo 0){val x=a.getJSONArray(i);c.add(x.getString(4).toDouble());h.add(x.getString(2).toDouble());l.add(x.getString(3).toDouble())};if(c.size<40)error("candles");var g=0.0;var loss=0.0;for(i in c.size-14 until c.size){val d=c[i]-c[i-1];if(d>0)g+=d else loss-=d};val r=if(loss==0.0)100.0 else 100-100/(1+(g/14)/(loss/14));val f=ema(c,9);val s=ema(c,21);val atr=(1 until h.size).map{max(h[it]-l[it],max(abs(h[it]-c[it-1]),abs(l[it]-c[it-1])))}.takeLast(14).average();val side=when{f>s&&r in 45.0..70.0->"LONG";f<s&&r in 30.0..55.0->"SHORT";else->"WAIT"};val score=(50+min(30.0,abs(f-s)/c.last()*1500)+abs(r-50)*.35).toInt().coerceIn(0,99);return Signal(sym,c.last(),r,atr,side,score,c)}
 private fun headlines():Pair<List<String>,Int>{val out=mutableListOf<String>();var score=0;for(feed in listOf("https://www.coindesk.com/arc/outboundfeeds/rss/","https://cointelegraph.com/rss"))try{val p=XmlPullParserFactory.newInstance().newPullParser();p.setInput(get(feed).reader());var e=p.eventType;var item=false;var title="";while(e!=org.xmlpull.v1.XmlPullParser.END_DOCUMENT&&out.size<20){if(e==org.xmlpull.v1.XmlPullParser.START_TAG){if(p.name=="item"||p.name=="entry"){item=true;title=""}else if(p.name=="title"&&item)title=p.nextText().trim()}else if(e==org.xmlpull.v1.XmlPullParser.END_TAG&&(p.name=="item"||p.name=="entry")){if(title.isNotBlank()){out.add(title);val t=title.lowercase(Locale.ROOT);score+=listOf("surge","rally","approval","adoption","inflow","bullish").count{t.contains(it)};score-=listOf("crash","hack","lawsuit","ban","outflow","bearish","liquidation").count{t.contains(it)}};item=false};e=p.next()}}catch(_:Exception){};return out.distinct().take(10) to score.coerceIn(-5,5)}
 private fun backtest(c:List<Double>):String {var side=0;var entry=0.0;var wins=0;var n=0;var net=0.0;for(i in 35 until c.size){val s=if(ema(c.take(i),9)>ema(c.take(i),21))1 else -1;if(side!=0&&s!=side){val ret=if(side==1)c[i]/entry-1 else entry/c[i]-1;net+=ret-.0012;n++;if(ret>.0012)wins++;side=0};if(side==0){side=s;entry=c[i]}};return "$n сделок • побед $wins • результат ${"%.2f".format(Locale.US,net*100)}%"}
 @Synchronized fun scan(ctx:Context):String {
  val prefs=ctx.getSharedPreferences("paper",0)
  val now=System.currentTimeMillis()
  val previousScan=prefs.getLong("updated",0L)
  if(previousScan>0L&&now-previousScan<60_000L)
   return "ТОП-200 USDT-фьючерсов: последнее сканирование уже выполнено • данные актуальны"
  val bybitPairs:List<Pair<String,Double>>? = try {
   val instruments=api("/v5/market/instruments-info?category=linear&contractType=LinearPerpetual&limit=1000").getJSONObject("result").getJSONArray("list")
   val perpetualUsdtSymbols=(0 until instruments.length()).mapNotNull{i->
    val x=instruments.getJSONObject(i)
    val symbol=x.optString("symbol")
    if(ActiveAltcoinUniverse.isUsdtLinearPerpetual(x.optString("contractType"),x.optString("status"),x.optString("quoteCoin"),x.optString("settleCoin")) && symbol.endsWith("USDT")) symbol else null
   }.toSet()
   val arr=api("/v5/market/tickers?category=linear").getJSONObject("result").getJSONArray("list")
   (0 until arr.length()).mapNotNull{i->
    val x=arr.getJSONObject(i);val symbol=x.optString("symbol")
    val turnover=x.optString("turnover24h").toDoubleOrNull()?:0.0
    val change=x.optString("price24hPcnt").toDoubleOrNull()?:0.0
    val bid=x.optString("bid1Price").toDoubleOrNull()?:0.0
    val ask=x.optString("ask1Price").toDoubleOrNull()?:0.0
    if(perpetualUsdtSymbols.contains(symbol) && ActiveAltcoinUniverse.isEligible(symbol,turnover,bid,ask))
     symbol to ActiveAltcoinUniverse.activityScore(turnover,change) else null
   }.sortedByDescending{it.second}.take(200)
  } catch(error:Exception) {
   prefs.edit().putString("lastBybitMarketError",error.message?:error.javaClass.simpleName).apply()
   null
  }
  val bybitLiveReady = BybitPublicStream.isConnected() &&
   BybitPublicStream.readySymbolsCount(now) >= minOf(5, bybitPairs?.size ?: 5)
  val pairs:List<Pair<String,Double>> = if(bybitPairs!=null && bybitPairs.isNotEmpty() && bybitLiveReady) {
   MarketDataRouter.selectBybit(ctx,bybitPairs.map{it.first})
   prefs.edit().putString("marketDataExchange","BYBIT").putString("marketDataStatus","Bybit Futures LIVE").apply()
   bybitPairs
  } else {
   val binancePairs=try { BinanceMarketData.universe() } catch(error:Exception) {
    prefs.edit().putString("lastBinanceMarketError",error.message?:error.javaClass.simpleName).apply()
    emptyList()
   }
   if(binancePairs.isNotEmpty()) {
    MarketDataRouter.selectBinance(ctx,binancePairs.map{it.first})
    val fallbackReason = if (bybitPairs == null) "Bybit API недоступен" else if (!BybitPublicStream.isConnected()) "Bybit WebSocket не подключён" else "Bybit LIVE-стакан/поток не готов"
    prefs.edit().putString("marketDataExchange","BINANCE")
     .putString("marketDataStatus","Binance USD-M Futures LIVE • резерв: $fallbackReason").apply()
    binancePairs
   } else if(bybitPairs!=null && bybitPairs.isNotEmpty()) {
    MarketDataRouter.selectBybit(ctx,bybitPairs.map{it.first})
    prefs.edit().putString("marketDataExchange","BYBIT").putString("marketDataStatus","Bybit REST доступен; WebSocket подключается").apply()
    bybitPairs
   } else {
    throw IllegalStateException("Нет доступа к публичным данным Bybit и Binance Futures. Bybit: ${prefs.getString("lastBybitMarketError","нет ответа")}; Binance: ${prefs.getString("lastBinanceMarketError","нет ответа")}")
   }
  }
  prefs.edit().putString("marketDataSymbols",org.json.JSONArray(pairs.map{it.first}).toString()).apply()
  val streamSymbols=pairs.map{it.first}
 prefs.edit().putString("streamUniverseSymbols",org.json.JSONArray(streamSymbols).toString())
  .putLong("streamUniverseUpdatedAt",System.currentTimeMillis()).apply()
 MarketDataRouter.updateArbitrageSymbols(ctx,streamSymbols)
 // Cross-exchange radar compares executable best ask/bid on both venues; it does not place orders.
 val arbitrageSignals = CrossExchangeArbitrage.rank(streamSymbols.mapNotNull { symbol ->
  CrossExchangeArbitrage.evaluate(
   symbol,
   MarketDataRouter.liveOrderBookMetricsFor("BYBIT",symbol,now),
   MarketDataRouter.liveOrderBookMetricsFor("BINANCE",symbol,now),
   now
  )
 })
 val arbitrageJson = org.json.JSONArray()
 arbitrageSignals.take(20).forEach { signal -> arbitrageJson.put(JSONObject()
  .put("symbol",signal.symbol).put("buyExchange",signal.buyExchange).put("sellExchange",signal.sellExchange)
  .put("buyAsk",signal.buyAsk).put("sellBid",signal.sellBid).put("grossSpreadPct",signal.grossSpreadPct)
  .put("estimatedCostsPct",signal.estimatedCostsPct).put("netEdgePct",signal.netEdgePct)
  .put("buyBookAgeMs",signal.buyBookAgeMs).put("sellBookAgeMs",signal.sellBookAgeMs)
  .put("detectedAtMs",signal.detectedAtMs)) }
 prefs.edit().putString("crossExchangeArbitrageSignals",arbitrageJson.toString())
  .putInt("crossExchangeArbitrageCount",arbitrageSignals.size)
  .putLong("crossExchangeArbitrageUpdatedAt",now)
  .putString("crossExchangeArbitrageStatus",if(arbitrageSignals.isEmpty()) "Нет подтверждённой чистой разницы после издержек" else "Найдено ${arbitrageSignals.size} кандидатов • только сигналы, без исполнения")
  .apply()
 // Internal multi-timeframe impulse analysis feeds the unified Longs-at-Bottom engine.
 // There is no second paper executor: EarlyReversalEngine owns all entries and exits.
 val activeStreamSymbols=MarketDataRouter.activeSymbols()
 var candleReadyCount=0
 var bookReadyCount=0
 var flowReadyCount=0
 var flow30sReadyCount=0
 var completeInputCount=0
 val impulseRaw=activeStreamSymbols.mapNotNull{symbol->
  val series=MarketDataRouter.liveCandleSeries(symbol,now)
  val book=MarketDataRouter.liveOrderBookMetrics(symbol,now)
  val flow=MarketDataRouter.liveMarketIntelligence(symbol,now)
  if(series!=null) candleReadyCount++
  if(book!=null) bookReadyCount++
  if(flow!=null && flow.isFresh && flow.ageMs!=null && flow.ageMs<=ActiveAltcoinUniverse.MAX_FLOW_AGE_MS) flowReadyCount++
  if(flow!=null && flow.thirtySeconds.tradeCount>=2) flow30sReadyCount++
  if(series!=null && book!=null && flow!=null) completeInputCount++
  LongsAtBottomImpulseAnalysis.evaluate(symbol,series,book,flow,now)
 }
 val impulseCandidates=LongsAtBottomImpulseAnalysis.rank(impulseRaw)
 val autoEntryImpulseCount=impulseCandidates.count{LongsAtBottomImpulseAnalysis.isAutoEntryEligible(it)}
 prefs.edit().putString("longsUdnoPipelineDiagnostics",JSONObject()
  .put("universe",streamSymbols.size).put("subscribed",activeStreamSymbols.size)
  .put("candlesReady",candleReadyCount).put("bookReady",bookReadyCount)
  .put("flowFresh",flowReadyCount).put("flow30sReady",flow30sReadyCount)
  .put("completeInputs",completeInputCount).put("impulseSignals",impulseCandidates.size)
  .put("autoEntrySignals",autoEntryImpulseCount).put("updatedAt",now).toString()).apply()
 val earlyCandidates=EarlyReversalEngine.scan(ctx,streamSymbols,impulseCandidates)
 prefs.edit().putInt("longsUdnoImpulseSignalsLastScan",impulseCandidates.size)
  .putLong("longsUdnoImpulseScanAt",now).apply()
 val impulseJson=org.json.JSONArray()
 impulseCandidates.forEach{x->impulseJson.put(JSONObject()
  .put("symbol",x.symbol).put("price",x.price).put("stage",x.stage).put("score",x.score)
  .put("move1mPct",x.move1mPct).put("move3mPct",x.move3mPct).put("move5mPct",x.move5mPct).put("move30mPct",x.move30mPct)
  .put("buyImbalance1m",x.buyImbalance1m).put("bookImbalance",x.bookImbalance).put("spreadPct",x.spreadPct)
  .put("executionReady",x.executionReady).put("autoEntryEligible",LongsAtBottomImpulseAnalysis.isAutoEntryEligible(x)).put("reason",x.reason))}
 prefs.edit().putString("longsUdnoImpulseEvidence",impulseJson.toString())
  .putLong("longsUdnoImpulseUpdated",now).apply()
val pool=Executors.newFixedThreadPool(5);val futures=pairs.map{pair->pool.submit<Signal?>{try{analyze(pair.first)}catch(_:Exception){null}}};val data=futures.mapNotNull{try{it.get()}catch(_:Exception){null}};pool.shutdown();val hybridMode=prefs.getString("strategyMode","hybrid")=="hybrid"
 val hybridResults=if(hybridMode){
  val symbols=pairs.map{it.first}.toSet()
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
 val (newsScore,newsCount)=NewsFeedManager.refresh(ctx);val (freshListings,abnormalMoves)=NewListingRadar.scan();val decisionLog=org.json.JSONArray(prefs.getString("decisionLog","[]"));for(s in data.sortedByDescending{it.score}.take(20)){val fast=ema(s.closes,9);val slow=ema(s.closes,21);val trend=if(fast>slow)"EMA 9 выше EMA 21 — восходящий уклон" else "EMA 9 ниже EMA 21 — нисходящий уклон";val momentum=when(s.side){"LONG"->"RSI ${"%.1f".format(Locale.US,s.rsi)} находится в диапазоне подтверждения LONG (48–68)";"SHORT"->"RSI ${"%.1f".format(Locale.US,s.rsi)} находится в диапазоне подтверждения SHORT (32–52)";else->"RSI не подтвердил условия входа"};val assetNewsScore=NewsFeedManager.scoreForAsset(ctx,s.symbol);val reason=when(s.side){"LONG"->"LONG: EMA9>EMA21 и RSI в диапазоне 45–70. $trend. $momentum.";"SHORT"->"SHORT: EMA9<EMA21 и RSI в диапазоне 30–55. $trend. $momentum.";else->"WAIT: EMA/RSI не дали разрешённого входа. $trend. $momentum."};val closes=org.json.JSONArray();s.closes.takeLast(24).forEach{closes.put(it)};decisionLog.put(JSONObject().put("time",System.currentTimeMillis()).put("symbol",s.symbol).put("side",s.side).put("price",s.price).put("score",s.score).put("rsi",s.rsi).put("atr",s.atr).put("ema9",fast).put("ema21",slow).put("newsScore",NewsFeedManager.scoreForAsset(ctx,s.symbol)).put("reason",reason).put("closes",closes))};while(decisionLog.length()>100)decisionLog.remove(0);prefs.edit().putString("decisionLog",decisionLog.toString()).apply();val marketSnapshots=org.json.JSONArray();for(s in data){val closes=org.json.JSONArray();s.closes.takeLast(48).forEach{closes.put(it)};marketSnapshots.put(JSONObject().put("time",System.currentTimeMillis()).put("symbol",s.symbol).put("side",s.side).put("price",s.price).put("score",s.score).put("rsi",s.rsi).put("atr",s.atr).put("ema9",ema(s.closes,9)).put("ema21",ema(s.closes,21)).put("newsScore",NewsFeedManager.scoreForAsset(ctx,s.symbol)).put("reason","EMA9/EMA21 + RSI14 + ATR14. "+s.side+"; score "+s.score).put("closes",closes))};while(marketSnapshots.length()>250)marketSnapshots.remove(0);prefs.edit().putString("marketSnapshots",marketSnapshots.toString()).apply();// Keep paper positions and history across scans; the early-reversal engine manages them.
  prefs.edit()
   .putLong("updated",System.currentTimeMillis())
   .putInt("eligible",pairs.size)
   .putInt("analyzed",data.size)
   .putInt("newsScore",newsScore)
   .putString("signals",data.filter{it.side=="LONG"}.sortedByDescending{it.score}.take(20).joinToString("\\n\\n"){"${it.symbol} • LONG • ${it.score}/99 • RSI ${"%.1f".format(it.rsi)}"}.ifBlank{"Пока нет подтверждённых LONG-сигналов среди ТОП-200."})
   .putString("news",NewsFeedManager.summary(ctx))
   .putString("newsCards",prefs.getString("newsCards","[]") ?: "[]")
   .putString("newListings",freshListings)
   .putString("abnormalMoves",abnormalMoves)
   .putString("backtest",data.take(10).joinToString("\\n"){"${it.symbol}:\\n${StrategyLab.report(it.closes,ctx)}"})
   .putString("hybridReport",hybridReport)
   .apply()
 val entryDiagnostics=JSONObject(prefs.getString("paperAutoEntryDiagnostics","{}") ?: "{}")
 val pipeline=JSONObject(prefs.getString("longsUdnoPipelineDiagnostics","{}") ?: "{}")
 val entryStatus="демо: ${entryDiagnostics.optInt("selectedEntries",0)} входов • ${entryDiagnostics.optString("reason","ожидание данных").take(60)}"
 val scanStatus="5m скан ${prefs.getInt("earlyReversalSymbolsScanned",0)} • ошибок API ${prefs.getInt("earlyReversalScanErrors",0)}"
 val dataStatus="${prefs.getString("marketDataStatus","Рынок не выбран")} • LIVE свечи ${pipeline.optInt("candlesReady",0)}/${pipeline.optInt("subscribed",0)}, стакан ${pipeline.optInt("bookReady",0)}, поток ${pipeline.optInt("flowFresh",0)}, 30s ${pipeline.optInt("flow30sReady",0)} • $scanStatus"
 return "ТОП-200 USDT-фьючерсов: ${earlyCandidates.size} кандидатов • радар ${impulseCandidates.size} (${autoEntryImpulseCount} на вход) • $dataStatus • $entryStatus • новостей: $newsCount"
}
}
