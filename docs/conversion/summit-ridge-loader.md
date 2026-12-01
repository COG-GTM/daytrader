# Summit Ridge Advisors -> AdviceWorks loader

Step 2 of the Summit Ridge book-of-business conversion. DEMO: DayTrader stands in for AdviceWorks and the
export is fictional. Builds on the [field map](summit-ridge-field-map.md).

Code: `com.ibm.websphere.samples.daytrader.conversion.SummitRidgeLoader`
Tests: `SummitRidgeLoaderTest` (`mvn test`, embedded Derby built from `src/main/webapp/dbscripts/derby/Table.ddl`)

## What it does

- Writes only the records the field map produced: `ACCOUNTPROFILEEJB`, `ACCOUNTEJB` (with cash in
  `BALANCE`/`OPENBALANCE`) and `HOLDINGEJB`. Every field-map exception stays out of the load and is listed
  in the report; a missing cost basis is never filled in.
- One transaction: refused before writing if any converted account number is already loaded, and rolled
  back on any error, so a load is all or nothing.
- `ACCOUNTID` and `HOLDINGID` are reserved from `KEYGENEJB` (`account`, `holding`) and the key values are
  advanced, so the application keeps generating unique keys afterwards.
- After commit the counts are read back from the database: accounts, holdings, accounts with cash and
  total cash.
- `QUOTEEJB` is not touched; source market prices and values stay on the mapped holdings for step 3
  (reconciliation).

## Test-database run

```
mvn test-compile exec:java -Dexec.classpathScope=test \
  -Dexec.mainClass=com.ibm.websphere.samples.daytrader.conversion.SummitRidgeTestDatabaseRun
```

Creates an empty on-disk Derby database at `target/summit-ridge-testdb` from the application DDL, loads
the sample export and prints the report. Result on the sample export:

| | Count |
|---|---|
| Accounts loaded | 6 |
| Holdings loaded | 11 |
| Cash loaded | $310,628.02 across 6 accounts |
| Exceptions skipped | 7 (2 `MISSING_COST_BASIS`, 1 `COST_BASIS_PRECISION`, 2 `MISSING_SYMBOL`, 1 `INVALID_QUANTITY`, 1 `ORPHAN_RECORD`) |
