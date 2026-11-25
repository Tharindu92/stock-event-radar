"""
Step 2: turn the raw downloads into one table, one row per earnings report.

Every column except the "answers" uses ONLY information known before the report came out,
otherwise the model would be cheating ("look-ahead bias").

Features (known before the report)
  runup5, runup20, runup60   price change over the last 5 / 20 / 60 trading days
  spy_runup5, spy_runup20    the same for the whole market (SPY)
  rel_runup20                runup20 - spy_runup20: did the stock beat the market?
  vol20                      daily price swings over the last 20 days (volatility)
  from_high                  distance from the 1-year high (0 = at the high)
  prev_reaction              signed move after the previous report
  prev_abs_avg               average size of the last 4 reactions
  prev_up_ratio              share of the last 4 reactions that went up
  prev_surprise              EPS surprise % of the previous report
  beat_ratio                 share of the last 4 reports that beat the estimate
  log_cap                    company size (log10 of market cap; today's value, see caveats)
  n_estimates                number of analysts covering it
  loss_expected              1 if analysts expect a loss

Answers (only known after)
  reaction                   close-to-close change on the reaction day (what the app scores)
  up                         1 if reaction > 0
  excess                     reaction minus the market's move that day
  surprise_now               this report's EPS surprise % (for analysis only, never a feature)

The calendar doesn't say whether a past report came before the open or after the close, so the
reaction day is the one of the two candidates with the bigger price gap at the open.

Run:  python research/build_dataset.py   ->  research/data/dataset.csv
"""
import json
import math
import os

import numpy as np
import pandas as pd

from common import price_file_name

HERE = os.path.dirname(os.path.abspath(__file__))
DATA = os.path.join(HERE, "data")
MIN_CAP = 2e9


def money(s):
    """'$1,234.5' / '($0.12)' / 'N/A' -> float or NaN"""
    if s is None:
        return np.nan
    s = str(s).strip().replace("$", "").replace(",", "")
    neg = s.startswith("(") and s.endswith(")")
    s = s.strip("()")
    try:
        v = float(s)
    except ValueError:
        return np.nan
    return -v if neg else v


def load_calendar():
    rows = []
    for name in sorted(os.listdir(os.path.join(DATA, "calendar"))):
        date = name[:-5]
        with open(os.path.join(DATA, "calendar", name), encoding="utf-8") as f:
            for r in json.load(f):
                cap = money(r.get("marketCap"))
                if not cap or math.isnan(cap) or cap < MIN_CAP:
                    continue
                rows.append({
                    "symbol": r["symbol"].strip().upper(),
                    "date": pd.Timestamp(date),
                    "cap": cap,
                    "eps": money(r.get("eps")),
                    "eps_forecast": money(r.get("epsForecast")),
                    "surprise": money(r.get("surprise")),
                    "n_estimates": money(r.get("noOfEsts")),
                })
    cal = pd.DataFrame(rows).drop_duplicates(["symbol", "date"])
    return cal.sort_values(["symbol", "date"]).reset_index(drop=True)


def load_prices(symbol):
    path = os.path.join(DATA, "prices", price_file_name(symbol))
    if not os.path.exists(path):
        return None
    with open(path, encoding="utf-8") as f:
        raw = json.load(f)
    if len(raw) < 100:
        return None
    df = pd.DataFrame(raw, columns=["date", "open", "close"])
    df["date"] = pd.to_datetime(df["date"], format="%m/%d/%Y")
    df["open"] = df["open"].map(money)
    df["close"] = df["close"].map(money)
    df = df.dropna().query("open > 0 and close > 0").sort_values("date").drop_duplicates("date")
    return df.reset_index(drop=True)


def pct(a, b):
    return a / b - 1.0


