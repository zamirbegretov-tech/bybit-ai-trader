# Лонги у дна — описание и ограничения — design and safety notes

## Purpose
Лонги у дна is a read-only watchlist for coins that may be approaching a reversal after a sharp decline, plus a separate list of unusually strong upward movers. It is not a trading bot and is not connected to the demo-position engine.

## Universe and sources
- Binance Spot public 24-hour ticker data is used to establish that a USDT pair is listed on Binance and has meaningful spot turnover.
- Bybit V5 public Linear data is used for price, closed 5-minute and 15-minute candles, order-book snapshots, recent public trades, open interest, and funding.
- The first pass requires at least USD 1 million quote turnover on each venue and limits deeper analysis to the 15 most liquid candidates in the abnormal-move set.
- The scanner runs on demand from the Лонги у дна screen. It does not require account credentials or private API keys.

## Evidence model
The score is an evidence checklist, not a probability:
- Size of the 24-hour decline.
- RSI oversold context.
- Recent volume acceleration versus a rolling baseline.
- Lower-wick rejection and reclaim of a local low.
- Bid-side depth imbalance and buy/sell imbalance in recent trades.
- Open-interest contraction while price is falling.
- Negative funding context.
- 15-minute EMA structure recovery.
- Spread penalty.

## Statuses
- **Наблюдаем** — the asset is worth watching, but a reversal is not confirmed.
- **Разворот подтверждается** — a local low has been reclaimed and price evidence is improving.
- **Сильный сигнал** — score, 15-minute structure, order flow, reclaim, and spread gates align.

A sharp fall alone can never produce a strong status. Incomplete or stale candle data is rejected.

## Levels and scenario targets
- Confirmation level: a small buffer above the recent local high.
- Invalidation level: a buffer below the recent local low.
- +10%, +30%, and +50% values are arithmetic scenario levels from the latest quote. They are not forecasts, probability estimates, or guaranteed returns.

## What public data cannot prove
A decline in open interest can reflect position closure, but it does not prove that LONG liquidations caused the move. Funding, order-book depth, and recent trades are partial snapshots; they do not reveal all trader positions or all hidden liquidity. A full market-wide liquidation map is not available from these inputs.

## Execution boundary
Лонги у дна does not place exchange orders, create demo orders, read private account data, store API keys, or change the existing hybrid scalping configuration. Any real trading decision remains manual and outside this module.
