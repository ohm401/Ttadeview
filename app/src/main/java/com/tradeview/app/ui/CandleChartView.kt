package com.tradeview.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import com.tradeview.app.model.Candle
import kotlin.math.max
import kotlin.math.min

/** Candlestick + volume chart drawn on a Canvas, TradingView-style. */
class CandleChartView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    private val candles = ArrayList<Candle>()
    private var maxPrice = 0.0
    private var minPrice = 0.0
    private var maxVol = 0.0

    private val upPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#26A69A") }
    private val downPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#EF5350") }
    private val wickUp = Paint().apply { color = Color.parseColor("#26A69A"); strokeWidth = 2f }
    private val wickDown = Paint().apply { color = Color.parseColor("#EF5350"); strokeWidth = 2f }
    private val volPaint = Paint().apply { color = Color.parseColor("#3A4A5A") }
    private val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#8B949E"); textSize = 26f
    }
    private val gridPaint = Paint().apply {
        color = Color.parseColor("#1C2128"); strokeWidth = 1f
    }
    private val lastPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textSize = 24f
    }
    private val lastLine = Paint().apply {
        color = Color.parseColor("#F0B90B"); strokeWidth = 1.5f
    }

    fun setCandles(list: List<Candle>) {
        synchronized(candles) {
            candles.clear()
            candles.addAll(list)
            recompute()
        }
        postInvalidateOnAnimation()
    }

    fun updateLast(c: Candle) {
        synchronized(candles) {
            if (candles.isEmpty()) return
            val last = candles.last()
            if (c.openTime == last.openTime) {
                candles[candles.size - 1] = c
            } else if (c.openTime > last.openTime) {
                candles.add(c)
                if (candles.size > 500) candles.removeAt(0)
            }
            recompute()
        }
        postInvalidateOnAnimation()
    }

    private fun recompute() {
        if (candles.isEmpty()) return
        maxPrice = candles.maxOf { it.high }
        minPrice = candles.minOf { it.low }
        maxVol = candles.maxOf { it.volume }
        if (maxPrice == minPrice) maxPrice = minPrice + 1.0
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val list = synchronized(candles) { ArrayList(candles) }
        if (list.isEmpty()) return

        val w = width.toFloat()
        val h = height.toFloat()
        val priceTop = 0f
        val priceBottom = h * 0.78f
        val volBottom = h * 0.97f

        // Grid
        for (i in 1..4) {
            val y = priceTop + (priceBottom - priceTop) * i / 5f
            canvas.drawLine(0f, y, w, y, gridPaint)
        }

        val slot = w / list.size
        val bodyW = max(2f, slot * 0.62f)
        val priceRange = (maxPrice - minPrice).toFloat()

        fun yOf(p: Double): Float =
            priceBottom - ((p - minPrice) / priceRange).toFloat() * (priceBottom - priceTop)

        list.forEachIndexed { i, c ->
            val x = slot * i + slot / 2f
            val yO = yOf(c.open); val yC = yOf(c.close)
            val up = c.close >= c.open
            // Wick
            canvas.drawLine(x, yOf(c.high), x, yOf(c.low), if (up) wickUp else wickDown)
            // Body
            val top = min(yO, yC); val bot = max(yO, yC)
            canvas.drawRect(x - bodyW / 2f, top, x + bodyW / 2f, max(bot, top + 1.5f), if (up) upPaint else downPaint)
            // Volume
            if (maxVol > 0) {
                val vh = (c.volume / maxVol).toFloat() * (volBottom - priceBottom)
                canvas.drawRect(x - bodyW / 2f, volBottom - vh, x + bodyW / 2f, volBottom, volPaint)
            }
        }

        // Price axis labels
        for (i in 0..4) {
            val p = maxPrice - priceRange * i / 4.0
            val y = priceTop + (priceBottom - priceTop) * i / 4f
            canvas.drawText(String.format("%.2f", p), 12f, y - 8f, axisPaint)
        }

        // Last price line + tag
        val last = list.last()
        val yl = yOf(last.close)
        canvas.drawLine(0f, yl, w, yl, lastLine)
        val tag = String.format("%.2f", last.close)
        val tw = lastPaint.measureText(tag)
        canvas.drawRect(w - tw - 20f, yl - 18f, w, yl + 18f, lastLine)
        canvas.drawText(tag, w - tw - 12f, yl + 8f, lastPaint)
    }
}
