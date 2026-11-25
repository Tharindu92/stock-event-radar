# Statistics model: what predicts the earnings reaction?

An offline experiment on the laptop (Python), separate from the Android app. Question: using only
facts known **before** a report, can a model predict whether the stock goes up or down?

## Conclusions (data up to 24 Nov 2026)

61,721 reports of 1,911 US companies worth $2B+, 2017–2026. Trained on 2017–2022, settings
chosen on 2023, tested once on 21,466 reports from 2024 onwards. Full tables: [RESULTS.md](RESULTS.md).

1. **Direction is close to a coin flip.** 52% of reactions were up. The best model was right
   51.8% of the time on the test years, exactly the same as always guessing "up". Its ranking
   skill (AUC 0.52) is barely above none (0.50). Simple rules (fade the rally, follow the rally,
   repeat the last reaction, trust a beat streak) all scored about 50%.
2. **One weak but real pattern: big moves before the report tend to reverse a little.**
   After a 10%+ fall in the week before, the stock rose afterwards 55–57% of the time; after a
   10%+ rally, only 49–50%. The 95% ranges don't overlap, so it is not luck, but it shifts the
   odds by only a few points and applies to ~7% of reports.
3. **The results themselves matter most, and even they are far from certain.** A beat of 5%+ led
   to a rise 61% of the time, a miss of 5%+ to a rise only 36%. So even someone who knew the
   numbers in advance would be wrong ~40% of the time; the market reacts to guidance and
   expectations, not just the headline number.
4. **The size of the move is predictable, the direction is not.** The average move was ±5.1%, and
   a stock's own past reactions predict how big the next one tends to be. That is what the app's
   "Typical earnings move" already shows.

**What this means for the AI guesses:** an honest guesser should rarely be more than ~55% sure.
If Claude's track record ends up near 50–53%, that is about as good as it gets. A useful next
step is giving Claude these base rates (52% up overall; ~49% after a 10%+ rally; ~56% after a
10%+ fall) so its confidence starts from real numbers.

## Caveats

- **Reaction day is detected, not known.** Past calendar entries rarely say whether a report came
  before the open or after the close. The script picks the day with the bigger price gap at the
  open; on 486 reports with a known time this was right ~85% of the time (`check_reaction_day.py`).
  Wrong picks are mostly small moves, which is why RESULTS.md repeats the rally table for big moves only.
- **Survivorship:** companies that no longer trade have no prices and are missing.
- **Company size is today's value**, not the value at the time of each report.

## How to run

```
pip install numpy pandas scikit-learn
python research/fetch_data.py        # ~45 min, downloads to research/data/ (not in git)
python research/build_dataset.py     # -> research/data/dataset.csv, one row per report
python research/train.py             # -> research/RESULTS.md
python research/check_reaction_day.py
```

| File | What it does |
|---|---|
| `fetch_data.py` | Nasdaq earnings calendar (10 years) and daily prices; resumable, 4 parallel downloads via curl |
| `build_dataset.py` | One row per report: facts known before (run-ups, market, past reactions and surprises, size) and the answer |
| `train.py` | Time-based split, simple rules, logistic regression, gradient boosting, pattern tables |
| `check_reaction_day.py` | Measures how often the reaction day is detected correctly |
| `common.py` | Safe file names (Windows can't open a file called `CON.json`) |
