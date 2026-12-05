# Bybit Demo Trader — research prototype 0.3

## Implemented
- Reads Bybit V5 linear tickers and filters active-looking USDT perpetuals by 24h turnover (currently >= $1M).
- Concurrent 15m candle analysis with EMA 9/21, RSI 14 and ATR 14.
- CoinDesk and Cointelegraph RSS headlines with transparent keyword scoring (not an AI language model).
- Paper account only: virtual $1,000, nominal 0.25% risk, ATR stop, 2R target, approximate fees, one open position, max 10 entries/day and -$10 daily stop.
- Three historical strategy experiments: EMA trend, RSI reversal and breakout. Results include estimated fees, win rate and drawdown.
- A conservative adaptive ranking layer stores bounded strategy weights from backtest quality. This is a rule-based adaptive algorithm, not a trained neural network or LLM.
- Android WorkManager periodic scan (15-minute minimum, OS may delay it), plus one-minute refresh while the app is open.

## Not implemented yet
- No real AI/LLM model is connected. Real AI analysis needs a model endpoint and a secured backend; putting a provider secret directly in an APK is unsafe.
- No live Bybit master-trader leaderboard/copy-trade feed is connected. Bybit's public V5 market API documents market data, but the leaderboard/open-position data needs a verified supported source. Third-party leaderboard aggregators may require their own API key and usage limits. Do not treat leaderboard ROI alone as proof of skill.
- No automatic copying of other traders, no live orders, and no exchange API keys.
- No guaranteed 24/7 execution. Android may defer background jobs; continuous operation needs a secured server process.

## Important limitations
This is a demo research prototype, not proof of profitability. RSS keyword scoring can misread context. The backtest is simplified and can be optimistic: it does not fully model spread, funding, variable fees, liquidation, order-book depth, intrabar stop/target ordering or realistic fills. Historical strategy ranking can overfit and must be validated out-of-sample before being trusted. All trading stays virtual.
