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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;

import com.ibm.websphere.samples.daytrader.conversion.ConversionException.Code;
import com.ibm.websphere.samples.daytrader.conversion.ReconciliationReport.Break;
import com.ibm.websphere.samples.daytrader.conversion.ReconciliationReport.HeldOut;
import com.ibm.websphere.samples.daytrader.conversion.ReconciliationReport.Line;
import com.ibm.websphere.samples.daytrader.conversion.ReconciliationReport.Measure;

class SummitRidgeReconcilerTest {

    private static final String ACCOUNTS_HEADER = "account_number,registration_name,account_type,rep_code,open_date,email,mailing_address,status\n";
    private static final String HOLDINGS_HEADER = "account_number,cusip,symbol,description,quantity,unit_cost,acquired_date,market_price,market_value\n";
    private static final String CASH_HEADER = "account_number,cash_type,amount,as_of_date\n";

    private String dbName;
    private Connection conn;
    private SummitRidgeExport export;
    private ConversionResult result;

    @BeforeEach
    void createDatabase(TestInfo test) throws SQLException, IOException {
        dbName = "summitridge_recon_" + test.getTestMethod().get().getName();
        conn = TestDatabase.inMemory(dbName);
    }

    @AfterEach
    void dropDatabase() throws SQLException {
        conn.close();
        TestDatabase.drop(dbName);
    }

    @Test
    void sampleReconcilesToZeroOnEveryMeasure() throws Exception {
        ReconciliationReport report = loadSampleAndReconcile();
        assertTrue(report.isReconciled(), report.toString());
        assertTrue(report.getBreaks().isEmpty(), report.toString());
        assertLine(report, Measure.ACCOUNTS, "6", "0", "6", "6");
        assertLine(report, Measure.POSITIONS, "18", "7", "11", "11");
        assertLine(report, Measure.MARKET_VALUE, "707717.28", "395970.03", "311747.25", "311747.25");
        assertLine(report, Measure.CASH, "310628.02", "0", "310628.02", "310628.02");
    }

    @Test
    void exceptionsAreReportedWithTheirAmountsNotAsBreaks() throws Exception {
        ReconciliationReport report = loadSampleAndReconcile();
        List<HeldOut> heldOut = report.getHeldOut();
        assertEquals(7, heldOut.size());
        assertHeldOut(heldOut, "SRA-100215", "VTI", Code.MISSING_COST_BASIS, "91680.00");
        assertHeldOut(heldOut, "SRA-100340", "BRK.B", Code.MISSING_COST_BASIS, "18092.00");
        assertHeldOut(heldOut, "SRA-100215", "WMT", Code.COST_BASIS_PRECISION, "6178.03");
        assertHeldOut(heldOut, "SRA-100512", "912828YK0", Code.MISSING_SYMBOL, "24100.00");
        assertHeldOut(heldOut, "SRA-100512", "G9T00X100", Code.MISSING_SYMBOL, "250000.00");
        assertHeldOut(heldOut, "SRA-100477", "TSLA", Code.INVALID_QUANTITY, "0.00");
        assertHeldOut(heldOut, "SRA-100999", "XOM", Code.ORPHAN_RECORD, "5920.00");
    }

    @Test
    void changedQuantityBreaksPositionAndMarketValue() throws Exception {
        loadSample();
        execute("update holdingejb set quantity = 149 where quote_symbol = 'AAPL'");
        ReconciliationReport report = reconcile();
        assertFalse(report.isReconciled());
        assertMoney("-231.40", report.getLine(Measure.MARKET_VALUE).getDifference());
        assertMoney("0", report.getLine(Measure.POSITIONS).getDifference());
        assertBreak(report, Measure.POSITIONS, "SRA-100101", "AAPL", "QUANTITY 149, source 150");
        assertBreak(report, Measure.MARKET_VALUE, "SRA-100101", "AAPL", "loaded $34478.60, source $34710.00");
    }

    @Test
    void changedPurchasePriceBreaksPositionWithoutMovingTotals() throws Exception {
        loadSample();
        execute("update holdingejb set purchaseprice = 92.16 where quote_symbol = 'AAPL'");
        ReconciliationReport report = reconcile();
        assertFalse(report.isReconciled());
        for (Line line : report.getLines()) {
            assertTrue(line.isBalanced(), line.getMeasure().toString());
        }
        assertBreak(report, Measure.POSITIONS, "SRA-100101", "AAPL", "cost basis (QUANTITY x PURCHASEPRICE) $13824.00, source $13822.50");
    }

