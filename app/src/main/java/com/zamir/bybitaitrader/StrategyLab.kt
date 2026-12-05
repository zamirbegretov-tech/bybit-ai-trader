package com.zamir.bybitaitrader

import android.content.Context
import java.util.Locale
import kotlin.math.max

/** Rule-based adaptive strategy ranking; this is not a neural network or LLM. */
object StrategyLab {
    private data class Result(val name:String,val trades:Int,val wins:Int,val net:Double,val maxDrawdown:Double) {
        val winRate:Double get() = if (trades == 0) 0.0 else wins.toDouble()/trades
        val quality:Double get() = net - maxDrawdown*0.8
    }
    private fun ema(v:List<Double>,p:Int):Double {
        val k=2.0/(p+1.0); var x=v.take(p).average()
        v.drop(p).forEach { x=it*k+x*(1-k) }; return x
    }
    private fun rsi(v:List<Double>,end:Int):Double {
        var up=0.0; var down=0.0
        for(i in end-13..end) { val d=v[i]-v[i-1]; if(d>0) up+=d else down-=d }
        return if(down==0.0) 100.0 else 100.0-100.0/(1.0+up/down)
    }
    private fun signal(v:List<Double>,i:Int,s:Int):Int = when(s) {
        0 -> { val w=v.take(i+1); val f=ema(w,9); val slow=ema(w,21)
            when { f>slow && v[i]>f -> 1; f<slow && v[i]<f -> -1; else -> 0 } }
        1 -> { val x=rsi(v,i); when { x<28 -> 1; x>72 -> -1; else -> 0 } }
        else -> { val prior=v.subList(max(0,i-20),i)
            when { prior.isNotEmpty() && v[i]>prior.maxOrNull()!! -> 1
                prior.isNotEmpty() && v[i]<prior.minOrNull()!! -> -1; else -> 0 } }
    }
    private fun run(v:List<Double>,s:Int):Result {
        val names=listOf("EMA trend","RSI reversal","Breakout")
        if(v.size<50) return Result(names[s],0,0,0.0,0.0)
        var side=0; var entry=0.0; var age=0; var equity=1.0; var peak=1.0
        var dd=0.0; var trades=0; var wins=0
        for(i in 35 until v.size) {
            val sig=signal(v,i,s)
            if(side!=0) {
                age++
                if(sig == -side || age>=12) {
                    val gross=if(side==1) v[i]/entry-1.0 else entry/v[i]-1.0
                    val net=gross-0.0012
                    equity*=1.0+net; if(net>0) wins++; trades++
                    peak=max(peak,equity); dd=max(dd,(peak-equity)/peak)
                    side=0; age=0
                }
            }
            if(side==0 && sig!=0) { side=sig; entry=v[i] }
        }
        return Result(names[s],trades,wins,equity-1.0,dd)
    }
    fun report(v:List<Double>,ctx:Context):String {
        if(v.size<50) return "Недостаточно истории для теста"
        val results=(0..2).map { run(v,it) }
        val p=ctx.getSharedPreferences("strategy_lab",Context.MODE_PRIVATE)
        val weights=results.mapIndexed { i,x ->
            val old=p.getFloat("w$i",1f).toDouble().coerceIn(0.5,1.5)
            val delta=if(x.trades>=3) (x.quality*3.0).coerceIn(-0.15,0.15) else 0.0
            (old+delta).coerceIn(0.5,1.5)
        }
        p.edit().apply { weights.forEachIndexed { i,w -> putFloat("w$i",w.toFloat()) } }.apply()
        val chosen=results.indices.maxByOrNull { i ->
            results[i].quality*weights[i]*(if(results[i].trades>=3) 1.0 else 0.0)
        } ?: 0
        val lines=results.mapIndexed { i,x ->
            val mark=if(i==chosen && x.trades>=3) " ← лидер теста" else ""
            "${x.name}: ${x.trades} сделок, win ${(x.winRate*100).toInt()}%, net ${fmt(x.net*100)}%, DD ${fmt(x.maxDrawdown*100)}%$mark"
        }
        return "Сравнение на прошлых свечах (не прогноз):\n"+lines.joinToString("\n")+
            "\nАдаптивные веса обновлены по результатам теста. Для выбора нужно минимум 3 сделки."
    }
    private fun fmt(v:Double)=String.format(Locale.US,"%.2f",v)
}