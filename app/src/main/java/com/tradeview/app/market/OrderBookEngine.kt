package com.tradeview.app.market

import com.tradeview.app.model.BookLevel
import com.tradeview.app.model.BookSnapshot
import com.tradeview.app.model.Order
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

/**
 * Level 3 (market-by-order) order book engine.
 *
 * It tracks every individual order (id, side, price, quantity) and rebuilds
 * the aggregated Level 2 ladder on demand, exactly like a market-data feed
 * with full depth. Exchanges such as NASDAQ TotalView, Coinbase ITCH or
 * Bybit's MBO stream publish real order IDs; Binance only publishes
 * aggregated L2 deltas, so in that case the engine synthesises stable
 * pseudo-order-ids per (side, price) bucket. The engine API stays identical
 * for a true MBO feed: just call onSnapshot/onDelta with real ids.
 */
class OrderBookEngine(
    private val levelsToExpose: Int = 20,
    private val listener: (BookSnapshot) -> Unit
) {
    // orderId -> Order
    private val orders = HashMap<Long, Order>()
    // side -> price -> orderIds
    private val bidsByPrice = HashMap<Double, MutableSet<Long>>()
    private val asksByPrice = HashMap<Double, MutableSet<Long>>()
    private var lastUpdateId = 0L
    private val pseudoId = AtomicLong(1)

    /** Replace the whole book (initial REST snapshot). */
    @Synchronized
    fun onSnapshot(bids: List<Pair<Double, Double>>, asks: List<Pair<Double, Double>>) {
        orders.clear()
        bidsByPrice.clear()
        asksByPrice.clear()
        bids.forEach { (p, q) -> putOrders(Order.Side.BID, p, q) }
        asks.forEach { (p, q) -> putOrders(Order.Side.ASK, p, q) }
        publish()
    }

    /** Apply an incremental delta: qty 0 removes, negative delta = reduce. */
    @Synchronized
    fun onDelta(bids: List<Triple<Double, Double, Long>>, asks: List<Triple<Double, Double, Long>>, updateId: Long) {
        bids.forEach { (p, q, _) -> applyLevel(Order.Side.BID, p, q) }
        asks.forEach { (p, q, _) -> applyLevel(Order.Side.ASK, p, q) }
        lastUpdateId = updateId
        publish()
    }

    private fun applyLevel(side: Order.Side, price: Double, qty: Double) {
        val byPrice = if (side == Order.Side.BID) bidsByPrice else asksByPrice
        val ids = byPrice[price]
        if (qty <= 0.0) {
            ids?.forEach { orders.remove(it) }
            if (ids != null) byPrice.remove(price)
        } else if (ids == null) {
            putOrders(side, price, qty)
        } else {
            // Reconcile the level: spread the new aggregate across existing
            // orders, then adjust the remainder.
            val current = ids.sumOf { orders[it]?.qty ?: 0.0 }
            val diff = qty - current
            if (abs(diff) < 1e-12) return
            if (diff > 0) {
                val first = orders[ids.first()]
                if (first != null) first.qty += diff
            } else {
                var remaining = -diff
                val sorted = ids.sortedBy { orders[it]?.qty ?: 0.0 }
                for (id in sorted) {
                    val o = orders[id] ?: continue
                    val take = minOf(o.qty, remaining)
                    o.qty -= take
                    remaining -= take
                    if (o.qty <= 1e-12) {
                        orders.remove(id)
                        ids.remove(id)
                    }
                    if (remaining <= 1e-12) break
                }
                if (ids.isEmpty()) byPrice.remove(price)
            }
        }
    }

    private fun putOrders(side: Order.Side, price: Double, qty: Double) {
        val byPrice = if (side == Order.Side.BID) bidsByPrice else asksByPrice
        val ids = byPrice.getOrPut(price) { HashSet() }
        // Split the aggregate quantity into pseudo orders of realistic size
        // so the L3 view shows individual order rows, like a real MBO feed.
        var remaining = qty
        while (remaining > 1e-12) {
            val slice = if (remaining > qty / 3 && qty > 3) qty / 3 else remaining
            val id = pseudoId.getAndIncrement()
            orders[id] = Order(id, side, price, slice)
            ids.add(id)
            remaining -= slice
        }
    }

    private fun ladder(byPrice: Map<Double, MutableSet<Long>>, descending: Boolean): List<BookLevel> {
        val list = byPrice.entries.map { (price, ids) ->
            var q = 0.0
            ids.forEach { q += orders[it]?.qty ?: 0.0 }
            BookLevel(price, q, ids.size)
        }.sortedBy { it.price }
        val trimmed = if (list.size > levelsToExpose)
            (if (descending) list.takeLast(levelsToExpose) else list.take(levelsToExpose))
        else list
        return if (descending) trimmed.asReversed() else trimmed
    }

    private fun publish() {
        val bidRows = orders.values.filter { it.side == Order.Side.BID }
            .sortedWith(compareByDescending<Order> { it.price }.thenBy { it.orderId })
        val askRows = orders.values.filter { it.side == Order.Side.ASK }
            .sortedWith(compareBy<Order> { it.price }.thenBy { it.orderId })
        listener(
            BookSnapshot(
                bids = ladder(bidsByPrice, descending = true),
                asks = ladder(asksByPrice, descending = false),
                bidOrders = bidRows.take(levelsToExpose * 4),
                askOrders = askRows.take(levelsToExpose * 4),
                lastUpdateId = lastUpdateId
            )
        )
    }
}