    @Test
    void offsettingCashChangesNetToZeroButStillBreak() throws Exception {
        loadSample();
        execute("update accountejb set balance = balance + 100, openbalance = openbalance + 100 where profile_userid = 'SRA-100101'");
        execute("update accountejb set balance = balance - 100, openbalance = openbalance - 100 where profile_userid = 'SRA-100102'");
        ReconciliationReport report = reconcile();
        assertMoney("0", report.getLine(Measure.CASH).getDifference());
        assertFalse(report.isReconciled());
        assertEquals(2, report.getBreaks(Measure.CASH).size());
        assertBreak(report, Measure.CASH, "SRA-100101", "", "BALANCE $52550.33, source $52450.33");
        assertBreak(report, Measure.CASH, "SRA-100102", "", "BALANCE $8002.17, source $8102.17");
    }

    @Test
    void openBalanceMustEqualBalance() throws Exception {
        loadSample();
        execute("update accountejb set openbalance = 0 where profile_userid = 'SRA-100340'");
        ReconciliationReport report = reconcile();
        assertMoney("0", report.getLine(Measure.CASH).getDifference());
        assertBreak(report, Measure.CASH, "SRA-100340", "", "OPENBALANCE $0.00 differs from BALANCE $615.92");
    }

    @Test
    void missingAccountBreaksAccountsPositionsMarketValueAndCash() throws Exception {
        loadSample();
        execute("delete from holdingejb where account_accountid = (select accountid from accountejb where profile_userid = 'SRA-100477')");
        execute("delete from accountejb where profile_userid = 'SRA-100477'");
        ReconciliationReport report = reconcile();
        assertMoney("-1", report.getLine(Measure.ACCOUNTS).getDifference());
        assertMoney("-2", report.getLine(Measure.POSITIONS).getDifference());
        assertMoney("-23311.50", report.getLine(Measure.MARKET_VALUE).getDifference());
        assertMoney("-2210.00", report.getLine(Measure.CASH).getDifference());
        assertBreak(report, Measure.ACCOUNTS, "SRA-100477", "", "converted account is not in ACCOUNTEJB");
        assertBreak(report, Measure.POSITIONS, "SRA-100477", "NVDA", "converted position is not in HOLDINGEJB");
        assertBreak(report, Measure.POSITIONS, "SRA-100477", "VWO", "converted position is not in HOLDINGEJB");
    }

    @Test
    void heldOutHoldingThatGetsLoadedAnywayIsABreak() throws Exception {
        loadSample();
        execute("insert into holdingejb (holdingid, account_accountid, quote_symbol, quantity, purchaseprice) "
                + "select 900, accountid, 'VTI', 320, 250.00 from accountejb where profile_userid = 'SRA-100215'");
        ReconciliationReport report = reconcile();
        assertMoney("1", report.getLine(Measure.POSITIONS).getDifference());
        assertMoney("91680.00", report.getLine(Measure.MARKET_VALUE).getDifference());
        assertBreak(report, Measure.POSITIONS, "SRA-100215", "VTI", "loaded but not a converted position (1 HOLDINGEJB rows)");
    }

    @Test
    void orphanAccountLoadedAnywayIsABreak() throws Exception {
        loadSample();
        execute("insert into accountprofileejb (userid) values ('SRA-100999')");
        execute("insert into accountejb (accountid, profile_userid, balance, openbalance, logincount, logoutcount) values (900, 'SRA-100999', 0, 0, 0, 0)");
        ReconciliationReport report = reconcile();
        assertMoney("1", report.getLine(Measure.ACCOUNTS).getDifference());
        assertBreak(report, Measure.ACCOUNTS, "SRA-100999", "", "loaded but not a converted account");
    }

