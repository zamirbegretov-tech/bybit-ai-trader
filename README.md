# Bybit Demo Trader — research prototype 0.3

## Implemented
- «ЛонгиУДНО» read-only radar (Android 0.10.6): cross-checks liquid Binance Spot USDT pairs against Bybit Linear public data, screens sharp declines and strong upward moves, and assigns the three Russian statuses «Наблюдаем», «Разворот подтверждается», and «Сильный сигнал». Detail cards explain the evidence, freshness-dependent confirmation/invalidation levels, and +10/+30/+50 scenario price levels. It never places orders or connects to private account endpoints.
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

## Adaptive Multi-Layer Profit Guardian (0.10.23)

- Paper-only, open-ended profit management: no fixed take-profit closes the position.
- Initial protective stop remains at -6% until the best observed gain reaches +1.5%.
- After activation, the stop locks at least +0.10% and can only move upward.
- The trailing distance uses confirmed 1-minute ATR (14 true ranges) and a confirmed recent swing low when fresh, gap-free candle data is available.
- Baseline ATR distance is 2.0x; it tightens to 1.65x when fresh 1-minute sell flow and negative order-book imbalance agree, and to 1.35x when 5-minute sell flow confirms as well.
- Missing or stale market data never creates a false flow signal; the minimum locked-profit floor remains, and the UI reports why the guardian is operating conservatively.
- The scanner fallback and tick-driven WebSocket guardian share the same exit policy. No exchange orders are submitted.
- These parameters are experimental defaults, not a proven profitable strategy; compare on out-of-sample paper results including fees and slippage before any real-money use.

## Partially implemented / pending validation
- Bybit V5 public linear WebSocket is integrated for tickers, public trades, order-book depth 50, liquidation events, and 1m/5m klines. The scanner evaluates up to 200 altcoins, while the live stream subscribes to up to 25 symbols at a time and prioritizes open paper positions.
- Live order-book metrics include best bid/ask, spread, depth imbalance and microprice. Public-trade intelligence calculates rolling 1m/5m/15m CVD, buy/sell volume, VWAP and an approximate volume-profile POC. Order-book snapshots are bootstrapped/recovered through the public REST endpoint; stale books are rejected.
- Hybrid entry scoring consumes fresh WebSocket book and aggressor-trade data. It fails closed when the book is older than its freshness window, trade flow is stale, or too few trades are available. Open interest and funding remain contextual REST inputs.
- WebSocket reconnect uses exponential backoff with jitter, a 20-second ping interval, and a 45-second no-message watchdog. Position Guardian consumes fresh ticker/trade callbacks directly, so it does not wait for the next five-minute scan.
- Android foreground service keeps the stream active when allowed by the OS. This is not guaranteed 24/7: Android may stop or defer background work, and Android 15 applies a daily time limit to data-sync foreground services. WorkManager is a fallback, not a continuous-stream replacement.
- TradingView chart integration is not yet present. The free Lightweight Charts library can render our own Bybit feed; TradingView widgets do not expose an API for extracting TradingView indicator values or private account data. The proprietary Advanced Charts library is not generally licensed for personal hobby use.
- No real AI/LLM model is connected. Real AI analysis needs a model endpoint and a secured backend; putting a provider secret directly in an APK is unsafe.
- No live Bybit master-trader leaderboard/copy-trade feed is connected. Bybit's public V5 market API documents market data, but the leaderboard/open-position data needs a verified supported source. Third-party leaderboard aggregators may require their own API key and usage limits. Do not treat leaderboard ROI alone as proof of skill.
- No automatic copying of other traders, no live orders, and no exchange API keys.
- No guaranteed 24/7 execution. Android may defer background jobs; continuous operation needs a secured server process.

«ЛонгиУДНО» limitation: a negative funding rate or falling open interest is only contextual evidence; public data cannot establish that all long positions were liquidated or identify the exact market-wide liquidation wall. The +10/+30/+50 levels are arithmetic scenarios from the current quote, not probability forecasts or promised returns.

