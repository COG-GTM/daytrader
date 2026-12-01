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
import java.util.List;

import com.ibm.websphere.samples.daytrader.entities.AccountDataBean;
import com.ibm.websphere.samples.daytrader.entities.AccountProfileDataBean;
import com.ibm.websphere.samples.daytrader.entities.HoldingDataBean;

/** Output of {@link SummitRidgeFieldMap#map}: AdviceWorks records ready to load, plus every exception. */
public final class ConversionResult {

    private final List<MappedAccount> accounts;
    private final List<ConversionException> exceptions;

    ConversionResult(List<MappedAccount> accounts, List<ConversionException> exceptions) {
        this.accounts = Collections.unmodifiableList(new ArrayList<MappedAccount>(accounts));
        this.exceptions = Collections.unmodifiableList(new ArrayList<ConversionException>(exceptions));
    }

    public List<MappedAccount> getAccounts() {
        return accounts;
    }

    public List<ConversionException> getExceptions() {
        return exceptions;
    }

    public MappedAccount getAccount(String accountNumber) {
        for (MappedAccount account : accounts) {
            if (account.getSourceAccountNumber().equals(accountNumber)) {
                return account;
            }
        }
        return null;
    }

    public List<ConversionException> getExceptions(ConversionException.Code code) {
        List<ConversionException> matching = new ArrayList<ConversionException>();
        for (ConversionException exception : exceptions) {
            if (exception.getCode() == code) {
                matching.add(exception);
            }
        }
        return matching;
    }

    /** One Summit Ridge account mapped to an AdviceWorks account and profile, with its mapped holdings. */
    public static final class MappedAccount {
        private final String sourceAccountNumber;
        private final AccountDataBean account;
        private final AccountProfileDataBean profile;
        private final List<MappedHolding> holdings = new ArrayList<MappedHolding>();

        MappedAccount(String sourceAccountNumber, AccountDataBean account, AccountProfileDataBean profile) {
            this.sourceAccountNumber = sourceAccountNumber;
            this.account = account;
            this.profile = profile;
        }

        public String getSourceAccountNumber() {
            return sourceAccountNumber;
        }

        public AccountDataBean getAccount() {
            return account;
        }

        public AccountProfileDataBean getProfile() {
            return profile;
        }

        public List<MappedHolding> getHoldings() {
            return Collections.unmodifiableList(holdings);
        }

        void addHolding(MappedHolding holding) {
            holdings.add(holding);
        }
    }

    /**
     * One Summit Ridge position mapped to an AdviceWorks holding. The exported market price and value
     * are not AdviceWorks holding fields (AdviceWorks values positions from QUOTEEJB) and are kept here
     * for reconciliation.
     */
    public static final class MappedHolding {
        private final String sourceLocation;
        private final String cusip;
        private final HoldingDataBean holding;
        private final BigDecimal sourceMarketPrice;
        private final BigDecimal sourceMarketValue;

        MappedHolding(String sourceLocation, String cusip, HoldingDataBean holding, BigDecimal sourceMarketPrice, BigDecimal sourceMarketValue) {
            this.sourceLocation = sourceLocation;
            this.cusip = cusip;
            this.holding = holding;
            this.sourceMarketPrice = sourceMarketPrice;
            this.sourceMarketValue = sourceMarketValue;
        }

        public String getSourceLocation() {
            return sourceLocation;
        }

        public String getCusip() {
            return cusip;
        }

        public HoldingDataBean getHolding() {
            return holding;
        }

        public BigDecimal getSourceMarketPrice() {
            return sourceMarketPrice;
        }

        public BigDecimal getSourceMarketValue() {
            return sourceMarketValue;
        }
    }
}
