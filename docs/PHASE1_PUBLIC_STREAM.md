# Phase 1 — public Bybit stream integration

Verified artifact: Android `0.10.0` (versionCode `18`).

## Implemented in the Android app
- One public-only Bybit V5 linear WebSocket connection: `wss://stream.bybit.com/v5/public/linear`.
- Bounded initial universe of 10 liquid USDT perpetual symbols.
- Topics per symbol: ticker, public trades, order book depth 50, and all-liquidation events.
- 20-second application-level ping heartbeat and reconnect backoff with jitter.
- Order-book snapshot/delta processing uses the existing bounded in-memory book and rejects invalid/stale state.
- Trade-flow CVD is accumulated from connection start; it is not historical CVD.
- Ticker data includes public open interest and funding fields when Bybit provides them.
- Liquidation events preserve Bybit's position-side mapping (`Buy` means a LONG position was liquidated; `Sell` means SHORT). The UI labels the event price as bankruptcy price and derived notional as approximate.
- Screens read persisted public data and show stale/no-data state instead of presenting old values as live.

## Explicit limitations
- The first subscription universe is fixed at 10 symbols; it is not yet dynamically ranked from the scanner.
- This slice does not yet include kline WebSocket, REST snapshot recovery, rolling multi-window CVD, VWAP, volume profile, or signal integration.
- New analytics are informational only and do not open or modify demo positions.
- Android foreground services remain subject to OS limits and network availability; this is not guaranteed 24/7 execution.
- No private topics, API keys, or live order placement are used.

## Validation required before release
- `testDebugUnitTest` and `assembleDebug` must both pass.
- Confirm subscription acknowledgements, snapshot/delta recovery, reconnect behavior, and stale-data display on a physical Android device.
- Do not publish an APK as release-ready until device smoke tests pass.