## 0.10.22 — read-only reversal flow evidence
- The «Лонги у дна» candidate cards now show an independent LIVE Order Flow evidence score (0–25) when fresh WebSocket data is available.
- The evidence layer checks aggressor-buy/sell balance over 1m/5m, price versus 5m/15m VWAP, order-book imbalance, and spread freshness.
- Missing or stale book/trade data is explicitly marked as incomplete; it is never filled with guessed values.
- This is an observation/ranking aid only. It does not change the existing phase classification, auto-demo entry rules, risk limits, or position exits.

## Live Order Flow and paper-position protection (0.10.21 branch)
- The Guardian is paper-only and never submits exchange orders. Before trailing activation it uses TP +5% and SL −2%. At a +5% peak it moves the protected floor to +4% and the next target guide to +7%; each additional +1 percentage point in peak gain raises the protected floor by +1 point and the target guide by +2 points. The floor never moves down.
- The stream is market-data input, not a promise of uninterrupted execution. A device-level test with Android logs and network interruptions is still required before treating reconnection and position protection as production-reliable.

## Important limitations
This is a demo research prototype, not proof of profitability. RSS keyword scoring can misread context. The backtest is simplified and can be optimistic: it does not fully model spread, funding, variable fees, liquidation, order-book depth, intrabar stop/target ordering or realistic fills. Historical strategy ranking can overfit and must be validated out-of-sample before being trusted. All trading stays virtual.


## ЛонгиУДНО 0.10.8 — signal-only LONG radar

- The app opens directly into the independent Binance Spot + Bybit Linear reversal radar.
- Demo trade execution is disabled in the market scan path; legacy demo screens are removed from the primary navigation.
- No exchange orders, private endpoints, API keys, or automatic position management are used.
- Manual planning reference: $1,000 notional capital; $200 per candidate; base scenario +10%, maximum extension +20%.
- Profit-protection reference: after a +5% favorable move, breakeven; each additional +5% peak gain raises the illustrative protected level by +5 percentage points.
- The initial stop is intentionally not placed by the app. The detail screen shows a scenario invalidation level, which is not an exchange stop order. A $200 position without an initial stop can lose the entire position amount.
- Phase 2 («Разворот подтверждается») is a manual review alert, not an automatic entry. The app cannot guarantee entry before an impulse.


## 0.10.9 — ТОП-20 активных монет

- Каждый цикл выбирает до 20 ликвидных USDT-линейных контрактов Bybit с суточным оборотом от $1 млн.
- Рейтинг активности сочетает `turnover24h` и абсолютное изменение `price24hPcnt` (вклад движения ограничен 30%), чтобы учитывать и ликвидность, и активность цены.
- Публичные данные и анализ обновляются примерно каждые 5 минут при работающем foreground service; WorkManager остаётся резервом с системным интервалом не чаще 15 минут.
- В открытом интерфейсе экран перечитывает сохранённые результаты, не запуская второй параллельный полный скан.
- Android может ограничить или остановить фоновые задачи; непрерывность 24/7 не гарантируется.
- Режим остаётся signal-only: никаких демо-сделок и реальных ордеров.


## 0.10.18 — аналитический интерфейс
- Карточки «Лонги у дна»: цена, изменение за 24 часа, RSI, относительный объём и сила подтверждения.
- Графики: сетка, градиентная область, маркер последней цены и линии уровней входа/стопа/цели.
- Все показатели отображаются только из доступных рыночных снимков; отсутствующие данные не подменяются вымышленными.


## Alternative Data & Market Maker Behavior Engine (0.10.24)
- The TOP-200 «Лонги у дна» candidate pipeline now adds a read-only alternative-data score using fresh public order-book depth, executed aggressor trades, CVD, VWAP, local-low proximity and volume expansion.
- It distinguishes possible seller absorption near lows from confirmed buyer control; a distribution-conflict warning can block a paper LONG.
- Entry approval requires fresh, sufficiently populated book and trade-flow data plus buyer-control confirmation. Stale or missing data fails closed.
- The score ranks observable evidence; it is not a probability forecast and does not prove that a named market maker or whale is accumulating.
- This first stage does not yet include on-chain wallet flows, exchange netflows, funding/OI history or social/news sentiment. Those sources require separate validated adapters and out-of-sample testing.
- Existing paper-only execution, $300 nominal position size, up to 3 positions, 6% initial demo stop configuration, adaptive profit guardian and portfolio risk controls are unchanged.