    @Test
    void dedicatedDatabaseBreaksOnAccountsOutsideTheExportAndHoldingsWithoutAnAccount() throws Exception {
        loadSample();
        execute("insert into accountprofileejb (userid) values ('uid:0')");
        execute("insert into accountejb (accountid, profile_userid, balance, openbalance, logincount, logoutcount) values (900, 'uid:0', 50.00, 50.00, 0, 0)");
        execute("insert into holdingejb (holdingid, account_accountid, quote_symbol, quantity, purchaseprice) values (900, 999, 'IBM', 1, 1.00)");
        execute("insert into holdingejb (holdingid, account_accountid, quote_symbol, quantity, purchaseprice) values (901, 900, 'IBM', 1, 1.00)");
        execute("insert into accountprofileejb (userid) values ('SRA-100888')");
        assertTrue(reconcile().isReconciled(), "export-scoped reconciliation ignores rows outside the export");
        ReconciliationReport report = new SummitRidgeReconciler().reconcile(conn, export, result, true);
        assertFalse(report.isReconciled());
        assertBreak(report, Measure.ACCOUNTS, "uid:0", "", "ACCOUNTEJB 900 is in the conversion database but not in the export (1 HOLDINGEJB rows, not valued)");
        assertBreak(report, Measure.POSITIONS, "ACCOUNTEJB 999", "IBM", "HOLDINGEJB 900 has no account (not valued)");
        assertMoney("1", report.getLine(Measure.ACCOUNTS).getDifference());
        assertMoney("2", report.getLine(Measure.POSITIONS).getDifference());
        assertMoney("50.00", report.getLine(Measure.CASH).getDifference());
        assertMoney("0.00", report.getLine(Measure.MARKET_VALUE).getDifference());
        assertBreak(report, Measure.ACCOUNTS, "SRA-100888", "", "ACCOUNTPROFILEEJB row has no account");
    }

    @Test
    void profileOfAnExportAccountWithoutAnAccountRowIsABreak() throws Exception {
        loadSample();
        execute("insert into accountprofileejb (userid) values ('SRA-100999')");
        ReconciliationReport report = reconcile();
        assertFalse(report.isReconciled());
        assertBreak(report, Measure.ACCOUNTS, "SRA-100999", "", "ACCOUNTPROFILEEJB row has no account");
    }

    @Test
    void paddedAccountIdIsNotTheExportAccount() throws Exception {
        loadSample();
        execute("update accountejb set profile_userid = 'SRA-100101 ' where profile_userid = 'SRA-100101'");
        ReconciliationReport shared = reconcile();
        assertFalse(shared.isReconciled());
        assertBreak(shared, Measure.ACCOUNTS, "SRA-100101", "", "converted account is not in ACCOUNTEJB");
        ReconciliationReport dedicated = new SummitRidgeReconciler().reconcile(conn, export, result, true);
        assertMoney("0", dedicated.getLine(Measure.ACCOUNTS).getDifference());
        assertBreak(shared, Measure.ACCOUNTS, "SRA-100101", "", "ACCOUNTPROFILEEJB row has no account");
        assertTrue(dedicated.getBreaks(Measure.ACCOUNTS).stream().anyMatch(b -> b.getAccountNumber().equals("SRA-100101 ")), dedicated.toString());
    }

    @Test
    void duplicateLoadedAccountIsABreak() throws Exception {
        loadSample();
        execute("insert into accountejb (accountid, profile_userid, balance, openbalance, logincount, logoutcount) values (900, 'SRA-100101', 0, 0, 0, 0)");
        ReconciliationReport report = reconcile();
        assertMoney("1", report.getLine(Measure.ACCOUNTS).getDifference());
        assertBreak(report, Measure.ACCOUNTS, "SRA-100101", "", "loaded 2 times");
    }

    @Test
    void orphanCashLineIsHeldOutOfCash() throws Exception {
        String accounts = ACCOUNTS_HEADER + "SRA-1,Test Client,INDIVIDUAL,SR01,01/02/2020,,1 Main St,ACTIVE\n";
        String holdings = HOLDINGS_HEADER + "SRA-1,037833100,AAPL,APPLE INC,10,92.15,05/03/2016,231.40,2314.00\n";
        String cash = CASH_HEADER + "SRA-1,CORE,100.00,11/27/2026\nSRA-9,CORE,55.55,11/27/2026\n";
        ReconciliationReport report = loadAndReconcile(accounts, holdings, cash);
        assertTrue(report.isReconciled(), report.toString());
        assertLine(report, Measure.CASH, "155.55", "55.55", "100.00", "100.00");
        assertEquals(Code.ORPHAN_RECORD, report.getHeldOut().get(0).getException().getCode());
        assertMoney("55.55", report.getHeldOut().get(0).getAmount(Measure.CASH));
    }

