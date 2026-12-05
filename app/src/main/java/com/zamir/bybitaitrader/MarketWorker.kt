package com.zamir.bybitaitrader
import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters
class MarketWorker(c:Context,p:WorkerParameters):Worker(c,p){override fun doWork():Result=try{MarketEngine.scan(applicationContext);Result.success()}catch(e:Exception){Result.retry()}}
