package com.tradeview.app.model

/** One OHLCV candle. */
data class Candle(
    val openTime: Long,
    var open: Double,
    var high: Double,
    var low: Double,
    var close: Double,
    var volume: Double
)

/** A single order in the Level 3 book (market-by-order). */
data class Order(
    val orderId: Long,
    val side: Side,
    val price: Double,
    var qty: Double
) {
    enum class Side { BID, ASK }
}

/** Aggregated price level, derived from the L3 orders at one price point. */
data class BookLevel(
    val price: Double,
    val qty: Double,
    val orderCount: Int
)

/** Full L3 snapshot handed to the UI. */
data class BookSnapshot(
    val bids: List<BookLevel>,
    val asks: List<BookLevel>,
    /** Individual orders, market-by-order (L3). */
    val bidOrders: List<Order>,
    val askOrders: List<Order>,
    val lastUpdateId: Long
)

data class Ticker(
    val symbol: String,
    val lastPrice: Double,
    val changePercent: Double
)