    @Test
    void rejectedCashLineHoldsOutTheWholeAccount() throws Exception {
        String accounts = ACCOUNTS_HEADER + "SRA-1,Test Client,INDIVIDUAL,SR01,01/02/2020,,1 Main St,ACTIVE\n";
        String holdings = HOLDINGS_HEADER + "SRA-1,037833100,AAPL,APPLE INC,10,92.15,05/03/2016,231.40,2314.00\n";
        String cash = CASH_HEADER + "SRA-1,CORE,100.00,11/27/2026\nSRA-1,SWEEP,12.345,11/27/2026\n";
        ReconciliationReport report = loadAndReconcile(accounts, holdings, cash);
        assertTrue(report.isReconciled(), report.toString());
        assertLine(report, Measure.ACCOUNTS, "1", "1", "0", "0");
        assertLine(report, Measure.POSITIONS, "1", "1", "0", "0");
        assertLine(report, Measure.MARKET_VALUE, "2314.00", "2314.00", "0", "0");
        assertLine(report, Measure.CASH, "112.345", "112.345", "0", "0");
        assertEquals(1, report.getHeldOut().size());
        assertEquals(Code.INVALID_FIELD, report.getHeldOut().get(0).getException().getCode());
        assertMoney("1", report.getHeldOut().get(0).getAmount(Measure.ACCOUNTS));
        assertMoney("1", report.getHeldOut().get(0).getAmount(Measure.POSITIONS));
        assertMoney("112.345", report.getHeldOut().get(0).getAmount(Measure.CASH));
    }

    @Test
    void cashTotalTooLargeForTheMoneyColumnIsHeldOut() throws Exception {
        String accounts = ACCOUNTS_HEADER + "SRA-1,Test Client,INDIVIDUAL,SR01,01/02/2020,,1 Main St,ACTIVE\n";
        String cash = CASH_HEADER + "SRA-1,CORE,999999999999.99,11/27/2026\nSRA-1,SWEEP,1.00,11/27/2026\n";
        ReconciliationReport report = loadAndReconcile(accounts, HOLDINGS_HEADER, cash);
        assertTrue(report.isReconciled(), report.toString());
        assertLine(report, Measure.ACCOUNTS, "1", "1", "0", "0");
        assertLine(report, Measure.CASH, "1000000000000.99", "1000000000000.99", "0", "0");
        assertEquals(Code.INVALID_FIELD, report.getHeldOut().get(0).getException().getCode());
        assertEquals("accounts.csv:2", report.getHeldOut().get(0).getException().getSourceLocation());
    }

    @Test
    void recordsOfARejectedAccountAreHeldOutAsNotConverted() throws Exception {
        String accounts = ACCOUNTS_HEADER + "SRA-1,Test Client,INDIVIDUAL,SR01,01/02/2020,,1 Main St,ACTIVE\n"
                + "SRA-2,Other Client,INDIVIDUAL,SR01,13/45/2020,,2 Main St,ACTIVE\n";
        String holdings = HOLDINGS_HEADER + "SRA-1,037833100,AAPL,APPLE INC,10,92.15,05/03/2016,231.40,2314.00\n"
                + "SRA-2,037833100,AAPL,APPLE INC,5,92.15,05/03/2016,231.40,1157.00\n";
        String cash = CASH_HEADER + "SRA-1,CORE,100.00,11/27/2026\nSRA-2,CORE,40.00,11/27/2026\n";
        ReconciliationReport report = loadAndReconcile(accounts, holdings, cash);
        assertTrue(report.isReconciled(), report.toString());
        assertLine(report, Measure.ACCOUNTS, "2", "1", "1", "1");
        assertLine(report, Measure.POSITIONS, "2", "1", "1", "1");
        assertLine(report, Measure.MARKET_VALUE, "3471.00", "1157.00", "2314.00", "2314.00");
        assertLine(report, Measure.CASH, "140.00", "40.00", "100.00", "100.00");
        assertHeldOut(report.getHeldOut(), "SRA-2", "AAPL", Code.ACCOUNT_NOT_CONVERTED, "1157.00");
    }

