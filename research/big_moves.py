"""
What happens after a big one-day move that is NOT an earnings reaction?

Trading 212 notifies you when a stock jumps or drops 10% on news (a partnership, an analyst call,
an acquisition, ...). Such news can't be predicted, but what usually follows can be measured:
does the move continue, or does part of it come back?

For every day a stock moved >= 8% (close vs previous close), excluding earnings reactions (the
report day and the day after) and stocks under $5, this measures the next 1, 5 and 20 trading
days, raw and relative to the market (SPY). Writes BIG_MOVES.md.

Run after fetch_data.py:  python big_moves.py
"""
import json
import os
import sys

import numpy as np
import pandas as pd

from build_dataset import DATA, load_prices
from common import price_file_name

sys.stdout.reconfigure(encoding="utf-8")

MIN_MOVE = 0.08
MIN_PRICE = 5.0
HORIZONS = (1, 5, 20)


def report_days():
    """symbol -> set of report dates (any company in the calendar, any size)."""
    days = {}
    folder = os.path.join(DATA, "calendar")
    for name in os.listdir(folder):
        date = pd.Timestamp(name[:-5])
        with open(os.path.join(folder, name), encoding="utf-8") as f:
            for row in json.load(f) or []:
                days.setdefault(row.get("symbol", "").strip().upper(), set()).add(date)
    return days


def main():
    reports = report_days()
    spy = load_prices("SPY").set_index("date")["close"]
    rows = []
    symbols = [n[:-5] for n in os.listdir(os.path.join(DATA, "prices"))]
    for k, sym in enumerate(symbols):
        if sym in ("SPY",):
            continue
        df = load_prices(sym.replace("_", "/") if sym.endswith("_") is False else sym[:-1])
        if df is None:
            continue
        close = df["close"].to_numpy()
        open_ = df["open"].to_numpy()
        dates = df["date"].to_numpy()
        rep = reports.get(sym.replace("_", "/").rstrip("/"), set())
        rep_idx = set()
        for i, d in enumerate(pd.to_datetime(dates)):
            if d in rep:
                rep_idx.update((i, i + 1))  # before-open (same day) or after-close (next day)
        spy_at = spy.reindex(pd.to_datetime(dates)).to_numpy()
        for i in range(1, len(close) - max(HORIZONS)):
            if i in rep_idx or close[i - 1] < MIN_PRICE:
                continue
            move = close[i] / close[i - 1] - 1
            if abs(move) < MIN_MOVE:
                continue
            gap = open_[i] / close[i - 1] - 1
            row = {
                "symbol": sym, "date": dates[i], "move": move, "gap": gap,
                # held: the close kept at least the opening gap's direction and size
                "held": (move > 0 and close[i] >= open_[i]) or (move < 0 and close[i] <= open_[i]),
                "spy_day": spy_at[i] / spy_at[i - 1] - 1,
            }
            for h in HORIZONS:
                row[f"r{h}"] = close[i + h] / close[i] - 1
                row[f"x{h}"] = row[f"r{h}"] - (spy_at[i + h] / spy_at[i] - 1)
            rows.append(row)
        if k % 400 == 0:
            print(f"{k}/{len(symbols)} stocks, {len(rows)} big moves")
    ev = pd.DataFrame(rows).dropna()
    ev["date"] = pd.to_datetime(ev["date"])
    print(f"{len(ev)} big non-earnings moves")
    write_report(ev)


def summary(g, sign):
    """Share that continued in the move's direction, and the median follow-through (in the move's direction)."""
    out = {"n": len(g)}
    for h in HORIZONS:
        cont = (np.sign(g[f"x{h}"]) == sign).mean() * 100
        out[f"cont{h}"] = cont
        out[f"med{h}"] = g[f"x{h}"].median() * 100
    return out


def table(ev, groups):
    lines = ["| Move | Reports | Next day: continued | 5 days: continued | 20 days: continued | Median 5 days vs market |",
             "|---|---:|---:|---:|---:|---:|"]
    for label, mask, sign in groups:
        g = ev[mask]
        if len(g) < 30:
            continue
        s = summary(g, sign)
        lines.append(
            f"| {label} | {s['n']:,} | {s['cont1']:.0f}% | {s['cont5']:.0f}% | {s['cont20']:.0f}% | {s['med5']:+.1f}% |"
        )
    return "\n".join(lines)


def write_report(ev):
    up, down = ev.move > 0, ev.move < 0
    groups = [
        ("Up 8–15%", up & (ev.move < 0.15), 1),
        ("Up 15–30%", up & (ev.move >= 0.15) & (ev.move < 0.30), 1),
        ("Up 30%+", up & (ev.move >= 0.30), 1),
        ("Down 8–15%", down & (ev.move > -0.15), -1),
        ("Down 15–30%", down & (ev.move <= -0.15) & (ev.move > -0.30), -1),
        ("Down 30%+", down & (ev.move <= -0.30), -1),
    ]
    held = [
        ("Up, held into the close", up & ev.held, 1),
        ("Up, faded during the day", up & ~ev.held, 1),
        ("Down, held into the close", down & ev.held, -1),
        ("Down, bounced during the day", down & ~ev.held, -1),
    ]
    alone = [
        ("Up while the market was calm (SPY ±1%)", up & (ev.spy_day.abs() < 0.01), 1),
        ("Up on a big market day (SPY ±2%+)", up & (ev.spy_day.abs() >= 0.02), 1),
        ("Down while the market was calm", down & (ev.spy_day.abs() < 0.01), -1),
        ("Down on a big market day", down & (ev.spy_day.abs() >= 0.02), -1),
    ]
    early, late = ev.date < "2022-01-01", ev.date >= "2022-01-01"
    periods = [
        ("Up, 2017–2021", up & early, 1), ("Up, 2022–2026", up & late, 1),
        ("Down, 2017–2021", down & early, -1), ("Down, 2022–2026", down & late, -1),
    ]
    text = f"""# Big moves that are not earnings reactions

{len(ev):,} days on which a US stock (price $5+) closed {MIN_MOVE:.0%} or more up or down, 2017–2026, excluding
the report day and the day after. "Continued" = the stock beat the market (SPY) in the direction of the
move over the next 1 / 5 / 20 trading days; 50% would be a coin flip. Measured from the big day's close,
so it is what you could still get after seeing the news.

## By size

{table(ev, groups)}

## Did the move hold during the day?

{table(ev, held)}

## Alone, or with the whole market?

{table(ev, alone)}

## Is it stable over time?

{table(ev, periods)}
"""
    with open("BIG_MOVES.md", "w", encoding="utf-8") as f:
        f.write(text)
    print(text)


if __name__ == "__main__":
    main()
