# Summit Ridge Advisors -> AdviceWorks loader

Step 2 of the Summit Ridge book-of-business conversion. DEMO: DayTrader stands in for AdviceWorks and the
export is fictional. Builds on the [field map](summit-ridge-field-map.md).

Code: `com.ibm.websphere.samples.daytrader.conversion.SummitRidgeLoader`
Tests: `SummitRidgeLoaderTest` (`mvn test`, embedded Derby built from `src/main/webapp/dbscripts/derby/Table.ddl`)

## What it does

- Writes only the records the field map produced: `ACCOUNTPROFILEEJB`, `ACCOUNTEJB` (with cash in
  `BALANCE`/`OPENBALANCE`) and `HOLDINGEJB`. Every field-map exception stays out of the load and is listed
  in the report; a missing cost basis is never filled in.
- An account with an account-level exception (an `accounts.csv` or `cash.csv` exception such as `MISSING_CASH` or a
  rejected cash line) is held out with all its holdings instead of being loaded with a null balance. The report
  lists held-out accounts and their holding count. Holding-level exceptions keep out only that holding.
- One transaction: refused before writing if any converted account number is already loaded, and rolled
  back on any error, so a load is all or nothing.
  The connection must be in auto-commit mode (no open transaction of the caller's), so the load never
  commits or rolls back someone else's work.
- `ACCOUNTID` and `HOLDINGID` are reserved from `KEYGENEJB` (`account`, `holding`): the value is advanced by
  count + 1 first (row locked until commit) and IDs `old + 1 .. old + count` are used. JPA treats the stored
  value as the last ID used and TradeDirect as the next free one; the spare ID keeps both collision-free.
- `CREATIONDATE` and `PURCHASEDATE` are written as Summit Ridge (America/New_York) wall-clock time. The columns
  have no zone and the app reads them in its own default zone, so dates stay on the source day in any zone.
- The export has no passwords or card numbers. Profiles get `PASSWD` = `AccountProfileDataBean.NO_LOGIN_PASSWORD`
  (`!no-login: credentials not issued`), which login always rejects, even if typed exactly; credentials are
  issued at onboarding. `CREDITCARD` = `not on file`. Both keep the profiles valid under the entity's
  Bean Validation constraints (`@NotBlank`) without relaxing them.
- After commit the counts are read back from the database: accounts, holdings, accounts with cash and
  total cash.
- `HOLDINGEJB.QUOTE_SYMBOL` is written with the mapped ticker; no `QUOTEEJB` rows are created or changed; source market prices and values stay on the mapped holdings for step 3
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
| Accounts held out | 0 |
| Exceptions skipped | 7 (2 `MISSING_COST_BASIS`, 1 `COST_BASIS_PRECISION`, 2 `MISSING_SYMBOL`, 1 `INVALID_QUANTITY`, 1 `ORPHAN_RECORD`) |
