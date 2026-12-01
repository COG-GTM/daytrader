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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Collections;
import java.util.Map;
import java.util.TimeZone;

import javax.ejb.EJBException;
import javax.validation.Validation;
import javax.validation.Validator;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;

import com.ibm.websphere.samples.daytrader.conversion.ConversionException.Code;
import com.ibm.websphere.samples.daytrader.entities.AccountDataBean;
import com.ibm.websphere.samples.daytrader.entities.AccountProfileDataBean;

class SummitRidgeLoaderTest {

    private String dbName;
    private Connection conn;

    @BeforeEach
    void createDatabase(TestInfo test) throws SQLException, IOException {
        dbName = "summitridge_" + test.getTestMethod().get().getName();
        conn = TestDatabase.inMemory(dbName);
    }

    @AfterEach
    void dropDatabase() throws SQLException {
        conn.close();
        TestDatabase.drop(dbName);
    }

    @Test
    void loadsSampleExportCounts() throws Exception {
        LoadReport report = loadSample();
        assertEquals(6, report.getAccountsLoaded());
        assertEquals(11, report.getHoldingsLoaded());
        assertEquals(6, report.getAccountsWithCash());
        assertMoney("310628.02", report.getCashLoaded());
        assertEquals(7, report.getExceptionsSkipped().size());
        Map<Code, Integer> byCode = report.getExceptionsSkippedByCode();
        assertEquals(Integer.valueOf(2), byCode.get(Code.MISSING_COST_BASIS));
        assertEquals(Integer.valueOf(1), byCode.get(Code.COST_BASIS_PRECISION));
        assertEquals(Integer.valueOf(2), byCode.get(Code.MISSING_SYMBOL));
        assertEquals(Integer.valueOf(1), byCode.get(Code.INVALID_QUANTITY));
        assertEquals(Integer.valueOf(1), byCode.get(Code.ORPHAN_RECORD));
    }

    @Test
    void tablesHoldExactlyWhatWasLoaded() throws Exception {
        loadSample();
        assertEquals(6, count("select count(*) from accountprofileejb"));
        assertEquals(6, count("select count(*) from accountejb"));
        assertEquals(11, count("select count(*) from holdingejb"));
        assertMoney("310628.02", decimal("select sum(balance) from accountejb"));
        assertMoney("310628.02", decimal("select sum(openbalance) from accountejb"));
    }

    @Test
    void writesAccountProfileAndCashFieldByField() throws Exception {
        loadSample();
        ResultSet rs = query("select p.fullname, p.address, p.email, p.passwd, p.creditcard, a.balance, a.openbalance, a.creationdate, a.lastlogin, "
                + "a.logincount, a.logoutcount from accountprofileejb p join accountejb a on a.profile_userid = p.userid where p.userid = 'SRA-100101'");
        assertTrue(rs.next());
        assertEquals("Margaret Ellison", rs.getString(1));
        assertEquals("14 Larkspur Ln, Boulder, CO 80302", rs.getString(2));
        assertEquals("m.ellison@example.com", rs.getString(3));
        assertEquals(AccountProfileDataBean.NO_LOGIN_PASSWORD, rs.getString(4));
        assertEquals(SummitRidgeLoader.CREDIT_CARD_NOT_ON_FILE, rs.getString(5));
        assertEquals(new BigDecimal("52450.33"), rs.getBigDecimal(6));
        assertEquals(new BigDecimal("52450.33"), rs.getBigDecimal(7));
        assertEquals("2011-03-14T00:00", rs.getTimestamp(8).toLocalDateTime().toString());
        assertNull(rs.getTimestamp(9));
        assertEquals(0, rs.getInt(10));
        assertEquals(0, rs.getInt(11));
        assertFalse(rs.next());
        rs.close();

        assertEquals(new BigDecimal("1749.60"), decimal("select balance from accountejb where profile_userid = 'SRA-100215'"));
    }

    @Test
    void writesSourceDatesOnTheirSourceDayInAnyJvmZone() throws Exception {
        TimeZone original = TimeZone.getDefault();
        try {
            // West of Eastern, an instant-based write would land on the previous evening.
            TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"));
            loadSample();
            assertEquals("2011-03-14T00:00", timestamp("select creationdate from accountejb where profile_userid = 'SRA-100101'"));
            assertEquals("2016-05-03T00:00", timestamp("select h.purchasedate from holdingejb h join accountejb a on a.accountid = h.account_accountid "
                    + "where a.profile_userid = 'SRA-100101' and h.quote_symbol = 'AAPL'"));
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"));
            assertEquals("2011-03-14T00:00", timestamp("select creationdate from accountejb where profile_userid = 'SRA-100101'"));
        } finally {
            TimeZone.setDefault(original);
        }
    }

