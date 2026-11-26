package com.saurabh.forexsignal

object Indicators {

    /** EMA; values before enough data are NaN. Leading NaNs in input are skipped. */
    fun ema(src: DoubleArray, period: Int): DoubleArray {
        val out = DoubleArray(src.size) { Double.NaN }
        var start = 0
        while (start < src.size && src[start].isNaN()) start++
        if (src.size - start < period) return out
        var sum = 0.0
        for (i in start until start + period) sum += src[i]
        var prev = sum / period
        out[start + period - 1] = prev
        val k = 2.0 / (period + 1)
        for (i in start + period until src.size) {
            prev = src[i] * k + prev * (1 - k)
            out[i] = prev
        }
        return out
    }

    fun sma(src: DoubleArray, period: Int): DoubleArray {
        val out = DoubleArray(src.size) { Double.NaN }
        for (i in src.indices) {
            if (i < period - 1) continue
            var s = 0.0
            var ok = true
            for (j in i - period + 1..i) {
                if (src[j].isNaN()) { ok = false; break }
                s += src[j]
            }
            if (ok) out[i] = s / period
        }
        return out
    }

    /** Wilder RSI */
    fun rsi(close: DoubleArray, period: Int = 14): DoubleArray {
        val out = DoubleArray(close.size) { Double.NaN }
        if (close.size <= period) return out
        var gain = 0.0
        var loss = 0.0
        for (i in 1..period) {
            val d = close[i] - close[i - 1]
            if (d > 0) gain += d else loss -= d
        }
        var avgG = gain / period
        var avgL = loss / period
        out[period] = calc(avgG, avgL)
        for (i in period + 1 until close.size) {
            val d = close[i] - close[i - 1]
            avgG = (avgG * (period - 1) + (if (d > 0) d else 0.0)) / period
            avgL = (avgL * (period - 1) + (if (d < 0) -d else 0.0)) / period
            out[i] = calc(avgG, avgL)
        }
        return out
    }

    private fun calc(g: Double, l: Double): Double =
        if (l == 0.0) 100.0 else 100.0 - 100.0 / (1.0 + g / l)

    /** returns Pair(macdLine, signalLine) */
    fun macd(close: DoubleArray, fast: Int = 12, slow: Int = 26, sig: Int = 9): Pair<DoubleArray, DoubleArray> {
        val f = ema(close, fast)
        val s = ema(close, slow)
        val line = DoubleArray(close.size) { if (f[it].isNaN() || s[it].isNaN()) Double.NaN else f[it] - s[it] }
        return Pair(line, ema(line, sig))
    }

    /** Slow stochastic: returns Pair(%K, %D) */
    fun stochastic(high: DoubleArray, low: DoubleArray, close: DoubleArray, kLen: Int = 14, kSmooth: Int = 3, dLen: Int = 3): Pair<DoubleArray, DoubleArray> {
        val raw = DoubleArray(close.size) { Double.NaN }
        for (i in kLen - 1 until close.size) {
            var hh = Double.NEGATIVE_INFINITY
            var ll = Double.POSITIVE_INFINITY
            for (j in i - kLen + 1..i) {
                if (high[j] > hh) hh = high[j]
                if (low[j] < ll) ll = low[j]
            }
            raw[i] = if (hh == ll) 50.0 else (close[i] - ll) / (hh - ll) * 100.0
        }
        val k = sma(raw, kSmooth)
        return Pair(k, sma(k, dLen))
    }
}

data class SignalResult(
    val signal: String,        // BUY / SELL / NO TRADE
    val bullish: Int,
    val bearish: Int,
    val lines: List<String>,
    val candleTime: String,
    val price: Double
)

class Calc(val high: DoubleArray, val low: DoubleArray, val close: DoubleArray) {
    val e9 = Indicators.ema(close, 9)
    val e21 = Indicators.ema(close, 21)
    val r = Indicators.rsi(close, 14)
    val m: DoubleArray
    val ms: DoubleArray
    val k: DoubleArray
    val d: DoubleArray
    init {
        val md = Indicators.macd(close); m = md.first; ms = md.second
        val st = Indicators.stochastic(high, low, close); k = st.first; d = st.second
    }
}

