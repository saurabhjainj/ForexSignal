package com.saurabh.forexsignal

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object SignalEngine {
    val pairs = arrayOf("EUR/USD", "GBP/USD", "USD/JPY", "AUD/USD", "USD/CAD", "EUR/JPY", "GBP/JPY", "EUR/GBP")
    const val REFRESH_MS = 2 * 60 * 1000L

    fun prefs(c: Context) = c.getSharedPreferences("cfg", Context.MODE_PRIVATE)

    /** Network call: run on background thread. */
    fun fetch(key: String, pair: String): SignalResult {
        val cd = fetchCandles(key, pair, "15min", 200)
        return Strategy.evaluate(cd.time, cd.high, cd.low, cd.close)
    }

    class Candles(val time: List<String>, val high: DoubleArray, val low: DoubleArray, val close: DoubleArray)

    fun fetchCandles(key: String, pair: String, interval: String, size: Int): Candles {
        val url = "https://api.twelvedata.com/time_series?symbol=" + URLEncoder.encode(pair, "UTF-8") +
                "&interval=" + interval + "&outputsize=" + size + "&timezone=Asia/Kolkata&apikey=" + URLEncoder.encode(key, "UTF-8")
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15000; conn.readTimeout = 15000
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        val json = JSONObject(body)
        if (json.optString("status") == "error") throw Exception(json.optString("message"))
        val arr = json.getJSONArray("values")   // newest first; index 0 = chal rahi candle
        val times = ArrayList<String>()
        val h = ArrayList<Double>(); val l = ArrayList<Double>(); val c = ArrayList<Double>()
        for (i in arr.length() - 1 downTo 1) {
            val o = arr.getJSONObject(i)
            times += o.getString("datetime")
            h += o.getString("high").toDouble()
            l += o.getString("low").toDouble()
            c += o.getString("close").toDouble()
        }
        if (c.size < 60) throw Exception("Data kam hai")
        return Candles(times, h.toDoubleArray(), l.toDoubleArray(), c.toDoubleArray())
    }

    fun channels(c: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = c.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel("sig", "Signals", NotificationManager.IMPORTANCE_HIGH))
            nm.createNotificationChannel(NotificationChannel("svc", "Background checking", NotificationManager.IMPORTANCE_LOW))
        }
    }

    fun builder(c: Context, ch: String): Notification.Builder =
        if (Build.VERSION.SDK_INT >= 26) Notification.Builder(c, ch) else Notification.Builder(c)

    fun openAppIntent(c: Context): PendingIntent =
        PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

    /** Ek candle par ek hi notification (app aur service dono ke liye shared). */
    @Synchronized
    fun notifyIfNew(c: Context, pair: String, r: SignalResult) {
        if (r.signal == "NO TRADE") return
        val tag = pair + r.candleTime + r.signal
        val p = prefs(c)
        if (p.getString("lastTag", "") == tag) return
        p.edit().putString("lastTag", tag).apply()
        channels(c)
        val n = builder(c, "sig")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("$pair: ${if (r.signal == "BUY") "BUY ▲ (UP)" else "SELL ▼ (DOWN)"}")
            .setContentText("15 min expiry | candle ${r.candleTime} | close ${r.price}")
            .setContentIntent(openAppIntent(c))
            .setAutoCancel(true)
            .build()
        c.getSystemService(NotificationManager::class.java).notify(System.currentTimeMillis().toInt(), n)
    }
}