    private String timestamp(String sql) throws SQLException {
        ResultSet rs = query(sql);
        assertTrue(rs.next());
        String value = rs.getTimestamp(1).toLocalDateTime().toString();
        rs.close();
        return value;
    }

    @Test
    void writesHoldingFieldByField() throws Exception {
        loadSample();
        ResultSet rs = query("select h.quantity, h.purchaseprice, h.purchasedate from holdingejb h join accountejb a on a.accountid = h.account_accountid "
                + "where a.profile_userid = 'SRA-100101' and h.quote_symbol = 'AAPL'");
        assertTrue(rs.next());
        assertEquals(150.0, rs.getDouble(1));
        assertEquals(new BigDecimal("92.15"), rs.getBigDecimal(2));
        assertEquals("2016-05-03T00:00", rs.getTimestamp(3).toLocalDateTime().toString());
        assertFalse(rs.next());
        rs.close();

        assertEquals(210.5, decimal("select h.quantity from holdingejb h join accountejb a on a.accountid = h.account_accountid "
                + "where a.profile_userid = 'SRA-100101' and h.quote_symbol = 'VTI'").doubleValue());
    }

    @Test
    void exceptionsStayOutOfTheLoad() throws Exception {
        loadSample();
        assertEquals(0, count("select count(*) from holdingejb where purchaseprice is null"));
        assertEquals(0, holdings("SRA-100215", "VTI"));
        assertEquals(0, holdings("SRA-100340", "BRK.B"));
        assertEquals(0, holdings("SRA-100215", "WMT"));
        assertEquals(0, holdings("SRA-100477", "TSLA"));
        assertEquals(0, count("select count(*) from holdingejb where quote_symbol is null or quote_symbol = ''"));
        assertEquals(0, count("select count(*) from holdingejb where quote_symbol = 'XOM'"));
        assertEquals(0, count("select count(*) from accountprofileejb where userid = 'SRA-100999'"));
        assertEquals(1, holdings("SRA-100215", "JPM"));
        assertEquals(1, holdings("SRA-100512", "KO"));
    }

    @Test
    void generatedKeysComeFromKeygenAndAdvanceIt() throws Exception {
        execute("update keygenejb set keyval = 1000 where keyname = 'account'");
        execute("update keygenejb set keyval = 5000 where keyname = 'holding'");
        loadSample();
        assertEquals(1001, count("select min(accountid) from accountejb"));
        assertEquals(1006, count("select max(accountid) from accountejb"));
        assertEquals(5001, count("select min(holdingid) from holdingejb"));
        assertEquals(5011, count("select max(holdingid) from holdingejb"));
        assertEquals(1007, count("select keyval from keygenejb where keyname = 'account'"));
        assertEquals(5012, count("select keyval from keygenejb where keyname = 'holding'"));
        assertEquals(0, count("select count(*) from holdingejb h where not exists (select 1 from accountejb a where a.accountid = h.account_accountid)"));
    }

    @Test
    void secondLoadIsRefusedAndChangesNothing() throws Exception {
        loadSample();
        SQLException refused = assertThrows(SQLException.class, this::loadSample);
        assertTrue(refused.getMessage().contains("SRA-100101"), refused.getMessage());
        assertEquals(6, count("select count(*) from accountejb"));
        assertEquals(11, count("select count(*) from holdingejb"));
        assertEquals(7, count("select keyval from keygenejb where keyname = 'account'"));
        assertEquals(12, count("select keyval from keygenejb where keyname = 'holding'"));
    }

    @Test
    void connectionWithOpenTransactionIsRefusedAndLeftAlone() throws Exception {
        conn.setAutoCommit(false);
        Statement stmt = conn.createStatement();
        stmt.executeUpdate("insert into keygenejb (keyname, keyval) values ('caller', 7)");
        stmt.close();
        SQLException refused = assertThrows(SQLException.class, this::loadSample);
        assertTrue(refused.getMessage().contains("open transaction"), refused.getMessage());
        assertFalse(conn.getAutoCommit());
        assertEquals(7, count("select keyval from keygenejb where keyname = 'caller'"));
        assertEquals(0, count("select count(*) from accountejb"));
        conn.rollback();
        assertEquals(0, count("select count(*) from keygenejb where keyname = 'caller'"));
        conn.rollback();
        conn.setAutoCommit(true);
    }

    @Test
    void testDatabasePathWithUrlAttributesIsRefused() {
        assertThrows(IllegalArgumentException.class,
                () -> TestDatabase.onDisk(java.nio.file.Paths.get("target/x;databaseName=other")));
    }