def main():
    cal = load_calendar()
    print(f"{len(cal)} reports of companies >= ${MIN_CAP / 1e9:.0f}B, {cal.symbol.nunique()} companies")

    spy = load_prices("SPY").set_index("date")
    spy_close = spy["close"]
    spy_ret = spy_close.pct_change()

    out = []
    for symbol, reports in cal.groupby("symbol"):
        px = load_prices(symbol)
        if px is None:
            continue
        dates = px["date"].values
        close = px["close"].values
        opn = px["open"].values
        ret = np.r_[np.nan, close[1:] / close[:-1] - 1]
        history = []  # earlier reports of this company: (reaction, surprise)

        for rep in reports.itertuples():
            i = int(np.searchsorted(dates, np.datetime64(rep.date)))  # first trading day >= report date
            if i < 61 or i >= len(px) - 1:
                continue
            # candidate reaction days: i (before the open) or i+1 (after the close, only if i IS the report day)
            gap_i = abs(pct(opn[i], close[i - 1]))
            same_day = dates[i] == np.datetime64(rep.date)
            gap_next = abs(pct(opn[i + 1], close[i])) if same_day else -1
            R = i + 1 if gap_next > gap_i else i
            b = R - 1  # last close before the reaction: everything up to here is known

            reaction = pct(close[R], close[b])
            day = pd.Timestamp(dates[R])
            spy_move = spy_ret.get(day, np.nan)
            base_day = pd.Timestamp(dates[b])
            spy_idx = spy_close.index.searchsorted(base_day, side="right") - 1

            def spy_runup(n):
                if spy_idx - n < 0:
                    return np.nan
                return pct(spy_close.iloc[spy_idx], spy_close.iloc[spy_idx - n])

            last4 = history[-4:]
            row = {
                "symbol": symbol,
                "report_date": rep.date.date(),
                "reaction_date": day.date(),
                "runup5": pct(close[b], close[b - 5]),
                "runup20": pct(close[b], close[b - 20]),
                "runup60": pct(close[b], close[b - 60]),
                "spy_runup5": spy_runup(5),
                "spy_runup20": spy_runup(20),
                "vol20": float(np.nanstd(ret[b - 19:b + 1])),
                "from_high": pct(close[b], close[max(0, b - 251):b + 1].max()),
                "prev_reaction": last4[-1][0] if last4 else np.nan,
                "prev_abs_avg": float(np.mean([abs(r) for r, _ in last4])) if last4 else np.nan,
                "prev_up_ratio": float(np.mean([r > 0 for r, _ in last4])) if last4 else np.nan,
                "prev_surprise": last4[-1][1] if last4 else np.nan,
                "beat_ratio": float(np.mean([s > 0 for _, s in last4 if not math.isnan(s)]))
                if any(not math.isnan(s) for _, s in last4) else np.nan,
                "n_prior": len(history),
                "log_cap": math.log10(rep.cap),
                "n_estimates": rep.n_estimates,
                "loss_expected": float(rep.eps_forecast < 0) if not math.isnan(rep.eps_forecast) else np.nan,
                # answers
                "reaction": reaction,
                "up": int(reaction > 0),
                "excess": reaction - spy_move if not math.isnan(spy_move) else np.nan,
                "surprise_now": rep.surprise,
            }
            row["rel_runup20"] = row["runup20"] - row["spy_runup20"] if not math.isnan(row["spy_runup20"]) else np.nan
            out.append(row)
            history.append((reaction, rep.surprise))

    ds = pd.DataFrame(out).sort_values("reaction_date").reset_index(drop=True)
    # Drop obviously broken rows (splits/bad ticks): a 'reaction' beyond ±60% is almost always a data error
    ds = ds[ds["reaction"].abs() < 0.6]
    path = os.path.join(DATA, "dataset.csv")
    ds.to_csv(path, index=False)
    print(f"{len(ds)} rows -> {path}")
    print(f"up share: {ds['up'].mean():.3f}  ({ds['reaction_date'].min()} .. {ds['reaction_date'].max()})")


if __name__ == "__main__":
    main()
