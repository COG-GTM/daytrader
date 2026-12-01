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
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TimeZone;

import com.ibm.websphere.samples.daytrader.conversion.ConversionResult.MappedAccount;
import com.ibm.websphere.samples.daytrader.conversion.ConversionResult.MappedHolding;
import com.ibm.websphere.samples.daytrader.entities.AccountDataBean;
import com.ibm.websphere.samples.daytrader.entities.AccountProfileDataBean;
import com.ibm.websphere.samples.daytrader.entities.HoldingDataBean;

/**
 * Writes a {@link ConversionResult} into the AdviceWorks (DayTrader) schema over plain JDBC.
 *
 * <p>Only mapped records are written; every field-map exception stays out of the load and is reported. An account
 * with an account-level exception (such as missing or rejected cash) is held out with all its holdings.
 * The load is one transaction: it is refused before anything is written if a converted account number
 * already exists, and rolled back on any error. ACCOUNTID and HOLDINGID come from KEYGENEJB the same way
 * {@code KeySequenceDirect} allocates them, so the application keeps generating unique keys afterwards.
 *
 * <p>The export carries no passwords or card numbers. Profiles are written with
 * {@link AccountProfileDataBean#NO_LOGIN_PASSWORD}, which can never log in (credentials are issued at onboarding),
 * and {@link #CREDIT_CARD_NOT_ON_FILE}, so they pass the entity's validation without inventing credentials.
 */
public final class SummitRidgeLoader {

    static final String ACCOUNT_KEY = "account";
    static final String HOLDING_KEY = "holding";
    /** Written to CREDITCARD for converted profiles; the export has no card numbers. */
    public static final String CREDIT_CARD_NOT_ON_FILE = "not on file";

    private static final String INSERT_PROFILE = "insert into accountprofileejb (userid, passwd, fullname, address, email, creditcard) values (?, ?, ?, ?, ?, ?)";
    private static final String INSERT_ACCOUNT = "insert into accountejb (accountid, profile_userid, creationdate, openbalance, balance, lastlogin, logincount, logoutcount) "
            + "values (?, ?, ?, ?, ?, ?, ?, ?)";
    private static final String INSERT_HOLDING = "insert into holdingejb (holdingid, account_accountid, quote_symbol, quantity, purchaseprice, purchasedate) values (?, ?, ?, ?, ?, ?)";

    public LoadReport load(Connection conn, ConversionResult result) throws SQLException {
        Set<String> withAccountException = accountsWithAccountLevelException(result.getExceptions());
        List<MappedAccount> toLoad = new ArrayList<MappedAccount>();
        List<String> userIds = new ArrayList<String>();
        List<String> heldOut = new ArrayList<String>();
        int holdingCount = 0;
        int holdingsHeldOut = 0;
        for (MappedAccount mapped : result.getAccounts()) {
            if (withAccountException.contains(mapped.getSourceAccountNumber())) {
                heldOut.add(mapped.getSourceAccountNumber());
                holdingsHeldOut += mapped.getHoldings().size();
                continue;
            }
            toLoad.add(mapped);
            userIds.add(mapped.getSourceAccountNumber());
            holdingCount += mapped.getHoldings().size();
        }

        if (!conn.getAutoCommit()) {
            throw new SQLException("Refusing to load: the connection has an open transaction; pass one in auto-commit mode");
        }
        conn.setAutoCommit(false);
        try {
            List<String> mappedUserIds = new ArrayList<String>(userIds);
            mappedUserIds.addAll(heldOut);
            List<String> existing = existingUserIds(conn, mappedUserIds);
            if (!existing.isEmpty()) {
                throw new SQLException("Refusing to load: account numbers already in ACCOUNTPROFILEEJB " + existing);
            }
            int nextAccountId = reserveKeys(conn, ACCOUNT_KEY, userIds.size());
            int nextHoldingId = reserveKeys(conn, HOLDING_KEY, holdingCount);

            PreparedStatement profiles = conn.prepareStatement(INSERT_PROFILE);
            PreparedStatement accounts = conn.prepareStatement(INSERT_ACCOUNT);
            PreparedStatement holdings = conn.prepareStatement(INSERT_HOLDING);
            try {
                for (MappedAccount mapped : toLoad) {
                    AccountDataBean account = mapped.getAccount();
                    account.setAccountID(nextAccountId++);
                    addProfile(profiles, mapped.getProfile());
                    addAccount(accounts, account);
                    for (MappedHolding mappedHolding : mapped.getHoldings()) {
                        HoldingDataBean holding = mappedHolding.getHolding();
                        holding.setHoldingID(nextHoldingId++);
                        addHolding(holdings, holding, account.getAccountID());
                    }
                }
                profiles.executeBatch();
                accounts.executeBatch();
                holdings.executeBatch();
            } finally {
                profiles.close();
                accounts.close();
                holdings.close();
            }
            conn.commit();
        } catch (SQLException | RuntimeException e) {
            conn.rollback();
            throw e;
        } finally {
            conn.setAutoCommit(true);
        }

        return readBack(conn, userIds, result.getExceptions(), heldOut, holdingsHeldOut);
    }

    /**
     * Accounts with an exception on their accounts.csv or cash.csv record (for example missing or rejected cash).
     * They are held out of the load with all their holdings instead of being loaded with a null balance.
     * Holding-level exceptions only keep that holding out.
     */
    static Set<String> accountsWithAccountLevelException(List<ConversionException> exceptions) {
        Set<String> accounts = new HashSet<String>();
        for (ConversionException exception : exceptions) {
            String location = exception.getSourceLocation();
            if (location.startsWith(SummitRidgeExport.ACCOUNTS_FILE + ":") || location.startsWith(SummitRidgeExport.CASH_FILE + ":")) {
                accounts.add(exception.getAccountNumber());
            }
        }
        return accounts;
    }

