# Institutional AI Trader — implementation roadmap

## Product decision
- Android app + free public data sources only.
- Hybrid strategy, demo/paper trading only. No live order endpoints, no API keys.
- Strategy-specific demo rules: «Лонги у дна» uses TP 5%, SL 2%, $300 notional per position, up to 3 concurrent positions, and $3,000 starting demo balance. Other strategies retain their own explicitly tested configuration; do not silently apply one strategy's TP/SL to another. Preserve demo balance/history during upgrades.
- No paid market-data, news, hosting, or LLM dependency. No claim of guaranteed 24/7 execution on Android.

## Architecture
1. **MarketData layer** — Bybit V5 REST bootstrap + public WebSocket streams. One connection manager, subscription scheduler, reconnect/backoff, ping/pong, sequence validation, stale-data flags and bounded in-memory buffers.
2. **Feature layer** — order-book imbalance/depth, spread, microprice, trade delta/CVD, volume bursts, realized volatility, VWAP/volume profile, funding, open interest, basis and liquidation events where public feed supports them.
3. **Context layer** — BTC/ETH market regime, cross-asset correlation/relative strength, news by asset, macro calendar, delayed institutional/ETF/CFTC/SEC context.
4. **Decision layer** — interpretable multi-factor score with independent LONG/SHORT scores, regime-specific thresholds, hard vetoes and explicit WAIT state. Missing/stale data must reduce confidence or veto entry; never silently substitute zero.
5. **Risk & paper execution** — isolated virtual portfolio, conservative fill/slippage model, fees/funding, intrabar stop/target ambiguity policy, idempotent trade events and daily safeguards.
6. **Observability** — data freshness, source health, signal explanations, decision journal, trade journal, strategy metrics and exportable diagnostics.

## Data sources and honesty rules
- Bybit public V5 market REST/WebSocket: primary live market source. Subscribe selectively; do not open a WebSocket subscription for every symbol at once. Start with a liquid universe, then rank/expand.
- SEC EDGAR public APIs: filings/submissions and company facts. 13F holdings are delayed disclosures, not real-time positioning or proof of a current trade.
- CFTC COT public reports/API: weekly positioning categories for covered futures markets. Use CME Bitcoin futures coverage only where the dataset actually provides it; do not label it as all crypto-market positioning.
- ETF flow context: only use a source with a documented, legally usable public feed or manually maintained official issuer data. If a free source is scraped, mark it unofficial/fragile, timestamp it, and never make it a hard entry trigger.
- Public exchange/issuer/official news RSS: store source, published time, retrieved time, asset tags and original URL. Sentiment is contextual evidence, not a directional command.
- No public source reveals all Wall Street orders, private fund positions or complete whale identity. Label observations as public proxy data.

## Current engineering increments
- 0.10.13: corrected the «Лонги у дна» paper exit policy (TP 5%, SL 2%), added stale-price protection, and aligned dashboard labels with the selected demo configuration. Unit tests cover the exit thresholds.
- 0.10.14: added a transparent market-regime classifier (risk-on, risk-off, mixed, high-volatility, insufficient-data) and an independent paper-portfolio risk guard (duplicate-symbol block, 3-position cap, $300 per-position cap, 30% total exposure cap, 1% daily loss limit). These are tested foundations; they are not yet wired into live scan/entry orchestration or shown in the UI. Do not claim their decisions affect trading until integration tests prove it.

## Implementation phases

### Phase 0 — baseline, correctness and safety
- Add unit tests around risk sizing, TP/SL symmetry, fees, daily loss limits, max positions and trade-state transitions.
- Fix the asymmetric TP default (LONG 3%, SHORT 5%) by using one validated setting for both directions.
- Audit the fixed +20 component in the hybrid score; remove arbitrary base points and calibrate score components against labeled outcomes.
- Correct the hybrid coverage bottleneck (currently only top 10 liquid symbols receive hybrid analysis); implement staged universe scanning with rate-limit budgets.
- Make missing market data explicit. Do not manage a position using a different/older snapshot without recording it.
- Reconcile virtual position exits against fresh mark/last price and model gaps/slippage; log delayed exits.
- Add schema versioning and safe migration for SharedPreferences state.

**Exit gate:** deterministic unit tests pass; no live order code; demo ledger survives upgrade; identical TP/SL settings for LONG and SHORT.

### Phase 1 — resilient market data
- WebSocket feeds: orderbook depth 50, public trades, tickers, kline; subscribe/unsubscribe by ranked symbol.
- Apply orderbook snapshots and deltas correctly; reset on new snapshot, detect sequence gaps, discard stale books.
- Maintain bounded rolling buffers and compute connection/data freshness.
- REST fallback only for bootstrap/recovery, with rate-limit-aware sampling and jittered backoff.
- UI data-health panel: connected, last update, stale symbols, dropped messages, REST fallback state.

**Exit gate:** reconnect and snapshot/delta tests; stable operation during network loss/recovery; no stale book can generate a trade.

