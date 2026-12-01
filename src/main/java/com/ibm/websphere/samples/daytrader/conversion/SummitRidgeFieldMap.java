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
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import com.ibm.websphere.samples.daytrader.conversion.ConversionException.Code;
import com.ibm.websphere.samples.daytrader.conversion.ConversionResult.MappedAccount;
import com.ibm.websphere.samples.daytrader.conversion.ConversionResult.MappedHolding;
import com.ibm.websphere.samples.daytrader.conversion.SummitRidgeExport.Row;
import com.ibm.websphere.samples.daytrader.entities.AccountDataBean;
import com.ibm.websphere.samples.daytrader.entities.AccountProfileDataBean;
import com.ibm.websphere.samples.daytrader.entities.HoldingDataBean;

/**
 * Maps the Summit Ridge export onto AdviceWorks (DayTrader) entities. The field-by-field map is
 * documented in docs/conversion/summit-ridge-field-map.md.
 *
 * <p>Money is carried as exact {@link BigDecimal}s and never rounded. A record that would need a value
 * invented, defaulted or rounded is reported as a {@link ConversionException} and left out.
 */
public final class SummitRidgeFieldMap {

    /** Summit Ridge exports dates as MM/dd/yyyy in Eastern time. */
    public static final DateTimeFormatter SOURCE_DATE = DateTimeFormatter.ofPattern("MM/dd/uuuu").withResolverStyle(ResolverStyle.STRICT);
    public static final ZoneId SOURCE_ZONE = ZoneId.of("America/New_York");
    /** Scale of the AdviceWorks money columns (DECIMAL(14,2)). */
    public static final int MONEY_SCALE = 2;
    /** Largest magnitude a DECIMAL(14,2) money column holds. */
    public static final BigDecimal MONEY_MAX = new BigDecimal("999999999999.99");
    /** Bound on integer and fraction digits, so an exponent such as 1E999999999 cannot expand into a huge number. */
    private static final int DECIMAL_DIGITS_MAX = 32;
    /** Width of the AdviceWorks VARCHAR columns the mapper fills (profile fields and quote symbol). */
    public static final int TEXT_MAX = 250;
    /** One local part, one @, and a dotted domain, with no spaces. */
    private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s.]+(\\.[^@\\s.]+)+");

    private final Clock clock;

    public SummitRidgeFieldMap() {
        this(Clock.system(SOURCE_ZONE));
    }

    SummitRidgeFieldMap(Clock clock) {
        this.clock = clock;
    }

    public ConversionResult map(SummitRidgeExport export) {
        List<ConversionException> exceptions = new ArrayList<ConversionException>();
        Map<String, MappedAccount> accounts = new LinkedHashMap<String, MappedAccount>();
        Map<String, Row> accountRows = new HashMap<String, Row>();

        for (Row row : export.getAccounts()) {
            MappedAccount mapped = mapAccount(row, exceptions);
            if (mapped == null) {
                continue;
            }
            if (accounts.containsKey(mapped.getSourceAccountNumber())) {
                exceptions.add(exception(Code.DUPLICATE_ACCOUNT, row, "", "account_number already appears earlier in accounts.csv"));
                continue;
            }
            accounts.put(mapped.getSourceAccountNumber(), mapped);
            accountRows.put(mapped.getSourceAccountNumber(), row);
        }

        Set<String> sourceAccounts = new HashSet<String>();
        for (Row row : export.getAccounts()) {
            sourceAccounts.add(row.get("account_number"));
        }

        mapCash(export.getCash(), accounts, accountRows, sourceAccounts, exceptions);

        for (Row row : export.getHoldings()) {
            mapHolding(row, accounts, sourceAccounts, exceptions);
        }

        return new ConversionResult(new ArrayList<MappedAccount>(accounts.values()), exceptions);
    }

    private MappedAccount mapAccount(Row row, List<ConversionException> exceptions) {
        String accountNumber = row.get("account_number");
        if (accountNumber.isEmpty()) {
            exceptions.add(exception(Code.INVALID_FIELD, row, "", "account_number is blank"));
            return null;
        }
        Date openDate = parseDate(row, "open_date", exceptions, "");
        if (openDate == null) {
            return null;
        }
        if (openDate.toInstant().isAfter(clock.instant())) {
            exceptions.add(exception(Code.INVALID_FIELD, row, "", "open_date '" + row.get("open_date") + "' is in the future"));
            return null;
        }

        boolean valid = true;
        for (String field : new String[] { "registration_name", "mailing_address" }) {
            if (row.get(field).isEmpty()) {
                exceptions.add(exception(Code.INVALID_FIELD, row, "", field + " is blank"));
                valid = false;
            }
        }
        for (String field : new String[] { "account_number", "registration_name", "mailing_address", "email" }) {
            if (row.get(field).length() > TEXT_MAX) {
                exceptions.add(exception(Code.INVALID_FIELD, row, "", field + " is longer than " + TEXT_MAX + " characters"));
                valid = false;
            }
        }
        String email = row.get("email");
        if (!email.isEmpty() && email.length() <= TEXT_MAX && !EMAIL.matcher(email).matches()) {
            exceptions.add(exception(Code.INVALID_FIELD, row, "", "email '" + email + "' is not a valid address"));
            valid = false;
        }
        if (!valid) {
            return null;
        }

        AccountProfileDataBean profile = new AccountProfileDataBean();
        profile.setUserID(accountNumber);
        profile.setFullName(emptyToNull(row.get("registration_name")));
        profile.setAddress(emptyToNull(row.get("mailing_address")));
        profile.setEmail(emptyToNull(row.get("email")));

        AccountDataBean account = new AccountDataBean();
        account.setProfileID(accountNumber);
        account.setCreationDate(openDate);
        account.setLoginCount(0);
        account.setLogoutCount(0);
        account.setProfile(profile);
        profile.setAccount(account);

        return new MappedAccount(accountNumber, account, profile);
    }

    private void mapCash(List<Row> cashRows, Map<String, MappedAccount> accounts, Map<String, Row> accountRows, Set<String> sourceAccounts, List<ConversionException> exceptions) {
        Map<String, BigDecimal> totals = new LinkedHashMap<String, BigDecimal>();
        Set<String> rejectedCash = new HashSet<String>();
        for (Row row : cashRows) {
            String accountNumber = row.get("account_number");
            String cashType = row.get("cash_type");
            if (!accounts.containsKey(accountNumber)) {
                exceptions.add(unmappedAccount(row, cashType, sourceAccounts, "cash line"));
                continue;
            }
            BigDecimal amount = parseMoney(row, "amount", exceptions, cashType);
            if (amount == null) {
                rejectedCash.add(accountNumber);
                continue;
            }
            BigDecimal total = totals.get(accountNumber);
            totals.put(accountNumber, total == null ? amount : total.add(amount));
        }

        for (MappedAccount mapped : accounts.values()) {
            if (rejectedCash.contains(mapped.getSourceAccountNumber())) {
                continue;
            }
            BigDecimal balance = totals.get(mapped.getSourceAccountNumber());
            if (balance == null) {
                exceptions.add(exception(Code.MISSING_CASH, accountRows.get(mapped.getSourceAccountNumber()), "",
                        "no cash line in cash.csv; balance left unset"));
                continue;
            }
            if (!fitsMoneyColumn(balance)) {
                exceptions.add(exception(Code.INVALID_FIELD, accountRows.get(mapped.getSourceAccountNumber()), "",
                        "cash total " + balance.toPlainString() + " exceeds DECIMAL(14,2); balance left unset"));
                continue;
            }
            mapped.getAccount().setBalance(balance);
            mapped.getAccount().setOpenBalance(balance);
        }
    }

    private void mapHolding(Row row, Map<String, MappedAccount> accounts, Set<String> sourceAccounts, List<ConversionException> exceptions) {
        String symbol = row.get("symbol").toUpperCase(Locale.ROOT);
        String cusip = row.get("cusip");
        String identifier = symbol.isEmpty() ? cusip : symbol;
        MappedAccount account = accounts.get(row.get("account_number"));
        if (account == null) {
            exceptions.add(unmappedAccount(row, identifier, sourceAccounts, "holding"));
            return;
        }
        if (symbol.isEmpty()) {
            exceptions.add(exception(Code.MISSING_SYMBOL, row, identifier, "no ticker for CUSIP " + cusip + " (" + row.get("description") + ")"));
            return;
        }
        if (symbol.length() > TEXT_MAX) {
            exceptions.add(exception(Code.INVALID_FIELD, row, cusip, "symbol is longer than " + TEXT_MAX + " characters"));
            return;
        }

        BigDecimal quantity = parseDecimal(row, "quantity", exceptions, identifier, Code.INVALID_QUANTITY);
        if (quantity == null) {
            return;
        }
        if (quantity.signum() <= 0) {
            exceptions.add(exception(Code.INVALID_QUANTITY, row, identifier, "quantity " + quantity.toPlainString() + " is not positive"));
            return;
        }
        double quantityValue = quantity.doubleValue();
        if (Double.isInfinite(quantityValue) || new BigDecimal(Double.toString(quantityValue)).compareTo(quantity) != 0) {
            exceptions.add(exception(Code.INVALID_QUANTITY, row, identifier, "quantity " + quantity.toPlainString() + " cannot be stored exactly"));
            return;
        }

        if (row.get("unit_cost").isEmpty()) {
            exceptions.add(exception(Code.MISSING_COST_BASIS, row, identifier, "unit_cost is blank; cost basis must come from operations"));
            return;
        }
        BigDecimal unitCost = parseDecimal(row, "unit_cost", exceptions, identifier, Code.INVALID_FIELD);
        if (unitCost == null) {
            return;
        }
        if (unitCost.stripTrailingZeros().scale() > MONEY_SCALE) {
            exceptions.add(exception(Code.COST_BASIS_PRECISION, row, identifier,
                    "unit_cost " + unitCost.toPlainString() + " has more than " + MONEY_SCALE + " decimals and would be rounded"));
            return;
        }

        if (unitCost.signum() <= 0) {
            exceptions.add(exception(Code.INVALID_FIELD, row, identifier, "unit_cost " + unitCost.toPlainString() + " is not positive"));
            return;
        }
        if (!fitsMoneyColumn(unitCost)) {
            exceptions.add(exception(Code.INVALID_FIELD, row, identifier, "unit_cost " + unitCost.toPlainString() + " exceeds DECIMAL(14,2)"));
            return;
        }

        Date acquired = parseDate(row, "acquired_date", exceptions, identifier);
        if (acquired == null) {
            return;
        }
        if (acquired.toInstant().isAfter(clock.instant())) {
            exceptions.add(exception(Code.INVALID_FIELD, row, identifier, "acquired_date '" + row.get("acquired_date") + "' is in the future"));
            return;
        }

        BigDecimal marketPrice = optionalDecimal(row, "market_price", exceptions, identifier);
        BigDecimal marketValue = optionalDecimal(row, "market_value", exceptions, identifier);
        if ((marketPrice == null && !row.get("market_price").isEmpty()) || (marketValue == null && !row.get("market_value").isEmpty())) {
            return;
        }

        HoldingDataBean holding = new HoldingDataBean();
        holding.setQuantity(quantityValue);
        holding.setPurchasePrice(unitCost);
        holding.setPurchaseDate(acquired);
        holding.setQuoteID(symbol);
        holding.setAccount(account.getAccount());

        account.addHolding(new MappedHolding(row.location(), cusip, holding, marketPrice, marketValue));
    }


    private static ConversionException unmappedAccount(Row row, String identifier, Set<String> sourceAccounts, String record) {
        if (sourceAccounts.contains(row.get("account_number"))) {
            return exception(Code.ACCOUNT_NOT_CONVERTED, row, identifier, record + " for an account that was rejected; see its accounts.csv exception");
        }
        return exception(Code.ORPHAN_RECORD, row, identifier, record + " for an account that is not in accounts.csv");
    }

    private static Date parseDate(Row row, String column, List<ConversionException> exceptions, String identifier) {
        String value = row.get(column);
        try {
            return Date.from(LocalDate.parse(value, SOURCE_DATE).atStartOfDay(SOURCE_ZONE).toInstant());
        } catch (DateTimeParseException e) {
            exceptions.add(exception(Code.INVALID_FIELD, row, identifier, column + " '" + value + "' is not MM/dd/yyyy"));
            return null;
        }
    }

    private static BigDecimal parseMoney(Row row, String column, List<ConversionException> exceptions, String identifier) {
        BigDecimal value = parseDecimal(row, column, exceptions, identifier, Code.INVALID_FIELD);
        if (value != null && value.stripTrailingZeros().scale() > MONEY_SCALE) {
            exceptions.add(exception(Code.INVALID_FIELD, row, identifier, column + " " + value.toPlainString() + " has fractional cents"));
            return null;
        }
        if (value != null && !fitsMoneyColumn(value)) {
            exceptions.add(exception(Code.INVALID_FIELD, row, identifier, column + " " + value.toPlainString() + " exceeds DECIMAL(14,2)"));
            return null;
        }
        return value;
    }

    private static boolean fitsMoneyColumn(BigDecimal value) {
        return value.abs().compareTo(MONEY_MAX) <= 0;
    }

    private static BigDecimal parseDecimal(Row row, String column, List<ConversionException> exceptions, String identifier, Code code) {
        String value = row.get(column);
        try {
            BigDecimal parsed = new BigDecimal(value);
            if (parsed.scale() > DECIMAL_DIGITS_MAX || (long) parsed.precision() - parsed.scale() > DECIMAL_DIGITS_MAX) {
                exceptions.add(exception(code, row, identifier, column + " '" + value + "' has too many digits"));
                return null;
            }
            return parsed;
        } catch (NumberFormatException e) {
            exceptions.add(exception(code, row, identifier, column + " '" + value + "' is not a number"));
            return null;
        }
    }

    private static BigDecimal optionalDecimal(Row row, String column, List<ConversionException> exceptions, String identifier) {
        return row.get(column).isEmpty() ? null : parseDecimal(row, column, exceptions, identifier, Code.INVALID_FIELD);
    }

    private static String emptyToNull(String value) {
        return value.isEmpty() ? null : value;
    }

    private static ConversionException exception(Code code, Row row, String identifier, String detail) {
        return new ConversionException(code, row.get("account_number"), row.location(), identifier, detail);
    }
}
