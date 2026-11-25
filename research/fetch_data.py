"""
Step 1 of the statistics model: download the raw data and cache it on disk.

  1. Nasdaq earnings calendar for every weekday of the last 10 years
     -> data/calendar/YYYY-MM-DD.json   (who reported, analyst estimate, actual EPS, surprise %)
  2. Daily prices (open/close) for every company of at least MIN_CAP that reported
     -> data/prices/SYMBOL.json
  3. SPY (the whole market), to separate the stock's own move from the market's

Resumable: files that already exist are skipped, so you can stop and restart it any time.
Polite: one request at a time with a short pause.

Run:  python research/fetch_data.py
"""
import datetime as dt
import json
import os
import subprocess
from common import price_file_name
import time
from concurrent.futures import ThreadPoolExecutor

HERE = os.path.dirname(os.path.abspath(__file__))
DATA = os.path.join(HERE, "data")
CAL_DIR = os.path.join(DATA, "calendar")
PRICE_DIR = os.path.join(DATA, "prices")
YEARS = 10
MIN_CAP = 2e9          # companies worth at least $2B (smaller ones: thin trading, noisy moves)
PAUSE = 0.35           # seconds between requests (per worker)
WORKERS = 4            # parallel downloads; keep it small to be polite
UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Mobile Safari/537.36"


def get_json(url, tries=3):
    # curl instead of urllib: Nasdaq's CDN answers Python's urllib only after ~45 s, curl in ~1 s.
    for attempt in range(tries):
        try:
            out = subprocess.run(
                ["curl", "-s", "-f", "-m", "40", "--compressed", "-A", UA, "-H", "Accept: application/json", url],
                capture_output=True, check=True,
            ).stdout
            return json.loads(out.decode("utf-8"))
        except Exception as e:  # network hiccup or rate limit: wait and retry
            if attempt == tries - 1:
                raise
            time.sleep(5 * (attempt + 1))


def save(path, obj):
    tmp = path + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(obj, f)
    os.replace(tmp, path)  # never leave a half-written file behind


def cap(row):
    try:
        return float(row.get("marketCap", "").replace("$", "").replace(",", ""))
    except ValueError:
        return 0.0


def fetch_calendar():
    os.makedirs(CAL_DIR, exist_ok=True)
    today = dt.date.today()
    day = today - dt.timedelta(days=365 * YEARS)
    todo = []
    while day < today:
        if day.weekday() < 5 and not os.path.exists(os.path.join(CAL_DIR, f"{day}.json")):
            todo.append(day)
        day += dt.timedelta(days=1)
    print(f"calendar: {len(todo)} days to download", flush=True)

    def one(item):
        i, d = item
        try:
            data = get_json(f"https://api.nasdaq.com/api/calendar/earnings?date={d}")
            rows = (data.get("data") or {}).get("rows") or []
            save(os.path.join(CAL_DIR, f"{d}.json"), rows)
        except Exception as e:
            print(f"  {d} failed: {e}", flush=True)
        if i % 100 == 0:
            print(f"  calendar {i}/{len(todo)}", flush=True)
        time.sleep(PAUSE)

    with ThreadPoolExecutor(WORKERS) as pool:
        list(pool.map(one, enumerate(todo, 1)))


def symbols_to_price():
    syms = set()
    for name in os.listdir(CAL_DIR):
        with open(os.path.join(CAL_DIR, name), encoding="utf-8") as f:
            for row in json.load(f):
                if cap(row) >= MIN_CAP and row.get("symbol"):
                    syms.add(row["symbol"].strip().upper())
    return sorted(syms | {"SPY"})


def fetch_prices():
    os.makedirs(PRICE_DIR, exist_ok=True)
    today = dt.date.today()
    start = today - dt.timedelta(days=365 * YEARS + 40)  # a month extra for the first run-ups
    todo = [s for s in symbols_to_price() if not os.path.exists(os.path.join(PRICE_DIR, price_file_name(s)))]
    print(f"prices: {len(todo)} symbols to download", flush=True)

    def one(item):
        i, s = item
        asset = "etf" if s == "SPY" else "stocks"
        try:
            data = get_json(
                f"https://api.nasdaq.com/api/quote/{s}/historical?assetclass={asset}"
                f"&fromdate={start}&todate={today}&limit=9999"
            )
            rows = (((data.get("data") or {}).get("tradesTable") or {}).get("rows")) or []
            # keep only what we need: date, open, close
            slim = [[r["date"], r["open"], r["close"]] for r in rows]
            save(os.path.join(PRICE_DIR, price_file_name(s)), slim)
        except Exception as e:
            print(f"  {s} failed: {e}", flush=True)
        if i % 100 == 0:
            print(f"  prices {i}/{len(todo)}", flush=True)
        time.sleep(PAUSE)

    with ThreadPoolExecutor(WORKERS) as pool:
        list(pool.map(one, enumerate(todo, 1)))


if __name__ == "__main__":
    fetch_calendar()
    fetch_prices()
    print("done", flush=True)
