# AI Arbitrage Android — 0.2.0 multi-venue paper terminal

This is an independent Android application project under `ai-arbitrage/`. It has its own Gradle settings, launcher activity and application ID (`com.zamir.aiarbitrage`). AI Trader's main branch and application module are not changed.

## Implemented
- Free public market data only: Binance Spot REST, Bybit V5 Spot REST, and optional OKX Spot REST.
- Binance is the anchor universe; Bybit and OKX are compared where the same liquid USDT market is available. OKX is optional: if its public feed is unavailable, the Binance/Bybit radar continues with two venues.
- No paid APIs, subscriptions, API keys, private account endpoints or real orders.
- Selects up to 20 liquid USDT spot markets, requiring at least two venue turnover feeds to clear the minimum threshold.
- Compares all available venue pairs in both directions: Binance ↔ Bybit, Binance ↔ OKX, and Bybit ↔ OKX when all required market data is present.
- Reads 20 levels from Binance and 50 levels from Bybit order books and estimates VWAP for a $25 test amount in both directions.
- Applies a 0.10% taker-fee assumption per leg; rejects books older than two seconds relative to the local receive time.
- Ranks opportunities by estimated net PnL after fees and depth-aware execution prices.
- Persistent local paper portfolio: $1,000 virtual quote balance on each venue. When an asset enters the paper universe, up to $25 of quote per venue is converted into pre-funded virtual inventory for that asset.
- Paired paper execution is all-or-none: both legs must have sufficient displayed depth and virtual inventory. It never submits exchange orders.
- Local trade journal (last 100), equity mark-to-market, realized PnL, 2-minute per-symbol cooldown, maximum 20 paper trades/day and a $40 daily loss stop.
- Distinct dark terminal UI with live radar cards, a virtual equity panel, venue indicators, a paper journal tab, and tap-to-open trade-intelligence details.
- Separate Android application ID: `com.zamir.aiarbitrage`.

## Current limitations
- REST polling every 60 seconds while the app is open; no WebSocket feed or guaranteed background scanning yet.
- The current fee model uses a flat 0.10% assumption per leg for all venues; venue/account-specific fee tiers must be verified before interpreting paper PnL.
- Paper fills assume both legs execute at the visible depth VWAP at the same snapshot. Real queue priority, latency, market impact beyond the fetched depth, partial fills and one-leg emergency recovery are not yet simulated.
- The initial 0.10% fee assumption is configurable in code but may differ from the user's actual account fee tier.
- The radar's estimated net edge and paper results are experimental, not evidence of guaranteed profitability.

## Next implementation gates
1. Add WebSocket market streams, reconnect and REST recovery with timestamp/sequence validation.
2. Model partial fills, asymmetric leg execution, hedge/flatten recovery and venue inventory drift.
3. Improve trade detail screens, diagnostics, charts and persistent scan statistics.
4. Add historical replay, out-of-sample validation and broader dynamic market coverage.
5. Test on a real Android device with network loss, process death, background restrictions and long-running scans.

The application must remain paper-only until these risk paths are implemented and tested.
