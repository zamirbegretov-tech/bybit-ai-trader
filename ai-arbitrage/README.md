# AI Arbitrage Android — 0.1.0 foundation

This is an independent Android application project under `ai-arbitrage/`. It has its own Gradle settings, launcher activity and application ID (`com.zamir.aiarbitrage`). It does not replace or modify the AI Trader app.

## Current milestone
- Free public market data only: Binance Spot REST and Bybit V5 Spot REST.
- No paid APIs, subscriptions, API keys, private account endpoints or real orders.
- Intersects liquid USDT spot markets available on both venues and selects up to 20 by common reported turnover.
- Reads up to 20 levels from both order books and estimates VWAP for a $25 test amount in both directions.
- Applies a 0.10% taker-fee assumption per leg and rejects snapshots whose local receive timestamps differ from the scan time by more than two seconds.
- Ranks opportunities by estimated net PnL after fees and displayed depth. The current radar is read-only: a signal is not yet a completed paper trade or proof of profit.

## Next implementation gates
1. Add a persistent pre-funded paper portfolio with quote balances and per-asset inventory on both venues.
2. Add paired paper execution, atomic two-leg fills, partial-fill / one-leg failure handling, cooldowns and daily risk limits.
3. Add detailed trade cards, trade journal, realized/unrealized PnL and balance reconciliation.
4. Add WebSocket market streams, reconnect and REST recovery.
5. Add historical replay, out-of-sample validation and broader dynamic market coverage.

## Important
The app currently performs public-data scanning only. It must remain paper-only until paired execution, persistence, realistic fill simulation and risk controls pass tests. Scanning is active while the app is open; Android background scheduling is not guaranteed to run continuously.
