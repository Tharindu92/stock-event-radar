# Event Radar (v1)

Android app that warns you **1–2 days before** a stock you own or watch reports earnings, and shows how much
that stock **typically moves** on earnings day. It tells you *when* a big move is likely, not the direction.

## How it works
- **Earnings dates:** Nasdaq earnings calendar (free, no key, US listings), scanned 14 days ahead.
- **Typical move:** for the last 4 reports (Nasdaq), the absolute % change on the reaction day, calculated
  from Yahoo Finance daily closes. Cached per stock for 30 days.
- **Your stocks:** manual watchlist + optional Trading 212 positions (`GET /api/v0/equity/positions`, HTTP Basic
  auth with key:secret). Only `*_US_EQ` tickers are tracked in v1.
- **Alerts:** WorkManager job every day around 07:30 → one notification for events 2 days and 1 day away.

## Build & install
```
./gradlew testDebugUnitTest assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```
Requires JDK 17 and Android SDK 36.

## Code map
- `data/` APIs (Nasdaq, Yahoo, Trading 212), `MoveCalculator`, `Store` (encrypted key storage), `Repository`
- `work/` daily worker + notifications
- `ui/` Compose screens: Upcoming, Watchlist, Settings

## Ideas for v2/v3
Market-wide scanner (top movers reporting tomorrow), options-implied move, Europe coverage, macro events
(Fed, CPI), backend for nightly scans.
