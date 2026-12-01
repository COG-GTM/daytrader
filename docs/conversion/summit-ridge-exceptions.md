# Summit Ridge conversion exceptions for operations

Generated from the sample export by `ExceptionReport` (step 4); `ExceptionReportTest` fails if this file drifts from the code. Regenerate with:

```
mvn -q compile dependency:build-classpath -Dmdep.outputFile=target/classpath.txt \
  && { sed '/^<!-- generated report below -->$/q' docs/conversion/summit-ridge-exceptions.md &&
  java -cp "target/classes:$(cat target/classpath.txt)" \
    com.ibm.websphere.samples.daytrader.conversion.ExceptionReport; } > target/summit-ridge-exceptions.md \
  && mv target/summit-ridge-exceptions.md docs/conversion/summit-ridge-exceptions.md
```

<!-- generated report below -->
The Summit Ridge -> AdviceWorks field map raised 7 exceptions. None of them has been filled in, defaulted or rounded; the record or value each one names stays out of the load until operations supplies the item below.

| Exception | Count |
|---|---|
| Missing purchase price (`MISSING_COST_BASIS`) | 2 |
| Sub-cent cost (`COST_BASIS_PRECISION`) | 1 |
| No ticker (`MISSING_SYMBOL`) | 2 |
| Zero or invalid shares (`INVALID_QUANTITY`) | 1 |
| Orphan account (`ORPHAN_RECORD`) | 1 |

| # | Exception | Account | Security or cash type | Source | Issue | Operations must supply |
|---|---|---|---|---|---|---|
| 1 | Missing purchase price | SRA-100215 | VTI | `holdings.csv:8` | unit\_cost is blank; cost basis must come from operations | Per-share purchase price (unit cost) for the lot from the prior custodian's cost-basis records. |
| 2 | Missing purchase price | SRA-100340 | BRK.B | `holdings.csv:11` | unit\_cost is blank; cost basis must come from operations | Per-share purchase price (unit cost) for the lot from the prior custodian's cost-basis records. |
| 3 | Sub-cent cost | SRA-100215 | WMT | `holdings.csv:10` | unit\_cost 61.4837 has more than 2 decimals and would be rounded | The custodian-confirmed per-share purchase price for the lot with no nonzero digits past the cent (trailing zeros such as 61.4800 are fine; the converter reads only unit\_cost and will not round it), or a decision on how to carry the lot if its true cost has sub-cent precision. |
| 4 | No ticker | SRA-100512 | 912828YK0 | `holdings.csv:16` | no ticker for CUSIP 912828YK0 (US TREASURY NOTE 1.625% 11/15/2026) | The AdviceWorks symbol to carry this security under (identified by the CUSIP and description in the issue; if the CUSIP is blank too, a custodian identifier for it first), or a decision to hold it outside AdviceWorks. |
| 5 | No ticker | SRA-100512 | G9T00X100 | `holdings.csv:17` | no ticker for CUSIP G9T00X100 (SUMMIT RIDGE PRIVATE CREDIT FUND II LP) | The AdviceWorks symbol to carry this security under (identified by the CUSIP and description in the issue; if the CUSIP is blank too, a custodian identifier for it first), or a decision to hold it outside AdviceWorks. |
| 6 | Zero or invalid shares | SRA-100477 | TSLA | `holdings.csv:14` | quantity 0 is not positive | Custodian-confirmed share quantity written with at most 32 digits before and 32 after the decimal point (trailing zeros count), or confirmation the position is closed and should not convert; for an open short, a decision on how to carry it outside AdviceWorks (the converter loads only positive quantities); if the confirmed quantity cannot be stored exactly, a decision on how to carry the position (the converter will not round it). |
| 7 | Orphan account | SRA-100999 | XOM | `holdings.csv:19` | holding for an account that is not in accounts.csv | The account record for this account number, the correct account number if it was mis-keyed, or confirmation the account is closed and the record should be dropped. |