    @Test
    void heldOutLotDoesNotPriceTheConvertedLot() throws Exception {
        String accounts = ACCOUNTS_HEADER + "SRA-1,Test Client,INDIVIDUAL,SR01,01/02/2020,,1 Main St,ACTIVE\n";
        String holdings = HOLDINGS_HEADER + "SRA-1,037833100,AAPL,APPLE INC,5,,05/03/2016,230.00,1150.00\n"
                + "SRA-1,037833100,AAPL,APPLE INC,10,92.15,05/03/2016,231.40,2314.00\n";
        String cash = CASH_HEADER + "SRA-1,CORE,100.00,11/27/2026\n";
        ReconciliationReport report = loadAndReconcile(accounts, holdings, cash);
        assertTrue(report.isReconciled(), report.toString());
        assertLine(report, Measure.MARKET_VALUE, "3464.00", "1150.00", "2314.00", "2314.00");
    }

    @Test
    void accountWithNoCashLineIsHeldOutWithItsHoldings() throws Exception {
        String accounts = ACCOUNTS_HEADER + "SRA-1,Test Client,INDIVIDUAL,SR01,01/02/2020,,1 Main St,ACTIVE\n";
        String holdings = HOLDINGS_HEADER + "SRA-1,037833100,AAPL,APPLE INC,10,92.15,05/03/2016,231.40,2314.00\n";
        ReconciliationReport report = loadAndReconcile(accounts, holdings, CASH_HEADER);
        assertTrue(report.isReconciled(), report.toString());
        assertLine(report, Measure.ACCOUNTS, "1", "1", "0", "0");
        assertLine(report, Measure.POSITIONS, "1", "1", "0", "0");
        assertLine(report, Measure.CASH, "0", "0", "0", "0");
        assertEquals(Code.MISSING_CASH, report.getHeldOut().get(0).getException().getCode());
    }

    @Test
    void splitLotsInOneAccountMatchOnSummedQuantityAndCost() throws Exception {
        String accounts = ACCOUNTS_HEADER + "SRA-1,Test Client,INDIVIDUAL,SR01,01/02/2020,,1 Main St,ACTIVE\n";
        String holdings = HOLDINGS_HEADER + "SRA-1,037833100,AAPL,APPLE INC,10,92.15,05/03/2016,231.40,2314.00\n"
                + "SRA-1,037833100,AAPL,APPLE INC,5.5,150.00,05/03/2020,231.40,1272.70\n";
        String cash = CASH_HEADER + "SRA-1,CORE,100.00,11/27/2026\n";
        ReconciliationReport report = loadAndReconcile(accounts, holdings, cash);
        assertTrue(report.isReconciled(), report.toString());
        assertLine(report, Measure.POSITIONS, "2", "0", "2", "2");
        assertLine(report, Measure.MARKET_VALUE, "3586.70", "0", "3586.70", "3586.70");
    }

    @Test
    void splitLotsAreEachValuedAtTheirOwnMarketPrice() throws Exception {
        String accounts = ACCOUNTS_HEADER + "SRA-1,Test Client,INDIVIDUAL,SR01,01/02/2020,,1 Main St,ACTIVE\n";
        String holdings = HOLDINGS_HEADER + "SRA-1,037833100,AAPL,APPLE INC,10,92.15,05/03/2016,231.40,2314.00\n"
                + "SRA-1,037833100,AAPL,APPLE INC,5,150.00,05/03/2020,230.00,1150.00\n";
        String cash = CASH_HEADER + "SRA-1,CORE,100.00,11/27/2026\n";
        ReconciliationReport report = loadAndReconcile(accounts, holdings, cash);
        assertTrue(report.isReconciled(), report.toString());
        assertLine(report, Measure.MARKET_VALUE, "3464.00", "0", "3464.00", "3464.00");
    }

    @Test
    void heldOutLotDoesNotPriceAConvertedLotWithoutAPrice() throws Exception {
        String accounts = ACCOUNTS_HEADER + "SRA-1,Test Client,INDIVIDUAL,SR01,01/02/2020,,1 Main St,ACTIVE\n";
        String holdings = HOLDINGS_HEADER + "SRA-1,037833100,AAPL,APPLE INC,5,,05/03/2016,230.00,1150.00\n"
                + "SRA-1,037833100,AAPL,APPLE INC,10,92.15,05/03/2016,,2314.00\n";
        String cash = CASH_HEADER + "SRA-1,CORE,100.00,11/27/2026\n";
        ReconciliationReport report = loadAndReconcile(accounts, holdings, cash);
        assertFalse(report.isReconciled(), report.toString());
        assertBreak(report, Measure.MARKET_VALUE, "SRA-1", "AAPL", "1 loaded lot(s) match no source lot with a market_price");
    }

