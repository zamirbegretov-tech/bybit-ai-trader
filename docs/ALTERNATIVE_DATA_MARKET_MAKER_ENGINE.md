# Alternative Data & Market Maker Behavior Engine

## Goal
Combine the existing «Лонги у дна» reversal radar with observable institutional-style market signals. The system looks for evidence of seller exhaustion, absorption, liquidity support and a transition to buyer control. It does not attempt to identify a specific market maker or claim that a particular participant is accumulating.

## Signal pipeline
1. TOP-200 liquid-altcoin universe remains the discovery universe; existing candidate phases and multi-timeframe candle checks remain in place.
2. Fresh Bybit public WebSocket order book and aggressor trades provide depth imbalance, spread, CVD and VWAP.
3. AlternativeDataEngine evaluates:
   - proximity to the local low;
   - aggressive selling with limited downside progress (possible absorption);
   - bid-side depth support;
   - 1m/5m aggressor-flow agreement;
   - VWAP recovery and volume expansion;
   - a distribution warning when price rises but sell flow remains dominant.
4. LongEntryQualityGate requires a complete, fresh alternative-data assessment and buyer-control confirmation before a paper LONG is approved.
5. The existing market-regime and portfolio-risk checks remain mandatory.

## Score and states
The 0–100 score is an evidence-ranking aid, not a probability of profit:
- 10: price near the local low;
- 25: possible seller absorption;
- 15: bid-side book support;
- 25: buyers control both short-window flow and book, with price above VWAP 5m;
- 10: price above VWAP 15m;
- 5: volume expansion.
A distribution conflict subtracts 25 points and blocks entry.

States: «ВОЗМОЖНОЕ НАКОПЛЕНИЕ», «ЗОНА НАКОПЛЕНИЯ», «ПОКУПАТЕЛИ ПОДТВЕРЖДЕНЫ», «РИСК РАСПРЕДЕЛЕНИЯ», «НАБЛЮДЕНИЕ».

## Safety and limitations
- All inputs are public market data; no private account endpoints or exchange orders are used.
- Missing/stale book or trade-flow data fails closed for entry approval.
- Visible depth can be cancelled and does not prove intent; absorption is an inference from price response versus executed flow.
- Negative funding, falling open interest, wallet flows, exchange netflows, news and social sentiment are not yet wired into this first implementation. They are separate next-stage sources and must be freshness-checked and backtested before influencing entries.
- This module only gates the existing paper LONG path. It does not change position sizing, the 6% initial demo stop configuration, adaptive profit protection, or portfolio limits.
- A high score is not a guarantee of positive expectancy. Validate out of sample with fees, spread, slippage and realistic latency.
