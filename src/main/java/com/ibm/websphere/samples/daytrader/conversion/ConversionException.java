/**
 * (C) Copyright IBM Corporation 2026.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.ibm.websphere.samples.daytrader.conversion;

/**
 * A source record the field map refused to convert. Exceptions are never filled in or defaulted:
 * they are routed to operations, and the source record stays out of the mapped output.
 */
public final class ConversionException {

    public enum Code {
        /** Holding has no unit cost; cost basis is never guessed. */
        MISSING_COST_BASIS,
        /** Unit cost has more than 2 decimals and would be rounded by HOLDINGEJB.PURCHASEPRICE DECIMAL(14,2). */
        COST_BASIS_PRECISION,
        /** Holding has a CUSIP but no ticker, so it has no AdviceWorks quote to attach to. */
        MISSING_SYMBOL,
        /** Holding quantity is zero, negative, or not a number. */
        INVALID_QUANTITY,
        /** Holding or cash line references an account_number that is not in accounts.csv. */
        ORPHAN_RECORD,
        /** Holding or cash line whose account is in accounts.csv but was itself rejected. */
        ACCOUNT_NOT_CONVERTED,
        /** Account has no cash line; its balance is left unset instead of assumed to be zero. */
        MISSING_CASH,
        /** A required field is blank or cannot be parsed. */
        INVALID_FIELD,
        /** The same account_number appears more than once in accounts.csv. */
        DUPLICATE_ACCOUNT
    }

    private final Code code;
    private final String accountNumber;
    private final String sourceLocation;
    private final String symbol;
    private final String detail;

    public ConversionException(Code code, String accountNumber, String sourceLocation, String symbol, String detail) {
        this.code = code;
        this.accountNumber = accountNumber;
        this.sourceLocation = sourceLocation;
        this.symbol = symbol;
        this.detail = detail;
    }

    public Code getCode() {
        return code;
    }

    public String getAccountNumber() {
        return accountNumber;
    }

    /** File and line of the source record, e.g. {@code holdings.csv:8}. */
    public String getSourceLocation() {
        return sourceLocation;
    }

    /** Ticker, CUSIP or cash type identifying the record within the account, when there is one. */
    public String getSymbol() {
        return symbol;
    }

    public String getDetail() {
        return detail;
    }

    @Override
    public String toString() {
        return code + " " + accountNumber + " " + symbol + " (" + sourceLocation + "): " + detail;
    }
}
