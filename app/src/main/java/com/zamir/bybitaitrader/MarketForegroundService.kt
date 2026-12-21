package com.zamir.bybitaitrader

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * User-started, persistent market-monitoring service.
 * Android 14+ uses specialUse so Android 15's six-hour dataSync quota does not
 * terminate continuous market monitoring. WorkManager remains a delayed fallback.
 */
class MarketForegroundService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private val scanning = AtomicBoolean(false)
    private val scanIntervalMs = 60 * 1000L

    private val statusLoop = object : Runnable {
        override fun run() {
            val prefs = getSharedPreferences("paper", MODE_PRIVATE)
            val now = System.currentTimeMillis()
            val stream = prefs.getString("liveMarketStreamStatus", "Поток запускается") ?: "Поток запускается"
            val guardianAt = prefs.getLong("guardianLastTickAt", 0L)
            val guardian = if (guardianAt > 0L && now - guardianAt in 0..15_000L) {
                "Guardian LIVE • ${prefs.getString("guardianLastSymbol", "позиция") ?: "позиция"}"
            } else {
                "Guardian ожидает свежий тик по открытым позициям"
            }
            updateNotification("$stream • $guardian")
            handler.postDelayed(this, 15_000L)
        }
    }

    private val scanLoop = object : Runnable {
        override fun run() {
            if (scanning.compareAndSet(false, true)) {
                executor.execute {
                    val status = try {
                        MarketEngine.scan(applicationContext).ifBlank { "Сканирование завершено" }
                    } catch (error: Exception) {
                        "Нет обновления • ${(error.message ?: error.javaClass.simpleName).take(90)}"
                    } finally {
                        scanning.set(false)
                    }
                    handler.post {
                        updateNotification(status)
                        handler.postDelayed(this, scanIntervalMs)
                    }
                }
            } else {
                handler.postDelayed(this, 30_000L)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startAsForeground()
        MarketDataRouter.start(applicationContext)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startAsForeground()
        handler.removeCallbacks(scanLoop)
        handler.removeCallbacks(statusLoop)
        handler.post(scanLoop)
        handler.post(statusLoop)
        return START_STICKY
    }

    private fun startAsForeground() {
        val notification = buildNotification("Запуск постоянного публичного WebSocket и AI Sentinel…")
        when {
            Build.VERSION.SDK_INT >= 34 ->
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            Build.VERSION.SDK_INT >= 29 ->
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            else -> startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL_ID, "Фоновая работа AI Trader", NotificationManager.IMPORTANCE_LOW)
            channel.description = "Постоянный статус фонового сканирования и контроля демо-позиций"
            channel.setShowBadge(false)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(message: String): Notification {
        val openApp = Intent(this, MainActivity::class.java)
        val pending = PendingIntent.getActivity(this, 0, openApp, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle("Bybit AI Trader • фоновый режим")
                .setContentText(message)
                .setContentIntent(pending)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_SERVICE)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle("Bybit AI Trader работает")
                .setContentText(message)
                .setContentIntent(pending)
                .setOngoing(true)
                .build()
        }
    }

    private fun updateNotification(message: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(message))
    }

    // Removing the Activity task does not stop this started foreground service.
    // START_STICKY asks Android to recreate it if the process is reclaimed.
    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        executor.shutdownNow()
        MarketDataRouter.stop()
        super.onDestroy()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        handler.removeCallbacksAndMessages(null)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(startId)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val CHANNEL_ID = "bybit_ai_trader_background"
        const val NOTIFICATION_ID = 7108
    }
}