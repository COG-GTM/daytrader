# Summit Ridge -> AdviceWorks reconciliation

Step 3 of the Summit Ridge Advisors conversion (fictional demo data). `SummitRidgeReconciler` compares the raw
Summit Ridge export with what `SummitRidgeLoader` wrote to `ACCOUNTEJB` / `HOLDINGEJB` and returns a
`ReconciliationReport`.

## Measures

| Measure | Source | Loaded |
|---|---|---|
| Accounts | rows in `accounts.csv` | `ACCOUNTEJB` rows (by `PROFILE_USERID`) |
| Positions | rows in `holdings.csv` | `HOLDINGEJB` rows, matched to the source lot by account + symbol |
| Market value | sum of `market_value` in `holdings.csv` | each loaded lot's `QUANTITY` x its source lot's `market_price` (the conversion does not write quotes) |
| Cash | sum of `amount` in `cash.csv` | sum of `ACCOUNTEJB.BALANCE` (`OPENBALANCE` must equal it) |

For each measure the report shows source, held out (field-map exceptions), source converted
(source - held out), loaded and difference. The target is a difference of 0 / $0.00 on every measure.

Held-out exceptions (missing cost basis, missing symbol, invalid quantity, orphan rows, ...) are listed
separately with the amounts they hold out; they are not breaks. They go to operations, and no cost basis
is ever guessed.

Whole accounts are held out the way the loader holds them out: an account with any `accounts.csv` or
`cash.csv` exception (missing or rejected cash, a cash total over DECIMAL(14,2), an invalid field, ...) is
counted as held out under that exception together with all of its holdings and cash. Holdings and cash of an
account that was itself rejected are held out as ACCOUNT_NOT_CONVERTED. Each loaded lot is valued at
the `market_price` of the converted source lot it matches (quantity @ unit cost on acquired date), so split lots keep their own
prices; a loaded lot that matches none (already a lot break) uses the source lots' price only when they all
share one; a lot that cannot be valued is left out of the loaded total and reported as a break. Held-out lots value only a position that no lot converted into (a loaded position that is itself
a break).

Record-level checks run as well, so offsetting errors that net to zero are still breaks: per account
(present once, balance, open balance) and per position (quantity, cost basis, each lot's quantity and
purchase price, market value), plus any
loaded row with no converted source row. `isReconciled()` is true only with zero differences and zero breaks.

## Running it

```
mvn test-compile exec:java -Dexec.classpathScope=test \
  -Dexec.mainClass=com.ibm.websphere.samples.daytrader.conversion.SummitRidgeReconciliationRun
```

Reconciles `target/summit-ridge-testdb` (if it does not exist, loads the sample into an in-memory database
instead, so the loader command can still create it) and exits with
status 1 if it does not balance. A path given as an argument must exist. The database is treated as holding
only this conversion: any account outside the export, and any holding or profile without an account, is a
break. Pass `-Dexec.args="--shared <path>"` (the path is optional) to check only the export's accounts in a database that also holds other accounts. Result on the sample export:

| Measure | Source | Held out | Source converted | Loaded | Difference |
|---|---:|---:|---:|---:|---:|
| Accounts | 6 | 0 | 6 | 6 | 0 |
| Positions | 18 | 7 | 11 | 11 | 0 |
| Market value | $707,717.28 | $395,970.03 | $311,747.25 | $311,747.25 | $0.00 |
| Cash | $310,628.02 | $0.00 | $310,628.02 | $310,628.02 | $0.00 |

0 breaks; 7 exceptions held out (2 MISSING_COST_BASIS, 1 COST_BASIS_PRECISION, 1 INVALID_QUANTITY,
2 MISSING_SYMBOL, 1 ORPHAN_RECORD).