### Phase 2 — professional microstructure features
- Order-book imbalance at multiple depth bands, spread, depth slope, microprice.
- Aggressive buy/sell volume delta and CVD over multiple windows.
- Volume profile/POC and anchored VWAP; avoid implying these reveal hidden institutional orders.
- Funding/OI change, basis, liquidation bursts and long/short crowding context.
- Spoofing-like patterns only as a low-confidence anomaly alert, never as proof of manipulation.

**Exit gate:** replay fixtures produce reproducible feature values; missing channels produce explicit unavailable status.

### Phase 3 — macro and institutional context
- SEC EDGAR ingestion for selected publicly listed asset managers/exchanges and relevant filings; classify filing type and publication timestamp.
- CFTC COT weekly series with report date and release date shown separately.
- ETF flow module with provider/source attribution, update timestamp, coverage and confidence; no fabricated or inferred daily flows.
- BTC/ETH regime dashboard and macro event blackout/volatility warnings using free official calendars where available.
- Separate current market data from delayed institutional context in the UI and scoring.

**Exit gate:** every data item shows source + as-of time + delay class; delayed data cannot masquerade as real-time.

### Phase 4 — news intelligence
- Deduplicate by canonical URL/title, detect syndication, parse publication time and asset relevance.
- Replace global keyword score with per-asset evidence and source reliability.
- Detect event categories (exchange incident, exploit, regulation, ETF, listing, macro) and distinguish confirmed facts from commentary.
- Sentiment remains a small, capped feature; critical negative event can trigger WAIT/blackout, not automatic SHORT.

**Exit gate:** manually reviewed test set for false positives, duplicate stories and asset tagging.

### Phase 5 — decision engine and strategy research
- Market regime classifier: trend, range, high-volatility, low-liquidity, event-risk.
- Independent LONG/SHORT evidence vectors; conflict -> WAIT.
- Score calibration using walk-forward splits and out-of-sample periods; no tuning on the test set.
- Add realistic fee, spread, slippage, funding, latency and conservative intrabar fill assumptions to backtests.
- Compare baseline, hybrid, breakout, pullback and mean-reversion strategies; retain a strategy only if it survives out-of-sample and paper-forward tests.
- No reinforcement learning or automatic parameter self-modification in production until there is enough clean, versioned data.

**Exit gate:** report expectancy, profit factor, max drawdown, trade count, exposure, fees, slippage and confidence intervals; compare to baseline.

### Phase 6 — demo execution, dashboard and forward validation
- For «Лонги у дна», preserve TP 5%, SL 2%, $300 notional per position, up to 3 concurrent positions; other strategies use their own separately documented risk profile. Add max portfolio heat, correlated-position cap, cooldown and daily stop.
- Add max portfolio heat, correlated-position cap, cooldown and daily stop.
- Show “Why this trade?” with evidence, counter-evidence, data freshness, entry/exit plan and vetoes.
- Show per-strategy and per-symbol performance; separate closed and open PnL.
- Run at least 4–6 weeks of paper-forward validation before considering any change in risk policy. This is a validation target, not a profitability guarantee.

## Initial dashboard sections
1. Market overview / BTC regime
2. Market scanner and ranked opportunities
3. Smart Money & institutional context
4. Order Flow / liquidity heatmap
5. News & macro events
6. Demo positions
7. Trade history and decision explanations
8. Strategy lab / walk-forward results
9. Data health and diagnostics
10. Settings / risk controls

## Acceptance criteria for every release
- Demo-only invariant: no private trading endpoint, no order placement, no exchange API secret.
- TP/SL symmetry and persisted settings tests.
- No trade on stale, incomplete or contradictory critical inputs.
- Reproducible replay tests for feature calculations and paper fills.
- Backtest includes fees and conservative slippage; train/test time periods do not overlap.
- Every institutional/news item shows source and as-of time.
- Android background execution is described honestly: WorkManager is periodic and OS-scheduled, not a guaranteed 24/7 daemon. The app requires network access; continuous service would require a separately hosted process, which is outside the free-only commitment unless a genuinely free reliable option is verified.

## Release 0.10.15 implementation note
- `PortfolioRiskGuard` is now called immediately before a new «Лонги у дна» paper position is created.
- It checks duplicate symbol, maximum 3 open positions, $300 maximum notional per position, 30% portfolio exposure and 1% daily-loss threshold.
- The last approval/block reason and projected exposure are persisted and displayed on the Risk screen.
- This is demo-ledger enforcement only; it does not place exchange orders.
- `MarketRegimeClassifier` remains a tested standalone component until BTC/ETH realized volatility and TOP-200 breadth are sourced and freshness-checked correctly. It is not yet a trade veto.

## Immediate next coding slice
Finish 0.10.15 build and verify the risk-guard integration. Then implement Phase 1 market-data health and regime metrics with explicit timestamps and fail-closed behavior before wiring the classifier into entries. Do not label 24h price range as realized volatility. Keep TradingView, advanced Order Flow, leaderboard and LLM as separate integrations with honest source/availability states.
