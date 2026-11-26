package com.saurabh.forexsignal

import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder

class SignalService : Service() {
    private lateinit var thread: HandlerThread
    private lateinit var handler: Handler

    private val loop = object : Runnable {
        override fun run() {
            val p = SignalEngine.prefs(this@SignalService)
            val key = p.getString("key", "") ?: ""
            val pair = SignalEngine.pairs[p.getInt("pair", 0)]
            val status = try {
                if (key.isEmpty()) "API key nahi hai" else {
                    val r = SignalEngine.fetch(key, pair)
                    SignalEngine.notifyIfNew(this@SignalService, pair, r)
                    "$pair: ${r.signal} (candle ${r.candleTime})"
                }
            } catch (e: Exception) {
                "Error: " + (e.message ?: "network")
            }
            updateOngoing(status)
            handler.postDelayed(this, SignalEngine.REFRESH_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        SignalEngine.channels(this)
        val n = ongoing("Shuru ho raha hai...")
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(1, n)
        }
        thread = HandlerThread("signal").apply { start() }
        handler = Handler(thread.looper)
        handler.post(loop)
    }

    private fun ongoing(text: String) = SignalEngine.builder(this, "svc")
        .setSmallIcon(android.R.drawable.ic_menu_compass)
        .setContentTitle("Forex Signal background mein chal raha hai")
        .setContentText(text)
        .setOngoing(true)
        .setContentIntent(SignalEngine.openAppIntent(this))
        .build()

    private fun updateOngoing(text: String) {
        getSystemService(NotificationManager::class.java).notify(1, ongoing(text))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        thread.quitSafely()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