object Strategy {
    /** Candles oldest -> newest, only CLOSED candles. */
    fun evaluate(time: List<String>, high: DoubleArray, low: DoubleArray, close: DoubleArray): SignalResult =
        evaluateAt(Calc(high, low, close), time, close.size - 1)

    /** Signal at candle n using only data up to n (indicators are causal). */
    fun evaluateAt(x: Calc, time: List<String>, n: Int): SignalResult {
        val e9 = x.e9; val e21 = x.e21; val r = x.r; val m = x.m; val ms = x.ms; val k = x.k; val d = x.d
        val close = x.close

        var bull = 0
        var bear = 0
        val lines = mutableListOf<String>()

        // 1. EMA 9/21
        val emaCrossUp = e9[n] > e21[n] && e9[n - 1] <= e21[n - 1]
        val emaCrossDn = e9[n] < e21[n] && e9[n - 1] >= e21[n - 1]
        if (e9[n] > e21[n]) bull++ else bear++
        lines += "EMA 9/21: " + (if (e9[n] > e21[n]) "UP ▲" else "DOWN ▼") +
                (if (emaCrossUp) "  (abhi cross up)" else if (emaCrossDn) "  (abhi cross down)" else "")

        // 2. MACD
        if (m[n] > ms[n]) bull++ else bear++
        lines += "MACD: " + (if (m[n] > ms[n]) "UP ▲" else "DOWN ▼") + "  (%.5f / %.5f)".format(m[n], ms[n])

        // 3. RSI 14: >50 bullish, <50 bearish
        if (r[n] > 50) bull++ else bear++
        lines += "RSI 14: %.1f ".format(r[n]) + when {
            r[n] >= 70 -> "OVERBOUGHT"
            r[n] <= 30 -> "OVERSOLD"
            r[n] > 50 -> "UP ▲"
            else -> "DOWN ▼"
        }

        // 4. Stochastic 14,3,3
        if (k[n] > d[n]) bull++ else bear++
        lines += "Stochastic: K %.1f / D %.1f ".format(k[n], d[n]) + when {
            k[n] >= 80 -> "OVERBOUGHT"
            k[n] <= 20 -> "OVERSOLD"
            k[n] > d[n] -> "UP ▲"
            else -> "DOWN ▼"
        }

        val overbought = r[n] >= 70 || k[n] >= 80
        val oversold = r[n] <= 30 || k[n] <= 20

        val signal = when {
            bull == 4 && !overbought -> "BUY"
            bear == 4 && !oversold -> "SELL"
            else -> "NO TRADE"
        }
        if (bull == 4 && overbought) lines += "Sab UP hain par overbought hai, isliye BUY nahi."
        if (bear == 4 && oversold) lines += "Sab DOWN hain par oversold hai, isliye SELL nahi."

        return SignalResult(signal, bull, bear, lines, time[n], close[n])
    }
}

data class BacktestResult(val interval: String, val from: String, val to: String,
                          val trades: Int, val wins: Int, val losses: Int, val ties: Int, val profit: Double)

object Backtest {
    /**
     * Har candle i par signal; trade candle i ke close par lagta hai (= agli candle ka open)
     * aur ek candle baad (expiry = timeframe) close hota hai. Ek signal ke baad agla trade
     * tabhi jab pichhla khatam ho. Barabar price = paisa wapas.
     */
    fun run(interval: String, time: List<String>, h: DoubleArray, l: DoubleArray, c: DoubleArray,
            payout: Double = 0.80, stake: Double = 100.0): BacktestResult {
        val x = Calc(h, l, c)
        var wins = 0; var losses = 0; var ties = 0; var profit = 0.0
        var i = 60
        while (i < c.size - 1) {
            val s = Strategy.evaluateAt(x, time, i).signal
            if (s != "NO TRADE") {
                val diff = c[i + 1] - c[i]
                when {
                    diff == 0.0 -> ties++
                    (s == "BUY" && diff > 0) || (s == "SELL" && diff < 0) -> { wins++; profit += stake * payout }
                    else -> { losses++; profit -= stake }
                }
                i += 2
            } else i++
        }
        return BacktestResult(interval, time[60], time[c.size - 1], wins + losses + ties, wins, losses, ties, profit)
    }
}
