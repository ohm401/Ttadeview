package com.tradeview.app.data

import com.tradeview.app.model.Candle
import com.tradeview.app.model.Ticker
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Binance market data client: REST snapshots + combined WebSocket streams
 * (kline for candles, depth for the order book).
 */
class BinanceClient(
    private val onKline: (Candle) -> Unit,
    private val onKlineClosed: (Candle) -> Unit,
    private val onDepthSnapshot: (List<Triple<Double, Double, Long>>, List<Triple<Double, Double, Long>>, Long) -> Unit,
    private val onDepthDelta: (List<Triple<Double, Double, Long>>, List<Triple<Double, Double, Long>>, Long) -> Unit,
    private val onCandles: (List<Candle>) -> Unit,
    private val onTickers: (List<Ticker>) -> Unit
) {
    private val http = OkHttpClient.Builder()
        .pingInterval(20, TimeUnit.SECONDS)
        .build()
    private var ws: WebSocket? = null
    private var lastUpdateId = 0L
    private var buffered: MutableList<Triple<Double, Double, Long>>? = null

    // ---------------- REST ----------------

    fun fetchCandles(symbol: String, interval: String) {
        Thread {
            try {
                val body = get("https://api.binance.com/api/v3/klines?symbol=$symbol&interval=$interval&limit=500")
                val arr = JSONArray(body)
                val out = ArrayList<Candle>(arr.length())
                for (i in 0 until arr.length()) {
                    val k = arr.getJSONArray(i)
                    out.add(Candle(k.getLong(0), k.getDouble(1), k.getDouble(2), k.getDouble(3), k.getDouble(4), k.getDouble(5)))
                }
                onCandles(out)
            } catch (_: Exception) {
            }
        }.start()
    }

    fun fetchDepthSnapshot(symbol: String) {
        Thread {
            try {
                val body = get("https://api.binance.com/api/v3/depth?symbol=$symbol&limit=1000")
                val o = JSONObject(body)
                lastUpdateId = o.getLong("lastUpdateId")
                onDepthSnapshot(parseLevels(o.getJSONArray("bids")), parseLevels(o.getJSONArray("asks")), lastUpdateId)
            } catch (_: Exception) {
            }
        }.start()
    }

    fun fetchTickers() {
        Thread {
            try {
                val body = get("https://api.binance.com/api/v3/ticker/24hr")
                val arr = JSONArray(body)
                val out = ArrayList<Ticker>()
                for (i in 0 until arr.length()) {
                    val t = arr.getJSONObject(i)
                    val s = t.getString("symbol")
                    if (s.endsWith("USDT")) {
                        out.add(Ticker(s, t.getDouble("lastPrice"), t.getDouble("priceChangePercent")))
                    }
                }
                out.sortByDescending { t -> t.lastPrice }
                onTickers(out)
            } catch (_: Exception) {
            }
        }.start()
    }

    private fun get(url: String): String =
        http.newCall(Request.Builder().url(url).build()).execute().body?.string()
            ?: error("empty response")

    private fun parseLevels(arr: JSONArray): List<Triple<Double, Double, Long>> {
        val out = ArrayList<Triple<Double, Double, Long>>(arr.length())
        for (i in 0 until arr.length()) {
            val lvl = arr.getJSONArray(i)
            out.add(Triple(lvl.getDouble(0), lvl.getDouble(1), 0L))
        }
        return out
    }

    // ---------------- WebSocket ----------------

    fun connectStreams(symbol: String, interval: String) {
        disconnect()
        val stream = "${symbol.lowercase()}@kline_$interval/${symbol.lowercase()}@depth@100ms"
        val request = Request.Builder()
            .url("wss://stream.binance.com:9443/stream?streams=$stream")
            .build()
        ws = http.newWebSocket(request, object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                try {
                    val msg = JSONObject(text)
                    val data = msg.optJSONObject("data") ?: return
                    when {
                        data.has("k") -> handleKline(data.getJSONObject("k"))
                        data.has("b") -> handleDepth(data)
                    }
                } catch (_: Exception) {
                }
            }
        })
    }

    fun disconnect() {
        ws?.close(1000, "bye")
        ws = null
    }

    private fun handleKline(k: JSONObject) {
        val candle = Candle(
            k.getLong("t"), k.getDouble("o"), k.getDouble("h"),
            k.getDouble("l"), k.getDouble("c"), k.getDouble("v")
        )
        if (k.getBoolean("x")) onKlineClosed(candle) else onKline(candle)
    }

    /**
     * Binance depth diff: U = first event id to apply, u = last id.
     * Buffers events received before the REST snapshot.
     */
    private fun handleDepth(d: JSONObject) {
        val u = d.getLong("u")
        val bids = parseTriplet(d.getJSONArray("b"))
        val asks = parseTriplet(d.getJSONArray("a"))
        if (lastUpdateId == 0L) {
            if (u > lastUpdateId) buffered?.addAll(bids + asks)
            return
        }
        if (u <= lastUpdateId) return // stale event
        lastUpdateId = u
        onDepthDelta(bids, asks, u)
    }

    private fun parseTriplet(arr: JSONArray): MutableList<Triple<Double, Double, Long>> {
        val out = ArrayList<Triple<Double, Double, Long>>(arr.length())
        for (i in 0 until arr.length()) {
            val lvl = arr.getJSONArray(i)
            out.add(Triple(lvl.getDouble(0), lvl.getDouble(1), 0L))
        }
        return out
    }

    fun markSnapshotApplied() {
        lastUpdateId = 0L
        buffered = ArrayList()
    }
}
