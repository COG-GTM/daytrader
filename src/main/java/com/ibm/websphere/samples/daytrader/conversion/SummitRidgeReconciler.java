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
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.ibm.websphere.samples.daytrader.conversion.ReconciliationReport.Break;
import com.ibm.websphere.samples.daytrader.conversion.ReconciliationReport.HeldOut;
import com.ibm.websphere.samples.daytrader.conversion.ReconciliationReport.Line;
import com.ibm.websphere.samples.daytrader.conversion.ReconciliationReport.Measure;
import com.ibm.websphere.samples.daytrader.conversion.SummitRidgeExport.Row;

/**
 * Reconciles the Summit Ridge export against what was loaded into the AdviceWorks (DayTrader) tables.
 *
 * <p>The source side is read from the raw export, not from the loader's mapped records, and the loaded
 * side is read back from ACCOUNTPROFILEEJB, ACCOUNTEJB and HOLDINGEJB, so a defect in the field map or
 * loader shows up as a difference. Source records named by a field-map exception (matched on file and
 * line) are held out: reported with their amounts, never counted as breaks. Everything else is matched
 * record by record (account; account and symbol; account cash), so differences that net to zero in the
 * totals are still reported.
 *
 * <p>Market value is priced at the export's market price on both sides: AdviceWorks values holdings from
 * QUOTEEJB, which the conversion does not load. Loaded market value is loaded quantity times that price,
 * exact, with no rounding.
 */
public final class SummitRidgeReconciler {

