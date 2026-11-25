"""
Step 3: does anything known BEFORE an earnings report predict whether the stock goes up or down?

  1. Split by time: train on the oldest years, choose settings on the next year ("validation"),
     and measure ONCE on the most recent period the model never saw ("test"). Splitting by time,
     not randomly, is essential: a random split lets the model peek at the future.
  2. Simple rules first ("always up", "fade the rally", ...): a model is only useful if it beats them.
  3. Two models: logistic regression (a weighted sum, easy to read) and gradient boosting
     (many small decision trees, can find if-then patterns).
  4. Pattern tables in plain numbers, e.g. "after a 10%+ rally, the stock fell X% of the time".

Writes research/RESULTS.md.

Run:  python research/train.py
"""
import math
import os
import sys

import numpy as np
import pandas as pd
from sklearn.ensemble import HistGradientBoostingClassifier
from sklearn.impute import SimpleImputer
from sklearn.inspection import permutation_importance
from sklearn.linear_model import LogisticRegression
from sklearn.metrics import brier_score_loss, log_loss, roc_auc_score
from sklearn.pipeline import make_pipeline
from sklearn.preprocessing import StandardScaler

HERE = os.path.dirname(os.path.abspath(__file__))
DATA = os.path.join(HERE, "data")

FEATURES = [
    "runup5", "runup20", "runup60", "spy_runup5", "spy_runup20", "rel_runup20", "vol20", "from_high",
    "prev_reaction", "prev_abs_avg", "prev_up_ratio", "prev_surprise", "beat_ratio",
    "log_cap", "n_estimates", "loss_expected",
]
VALID_FROM = "2023-01-01"
TEST_FROM = "2024-01-01"

lines = []  # the report


def say(text=""):
    print(text)
    lines.append(text)


def ci(p, n):
    """95% range of a hit rate p measured on n cases (normal approximation)."""
    half = 1.96 * math.sqrt(p * (1 - p) / n)
    return f"{100 * p:.1f}% (±{100 * half:.1f})"


def scores(name, y, prob):
    """Hit rate when guessing up if prob > 0.5, plus probability quality."""
    pred = (prob > 0.5).astype(int)
    hit = float((pred == y).mean())
    auc = roc_auc_score(y, prob) if len(set(prob)) > 1 else 0.5
    say(f"| {name} | {ci(hit, len(y))} | {auc:.3f} | {brier_score_loss(y, prob):.4f} | "
        f"{log_loss(y, np.clip(prob, 0.01, 0.99)):.4f} |")
    return hit


def bucket_table(df, col, edges, labels, title, what="Stock rose after the report"):
    say(f"\n### {title}\n")
    say(f"| {col} | Reports | {what} | Average move |")
    say("|---|---:|---:|---:|")
    cut = pd.cut(df[col], edges, labels=labels)
    for label, g in df.groupby(cut, observed=True):
        if len(g) < 30:
            continue
        say(f"| {label} | {len(g)} | {ci(g['up'].mean(), len(g))} | {100 * g['reaction'].mean():+.2f}% |")


