# Phase 4A — Smart Market Intelligence

## Scope
- Public Bybit linear market data only; no authentication or private endpoints.
- Rolling trade-derived CVD and quantity-weighted VWAP for 1m, 5m and 15m.
- Trade-volume profile and approximate POC using an explicit price bucket size.
- Bounded 1m/5m candle stores with in-progress update replacement, confirmed-candle immutability, freshness and gap flags.
- All outputs remain informational until replay tests and paper-forward validation are complete.

## Calculation semantics
- CVD = buyer-aggressor quantity minus seller-aggressor quantity; this is contract/base quantity, not USDT notional.
- VWAP = sum(price × quantity) / sum(quantity), using public trades inside the named time window.
- Volume profile groups public-trade quantity into caller-configured price buckets. POC is the midpoint of the bucket with greatest quantity; it is an approximation, not an exchange-provided exact profile.
- Kline OHLCV does not provide exact volume-at-price and must not be used to claim exact POC.
- A snapshot exposes the newest trade timestamp and a freshness flag. Missing or stale data is unavailable, never silently replaced by zero.
- Candle gaps are explicit; consumers must not interpolate missing bars for signal decisions.

## Safety
- Demo-only; no live order placement.
- Preserve TP 1.7%, SL 2%, and 0.25% virtual-equity risk per trade.
- No new feature may alter entry decisions in Phase 4A.


## Global REST endpoint failover
- Market scanner and REST order-book recovery use the same public API transport.
- Order-book recovery must not call api.bybit.com directly; it uses the shared failover across Bybit's documented global hosts.
- Account-specific regional endpoints are not guessed from the phone's current IP or VPN location.