    public ReconciliationReport reconcile(Connection conn, SummitRidgeExport export, ConversionResult result) throws SQLException {
        Map<String, HeldOut> heldOutByLocation = new LinkedHashMap<String, HeldOut>();
        List<HeldOut> heldOut = new ArrayList<HeldOut>();
        for (ConversionException exception : result.getExceptions()) {
            HeldOut entry = new HeldOut(exception);
            heldOut.add(entry);
            if (!heldOutByLocation.containsKey(exception.getSourceLocation())) {
                heldOutByLocation.put(exception.getSourceLocation(), entry);
            }
        }

        Totals source = new Totals();
        Totals held = new Totals();
        List<Break> breaks = new ArrayList<Break>();
        Set<String> accountNumbers = new LinkedHashSet<String>();

        Set<String> expectedAccounts = new LinkedHashSet<String>();
        for (Row row : export.getAccounts()) {
            String accountNumber = row.get("account_number");
            accountNumbers.add(accountNumber);
            source.accounts++;
            HeldOut entry = heldOutByLocation.get(row.location());
            if (entry != null) {
                held.accounts++;
                entry.add(Measure.ACCOUNTS, BigDecimal.ONE);
            } else {
                expectedAccounts.add(accountNumber);
            }
        }

        // The field map sets a balance only from all of an account's cash lines: when one line is rejected, or
        // the total does not fit the money column, the whole balance is left unset and every line is held out.
        Map<String, HeldOut> cashHeldOutByAccount = new LinkedHashMap<String, HeldOut>();
        for (Row row : export.getCash()) {
            String accountNumber = row.get("account_number");
            HeldOut entry = heldOutByLocation.get(row.location());
            if (entry != null && expectedAccounts.contains(accountNumber) && !cashHeldOutByAccount.containsKey(accountNumber)) {
                cashHeldOutByAccount.put(accountNumber, entry);
            }
        }
        for (String accountNumber : expectedAccounts) {
            HeldOut entry = heldOutByLocation.get(SummitRidgeExport.ACCOUNTS_FILE + ":" + accountNumber);
            if (entry != null && !cashHeldOutByAccount.containsKey(accountNumber)) {
                cashHeldOutByAccount.put(accountNumber, entry);
            }
        }

        Map<String, BigDecimal> expectedCash = new LinkedHashMap<String, BigDecimal>();
        for (Row row : export.getCash()) {
            String accountNumber = row.get("account_number");
            accountNumbers.add(accountNumber);
            BigDecimal amount = decimal(row.get("amount"));
            source.cash = add(source.cash, amount);
            HeldOut entry = heldOutByLocation.get(row.location());
            if (entry == null) {
                entry = cashHeldOutByAccount.get(accountNumber);
            }
            if (entry != null) {
                held.cash = add(held.cash, amount);
                entry.add(Measure.CASH, amount);
            } else {
                expectedCash.put(accountNumber, add(expectedCash.get(accountNumber), amount));
            }
        }

        Map<String, Position> expectedPositions = new LinkedHashMap<String, Position>();
        Map<String, BigDecimal> sourcePrices = new LinkedHashMap<String, BigDecimal>();
        Set<String> convertedPrices = new LinkedHashSet<String>();
        for (Row row : export.getHoldings()) {
            String accountNumber = row.get("account_number");
            String symbol = row.get("symbol").toUpperCase(Locale.ROOT);
            accountNumbers.add(accountNumber);
            String key = positionKey(accountNumber, symbol);
            BigDecimal marketValue = decimal(row.get("market_value"));
            BigDecimal price = decimal(row.get("market_price"));
            source.positions++;
            source.marketValue = add(source.marketValue, marketValue);
            HeldOut entry = heldOutByLocation.get(row.location());
            // Price loaded positions from converted lots; a held-out lot only prices a position nothing converted into.
            if (price != null && !symbol.isEmpty() && (entry == null ? !convertedPrices.contains(key) : !sourcePrices.containsKey(key))) {
                sourcePrices.put(key, price);
                if (entry == null) {
                    convertedPrices.add(key);
                }
            }
            if (entry != null) {
                held.positions++;
                held.marketValue = add(held.marketValue, marketValue);
                entry.add(Measure.POSITIONS, BigDecimal.ONE);
                entry.add(Measure.MARKET_VALUE, marketValue);
                continue;
            }
            Position position = expectedPositions.get(key);
            if (position == null) {
                position = new Position(accountNumber, symbol);
                expectedPositions.put(key, position);
            }
            BigDecimal quantity = decimal(row.get("quantity"));
            BigDecimal unitCost = decimal(row.get("unit_cost"));
            position.add(quantity, quantity == null || unitCost == null ? null : quantity.multiply(unitCost));
            position.marketValue = add(position.marketValue, marketValue);
            if (marketValue == null) {
                breaks.add(new Break(Measure.MARKET_VALUE, accountNumber, symbol, "source market_value is blank (" + row.location() + ")"));
            }
        }

        Totals loaded = new Totals();
        Map<String, Position> loadedPositions = new LinkedHashMap<String, Position>();
        Map<String, LoadedAccount> loadedAccounts = readAccounts(conn, accountNumbers, loadedPositions);

        for (String accountNumber : accountNumbers) {
            boolean expected = expectedAccounts.contains(accountNumber);
            LoadedAccount account = loadedAccounts.get(accountNumber);
            int rows = account == null ? 0 : account.rows;
            loaded.accounts += rows;
            if (expected && rows == 0) {
                breaks.add(new Break(Measure.ACCOUNTS, accountNumber, "", "converted account is not in ACCOUNTEJB"));
            } else if (!expected && rows > 0) {
                breaks.add(new Break(Measure.ACCOUNTS, accountNumber, "", "loaded but not a converted account"));
            } else if (rows > 1) {
                breaks.add(new Break(Measure.ACCOUNTS, accountNumber, "", "loaded " + rows + " times"));
            }
            if (account != null && account.rowsWithProfile < rows) {
                breaks.add(new Break(Measure.ACCOUNTS, accountNumber, "", "ACCOUNTEJB row has no ACCOUNTPROFILEEJB row"));
            }

            BigDecimal expectedBalance = expected ? expectedCash.get(accountNumber) : null;
            BigDecimal balance = account == null ? null : account.balance;
            loaded.cash = add(loaded.cash, balance);
            if (!same(expectedBalance, balance)) {
                breaks.add(new Break(Measure.CASH, accountNumber, "", "BALANCE " + Measure.CASH.format(balance) + ", source " + Measure.CASH.format(expectedBalance)));
            }
            if (account != null && !same(account.balance, account.openBalance)) {
                breaks.add(new Break(Measure.CASH, accountNumber, "", "OPENBALANCE " + Measure.CASH.format(account.openBalance) + " differs from BALANCE "
                        + Measure.CASH.format(account.balance)));
            }
        }

        Set<String> positionKeys = new LinkedHashSet<String>(expectedPositions.keySet());
        positionKeys.addAll(loadedPositions.keySet());
        for (String key : positionKeys) {
            Position expected = expectedPositions.get(key);
            Position actual = loadedPositions.get(key);
            Position any = expected != null ? expected : actual;
            if (actual != null) {
                loaded.positions += actual.count;
                BigDecimal price = sourcePrices.get(key);
                if (price == null) {
                    breaks.add(new Break(Measure.MARKET_VALUE, any.accountNumber, any.symbol, "no source market_price to value the loaded position"));
                } else {
                    actual.marketValue = actual.quantity.multiply(price);
                    loaded.marketValue = loaded.marketValue.add(actual.marketValue);
                }
            }
            comparePositions(expected, actual, any, breaks);
        }

        Map<Measure, Line> lines = new EnumMap<Measure, Line>(Measure.class);
        lines.put(Measure.ACCOUNTS, new Line(Measure.ACCOUNTS, BigDecimal.valueOf(source.accounts), BigDecimal.valueOf(held.accounts), BigDecimal.valueOf(loaded.accounts)));
        lines.put(Measure.POSITIONS, new Line(Measure.POSITIONS, BigDecimal.valueOf(source.positions), BigDecimal.valueOf(held.positions), BigDecimal.valueOf(loaded.positions)));
        lines.put(Measure.MARKET_VALUE, new Line(Measure.MARKET_VALUE, source.marketValue, held.marketValue, loaded.marketValue));
        lines.put(Measure.CASH, new Line(Measure.CASH, source.cash, held.cash, loaded.cash));
        return new ReconciliationReport(lines, breaks, heldOut);
    }

