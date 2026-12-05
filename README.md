# Bybit AI Trader (Android)

Android starter app for Bybit USDT perpetual market scanning and paper trading.

## Current capabilities
- Reads public Bybit V5 linear tickers.
- Selects up to 10 high-turnover USDT perpetual markets (turnover above 5M USDT/24h).
- Reads 15-minute candles and calculates EMA(9), EMA(21), RSI(14), and ATR(14).
- Displays LONG / SHORT / WAIT algorithmic classifications.
- Optional in-app paper trading with a virtual $1,000 balance.
- Paper rules: theoretical 0.25% account risk per trade, one open position, maximum 10 entries/day, daily stop at -1% of the initial $1,000 reference balance.
- No API keys, no account permissions, no real orders.

## Important limitations
This is a demo/research application, not an AI model that can guarantee profits. The signal engine is a transparent indicator heuristic, not a trained or validated predictive model. Fees, funding, spread, slippage, liquidation, partial fills, and intrabar stop execution are not fully modeled. Paper results are not evidence of live profitability.

The app scans the 10 most liquid eligible USDT perpetuals, not every Bybit instrument. It refreshes when the user taps the button or opens the app; it is not a 24/7 background trading service.

Live order execution is intentionally not implemented. Never put exchange API secrets in an Android APK. A future live-trading release must use a separate secured backend, least-privilege API keys with withdrawals disabled, explicit user opt-in, exchange-side stop orders, testnet validation, and independent risk checks.

## Build
Open this repository in Android Studio (Giraffe or newer), use JDK 17 and Android SDK 35, sync Gradle, then run the app on Android 8.0 / API 26 or newer.

A GitHub Actions workflow builds a debug APK on push to main and uploads it as an artifact.

## Bybit API references
- Tickers: https://bybit-exchange.github.io/docs/v5/market/tickers
- Kline: https://bybit-exchange.github.io/docs/v5/market/kline

Public market endpoints are used without authentication.
