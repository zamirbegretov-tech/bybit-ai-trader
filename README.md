# Bybit Demo Trader — research prototype 0.3

## Implemented
- «Лонги у дна» read-only radar (Android 0.10.6): cross-checks liquid Binance Spot USDT pairs against Bybit Linear public data, screens sharp declines and strong upward moves, and assigns the three Russian statuses «Наблюдаем», «Разворот подтверждается», and «Сильный сигнал». Detail cards explain the evidence, freshness-dependent confirmation/invalidation levels, and +10/+30/+50 scenario price levels. It never places orders or connects to private account endpoints.
- Reads Bybit V5 linear tickers and filters active-looking USDT perpetuals by 24h turnover (currently >= $1M).
- Concurrent 15m candle analysis with EMA 9/21, RSI 14 and ATR 14.
- New Listing Radar checks Bybit spot and linear instrument metadata for USDT listings launched in the last 30 days.
- Pump/dump watchlist flags unusually large 24h changes or ranges on linear USDT tickers, subject to a minimum $2M turnover filter. This is an alert/watchlist only; it does not automatically trade new listings.
- CoinDesk and Cointelegraph RSS headlines with transparent keyword scoring (not an AI language model).
- Autonomous paper account only: virtual $1,000, nominal 0.25% risk per trade, ATR stop, 2R target, approximate fees, one open position, maximum 1x virtual-equity notional, 1% daily loss stop, 30-minute cooldown after a loss, pause after three consecutive losses and max 10 entries/day. All order simulation is local; no exchange order endpoint is called.
- Decision journal records virtual entry/exit, symbol, side, size, signal score, reason and realized PnL (last 100 events).
- Three historical strategy experiments: EMA trend, RSI reversal and breakout. Results include estimated fees, win rate and drawdown.
- A conservative adaptive ranking layer stores bounded strategy weights from backtest quality. This is a rule-based adaptive algorithm, not a trained neural network or LLM.
- Android WorkManager periodic scan (15-minute minimum, OS may delay it), plus one-minute refresh while the app is open.

## Free-service and operating policy
- External services are restricted to free public endpoints/RSS. No paid news or LLM subscription is used. A real LLM is not connected because a permanently free, reliable inference service cannot be assumed.
- Demo mode runs autonomously when the app scan executes; Android WorkManager is not a guaranteed 24/7 scheduler. Keep the app available and network-connected for more frequent scans.

## Not implemented yet
- Full market microstructure suite (live order-book imbalance, recent trade flow, funding, open interest, long/short ratio and liquidation stream) is not yet integrated. These are available through Bybit public V5 endpoints and should be added with rate-limit-aware sampling.
- TradingView chart integration is not yet present. The free Lightweight Charts library can render our own Bybit feed; TradingView widgets do not expose an API for extracting TradingView indicator values or private account data. The proprietary Advanced Charts library is not generally licensed for personal hobby use.
- No real AI/LLM model is connected. Real AI analysis needs a model endpoint and a secured backend; putting a provider secret directly in an APK is unsafe.
- No live Bybit master-trader leaderboard/copy-trade feed is connected. Bybit's public V5 market API documents market data, but the leaderboard/open-position data needs a verified supported source. Third-party leaderboard aggregators may require their own API key and usage limits. Do not treat leaderboard ROI alone as proof of skill.
- No automatic copying of other traders, no live orders, and no exchange API keys.
- No guaranteed 24/7 execution. Android may defer background jobs; continuous operation needs a secured server process.

«Лонги у дна» limitation: a negative funding rate or falling open interest is only contextual evidence; public data cannot establish that all long positions were liquidated or identify the exact market-wide liquidation wall. The +10/+30/+50 levels are arithmetic scenarios from the current quote, not probability forecasts or promised returns.

## Important limitations
This is a demo research prototype, not proof of profitability. RSS keyword scoring can misread context. The backtest is simplified and can be optimistic: it does not fully model spread, funding, variable fees, liquidation, order-book depth, intrabar stop/target ordering or realistic fills. Historical strategy ranking can overfit and must be validated out-of-sample before being trusted. All trading stays virtual.