    private static void comparePositions(Position expected, Position actual, Position any, List<Break> breaks) {
        if (expected == null) {
            breaks.add(new Break(Measure.POSITIONS, any.accountNumber, any.symbol, "loaded but not a converted position (" + actual.count + " HOLDINGEJB rows)"));
            return;
        }
        if (actual == null) {
            breaks.add(new Break(Measure.POSITIONS, any.accountNumber, any.symbol, "converted position is not in HOLDINGEJB"));
            return;
        }
        if (expected.count != actual.count) {
            breaks.add(new Break(Measure.POSITIONS, any.accountNumber, any.symbol, actual.count + " HOLDINGEJB rows, source " + expected.count));
        }
        if (!same(expected.quantity, actual.quantity)) {
            breaks.add(new Break(Measure.POSITIONS, any.accountNumber, any.symbol, "QUANTITY " + plain(actual.quantity) + ", source " + plain(expected.quantity)));
        }
        if (!same(expected.costBasis, actual.costBasis)) {
            breaks.add(new Break(Measure.POSITIONS, any.accountNumber, any.symbol, "cost basis (QUANTITY x PURCHASEPRICE) " + Measure.CASH.format(actual.costBasis)
                    + ", source " + Measure.CASH.format(expected.costBasis)));
        }
        if (expected.marketValue != null && actual.marketValue != null && !same(expected.marketValue, actual.marketValue)) {
            breaks.add(new Break(Measure.MARKET_VALUE, any.accountNumber, any.symbol, "loaded " + Measure.MARKET_VALUE.format(actual.marketValue) + ", source "
                    + Measure.MARKET_VALUE.format(expected.marketValue)));
        }
    }

