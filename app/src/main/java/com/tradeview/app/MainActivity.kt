package com.tradeview.app

import android.annotation.SuppressLint
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.tradeview.app.data.BinanceClient
import com.tradeview.app.market.OrderBookEngine
import com.tradeview.app.model.BookSnapshot
import com.tradeview.app.model.Ticker
import com.tradeview.app.ui.CandleChartView

/**
 * TradeView : mini TradingView mobile.
 * - Chandeliers temps réel (WebSocket Binance)
 * - Sélecteur d'unités de temps
 * - Carnet d'ordre Niveau 3 (market-by-order) en plus du Niveau 2
 */
class MainActivity : AppCompatActivity() {

    private lateinit var chart: CandleChartView
    private lateinit var ladderBid: LinearLayout
    private lateinit var ladderAsk: LinearLayout
    private lateinit var titleView: TextView
    private lateinit var bookHeader: TextView

    private var symbol = "BTCUSDT"
    private var interval = "1m"
    private var showL3 = true

    private val engine = OrderBookEngine(levelsToExpose = 20, listener = { snap ->
        runOnUiThread { renderBook(snap) }
    })

    private val client = BinanceClient(
        onKline = { c -> runOnUiThread { chart.updateLast(c) } },
        onKlineClosed = { c -> runOnUiThread { chart.updateLast(c) } },
        onDepthSnapshot = { b, a, id ->
            engine.onSnapshot(b.map { it.first to it.second }, a.map { it.first to it.second })
            runOnUiThread { Toast.makeText(this, "Carnet chargé (id $id)", Toast.LENGTH_SHORT).show() }
        },
        onDepthDelta = { b, a, id -> engine.onDelta(b, a, id) },
        onCandles = { list -> runOnUiThread { chart.setCandles(list) } },
        onTickers = { list -> runOnUiThread { showSymbolPicker(list) } }
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        startStream()
    }

    // ---------------- UI ----------------

    private fun buildUi() {
        val root = ScrollView(this).apply { setBackgroundColor(Color.parseColor("#0D1117")) }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
        }
        root.addView(col)

        // Title + symbol change
        titleView = TextView(this).apply {
            text = "$symbol · $interval"
            setTextColor(Color.WHITE)
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
        }
        col.addView(titleView)
        col.addView(button("Changer de paire") { client.fetchTickers() })

        // Timeframes
        col.addView(timeframeRow(listOf("1m", "5m", "15m", "1h", "4h", "1d")))

        // Chart
        chart = CandleChartView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 900
            )
        }
        col.addView(chart)

        // Book header
        bookHeader = TextView(this).apply {
            text = "Carnet Niveau 3 (market-by-order)"
            setTextColor(Color.parseColor("#F0B90B"))
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 24, 0, 8)
        }
        col.addView(bookHeader)

        // L2 / L3 tabs
        col.addView(LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }.let { tabs ->
            tabs.addView(button("Niveau 2") { showL3 = false; refreshBookLabel() })
            tabs.addView(button("Niveau 3") { showL3 = true; refreshBookLabel() })
            tabs
        })

        // Ask side (red) above, bid side (green) below, like a ladder
        ladderAsk = column()
        col.addView(ladderAsk)
        ladderBid = column()
        col.addView(ladderBid)

        setContentView(root)
        refreshBookLabel()
    }

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun timeframeRow(intervals: List<String>): View {
        val row = HorizontalScrollView(this)
        val inner = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        intervals.forEach { tf ->
            inner.addView(button(tf) {
                interval = tf
                startStream()
            })
        }
        row.addView(inner)
        return row
    }

    private fun button(label: String, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            setAllCaps(false)
            textSize = 13f
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, 8, 16, 8) }
        }

    @SuppressLint("SetTextI18n")
    private fun refreshBookLabel() {
        bookHeader.text = if (showL3)
            "Carnet Niveau 3 (market-by-order)" else "Carnet Niveau 2 (agrégé)"
        titleView.text = "$symbol · $interval"
    }

    // ---------------- Data flow ----------------

    private fun startStream() {
        titleView.text = "$symbol · $interval"
        chart.setCandles(emptyList())
        engine.onSnapshot(emptyList(), emptyList())
        client.markSnapshotApplied()
        client.fetchCandles(symbol, interval)
        client.fetchDepthSnapshot(symbol)
        client.connectStreams(symbol, interval)
    }

    private fun showSymbolPicker(tickers: List<Ticker>) {
        val names = tickers.take(60).map { "${it.symbol}  ${it.lastPrice} (${it.changePercent}%)" }
        AlertDialog.Builder(this)
            .setTitle("Choisir une paire")
            .setItems(names.toTypedArray()) { _, which ->
                symbol = tickers[which].symbol
                startStream()
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    // ---------------- Book rendering ----------------

    private fun renderBook(snap: BookSnapshot) {
        ladderAsk.removeAllViews()
        ladderBid.removeAllViews()
        if (showL3) renderL3(snap) else renderL2(snap)
    }

    private fun renderL2(snap: BookSnapshot) {
        snap.asks.take(12).reversed().forEach { lvl ->
            ladderAsk.addView(bookRow(lvl.price, lvl.qty, lvl.orderCount, ask = true))
        }
        snap.bids.take(12).forEach { lvl ->
            ladderBid.addView(bookRow(lvl.price, lvl.qty, lvl.orderCount, ask = false))
        }
    }

    private fun renderL3(snap: BookSnapshot) {
        snap.askOrders.take(12).reversed().forEach { o ->
            ladderAsk.addView(orderRow(o.orderId, o.price, o.qty, ask = true))
        }
        snap.bidOrders.take(12).forEach { o ->
            ladderBid.addView(orderRow(o.orderId, o.price, o.qty, ask = false))
        }
    }

    @SuppressLint("SetTextI18n")
    private fun bookRow(price: Double, qty: Double, orders: Int, ask: Boolean): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun t(text: String, color: String, weight: Float, align: Int = Gravity.START) =
            TextView(this).apply {
                this.text = text
                setTextColor(Color.parseColor(color))
                textSize = 13f
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight)
                gravity = align
            }
        val color = if (ask) "#EF5350" else "#26A69A"
        row.addView(t(String.format("%.2f", price), color, 1f))
        row.addView(t(String.format("%.5f", qty), "#E6EDF3", 1f, Gravity.CENTER))
        row.addView(t("$orders ordres", "#8B949E", 1f, Gravity.END))
        row.setPadding(8, 6, 8, 6)
        return row
    }

    @SuppressLint("SetTextI18n")
    private fun orderRow(orderId: Long, price: Double, qty: Double, ask: Boolean): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun t(text: String, color: String, weight: Float, align: Int = Gravity.START) =
            TextView(this).apply {
                this.text = text
                setTextColor(Color.parseColor(color))
                textSize = 12f
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight)
                gravity = align
            }
        val color = if (ask) "#EF5350" else "#26A69A"
        row.addView(t("#$orderId", "#8B949E", 1.2f))
        row.addView(t(String.format("%.2f", price), color, 1f))
        row.addView(t(String.format("%.5f", qty), "#E6EDF3", 1f, Gravity.END))
        row.setPadding(8, 6, 8, 6)
        return row
    }

    override fun onDestroy() {
        client.disconnect()
        super.onDestroy()
    }
}
