# Earnings reactions: what predicts up or down?

Data: 61,721 earnings reports of US companies worth $2B+ (2017-04-21 to 2026-11-24), 1,911 companies.
Train: 33,417 reports before 2023-01-01 · validation: 6,838 in 2023 · **test: 21,466 reports from 2024-01-01** (never seen while building the model).

Share that went up: train 52.7%, test 51.8%. Average size of the move: ±5.1%.

## 1. Patterns in the whole dataset

Numbers in brackets: the 95% range. If two ranges overlap a lot, the difference may be luck.

### Rally in the 5 trading days before the report

| runup5 | Reports | Stock rose after the report | Average move |
|---|---:|---:|---:|
| fell 10%+ | 1970 | 54.8% (±2.2) | +1.02% |
| fell 5-10% | 5409 | 53.4% (±1.3) | +0.62% |
| fell 2-5% | 9765 | 52.1% (±1.0) | +0.36% |
| flat (±2%) | 23529 | 52.5% (±0.6) | +0.35% |
| rose 2-5% | 11986 | 52.3% (±0.9) | +0.49% |
| rose 5-10% | 6525 | 51.4% (±1.2) | +0.50% |
| rose 10%+ | 2535 | 49.0% (±1.9) | +0.46% |

### Same, only reports with a big move (±3%+): the reaction day is detected more reliably there

| runup5 | Reports | Stock rose after the report | Average move |
|---|---:|---:|---:|
| fell 10%+ | 1353 | 57.4% (±2.6) | +1.47% |
| fell 5-10% | 3226 | 55.3% (±1.7) | +1.00% |
| fell 2-5% | 5288 | 53.9% (±1.3) | +0.65% |
| flat (±2%) | 11730 | 53.6% (±0.9) | +0.64% |
| rose 2-5% | 6281 | 53.9% (±1.2) | +0.93% |
| rose 5-10% | 3763 | 52.5% (±1.6) | +0.86% |
| rose 10%+ | 1698 | 49.7% (±2.4) | +0.73% |

### Rally in the 20 trading days (a month) before the report

| runup20 | Reports | Stock rose after the report | Average move |
|---|---:|---:|---:|
| fell 20%+ | 1283 | 54.6% (±2.7) | +0.98% |
| fell 10-20% | 4506 | 53.8% (±1.5) | +0.46% |
| fell 3-10% | 11633 | 52.7% (±0.9) | +0.49% |
| flat (±3%) | 17627 | 51.8% (±0.7) | +0.31% |
| rose 3-10% | 16344 | 52.0% (±0.8) | +0.38% |
| rose 10-20% | 7552 | 52.5% (±1.1) | +0.58% |
| rose 20%+ | 2776 | 51.1% (±1.9) | +0.82% |

### Distance from the 1-year high

| from_high | Reports | Stock rose after the report | Average move |
|---|---:|---:|---:|
| 30%+ below its 1-year high | 11830 | 53.0% (±0.9) | +0.75% |
| 15-30% below | 16116 | 53.3% (±0.8) | +0.49% |
| 5-15% below | 18275 | 52.0% (±0.7) | +0.31% |
| within 5% of the high | 15500 | 51.0% (±0.8) | +0.32% |

### How often it beat analyst estimates in the last 4 reports

| beat_ratio | Reports | Stock rose after the report | Average move |
|---|---:|---:|---:|
| beat 0-1 of last 4 | 6802 | 52.1% (±1.2) | +0.65% |
| beat 2 of 4 | 10242 | 53.3% (±1.0) | +0.61% |
| beat 3 of 4 | 15216 | 52.1% (±0.8) | +0.44% |
| beat all 4 | 26237 | 52.0% (±0.6) | +0.31% |

### What happened after the previous report

| prev_reaction | Reports | Stock rose after the report | Average move |
|---|---:|---:|---:|
| fell 5%+ | 9900 | 53.3% (±1.0) | +0.77% |
| fell 0-5% | 19530 | 51.8% (±0.7) | +0.31% |
| rose 0-5% | 20543 | 52.1% (±0.7) | +0.32% |
| rose 5%+ | 11744 | 52.6% (±0.9) | +0.62% |

### For comparison, NOT usable for guessing: this report's own surprise (known only after)

| surprise_now | Reports | Stock rose after the report | Average move |
|---|---:|---:|---:|
| missed by 5%+ | 10035 | 36.4% (±0.9) | -2.27% |
| missed by 0-5% | 3869 | 38.5% (±1.5) | -1.55% |
| beat by 0-5% | 10131 | 50.0% (±1.0) | -0.14% |
| beat by 5%+ | 30060 | 60.8% (±0.6) | +1.90% |

## 2. Simple rules vs models on the test period

Hit rate = how often the up/down guess was right. AUC: 0.5 = no skill, 1.0 = perfect ranking. Brier / log loss: quality of the probabilities, lower is better.

| Method | Hit rate (95% range) | AUC | Brier | Log loss |
|---|---:|---:|---:|---:|
| Always 'up' (with train-period odds) | 51.8% (±0.7) | 0.500 | 0.2498 | 0.6927 |
| Fade the 5-day rally (rose → down) | 50.4% (±0.7) | 0.505 | 0.2521 | 0.6974 |
| Follow the 5-day rally (rose → up) | 49.6% (±0.7) | 0.495 | 0.2529 | 0.6989 |
| Repeat the last reaction | 49.7% (±0.7) | 0.497 | 0.2528 | 0.6987 |
| Beat 3+ of last 4 → up | 50.0% (±0.7) | 0.496 | 0.2525 | 0.6981 |
| Logistic regression (C=0.001) | 51.8% (±0.7) | 0.520 | 0.2496 | 0.6923 |
| Gradient boosting (depth 3, rate 0.02) | 51.8% (±0.7) | 0.509 | 0.2498 | 0.6927 |

## 3. Is the model right more often when it is more sure?

| Model probability (either way) | Test reports | Hit rate |
|---|---:|---:|
| 50–52% | 7303 | 51.4% (±1.1) |
| 52–55% | 12842 | 51.8% (±0.9) |
| 55–60% | 1243 | 53.5% (±2.8) |
| 60–100% | 78 | 53.8% (±11.1) |

## 4. What the models lean on

Logistic regression weights (per 1 standard deviation; + means 'more likely up'):

- `runup60`: -0.038
- `runup5`: -0.036
- `prev_up_ratio`: +0.030
- `n_estimates`: -0.030
- `prev_abs_avg`: +0.023
- `prev_surprise`: +0.019
- `prev_reaction`: -0.016
- `log_cap`: +0.015
- `beat_ratio`: -0.010
- `rel_runup20`: +0.007
- `loss_expected`: -0.006
- `runup20`: +0.005
- `spy_runup20`: -0.002
- `from_high`: +0.002
- `vol20`: +0.001
- `spy_runup5`: +0.000

Gradient boosting, drop in test AUC when the feature is scrambled (bigger = more useful):

- `n_estimates`: +0.0013
- `spy_runup20`: +0.0012
- `runup60`: +0.0010
- `log_cap`: +0.0008
- `prev_abs_avg`: +0.0006
- `runup5`: +0.0005
- `prev_reaction`: +0.0005
- `from_high`: +0.0004