    private static Map<String, LoadedAccount> readAccounts(Connection conn, Set<String> accountNumbers, Map<String, Position> loadedPositions) throws SQLException {
        Map<String, LoadedAccount> accounts = new LinkedHashMap<String, LoadedAccount>();
        PreparedStatement accountStmt = conn.prepareStatement("select a.accountid, a.balance, a.openbalance, "
                + "(select count(*) from accountprofileejb p where p.userid = a.profile_userid) from accountejb a where a.profile_userid = ? order by a.accountid");
        PreparedStatement holdingStmt = conn.prepareStatement("select quote_symbol, quantity, purchaseprice from holdingejb where account_accountid = ? order by holdingid");
        try {
            for (String accountNumber : accountNumbers) {
                accountStmt.setString(1, accountNumber);
                ResultSet rs = accountStmt.executeQuery();
                while (rs.next()) {
                    LoadedAccount account = accounts.get(accountNumber);
                    if (account == null) {
                        account = new LoadedAccount();
                        accounts.put(accountNumber, account);
                    }
                    account.rows++;
                    if (rs.getInt(4) > 0) {
                        account.rowsWithProfile++;
                    }
                    account.balance = add(account.balance, rs.getBigDecimal(2));
                    account.openBalance = add(account.openBalance, rs.getBigDecimal(3));
                    readHoldings(holdingStmt, rs.getInt(1), accountNumber, loadedPositions);
                }
                rs.close();
            }
        } finally {
            accountStmt.close();
            holdingStmt.close();
        }
        return accounts;
    }

    private static void readHoldings(PreparedStatement stmt, int accountId, String accountNumber, Map<String, Position> positions) throws SQLException {
        stmt.setInt(1, accountId);
        ResultSet rs = stmt.executeQuery();
        try {
            while (rs.next()) {
                String symbol = rs.getString(1) == null ? "" : rs.getString(1);
                String key = positionKey(accountNumber, symbol);
                Position position = positions.get(key);
                if (position == null) {
                    position = new Position(accountNumber, symbol);
                    positions.put(key, position);
                }
                BigDecimal quantity = BigDecimal.valueOf(rs.getDouble(2));
                BigDecimal purchasePrice = rs.getBigDecimal(3);
                position.add(quantity, purchasePrice == null ? null : quantity.multiply(purchasePrice));
            }
        } finally {
            rs.close();
        }
    }

    private static String positionKey(String accountNumber, String symbol) {
        return accountNumber + "|" + symbol;
    }

    /** Exact value of an exported number, or null when blank or not a number. */
    private static BigDecimal decimal(String value) {
        try {
            return value.isEmpty() ? null : new BigDecimal(value);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static BigDecimal add(BigDecimal total, BigDecimal amount) {
        if (amount == null) {
            return total;
        }
        return total == null ? amount : total.add(amount);
    }

    private static boolean same(BigDecimal a, BigDecimal b) {
        return a == null ? b == null : b != null && a.compareTo(b) == 0;
    }

    private static String plain(BigDecimal value) {
        return value == null ? "n/a" : value.stripTrailingZeros().toPlainString();
    }

    private static final class Totals {
        int accounts;
        int positions;
        BigDecimal marketValue = BigDecimal.ZERO;
        BigDecimal cash = BigDecimal.ZERO;
    }

    private static final class LoadedAccount {
        int rows;
        int rowsWithProfile;
        BigDecimal balance;
        BigDecimal openBalance;
    }

    /** Rows for one account and symbol, summed so a split lot still matches on quantity and cost. */
    private static final class Position {
        final String accountNumber;
        final String symbol;
        int count;
        BigDecimal quantity = BigDecimal.ZERO;
        BigDecimal costBasis = BigDecimal.ZERO;
        BigDecimal marketValue;

        Position(String accountNumber, String symbol) {
            this.accountNumber = accountNumber;
            this.symbol = symbol;
        }

        void add(BigDecimal rowQuantity, BigDecimal rowCostBasis) {
            count++;
            quantity = rowQuantity == null || quantity == null ? null : quantity.add(rowQuantity);
            costBasis = rowCostBasis == null || costBasis == null ? null : costBasis.add(rowCostBasis);
        }
    }
}