def main():
    sys.stdout.reconfigure(encoding="utf-8")  # the Windows console can't print → ± otherwise
    df = pd.read_csv(os.path.join(DATA, "dataset.csv"), parse_dates=["reaction_date"])
    df = df[df["n_prior"] >= 1]  # need at least one earlier report for the history features

    train = df[df.reaction_date < VALID_FROM]
    valid = df[(df.reaction_date >= VALID_FROM) & (df.reaction_date < TEST_FROM)]
    test = df[df.reaction_date >= TEST_FROM]

    say("# Earnings reactions: what predicts up or down?\n")
    say(f"Data: {len(df):,} earnings reports of US companies worth $2B+ "
        f"({df.reaction_date.min().date()} to {df.reaction_date.max().date()}), "
        f"{df.symbol.nunique():,} companies.")
    say(f"Train: {len(train):,} reports before {VALID_FROM} · validation: {len(valid):,} in 2023 · "
        f"**test: {len(test):,} reports from {TEST_FROM}** (never seen while building the model).\n")
    say(f"Share that went up: train {100 * train.up.mean():.1f}%, test {100 * test.up.mean():.1f}%. "
        "Average size of the move: "
        f"±{100 * df.reaction.abs().mean():.1f}%.\n")

    # ---------------------------------------------------------------- patterns anyone can read
    say("## 1. Patterns in the whole dataset\n")
    say("Numbers in brackets: the 95% range. If two ranges overlap a lot, the difference may be luck.")
    pc = [-1, -0.10, -0.05, -0.02, 0.02, 0.05, 0.10, 1]
    pl = ["fell 10%+", "fell 5-10%", "fell 2-5%", "flat (±2%)", "rose 2-5%", "rose 5-10%", "rose 10%+"]
    bucket_table(df, "runup5", pc, pl, "Rally in the 5 trading days before the report")
    bucket_table(df[df.reaction.abs() >= 0.03], "runup5", pc, pl,
                 "Same, only reports with a big move (±3%+): the reaction day is detected more reliably there")
    bucket_table(df, "runup20", [-1, -0.2, -0.1, -0.03, 0.03, 0.1, 0.2, 5],
                 ["fell 20%+", "fell 10-20%", "fell 3-10%", "flat (±3%)", "rose 3-10%", "rose 10-20%", "rose 20%+"],
                 "Rally in the 20 trading days (a month) before the report")
    bucket_table(df, "from_high", [-1, -0.3, -0.15, -0.05, 0.001],
                 ["30%+ below its 1-year high", "15-30% below", "5-15% below", "within 5% of the high"],
                 "Distance from the 1-year high")
    bucket_table(df, "beat_ratio", [-0.01, 0.26, 0.51, 0.76, 1.01],
                 ["beat 0-1 of last 4", "beat 2 of 4", "beat 3 of 4", "beat all 4"],
                 "How often it beat analyst estimates in the last 4 reports")
    bucket_table(df, "prev_reaction", [-1, -0.05, 0, 0.05, 1],
                 ["fell 5%+", "fell 0-5%", "rose 0-5%", "rose 5%+"],
                 "What happened after the previous report")
    bucket_table(df, "surprise_now", [-1e9, -5, 0, 5, 1e9],
                 ["missed by 5%+", "missed by 0-5%", "beat by 0-5%", "beat by 5%+"],
                 "For comparison, NOT usable for guessing: this report's own surprise (known only after)")

    # ---------------------------------------------------------------- simple rules
    say("\n## 2. Simple rules vs models on the test period\n")
    say("Hit rate = how often the up/down guess was right. AUC: 0.5 = no skill, 1.0 = perfect ranking. "
        "Brier / log loss: quality of the probabilities, lower is better.\n")
    say("| Method | Hit rate (95% range) | AUC | Brier | Log loss |")
    say("|---|---:|---:|---:|---:|")
    y = test.up.values
    base_rate = train.up.mean()
    scores("Always 'up' (with train-period odds)", y, np.full(len(y), max(base_rate, 0.5001)))
    scores("Fade the 5-day rally (rose → down)", y, np.where(test.runup5 > 0, 0.45, 0.55))
    scores("Follow the 5-day rally (rose → up)", y, np.where(test.runup5 > 0, 0.55, 0.45))
    scores("Repeat the last reaction", y, np.where(test.prev_reaction > 0, 0.55, 0.45))
    scores("Beat 3+ of last 4 → up", y, np.where(test.beat_ratio >= 0.75, 0.55, 0.45))

    # ---------------------------------------------------------------- models
    X_tr, X_va, X_te = train[FEATURES], valid[FEATURES], test[FEATURES]
    best = None
    for C in [0.001, 0.01, 0.1, 1.0]:
        m = make_pipeline(SimpleImputer(strategy="median"), StandardScaler(), LogisticRegression(C=C, max_iter=2000))
        m.fit(X_tr, train.up)
        ll = log_loss(valid.up, m.predict_proba(X_va)[:, 1])
        if best is None or ll < best[0]:
            best = (ll, C, m)
    _, best_C, logreg = best
    logreg.fit(pd.concat([X_tr, X_va]), pd.concat([train.up, valid.up]))  # final fit on train + validation
    p_lr = logreg.predict_proba(X_te)[:, 1]
    scores(f"Logistic regression (C={best_C})", y, p_lr)

    best = None
    for depth in [2, 3]:
        for lr in [0.02, 0.05]:
            m = HistGradientBoostingClassifier(max_depth=depth, learning_rate=lr, max_iter=300,
                                               min_samples_leaf=200, l2_regularization=1.0, random_state=0)
            m.fit(X_tr, train.up)
            ll = log_loss(valid.up, m.predict_proba(X_va)[:, 1])
            if best is None or ll < best[0]:
                best = (ll, (depth, lr), m)
    _, (depth, lr), gbm = best
    gbm.fit(pd.concat([X_tr, X_va]), pd.concat([train.up, valid.up]))
    p_gb = gbm.predict_proba(X_te)[:, 1]
    scores(f"Gradient boosting (depth {depth}, rate {lr})", y, p_gb)

    # ---------------------------------------------------------------- when the model is confident
    say("\n## 3. Is the model right more often when it is more sure?\n")
    say("| Model probability (either way) | Test reports | Hit rate |")
    say("|---|---:|---:|")
    sure = np.maximum(p_gb, 1 - p_gb)
    for lo, hi in [(0.5, 0.52), (0.52, 0.55), (0.55, 0.6), (0.6, 1.0)]:
        mask = (sure >= lo) & (sure < hi)
        if mask.sum() >= 30:
            hit = float(((p_gb[mask] > 0.5).astype(int) == y[mask]).mean())
            say(f"| {100 * lo:.0f}–{100 * hi:.0f}% | {mask.sum()} | {ci(hit, mask.sum())} |")

    # ---------------------------------------------------------------- what the models use
    say("\n## 4. What the models lean on\n")
    coefs = logreg.named_steps["logisticregression"].coef_[0]
    say("Logistic regression weights (per 1 standard deviation; + means 'more likely up'):\n")
    for f, c in sorted(zip(FEATURES, coefs), key=lambda t: -abs(t[1])):
        say(f"- `{f}`: {c:+.3f}")
    imp = permutation_importance(gbm, X_te, y, n_repeats=5, random_state=0, scoring="roc_auc")
    say("\nGradient boosting, drop in test AUC when the feature is scrambled (bigger = more useful):\n")
    for f, v in sorted(zip(FEATURES, imp.importances_mean), key=lambda t: -t[1])[:8]:
        say(f"- `{f}`: {v:+.4f}")

    with open(os.path.join(HERE, "RESULTS.md"), "w", encoding="utf-8") as fh:
        fh.write("\n".join(lines) + "\n")
    print("\nwritten research/RESULTS.md")


if __name__ == "__main__":
    main()
