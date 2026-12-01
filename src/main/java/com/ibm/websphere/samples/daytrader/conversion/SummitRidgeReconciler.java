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
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;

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

    /** Same digit limit as SummitRidgeFieldMap applies to exported numbers. */
    private static final int DECIMAL_DIGITS_MAX = 32;

    public ReconciliationReport reconcile(Connection conn, SummitRidgeExport export, ConversionResult result) throws SQLException {
        return reconcile(conn, export, result, false);
    }

    /**
     * With {@code dedicatedDatabase}, the database holds only this conversion, so any account outside the export and any
     * holding or profile without an account is a break too; otherwise loaded rows are checked only within the export's accounts.
     */
    public ReconciliationReport reconcile(Connection conn, SummitRidgeExport export, ConversionResult result, boolean dedicatedDatabase)
            throws SQLException {
        Map<String, HeldOut> heldOutByLocation = new LinkedHashMap<String, HeldOut>();
        List<HeldOut> heldOut = new ArrayList<HeldOut>();
        for (ConversionException exception : result.getExceptions()) {
            HeldOut entry = new HeldOut(exception);
            heldOut.add(entry);
            if (!heldOutByLocation.containsKey(exception.getSourceLocation())) {
                heldOutByLocation.put(exception.getSourceLocation(), entry);
            }
        }

        // The loader holds out every account with an accounts.csv or cash.csv exception, with all its holdings and cash.
        Set<String> heldOutAccounts = SummitRidgeLoader.accountsWithAccountLevelException(result.getExceptions());
        Map<String, HeldOut> heldOutByAccount = new LinkedHashMap<String, HeldOut>();
        for (HeldOut entry : heldOut) {
            String account = entry.getException().getAccountNumber();
            if (heldOutAccounts.contains(account) && !heldOutByAccount.containsKey(account)) {
                heldOutByAccount.put(account, entry);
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
            HeldOut entry = heldOut(row, heldOutByLocation, heldOutByAccount);
            if (entry != null) {
                held.accounts++;
                entry.add(Measure.ACCOUNTS, BigDecimal.ONE);
            } else {
                expectedAccounts.add(accountNumber);
            }
        }

        Map<String, BigDecimal> expectedCash = new LinkedHashMap<String, BigDecimal>();
        for (Row row : export.getCash()) {
            String accountNumber = row.get("account_number");
            accountNumbers.add(accountNumber);
            BigDecimal amount = decimal(row.get("amount"));
            source.cash = add(source.cash, amount);
            HeldOut entry = heldOut(row, heldOutByLocation, heldOutByAccount);
            if (entry != null) {
                held.cash = add(held.cash, amount);
                entry.add(Measure.CASH, amount);
            } else {
                expectedCash.put(accountNumber, add(expectedCash.get(accountNumber), amount));
            }
        }

        Map<String, Position> expectedPositions = new LinkedHashMap<String, Position>();
        // Source market_price per lot (quantity @ unit cost); loaded lots are valued at the price of the lot they match.
        Map<String, Map<String, List<BigDecimal>>> convertedLotPrices = new LinkedHashMap<String, Map<String, List<BigDecimal>>>();
        Map<String, Map<String, List<BigDecimal>>> heldOutLotPrices = new LinkedHashMap<String, Map<String, List<BigDecimal>>>();
        for (Row row : export.getHoldings()) {
            String accountNumber = row.get("account_number");
            String symbol = row.get("symbol").toUpperCase(Locale.ROOT);
            accountNumbers.add(accountNumber);
            String key = positionKey(accountNumber, symbol);
            BigDecimal marketValue = decimal(row.get("market_value"));
            BigDecimal price = decimal(row.get("market_price"));
            source.positions++;
            source.marketValue = add(source.marketValue, marketValue);
            HeldOut entry = heldOut(row, heldOutByLocation, heldOutByAccount);
            BigDecimal quantity = decimal(row.get("quantity"));
            BigDecimal unitCost = decimal(row.get("unit_cost"));
            String acquired = sourceDate(row.get("acquired_date"));
            addLotPrice(entry == null ? convertedLotPrices : heldOutLotPrices, key, Position.lot(quantity, unitCost, acquired), price);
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
            position.add(quantity, unitCost, acquired);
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
                // A converted position is valued only from converted lots; held-out lots value a position nothing converted into.
                int unvalued = valueLots(actual, (expected != null ? convertedLotPrices : heldOutLotPrices).get(key));
                loaded.marketValue = loaded.marketValue.add(actual.marketValue);
                if (unvalued > 0) {
                    breaks.add(new Break(Measure.MARKET_VALUE, any.accountNumber, any.symbol, unvalued + " loaded lot(s) match no source lot with a market_price"));
                }
            }
            comparePositions(expected, actual, any, breaks);
        }

        if (dedicatedDatabase) {
            addRowsOutsideExport(conn, accountNumbers, breaks, loaded);
        } else {
            addProfilesWithoutAccount(conn, accountNumbers, breaks);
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
        if (same(expected.quantity, actual.quantity) && same(expected.costBasis, actual.costBasis) && !expected.sortedLots().equals(actual.sortedLots())) {
            breaks.add(new Break(Measure.POSITIONS, any.accountNumber, any.symbol, "lots (QUANTITY @ PURCHASEPRICE on PURCHASEDATE) " + actual.sortedLots() + ", source " + expected.sortedLots()));
        }
        if (expected.marketValue != null && actual.marketValue != null && !same(expected.marketValue, actual.marketValue)) {
            breaks.add(new Break(Measure.MARKET_VALUE, any.accountNumber, any.symbol, "loaded " + Measure.MARKET_VALUE.format(actual.marketValue) + ", source "
                    + Measure.MARKET_VALUE.format(expected.marketValue)
                    + (actual.unvaluedLots > 0 ? " (partial: " + actual.unvaluedLots + " loaded lot(s) without a market_price left out)" : "")));
        }
    }

    /** Compared in Java: SQL '=' ignores trailing spaces, so a padded account ID would still look linked. */
    private static List<String> profilesWithoutAccount(Statement stmt) throws SQLException {
        Set<String> owners = new HashSet<String>();
        // accountid keeps Derby off the ACCOUNT_USERID index, which can hold the unpadded key.
        ResultSet rs = stmt.executeQuery("select accountid, profile_userid from accountejb");
        while (rs.next()) {
            owners.add(rs.getString(2));
        }
        rs.close();
        List<String> orphans = new ArrayList<String>();
        rs = stmt.executeQuery("select userid from accountprofileejb order by userid");
        while (rs.next()) {
            if (!owners.contains(rs.getString(1))) {
                orphans.add(rs.getString(1));
            }
        }
        rs.close();
        return orphans;
    }

    /** Looks up each export account by key, so rows of unrelated accounts are neither read nor waited on. */
    private static void addProfilesWithoutAccount(Connection conn, Set<String> accountNumbers, List<Break> breaks) throws SQLException {
        PreparedStatement profileStmt = conn.prepareStatement("select userid from accountprofileejb where userid = ?");
        // accountid keeps Derby off the ACCOUNT_USERID index, which can hold the unpadded key.
        PreparedStatement accountStmt = conn.prepareStatement("select accountid, profile_userid from accountejb where profile_userid = ?");
        try {
            for (String accountNumber : accountNumbers) {
                if (hasExactRow(profileStmt, accountNumber) && !hasExactRow(accountStmt, accountNumber)) {
                    breaks.add(new Break(Measure.ACCOUNTS, accountNumber, "", "ACCOUNTPROFILEEJB row has no account"));
                }
            }
        } finally {
            profileStmt.close();
            accountStmt.close();
        }
    }

    /** SQL '=' ignores trailing spaces, so the ID in the last column is compared exactly. */
    private static boolean hasExactRow(PreparedStatement stmt, String id) throws SQLException {
        stmt.setString(1, id);
        ResultSet rs = stmt.executeQuery();
        try {
            while (rs.next()) {
                if (id.equals(rs.getString(rs.getMetaData().getColumnCount()))) {
                    return true;
                }
            }
            return false;
        } finally {
            rs.close();
        }
    }

    /** Rows outside the export count in the loaded accounts, positions and cash; their holdings have no source price to value them. */
    private static void addRowsOutsideExport(Connection conn, Set<String> accountNumbers, List<Break> breaks, Totals loaded) throws SQLException {
        Statement stmt = conn.createStatement();
        try {
            ResultSet rs = stmt.executeQuery("select a.accountid, a.profile_userid, a.balance, "
                    + "(select count(*) from holdingejb h where h.account_accountid = a.accountid) from accountejb a order by a.accountid");
            while (rs.next()) {
                String userId = rs.getString(2);
                if (userId == null || !accountNumbers.contains(userId)) {
                    BigDecimal balance = rs.getBigDecimal(3);
                    int holdings = rs.getInt(4);
                    loaded.accounts++;
                    loaded.positions += holdings;
                    if (balance != null) {
                        loaded.cash = loaded.cash.add(balance);
                    }
                    breaks.add(new Break(Measure.ACCOUNTS, String.valueOf(userId), "", "ACCOUNTEJB " + rs.getInt(1)
                            + " is in the conversion database but not in the export (" + holdings + " HOLDINGEJB rows, not valued)"));
                }
            }
            rs.close();
            for (String userId : profilesWithoutAccount(stmt)) {
                breaks.add(new Break(Measure.ACCOUNTS, String.valueOf(userId), "", "ACCOUNTPROFILEEJB row has no account"));
            }
            rs = stmt.executeQuery("select h.holdingid, h.account_accountid, h.quote_symbol from holdingejb h "
                    + "where not exists (select 1 from accountejb a where a.accountid = h.account_accountid) order by h.holdingid");
            while (rs.next()) {
                loaded.positions++;
                breaks.add(new Break(Measure.POSITIONS, "ACCOUNTEJB " + rs.getString(2), String.valueOf(rs.getString(3)),
                        "HOLDINGEJB " + rs.getInt(1) + " has no account (not valued)"));
            }
            rs.close();
        } finally {
            stmt.close();
        }
    }

    private static Map<String, LoadedAccount> readAccounts(Connection conn, Set<String> accountNumbers, Map<String, Position> loadedPositions) throws SQLException {
        Map<String, LoadedAccount> accounts = new LinkedHashMap<String, LoadedAccount>();
        PreparedStatement accountStmt = conn.prepareStatement("select a.accountid, a.balance, a.openbalance, "
                + "(select count(*) from accountprofileejb p where p.userid = a.profile_userid), a.profile_userid from accountejb a where a.profile_userid = ? order by a.accountid");
        PreparedStatement holdingStmt = conn.prepareStatement("select quote_symbol, quantity, purchaseprice, purchasedate from holdingejb where account_accountid = ? order by holdingid");
        try {
            for (String accountNumber : accountNumbers) {
                accountStmt.setString(1, accountNumber);
                ResultSet rs = accountStmt.executeQuery();
                while (rs.next()) {
                    // SQL ignores trailing spaces in '='; a padded ID is not this account.
                    if (!accountNumber.equals(rs.getString(5))) {
                        continue;
                    }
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
                // The loader writes source dates as Eastern wall-clock time.
                Timestamp purchased = rs.getTimestamp(4, Calendar.getInstance(TimeZone.getTimeZone(SummitRidgeFieldMap.SOURCE_ZONE)));
                position.add(quantity, purchasePrice, purchased == null ? null : purchased.toInstant().atZone(SummitRidgeFieldMap.SOURCE_ZONE).toLocalDate().toString());
            }
        } finally {
            rs.close();
        }
    }

    /** The exception holding out this source row: its own, else its account's account-level exception. */
    private static HeldOut heldOut(Row row, Map<String, HeldOut> byLocation, Map<String, HeldOut> byAccount) {
        HeldOut entry = byLocation.get(row.location());
        return entry != null ? entry : byAccount.get(row.get("account_number"));
    }

    private static void addLotPrice(Map<String, Map<String, List<BigDecimal>>> prices, String key, String lot, BigDecimal price) {
        Map<String, List<BigDecimal>> byLot = prices.get(key);
        if (byLot == null) {
            byLot = new LinkedHashMap<String, List<BigDecimal>>();
            prices.put(key, byLot);
        }
        List<BigDecimal> lotPrices = byLot.get(lot);
        if (lotPrices == null) {
            lotPrices = new ArrayList<BigDecimal>();
            byLot.put(lot, lotPrices);
        }
        lotPrices.add(price);
    }

    /**
     * Sum of each loaded lot's quantity x the market_price of a distinct source lot it matches (quantity @ unit cost).
     * A lot that matches none (already a lot break) is valued at the source lots' price when they all share one;
     * otherwise, or when a matched lot has no price, that lot is left out. Sets the position's market value to the
     * lots it could value and returns how many it could not.
     */
    private static int valueLots(Position loaded, Map<String, List<BigDecimal>> lotPrices) {
        Map<String, List<BigDecimal>> unused = new LinkedHashMap<String, List<BigDecimal>>();
        BigDecimal sharedPrice = null;
        boolean shared = lotPrices != null;
        if (lotPrices != null) {
            for (Map.Entry<String, List<BigDecimal>> e : lotPrices.entrySet()) {
                unused.put(e.getKey(), new ArrayList<BigDecimal>(e.getValue()));
                for (BigDecimal price : e.getValue()) {
                    if (price == null || (sharedPrice != null && sharedPrice.compareTo(price) != 0)) {
                        shared = false;
                    }
                    sharedPrice = price == null ? sharedPrice : price;
                }
            }
        }
        BigDecimal total = BigDecimal.ZERO;
        int unvalued = 0;
        for (int i = 0; i < loaded.lots.size(); i++) {
            List<BigDecimal> prices = unused.get(loaded.lots.get(i));
            BigDecimal price = prices == null || prices.isEmpty() ? (shared ? sharedPrice : null) : prices.remove(0);
            BigDecimal quantity = loaded.lotQuantities.get(i);
            if (price == null || quantity == null) {
                unvalued++;
            } else {
                total = total.add(quantity.multiply(price));
            }
        }
        loaded.marketValue = total;
        loaded.unvaluedLots = unvalued;
        return unvalued;
    }

    /** acquired_date as yyyy-MM-dd, or null when it is not a valid MM/dd/yyyy date. */
    private static String sourceDate(String value) {
        try {
            return LocalDate.parse(value, SummitRidgeFieldMap.SOURCE_DATE).toString();
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static String positionKey(String accountNumber, String symbol) {
        return accountNumber.length() + ":" + accountNumber + symbol;
    }

    /**
     * Exact value of an exported number, or null when blank, not a number, or over the field map's digit limit
     * (an extreme exponent such as 1e999999999 cannot be added up or printed; the field map holds such rows out).
     */
    static BigDecimal decimal(String value) {
        try {
            BigDecimal parsed = value.isEmpty() ? null : new BigDecimal(value);
            if (parsed != null && (parsed.scale() > DECIMAL_DIGITS_MAX || (long) parsed.precision() - parsed.scale() > DECIMAL_DIGITS_MAX)) {
                return null;
            }
            return parsed;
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
        final List<String> lots = new ArrayList<String>();
        final List<BigDecimal> lotQuantities = new ArrayList<BigDecimal>();
        int unvaluedLots;

        Position(String accountNumber, String symbol) {
            this.accountNumber = accountNumber;
            this.symbol = symbol;
        }

        /** Lots compared as a multiset: equal and opposite lot errors still show up when the totals net out. */
        List<String> sortedLots() {
            List<String> sorted = new ArrayList<String>(lots);
            Collections.sort(sorted);
            return sorted;
        }

        private static String lot(BigDecimal value) {
            return value == null ? "?" : value.stripTrailingZeros().toPlainString();
        }

        static String lot(BigDecimal quantity, BigDecimal unitPrice, String date) {
            return lot(quantity) + " @ " + lot(unitPrice) + " on " + (date == null ? "?" : date);
        }

        void add(BigDecimal rowQuantity, BigDecimal unitPrice, String date) {
            BigDecimal rowCostBasis = rowQuantity == null || unitPrice == null ? null : rowQuantity.multiply(unitPrice);
            lots.add(lot(rowQuantity, unitPrice, date));
            lotQuantities.add(rowQuantity);
            count++;
            quantity = rowQuantity == null || quantity == null ? null : quantity.add(rowQuantity);
            costBasis = rowCostBasis == null || costBasis == null ? null : costBasis.add(rowCostBasis);
        }
    }
}