    @Test
    void duplicatedLotReplacingALotWithAnotherDateBreaks() throws Exception {
        String accounts = ACCOUNTS_HEADER + "SRA-1,Test Client,INDIVIDUAL,SR01,01/02/2020,,1 Main St,ACTIVE\n";
        String holdings = HOLDINGS_HEADER + "SRA-1,037833100,AAPL,APPLE INC,10,100.00,05/03/2016,231.40,2314.00\n"
                + "SRA-1,037833100,AAPL,APPLE INC,10,100.00,05/03/2020,231.40,2314.00\n";
        String cash = CASH_HEADER + "SRA-1,CORE,100.00,11/27/2026\n";
        assertTrue(loadAndReconcile(accounts, holdings, cash).isReconciled());
        execute("update holdingejb set purchasedate = (select min(purchasedate) from holdingejb)");
        ReconciliationReport report = reconcile();
        assertFalse(report.isReconciled());
        assertBreak(report, Measure.POSITIONS, "SRA-1", "AAPL",
                "lots (QUANTITY @ PURCHASEPRICE on PURCHASEDATE) [10 @ 100 on 2016-05-03, 10 @ 100 on 2016-05-03], source [10 @ 100 on 2016-05-03, 10 @ 100 on 2020-05-03]");
    }

    @Test
    void unpricedLotKeepsTheValueOfPricedLots() throws Exception {
        String accounts = ACCOUNTS_HEADER + "SRA-1,Test Client,INDIVIDUAL,SR01,01/02/2020,,1 Main St,ACTIVE\n";
        String holdings = HOLDINGS_HEADER + "SRA-1,037833100,AAPL,APPLE INC,10,92.15,05/03/2016,231.40,2314.00\n"
                + "SRA-1,037833100,AAPL,APPLE INC,5,150.00,05/03/2020,,1157.00\n";
        String cash = CASH_HEADER + "SRA-1,CORE,100.00,11/27/2026\n";
        ReconciliationReport report = loadAndReconcile(accounts, holdings, cash);
        assertFalse(report.isReconciled());
        assertMoney("3471.00", report.getLine(Measure.MARKET_VALUE).getSourceConverted());
        assertMoney("2314.00", report.getLine(Measure.MARKET_VALUE).getLoaded());
        assertBreak(report, Measure.MARKET_VALUE, "SRA-1", "AAPL", "1 loaded lot(s) match no source lot with a market_price");
        assertBreak(report, Measure.MARKET_VALUE, "SRA-1", "AAPL",
                "loaded $2314.00, source $3471.00 (partial: 1 loaded lot(s) without a market_price left out)");
    }

    @Test
    void exponentWhoseIntegerDigitCountOverflowsIsOutsideTheDigitLimit() {
        assertNull(SummitRidgeReconciler.decimal("1e2147483647"));
        assertNull(SummitRidgeReconciler.decimal("1e999999999"));
        assertEquals(0, new BigDecimal("12.5").compareTo(SummitRidgeReconciler.decimal("12.50")));
    }

    @Test
    void markdownLinkSyntaxInDataIsEscaped() {
        HeldOut link = new HeldOut(new ConversionException(Code.MISSING_SYMBOL, "[SRA-1](https://evil.example)", "![x](y)", "<b>holdings.csv</b>:2", "see _www.evil.example or ops@evil.example"));
        ReconciliationReport report = new ReconciliationReport(new EnumMap<Measure, Line>(Measure.class),
                Collections.singletonList(new Break(Measure.POSITIONS, "[SRA-1](https://evil.example)", "AAPL", "detail")),
                Collections.singletonList(link));
        String text = report.toString();
        assertFalse(text.contains("[SRA-1](https"), text);
        assertTrue(text.contains("\\[SRA-1\\]\\(https\\[:\\]//evil.example\\)"), text);
        assertFalse(text.contains("https://"), text);
        assertTrue(text.contains("\\!\\[x\\]\\(y\\)"), text);
        assertTrue(text.contains("\\<b\\>holdings.csv\\</b\\>:2"), text);
        assertTrue(text.contains("| see _www\\[.\\]evil.example or ops\\[@\\]evil.example |"), text);
    }

