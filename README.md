# Bybit AI Trader 0.2 — demo only
- Retrieves Bybit linear tickers and filters all USDT perpetuals with >= $1M 24h turnover.
- Concurrent 15m candle analysis (4 workers), EMA 9/21, RSI 14, ATR 14.
- CoinDesk and Cointelegraph RSS headlines with simple keyword sentiment (not an AI news model).
- Simplified EMA crossover historical test on available 15m candles, approximate fees.
- Virtual $1,000 paper account, 0.25% nominal risk, ATR stop, 2R target, approximate fees, one open position, max 10 entries/day and -$10 daily stop.
- Android WorkManager periodic scan (15-minute minimum, OS may delay it), plus one-minute refresh while app is open.

No live orders or API keys. This is a research prototype, not proof of profitability. News keyword matching can misread context. Backtest omits full spread, funding, slippage, liquidation and intrabar execution. A mobile background task is not a guaranteed 24/7 service; robust continuous monitoring needs a secured backend.