    @Test
    void failedLoadRollsBackEverything() throws Exception {
        StringBuilder longName = new StringBuilder();
        for (int i = 0; i < 260; i++) {
            longName.append('x');
        }
        String accounts = "account_number,registration_name,account_type,rep_code,open_date,email,mailing_address,status\n"
                + "SRA-1,Test Client,INDIVIDUAL,SR01,01/02/2020,t@example.com,1 Main St,ACTIVE\n"
                + "SRA-2,Other Client,INDIVIDUAL,SR01,01/02/2020,t@example.com,1 Main St,ACTIVE\n";
        String holdings = "account_number,cusip,symbol,description,quantity,unit_cost,acquired_date,market_price,market_value\n"
                + "SRA-1,037833100,AAPL,APPLE INC,10,92.15,05/03/2016,231.40,2314.00\n";
        String cash = "account_number,cash_type,amount,as_of_date\nSRA-1,CORE,100.00,11/27/2026\nSRA-2,CORE,5.00,11/27/2026\n";
        ConversionResult result = new SummitRidgeFieldMap()
                .map(SummitRidgeExport.read(new StringReader(accounts), new StringReader(holdings), new StringReader(cash)));
        assertEquals(2, result.getAccounts().size());
        result.getAccount("SRA-2").getProfile().setFullName(longName.toString());

        assertThrows(SQLException.class, () -> new SummitRidgeLoader().load(conn, result));
        assertEquals(0, count("select count(*) from accountprofileejb"));
        assertEquals(0, count("select count(*) from accountejb"));
        assertEquals(0, count("select count(*) from holdingejb"));
        assertEquals(0, count("select keyval from keygenejb where keyname = 'account'"));
        assertEquals(0, count("select keyval from keygenejb where keyname = 'holding'"));
        assertTrue(conn.getAutoCommit());
    }

    @Test
    void accountWithMissingCashIsHeldOutWithItsHoldings() throws Exception {
        LoadReport report = loadSmallExport("SRA-2,CORE,5.00,11/27/2026\n");
        assertEquals(Integer.valueOf(1), report.getExceptionsSkippedByCode().get(Code.MISSING_CASH));
        assertHeldOut(report);
    }

    @Test
    void accountWithRejectedCashLineIsHeldOutWithItsHoldings() throws Exception {
        LoadReport report = loadSmallExport("SRA-1,CORE,100.00,11/27/2026\nSRA-1,SWEEP,0.005,11/27/2026\nSRA-2,CORE,5.00,11/27/2026\n");
        assertEquals(Integer.valueOf(1), report.getExceptionsSkippedByCode().get(Code.INVALID_FIELD));
        assertHeldOut(report);
    }

    @Test
    void heldOutAccountAlreadyLoadedStillRefusesTheLoad() throws Exception {
        String accounts = "account_number,registration_name,account_type,rep_code,open_date,email,mailing_address,status\n"
                + "SRA-1,Test Client,INDIVIDUAL,SR01,01/02/2020,,1 Main St,ACTIVE\n";
        new SummitRidgeLoader().load(conn, new SummitRidgeFieldMap().map(SummitRidgeExport.read(new StringReader(accounts),
                new StringReader("account_number,cusip,symbol,description,quantity,unit_cost,acquired_date,market_price,market_value\n"),
                new StringReader("account_number,cash_type,amount,as_of_date\nSRA-1,CORE,100.00,11/27/2026\n"))));
        SQLException refused = assertThrows(SQLException.class, () -> loadSmallExport("SRA-2,CORE,5.00,11/27/2026\n"));
        assertTrue(refused.getMessage().contains("SRA-1"));
        assertEquals(0, count("select count(*) from accountprofileejb where userid = 'SRA-2'"));
    }

    @Test
    void holdingExceptionDoesNotHoldOutItsAccount() throws Exception {
        LoadReport report = loadSample();
        assertEquals(Collections.emptyList(), report.getAccountsHeldOut());
        assertEquals(0, report.getHoldingsHeldOut());
        assertEquals(1, holdings("SRA-100215", "JPM"));
        assertEquals(0, holdings("SRA-100215", "VTI"));
        assertMoney("1749.60", decimal("select balance from accountejb where profile_userid = 'SRA-100215'"));
    }

    /** SRA-1 has one valid holding; SRA-2 has cash and no holdings. */
    private LoadReport loadSmallExport(String cashLines) throws Exception {
        String accounts = "account_number,registration_name,account_type,rep_code,open_date,email,mailing_address,status\n"
                + "SRA-1,Test Client,INDIVIDUAL,SR01,01/02/2020,,1 Main St,ACTIVE\n"
                + "SRA-2,Other Client,INDIVIDUAL,SR01,01/02/2020,,2 Main St,ACTIVE\n";
        String holdings = "account_number,cusip,symbol,description,quantity,unit_cost,acquired_date,market_price,market_value\n"
                + "SRA-1,037833100,AAPL,APPLE INC,10,92.15,05/03/2016,231.40,2314.00\n";
        ConversionResult result = new SummitRidgeFieldMap().map(SummitRidgeExport.read(new StringReader(accounts), new StringReader(holdings),
                new StringReader("account_number,cash_type,amount,as_of_date\n" + cashLines)));
        assertEquals(1, result.getAccount("SRA-1").getHoldings().size());
        return new SummitRidgeLoader().load(conn, result);
    }

