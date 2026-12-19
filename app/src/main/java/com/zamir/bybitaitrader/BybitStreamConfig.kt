package com.zamir.bybitaitrader

/** Public Bybit stream subscription limits and symbol validation. */
object BybitStreamConfig {
    const val ENDPOINT = "wss://stream.bybit.com/v5/public/linear"
    const val HEARTBEAT_INTERVAL_MS = 20_000L
    const val MAX_RECONNECT_DELAY_MS = 30_000L
    const val MAX_STREAM_SYMBOLS = 205
    val DEFAULT_SYMBOLS = listOf("SUIUSDT", "WIFUSDT", "1000PEPEUSDT", "1000BONKUSDT", "1000FLOKIUSDT", "1000SHIBUSDT", "ARBUSDT", "OPUSDT", "INJUSDT", "TIAUSDT")
    val SYMBOLS: List<String> get() = DEFAULT_SYMBOLS

    fun normalizeSymbols(symbols: List<String>): List<String> {
        val normalized = symbols.asSequence()
            .map { it.trim().uppercase() }
            .filter { it.matches(Regex("[A-Z0-9]{2,20}USDT")) }
            .distinct()
            .take(MAX_STREAM_SYMBOLS)
            .toList()
        return normalized.ifEmpty { DEFAULT_SYMBOLS }
    }

    fun topics(symbols: List<String>, liquidationSymbols: List<String> = emptyList()): List<String> {
        val normalized = normalizeSymbols(symbols)
        val core = normalized.flatMap { symbol ->
            listOf("tickers.$symbol", "publicTrade.$symbol", "orderbook.50.$symbol", "kline.1.$symbol")
        }
        val liquidation = liquidationSymbols.asSequence()
            .map { it.trim().uppercase() }
            .filter { normalized.contains(it) }
            .distinct()
            .map { "allLiquidation.$it" }
            .toList()
        return core + liquidation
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