    @Test
    void offsettingLotPriceErrorsStillBreak() throws Exception {
        String accounts = ACCOUNTS_HEADER + "SRA-1,Test Client,INDIVIDUAL,SR01,01/02/2020,,1 Main St,ACTIVE\n";
        String holdings = HOLDINGS_HEADER + "SRA-1,037833100,AAPL,APPLE INC,10,100.00,05/03/2016,231.40,2314.00\n"
                + "SRA-1,037833100,AAPL,APPLE INC,10,200.00,05/03/2020,231.40,2314.00\n";
        String cash = CASH_HEADER + "SRA-1,CORE,100.00,11/27/2026\n";
        assertTrue(loadAndReconcile(accounts, holdings, cash).isReconciled());
        execute("update holdingejb set purchaseprice = 110.00 where purchaseprice = 100.00");
        execute("update holdingejb set purchaseprice = 190.00 where purchaseprice = 200.00");
        ReconciliationReport report = reconcile();
        assertFalse(report.isReconciled());
        assertBreak(report, Measure.POSITIONS, "SRA-1", "AAPL", "lots (QUANTITY @ PURCHASEPRICE on PURCHASEDATE) [10 @ 110 on 2016-05-03, 10 @ 190 on 2020-05-03], source [10 @ 100 on 2016-05-03, 10 @ 200 on 2020-05-03]");
    }

    @Test
    void accountOpenedInTheFutureIsHeldOutWithItsRecords() throws Exception {
        String accounts = ACCOUNTS_HEADER + "SRA-1,Test Client,INDIVIDUAL,SR01,01/02/2020,,1 Main St,ACTIVE\n"
                + "SRA-2,Other Client,INDIVIDUAL,SR01,01/02/2999,,2 Main St,ACTIVE\n";
        String holdings = HOLDINGS_HEADER + "SRA-2,037833100,AAPL,APPLE INC,5,92.15,05/03/2016,231.40,1157.00\n";
        String cash = CASH_HEADER + "SRA-1,CORE,100.00,11/27/2026\nSRA-2,CORE,40.00,11/27/2026\n";
        ReconciliationReport report = loadAndReconcile(accounts, holdings, cash);
        assertTrue(report.isReconciled(), report.toString());
        assertLine(report, Measure.ACCOUNTS, "2", "1", "1", "1");
        assertLine(report, Measure.POSITIONS, "1", "1", "0", "0");
        assertLine(report, Measure.CASH, "140.00", "40.00", "100.00", "100.00");
        assertEquals(Code.INVALID_FIELD, report.getHeldOut().get(0).getException().getCode());
    }

    @Test
    void reportEscapesPipesInExportValues() throws Exception {
        String accounts = ACCOUNTS_HEADER + "SRA-1,Test Client,INDIVIDUAL,SR01,01/02/2020,,1 Main St,ACTIVE\n";
        String holdings = HOLDINGS_HEADER + "SRA-1,037833100,AA|PL,APPLE INC,10,,05/03/2016,231.40,2314.00\n";
        String cash = CASH_HEADER + "SRA-1,CORE,100.00,11/27/2026\n";
        String text = loadAndReconcile(accounts, holdings, cash).toString();
        assertTrue(text.contains("| SRA-1 | AA\\|PL | MISSING_COST_BASIS |"), text);
    }

    @Test
    void breaksShowControlCharactersFromLoadedSymbolsAsQuestionMarks() {
        Break b = new Break(Measure.POSITIONS, "SRA-1", "AAPL\u001b[2K\rRECONCILED", "loaded but not a converted position (1 HOLDINGEJB rows)");
        assertEquals("POSITIONS SRA-1 AAPL?[2K?RECONCILED: loaded but not a converted position (1 HOLDINGEJB rows)", b.toString());
    }

    @Test
    void unicodeControlCharactersAreShownAsQuestionMarks() {
        Break b = new Break(Measure.ACCOUNTS, "uid\u009b2J\u202e\u2028x\u200b", "", "detail");
        assertEquals("ACCOUNTS uid?2J??x?: detail", b.toString());
        assertThrows(IllegalArgumentException.class, () -> TestDatabase.checkPath("target/db\u009b2J"));
        TestDatabase.checkPath("target/caf\u200de-db");
    }

    @Test
    void databasePathCannotCarryDerbyAttributes() {
        assertThrows(IllegalArgumentException.class, () -> TestDatabase.open(Paths.get("target/db;restoreFrom=/tmp/other")));
        IllegalArgumentException forged = assertThrows(IllegalArgumentException.class,
                () -> SummitRidgeReconciliationRun.main(new String[] {"target/db\nRECONCILED: 0 breaks"}));
        assertFalse(forged.getMessage().contains("\n"), forged.getMessage());
    }