    /** Reserves {@code count} consecutive keys from KEYGENEJB and returns the first. */
    static int reserveKeys(Connection conn, String keyName, int count) throws SQLException {
        if (count == 0) {
            return 0;
        }
        // KEYGENEJB holds the last ID used for JPA (EclipseLink) and the next free ID for TradeDirect. Advancing
        // it first holds the row lock until commit, and leaving one spare ID keeps both readings collision-free.
        PreparedStatement update = conn.prepareStatement("update keygenejb set keyval = keyval + ? where keyname = ?");
        try {
            update.setInt(1, count + 1);
            update.setString(2, keyName);
            if (update.executeUpdate() != 1) {
                throw new SQLException("KEYGENEJB has no '" + keyName + "' key");
            }
        } finally {
            update.close();
        }
        PreparedStatement select = conn.prepareStatement("select keyval from keygenejb where keyname = ?");
        try {
            select.setString(1, keyName);
            ResultSet rs = select.executeQuery();
            rs.next();
            int advanced = rs.getInt(1);
            rs.close();
            return advanced - count;
        } finally {
            select.close();
        }
    }

    private static void addProfile(PreparedStatement stmt, AccountProfileDataBean profile) throws SQLException {
        stmt.setString(1, profile.getUserID());
        stmt.setString(2, orDefault(profile.getPassword(), AccountProfileDataBean.NO_LOGIN_PASSWORD));
        stmt.setString(3, profile.getFullName());
        stmt.setString(4, profile.getAddress());
        stmt.setString(5, profile.getEmail());
        stmt.setString(6, orDefault(profile.getCreditCard(), CREDIT_CARD_NOT_ON_FILE));
        stmt.addBatch();
    }

    private static String orDefault(String value, String placeholder) {
        return value == null || value.trim().isEmpty() ? placeholder : value;
    }

    private static void addAccount(PreparedStatement stmt, AccountDataBean account) throws SQLException {
        stmt.setInt(1, account.getAccountID());
        stmt.setString(2, account.getProfileID());
        setSourceTimestamp(stmt, 3, account.getCreationDate());
        stmt.setBigDecimal(4, account.getOpenBalance());
        stmt.setBigDecimal(5, account.getBalance());
        setSourceTimestamp(stmt, 6, account.getLastLogin());
        stmt.setInt(7, account.getLoginCount());
        stmt.setInt(8, account.getLogoutCount());
        stmt.addBatch();
    }

    private static void addHolding(PreparedStatement stmt, HoldingDataBean holding, int accountId) throws SQLException {
        stmt.setInt(1, holding.getHoldingID());
        stmt.setInt(2, accountId);
        stmt.setString(3, holding.getQuoteID());
        stmt.setDouble(4, holding.getQuantity());
        stmt.setBigDecimal(5, holding.getPurchasePrice());
        setSourceTimestamp(stmt, 6, holding.getPurchaseDate());
        stmt.addBatch();
    }

    /**
     * DayTrader's TIMESTAMP columns have no zone and the app reads them in its own default zone, so source dates
     * are written as their Summit Ridge (Eastern) wall-clock time: midnight on the source date in any app zone.
     */
    private static void setSourceTimestamp(PreparedStatement stmt, int index, Date date) throws SQLException {
        Timestamp value = date == null ? null : new Timestamp(date.getTime());
        stmt.setTimestamp(index, value, Calendar.getInstance(TimeZone.getTimeZone(SummitRidgeFieldMap.SOURCE_ZONE)));
    }

    private static List<String> existingUserIds(Connection conn, List<String> userIds) throws SQLException {
        List<String> existing = new ArrayList<String>();
        PreparedStatement stmt = conn.prepareStatement("select userid from accountprofileejb where userid = ?");
        try {
            for (String userId : userIds) {
                stmt.setString(1, userId);
                ResultSet rs = stmt.executeQuery();
                if (rs.next()) {
                    existing.add(userId);
                }
                rs.close();
            }
        } finally {
            stmt.close();
        }
        return existing;
    }

    private static LoadReport readBack(Connection conn, List<String> userIds, List<ConversionException> exceptions, List<String> heldOut,
            int holdingsHeldOut) throws SQLException {
        int accounts = 0;
        int holdings = 0;
        int accountsWithCash = 0;
        BigDecimal cash = BigDecimal.ZERO.setScale(SummitRidgeFieldMap.MONEY_SCALE);
        PreparedStatement accountStmt = conn.prepareStatement(
                "select a.accountid, a.balance from accountejb a join accountprofileejb p on p.userid = a.profile_userid where a.profile_userid = ?");
        PreparedStatement holdingStmt = conn.prepareStatement("select count(*) from holdingejb where account_accountid = ?");
        try {
            for (String userId : userIds) {
                accountStmt.setString(1, userId);
                ResultSet rs = accountStmt.executeQuery();
                while (rs.next()) {
                    accounts++;
                    BigDecimal balance = rs.getBigDecimal(2);
                    if (balance != null) {
                        accountsWithCash++;
                        cash = cash.add(balance);
                    }
                    holdingStmt.setInt(1, rs.getInt(1));
                    ResultSet count = holdingStmt.executeQuery();
                    count.next();
                    holdings += count.getInt(1);
                    count.close();
                }
                rs.close();
            }
        } finally {
            accountStmt.close();
            holdingStmt.close();
        }
        if (!conn.getAutoCommit()) {
            conn.commit();
        }
        return new LoadReport(accounts, holdings, accountsWithCash, cash, exceptions, heldOut, holdingsHeldOut);
    }
}
