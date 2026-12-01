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

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import com.ibm.websphere.samples.daytrader.conversion.ConversionException.Code;

/** What {@link SummitRidgeLoader#load} wrote, read back from the database after commit, and what it skipped. */
public final class LoadReport {

    private final int accountsLoaded;
    private final int holdingsLoaded;
    private final int accountsWithCash;
    private final BigDecimal cashLoaded;
    private final List<ConversionException> exceptionsSkipped;
    private final List<String> accountsHeldOut;
    private final int holdingsHeldOut;

    LoadReport(int accountsLoaded, int holdingsLoaded, int accountsWithCash, BigDecimal cashLoaded, List<ConversionException> exceptionsSkipped,
            List<String> accountsHeldOut, int holdingsHeldOut) {
        this.accountsLoaded = accountsLoaded;
        this.holdingsLoaded = holdingsLoaded;
        this.accountsWithCash = accountsWithCash;
        this.cashLoaded = cashLoaded;
        this.exceptionsSkipped = Collections.unmodifiableList(new ArrayList<ConversionException>(exceptionsSkipped));
        this.accountsHeldOut = Collections.unmodifiableList(new ArrayList<String>(accountsHeldOut));
        this.holdingsHeldOut = holdingsHeldOut;
    }

    /** Mapped accounts not written because they have an account-level exception (e.g. missing or rejected cash). */
    public List<String> getAccountsHeldOut() {
        return accountsHeldOut;
    }

    /** Mapped holdings not written because their account was held out. */
    public int getHoldingsHeldOut() {
        return holdingsHeldOut;
    }

    /** ACCOUNTEJB rows (each with its ACCOUNTPROFILEEJB row) for the converted account numbers. */
    public int getAccountsLoaded() {
        return accountsLoaded;
    }

    /** HOLDINGEJB rows attached to the converted accounts. */
    public int getHoldingsLoaded() {
        return holdingsLoaded;
    }

    /** Converted accounts with a non-null ACCOUNTEJB.BALANCE. */
    public int getAccountsWithCash() {
        return accountsWithCash;
    }

    /** Sum of ACCOUNTEJB.BALANCE over the converted accounts. */
    public BigDecimal getCashLoaded() {
        return cashLoaded;
    }

    /** Field-map exceptions; none of these records were written. */
    public List<ConversionException> getExceptionsSkipped() {
        return exceptionsSkipped;
    }

    public Map<Code, Integer> getExceptionsSkippedByCode() {
        Map<Code, Integer> counts = new EnumMap<Code, Integer>(Code.class);
        for (ConversionException exception : exceptionsSkipped) {
            Integer count = counts.get(exception.getCode());
            counts.put(exception.getCode(), count == null ? 1 : count + 1);
        }
        return counts;
    }

    @Override
    public String toString() {
        StringBuilder text = new StringBuilder();
        text.append("Accounts loaded:    ").append(accountsLoaded).append('\n');
        text.append("Holdings loaded:    ").append(holdingsLoaded).append('\n');
        text.append("Cash loaded:        $").append(cashLoaded.toPlainString()).append(" across ").append(accountsWithCash).append(" accounts\n");
        text.append("Accounts held out:  ").append(accountsHeldOut.size()).append(" with ").append(holdingsHeldOut).append(" holdings ")
                .append(accountsHeldOut).append('\n');
        text.append("Exceptions skipped: ").append(exceptionsSkipped.size()).append(' ').append(getExceptionsSkippedByCode()).append('\n');
        for (ConversionException exception : exceptionsSkipped) {
            text.append("  ").append(exception).append('\n');
        }
        return text.toString();
    }
}
