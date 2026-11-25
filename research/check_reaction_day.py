"""
Sanity check: how often does build_dataset.py pick the right reaction day?

Past calendar days mostly have no report time, but a few (Feb 2026) do. For those we know the
true reaction day: before the open -> the report day, after the close -> the next trading day.

Run:  python research/check_reaction_day.py
"""
import json
import os

import pandas as pd

HERE = os.path.dirname(os.path.abspath(__file__))
DATA = os.path.join(HERE, "data")

known = []
for name in os.listdir(os.path.join(DATA, "calendar")):
    with open(os.path.join(DATA, "calendar", name), encoding="utf-8") as f:
        for r in json.load(f):
            if r.get("time") in ("time-pre-market", "time-after-hours"):
                known.append({"symbol": r["symbol"].strip().upper(), "report_date": name[:-5], "time": r["time"]})
known = pd.DataFrame(known)

ds = pd.read_csv(os.path.join(DATA, "dataset.csv"))
m = ds.merge(known, on=["symbol", "report_date"])
same_day = m["reaction_date"] == m["report_date"]
m["correct"] = (same_day & (m["time"] == "time-pre-market")) | (~same_day & (m["time"] == "time-after-hours"))

print(f"{len(m)} reports with a known time")
print(m.groupby("time")["correct"].agg(["mean", "count"]).round(3))
print(f"overall correct: {m['correct'].mean():.3f}")
wrong = m[~m["correct"]]
print("\nwrong ones (first 10):")
print(wrong[["symbol", "report_date", "time", "reaction_date", "runup5", "reaction"]].head(10).round(3).to_string(index=False))