    private void assertHeldOut(LoadReport report) throws Exception {
        assertEquals(Collections.singletonList("SRA-1"), report.getAccountsHeldOut());
        assertEquals(1, report.getHoldingsHeldOut());
        assertEquals(1, report.getAccountsLoaded());
        assertEquals(0, report.getHoldingsLoaded());
        assertEquals(1, report.getAccountsWithCash());
        assertMoney("5.00", report.getCashLoaded());
        assertEquals(0, count("select count(*) from accountprofileejb where userid = 'SRA-1'"));
        assertEquals(0, count("select count(*) from holdingejb"));
        assertEquals(0, count("select count(*) from accountejb where balance is null"));
        assertEquals(2, count("select keyval from keygenejb where keyname = 'account'"));
        assertEquals(0, count("select keyval from keygenejb where keyname = 'holding'"));
    }

    @Test
    void convertedProfilesPassEntityValidation() throws Exception {
        loadSample();
        Validator validator = Validation.buildDefaultValidatorFactory().getValidator();
        ResultSet rs = query("select userid, passwd, fullname, address, email, creditcard from accountprofileejb");
        int profiles = 0;
        while (rs.next()) {
            AccountProfileDataBean profile = new AccountProfileDataBean(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                    rs.getString(5), rs.getString(6));
            assertEquals(Collections.emptySet(), validator.validate(profile), profile.getUserID());
            profiles++;
        }
        rs.close();
        assertEquals(6, profiles);
    }

    @Test
    void convertedProfilesCannotLogIn() throws Exception {
        loadSample();
        assertEquals(6, count("select count(*) from accountprofileejb where passwd = '" + AccountProfileDataBean.NO_LOGIN_PASSWORD + "'"));

        AccountProfileDataBean profile = new AccountProfileDataBean("SRA-100101", AccountProfileDataBean.NO_LOGIN_PASSWORD, "x", "x", null, "x");
        AccountDataBean account = new AccountDataBean();
        account.setProfile(profile);
        assertThrows(EJBException.class, () -> account.login(AccountProfileDataBean.NO_LOGIN_PASSWORD));
        assertThrows(EJBException.class, () -> account.login(""));
        assertThrows(EJBException.class, () -> account.login(null));
        assertEquals(0, account.getLoginCount());

        assertFalse(AccountProfileDataBean.passwordMatches(AccountProfileDataBean.NO_LOGIN_PASSWORD, AccountProfileDataBean.NO_LOGIN_PASSWORD));
        assertFalse(AccountProfileDataBean.passwordMatches(null, null));
        assertTrue(AccountProfileDataBean.passwordMatches("issued-at-onboarding", "issued-at-onboarding"));
    }

    private LoadReport loadSample() throws Exception {
        return new SummitRidgeLoader().load(conn, new SummitRidgeFieldMap().map(SummitRidgeExport.readSample()));
    }

    private int holdings(String accountNumber, String symbol) throws SQLException {
        PreparedStatement stmt = conn.prepareStatement(
                "select count(*) from holdingejb h join accountejb a on a.accountid = h.account_accountid where a.profile_userid = ? and h.quote_symbol = ?");
        try {
            stmt.setString(1, accountNumber);
            stmt.setString(2, symbol);
            ResultSet rs = stmt.executeQuery();
            rs.next();
            return rs.getInt(1);
        } finally {
            stmt.close();
        }
    }

    private ResultSet query(String sql) throws SQLException {
        return conn.createStatement().executeQuery(sql);
    }

    private int count(String sql) throws SQLException {
        ResultSet rs = query(sql);
        assertTrue(rs.next());
        int value = rs.getInt(1);
        rs.close();
        return value;
    }

    private BigDecimal decimal(String sql) throws SQLException {
        ResultSet rs = query(sql);
        assertTrue(rs.next());
        BigDecimal value = rs.getBigDecimal(1);
        rs.close();
        return value;
    }

    private void execute(String sql) throws SQLException {
        Statement stmt = conn.createStatement();
        try {
            stmt.executeUpdate(sql);
        } finally {
            stmt.close();
        }
    }

    private static void assertMoney(String expected, BigDecimal actual) {
        assertNotNull(actual);
        assertEquals(0, new BigDecimal(expected).compareTo(actual), "expected " + expected + " but was " + actual);
    }
}