    @Test
    void extremeExponentsAreHeldOutWithoutBreakingTheReport() throws Exception {
        String accounts = ACCOUNTS_HEADER + "SRA-1,Test Client,INDIVIDUAL,SR01,01/02/2020,,1 Main St,ACTIVE\n";
        String holdings = HOLDINGS_HEADER + "SRA-1,037833100,AAPL,APPLE INC,10,150.00,05/03/2016,1e999999999,1e999999999\n";
        String cash = CASH_HEADER + "SRA-1,CORE,1e999999999,11/27/2026\n";
        ReconciliationReport report = loadAndReconcile(accounts, holdings, cash);
        assertTrue(report.isReconciled(), report.toString());
        assertTrue(report.toString().contains("| SRA-1 |"), report.toString());
    }

    @Test
    void reportPrintsOneRowPerMeasureAndPerException() throws Exception {
        String text = loadSampleAndReconcile().toString();
        assertTrue(text.startsWith("RECONCILED: 0 breaks, 7 exceptions held out"), text);
        assertTrue(text.contains("| Market value | $707717.28 | $395970.03 | $311747.25 | $311747.25 | $0.00 |"), text);
        assertTrue(text.contains("| Cash | $310628.02 | $0.00 | $310628.02 | $310628.02 | $0.00 |"), text);
        assertTrue(text.contains("| SRA-100215 | VTI | MISSING_COST_BASIS | 0 | 1 | $91680.00 | $0.00 | holdings.csv:8 |"), text);
    }

    private ReconciliationReport loadSampleAndReconcile() throws Exception {
        loadSample();
        return reconcile();
    }

    private void loadSample() throws Exception {
        export = SummitRidgeExport.readSample();
        result = new SummitRidgeFieldMap().map(export);
        new SummitRidgeLoader().load(conn, result);
    }

    private ReconciliationReport loadAndReconcile(String accounts, String holdings, String cash) throws Exception {
        export = SummitRidgeExport.read(new StringReader(accounts), new StringReader(holdings), new StringReader(cash));
        result = new SummitRidgeFieldMap().map(export);
        new SummitRidgeLoader().load(conn, result);
        return reconcile();
    }

    private ReconciliationReport reconcile() throws SQLException {
        return new SummitRidgeReconciler().reconcile(conn, export, result);
    }

    private void execute(String sql) throws SQLException {
        Statement stmt = conn.createStatement();
        try {
            stmt.executeUpdate(sql);
        } finally {
            stmt.close();
        }
    }

    private static void assertLine(ReconciliationReport report, Measure measure, String source, String heldOut, String converted, String loaded) {
        Line line = report.getLine(measure);
        assertMoney(source, line.getSource());
        assertMoney(heldOut, line.getHeldOut());
        assertMoney(converted, line.getSourceConverted());
        assertMoney(loaded, line.getLoaded());
        assertMoney("0", line.getDifference());
    }

    private static void assertHeldOut(List<HeldOut> heldOut, String accountNumber, String symbol, Code code, String marketValue) {
        for (HeldOut h : heldOut) {
            ConversionException e = h.getException();
            if (e.getAccountNumber().equals(accountNumber) && e.getSymbol().equals(symbol)) {
                assertEquals(code, e.getCode());
                assertMoney("1", h.getAmount(Measure.POSITIONS));
                assertMoney(marketValue, h.getAmount(Measure.MARKET_VALUE));
                assertMoney("0", h.getAmount(Measure.CASH));
                return;
            }
        }
        throw new AssertionError("no held-out exception for " + accountNumber + " " + symbol);
    }

    private static void assertBreak(ReconciliationReport report, Measure measure, String accountNumber, String identifier, String detail) {
        for (Break b : report.getBreaks(measure)) {
            if (b.getAccountNumber().equals(accountNumber) && b.getIdentifier().equals(identifier) && b.getDetail().equals(detail)) {
                return;
            }
        }
        throw new AssertionError("expected break " + measure + " " + accountNumber + " " + identifier + ": " + detail + "\n" + report);
    }

    private static void assertMoney(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual), "expected " + expected + " but was " + actual);
    }
}
