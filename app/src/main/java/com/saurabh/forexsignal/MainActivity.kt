package com.saurabh.forexsignal

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.widget.*

class MainActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var keyInput: EditText
    private lateinit var pairSpinner: Spinner
    private lateinit var signalView: TextView
    private lateinit var detailView: TextView
    private lateinit var statusView: TextView
    private lateinit var bgButton: Button

    private val autoRefresh = object : Runnable {
        override fun run() {
            load()
            handler.postDelayed(this, SignalEngine.REFRESH_MS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = SignalEngine.prefs(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 60, 40, 40)
            setBackgroundColor(Color.parseColor("#101418"))
        }
        fun label(t: String, size: Float = 14f) = TextView(this).apply {
            text = t; textSize = size; setTextColor(Color.parseColor("#C8D0D8"))
        }

        root.addView(label("Forex Signal (15 min)", 22f).apply { setTypeface(null, Typeface.BOLD); setTextColor(Color.WHITE) })
        root.addView(label("RSI + EMA 9/21 + MACD + Stochastic"))

        root.addView(label("\nTwelve Data API key:"))
        keyInput = EditText(this).apply {
            setText(prefs.getString("key", ""))
            hint = "twelvedata.com se free key"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            setTextColor(Color.WHITE); setHintTextColor(Color.GRAY)
        }
        root.addView(keyInput)

        root.addView(label("\nPair:"))
        pairSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, SignalEngine.pairs)
            setSelection(prefs.getInt("pair", 0))
            setBackgroundColor(Color.parseColor("#E0E0E0"))
        }
        root.addView(pairSpinner)

        root.addView(Button(this).apply {
            text = "Signal check karo"
            setOnClickListener { save(); load() }
        })

        bgButton = Button(this).apply {
            setOnClickListener {
                save()
                val on = !prefs.getBoolean("bg", false)
                prefs.edit().putBoolean("bg", on).apply()
                setBackgroundService(on)
            }
        }
        root.addView(bgButton)

        root.addView(Button(this).apply {
            text = "Backtest (5 / 15 / 30 min)"
            setOnClickListener { save(); backtest() }
        })

        signalView = TextView(this).apply {
            text = "—"; textSize = 44f; gravity = Gravity.CENTER
            setTypeface(null, Typeface.BOLD); setTextColor(Color.WHITE)
            setPadding(0, 40, 0, 20)
        }
        root.addView(signalView)
        detailView = label("", 15f)
        root.addView(detailView)
        statusView = label("", 12f).apply { setTextColor(Color.GRAY) }
        root.addView(statusView)
        root.addView(label("\nNiyam: BUY = chaaron indicator UP aur overbought nahi. SELL = chaaron DOWN aur oversold nahi. Expiry 15 min. Signal sirf band (closed) candle par. Ye pakka profit nahi deta.", 12f).apply { setTextColor(Color.GRAY) })

        setContentView(ScrollView(this).apply { addView(root); setBackgroundColor(Color.parseColor("#101418")) })

        SignalEngine.channels(this)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
        setBackgroundService(prefs.getBoolean("bg", false))
    }

    private fun save() {
        SignalEngine.prefs(this).edit()
            .putString("key", keyInput.text.toString().trim())
            .putInt("pair", pairSpinner.selectedItemPosition).apply()
    }

    private fun setBackgroundService(on: Boolean) {
        val i = Intent(this, SignalService::class.java)
        stopService(i)   // naya pair/key lene ke liye restart
        if (on) {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
            bgButton.text = "Background notification: ON (band karne ke liye dabao)"
        } else {
            bgButton.text = "Background notification: OFF (chalu karne ke liye dabao)"
        }
    }

    override fun onResume() { super.onResume(); handler.post(autoRefresh) }
    override fun onPause() { super.onPause(); handler.removeCallbacks(autoRefresh) }

    private fun load() {
        val key = keyInput.text.toString().trim()
        val pair = SignalEngine.pairs[pairSpinner.selectedItemPosition]
        if (key.isEmpty()) { statusView.text = "Pehle API key daaliye."; return }
        statusView.text = "Load ho raha hai..."
        Thread {
            try {
                val res = SignalEngine.fetch(key, pair)
                runOnUiThread { show(pair, res) }
            } catch (e: Exception) {
                runOnUiThread { statusView.text = "Error: " + (e.message ?: e.toString()) }
            }
        }.start()
    }

    private fun backtest() {
        val key = keyInput.text.toString().trim()
        val pair = SignalEngine.pairs[pairSpinner.selectedItemPosition]
        if (key.isEmpty()) { statusView.text = "Pehle API key daaliye."; return }
        signalView.text = "BACKTEST"; signalView.setTextColor(Color.WHITE)
        detailView.text = "Pichhli 5000 candles har timeframe par test ho rahi hain..."
        statusView.text = ""
        Thread {
            val out = StringBuilder("$pair | stake ₹100 | payout 80%\nBarabar par rehne ke liye jeet 55.6% chahiye\n")
            for ((iv, name) in listOf("5min" to "5 min", "15min" to "15 min", "30min" to "30 min")) {
                try {
                    val cd = SignalEngine.fetchCandles(key, pair, iv, 5000)
                    val r = Backtest.run(name, cd.time, cd.high, cd.low, cd.close)
                    val decided = r.wins + r.losses
                    val pct = if (decided > 0) r.wins * 100.0 / decided else 0.0
                    out.append("\n$name  (${r.from.take(10)} se ${r.to.take(10)})\n")
                    out.append("Trades: ${r.trades}  Jeet: ${r.wins}  Haar: ${r.losses}  Barabar: ${r.ties}\n")
                    out.append("Jeet %%: %.1f%%   Profit/Loss: ₹%.0f\n".format(pct, r.profit))
                } catch (e: Exception) {
                    out.append("\n$name: Error: ${e.message}\n")
                }
                runOnUiThread { detailView.text = out.toString() }
            }
            runOnUiThread { statusView.text = "Backtest pura. Purana result aage bhi aisa hi rahe, yeh zaroori nahi." }
        }.start()
    }

    private fun show(pair: String, r: SignalResult) {
        signalView.text = when (r.signal) { "BUY" -> "BUY ▲ (UP)"; "SELL" -> "SELL ▼ (DOWN)"; else -> "NO TRADE" }
        signalView.setTextColor(Color.parseColor(when (r.signal) { "BUY" -> "#2ECC71"; "SELL" -> "#E74C3C"; else -> "#B0B0B0" }))
        detailView.text = "$pair  |  Close: ${r.price}\nUP: ${r.bullish}/4   DOWN: ${r.bearish}/4\n\n" + r.lines.joinToString("\n")
        statusView.text = "Last closed candle: ${r.candleTime} (IST)\nAuto refresh har 2 min"
        SignalEngine.notifyIfNew(this, pair, r)
    }
}
