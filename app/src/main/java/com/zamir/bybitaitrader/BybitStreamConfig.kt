package com.zamir.bybitaitrader

/** Conservative first subscription set; later replaced by the scanner's ranked liquid universe. */
object BybitStreamConfig {
    const val ENDPOINT = "wss://stream.bybit.com/v5/public/linear"
    const val HEARTBEAT_INTERVAL_MS = 20_000L
    const val MAX_RECONNECT_DELAY_MS = 30_000L
    val SYMBOLS = listOf("BTCUSDT", "ETHUSDT", "SOLUSDT", "XRPUSDT", "BNBUSDT", "DOGEUSDT", "ADAUSDT", "LINKUSDT", "AVAXUSDT", "SUIUSDT")
    fun topics(symbols: List<String>): List<String> = symbols.distinct().flatMap { symbol ->
        listOf("tickers.$symbol", "publicTrade.$symbol", "orderbook.50.$symbol", "allLiquidation.$symbol")
    }
    fun liquidatedPositionSide(exchangeSide: String): String? = when (exchangeSide) {
        "Buy" -> "LONG"
        "Sell" -> "SHORT"
        else -> null
    }
    fun reconnectDelayMs(attempt: Int): Long {
        val exponent = attempt.coerceIn(0, 5)
        return (1_000L shl exponent).coerceAtMost(MAX_RECONNECT_DELAY_MS)
    }
}
