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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;

import com.ibm.websphere.samples.daytrader.conversion.ReconciliationReport.Measure;

class SummitRidgeConversionPagesTest {

    private String dbName;
    private Connection conn;
    private SummitRidgeExport export;
    private ConversionResult result;

    @BeforeEach
    void createDatabase(TestInfo test) throws SQLException, IOException {
        dbName = "summitridge_pages_" + test.getTestMethod().get().getName();
        conn = TestDatabase.inMemory(dbName);
        export = SummitRidgeExport.readSample();
        result = new SummitRidgeFieldMap().map(export);
    }

    @AfterEach
    void dropDatabase() throws SQLException {
        conn.close();
        TestDatabase.drop(dbName);
    }

    @Test
    void scorecardShowsSourceHeldOutLoadedAndDifferencePerMeasure() throws Exception {
        new SummitRidgeLoader().load(conn, result);
        String html = ScorecardPage.render(reconcile(), export);

        assertRow(html, Measure.ACCOUNTS, "6", "0", "6", "6", "0");
        assertRow(html, Measure.POSITIONS, "18", "7", "11", "11", "0");
        assertRow(html, Measure.MARKET_VALUE, "$707,717.28", "$395,970.03", "$311,747.25", "$311,747.25", "$0.00");
        assertRow(html, Measure.CASH, "$310,628.02", "$0.00", "$310,628.02", "$310,628.02", "$0.00");
        assertTrue(html.contains("RECONCILED &middot; 0 breaks &middot; 7 exceptions held out"), html);
        assertFalse(html.contains("NOT RECONCILED"), html);
        assertFalse(html.contains("action=\"load\""), "load button only shows before anything is loaded");
        assertTrue(html.contains(ScorecardPage.OPERATIONS_TICKET_URL));
        assertTrue(html.contains("<code>MISSING_COST_BASIS</code>"));
        assertTrue(html.contains("href=\"client/summit-ridge?account=SRA-100215\""));
        assertTrue(html.contains("href=\"client/adviceworks?account=SRA-100215\""));
    }

    @Test
    void scorecardBeforeLoadingShowsTheShortfallAndTheLoadButton() throws Exception {
        String html = ScorecardPage.render(reconcile(), export);

        assertTrue(html.contains("NOT RECONCILED"), html);
        assertTrue(html.contains("action=\"load\""), html);
        assertRow(html, Measure.ACCOUNTS, "6", "0", "6", "0", "-6");
        assertRow(html, Measure.MARKET_VALUE, "$707,717.28", "$395,970.03", "$311,747.25", "$0.00", "-$311,747.25");
    }

    @Test
    void scorecardShowsAnOverLoadAsAPositiveBreak() throws Exception {
        new SummitRidgeLoader().load(conn, result);
        Statement stmt = conn.createStatement();
        stmt.executeUpdate("update accountejb set balance = balance + 0.01 where profile_userid = 'SRA-100101'");
        stmt.close();
        String html = ScorecardPage.render(reconcile(), export);

        assertRow(html, Measure.CASH, "$310,628.02", "$0.00", "$310,628.02", "$310,628.03", "+$0.01");
        assertTrue(html.contains("NOT RECONCILED &middot;"), html);
        assertTrue(html.contains("SRA-100101"), html);
    }

    @Test
    void summitRidgeViewShowsEveryExportRowAndMarksTheHeldOutOnes() {
        String html = ClientPortfolioPage.renderSummitRidge(export, result, "SRA-100215");

        assertTrue(html.contains("Daniel &amp; Priya Okafor"), html);
        assertTrue(html.contains("Held out: <code>MISSING_COST_BASIS</code>"), html);
        assertTrue(html.contains("Held out: <code>COST_BASIS_PRECISION</code>"), html);
        assertTrue(html.contains("$61.4837"), "unit cost shown exactly, not rounded");
        assertTrue(html.contains("$4,626.648425"), "cost basis 75.25 x 61.4837 shown exactly");
        assertTrue(html.contains("$119,118.03"), "holdings market value: all three rows");
        assertTrue(html.contains("-$1,250.40"), html);
        assertTrue(html.contains("$120,867.63"), "total account value");
    }

    @Test
    void adviceWorksViewShowsTheLoadedClientAndWhatWasHeldOut() throws Exception {
        new SummitRidgeLoader().load(conn, result);
        String html = ClientPortfolioPage.renderAdviceWorks(conn, export, result, reconcile(), "SRA-100215");

        assertTrue(html.contains("Daniel &amp; Priya Okafor"), html);
        assertTrue(html.contains("<td>JPM</td>"), html);
        assertFalse(html.contains("<td>VTI</td><td class=\"num\">"), "held-out VTI is not loaded");
        assertTrue(html.contains("$21,260.00"), "JPM 100 x 212.60");
        assertTrue(html.contains("$1,749.60"), "cash -1,250.40 + 3,000.00");
        assertTrue(html.contains("$23,009.60"), "total account value");
        assertTrue(html.contains("<code>MISSING_COST_BASIS</code>"), html);
        assertTrue(html.contains("No reconciliation breaks for this client."), html);
        Matcher check = Pattern.compile("data-measure=\"MARKET_VALUE\"><td>Market value</td><td class=\"num\">([^<]*)</td><td class=\"num\">([^<]*)</td><td class=\"num diff ok\">([^<]*)</td>")
                .matcher(html);
        assertTrue(check.find(), html);
        assertEquals("$21,260.00", check.group(1));
        assertEquals("$21,260.00", check.group(2));
        assertEquals("$0.00", check.group(3));
    }

    @Test
    void adviceWorksViewBeforeLoadingSaysTheClientIsNotThereYet() throws Exception {
        String html = ClientPortfolioPage.renderAdviceWorks(conn, export, result, reconcile(), "SRA-100215");
        assertTrue(html.contains("no profile in AdviceWorks"), html);
    }

    @Test
    void adviceWorksViewShowsLoadedRowsOfAnAccountWithoutAProfile() throws Exception {
        new SummitRidgeLoader().load(conn, result);
        Statement stmt = conn.createStatement();
        stmt.executeUpdate("delete from accountprofileejb where userid = 'SRA-100215'");
        stmt.close();
        String html = ClientPortfolioPage.renderAdviceWorks(conn, export, result, reconcile(), "SRA-100215");
        assertTrue(html.contains("no profile in AdviceWorks"), html);
        String holdings = html.substring(html.indexOf("<table id=\"holdings\">"), html.indexOf("</table>", html.indexOf("<table id=\"holdings\">")));
        assertTrue(Pattern.compile("<td>JPM</td>.*<td class=\"num\">\\$21,260\\.00</td></tr>").matcher(holdings).find(), "loaded holding still valued: " + holdings);
        assertTrue(html.contains("<table id=\"cash\"><tbody><tr><td>Account balance</td><td class=\"num\">$1,749.60</td>"), "loaded cash still shown: " + html);
    }

    @Test
    void convertedProfileLoadedOnlyAfterTheSampleLoad() throws Exception {
        Statement stmt = conn.createStatement();
        stmt.executeUpdate("insert into accountprofileejb (userid, fullname) values ('SRA-100215 ', 'Padded Person')");
        stmt.close();
        assertFalse(ClientPortfolioPage.anyConvertedProfileLoaded(conn, result));
        Statement delete = conn.createStatement();
        delete.executeUpdate("delete from accountprofileejb");
        delete.close();
        new SummitRidgeLoader().load(conn, result);
        assertTrue(ClientPortfolioPage.anyConvertedProfileLoaded(conn, result));
    }

    @Test
    void paddedIdsAreNotShownAsTheExportClient() throws Exception {
        Statement stmt = conn.createStatement();
        stmt.executeUpdate("insert into accountprofileejb (userid, fullname) values ('SRA-100215 ', 'Padded Person')");
        stmt.executeUpdate("insert into accountejb (accountid, profile_userid, balance, logincount, logoutcount) values (9001, 'SRA-100215 ', 5.00, 0, 0)");
        stmt.close();
        String html = ClientPortfolioPage.renderAdviceWorks(conn, export, result, reconcile(), "SRA-100215");
        assertTrue(html.contains("This client has no profile in AdviceWorks.</p>"), html);
        assertFalse(html.contains("Padded Person"), html);
        assertFalse(html.contains("9001"), html);
    }

    @Test
    void unknownAccountsRenderNothing() throws Exception {
        assertNull(ClientPortfolioPage.renderSummitRidge(export, result, "SRA-999999"));
        assertNull(ClientPortfolioPage.renderSummitRidge(export, result, null));
        assertNull(ClientPortfolioPage.renderAdviceWorks(conn, export, result, reconcile(), "SRA-999999"));
        assertFalse(ClientPortfolioPage.isExportAccount(export, "SRA-999999"));
        assertFalse(ClientPortfolioPage.isExportAccount(export, null));
        assertTrue(ClientPortfolioPage.isExportAccount(export, "SRA-100215"));
    }

    @Test
    void sourceTextIsEscaped() {
        assertEquals("&lt;b&gt;&amp;&quot;&#39;", Html.escape("<b>&\"'"));
    }

    @Test
    void amountsAreShownExactlyWithoutRounding() {
        assertEquals("$1,234.50", Html.money(new BigDecimal("1234.5")));
        assertEquals("$0.004", Html.money(new BigDecimal("0.004")));
        assertEquals("-$1,250.40", Html.money(new BigDecimal("-1250.40")));
        assertEquals("$12,000.00", Html.money(new BigDecimal("1.2E+4")));
        assertEquals("75.25", Html.number(new BigDecimal("75.2500")));
        assertEquals("+$0.01", Html.difference(Measure.CASH, new BigDecimal("0.01")));
        assertEquals("-3", Html.difference(Measure.POSITIONS, new BigDecimal("-3")));
        assertEquals("&mdash;", Html.money(null));
    }

    @Test
    void accountLevelHoldOutsAreNotShownAsConverted() throws Exception {
        export = SummitRidgeExport.read(new StringReader(ACCOUNTS + "SRA-1,Ann Lee,INDIVIDUAL,SR07,03/14/2011,a@example.com,\"1 A St, Boulder, CO 80302\",ACTIVE\n"
                + "SRA-2,Bo Park,INDIVIDUAL,SR07,03/14/2011,b@example.com,\"2 B St, Boulder, CO 80302\",ACTIVE\n"),
                new StringReader(HOLDINGS + "SRA-1,037833100,AAPL,APPLE INC,10,92.15,05/03/2016,231.40,2314.00\n"
                        + "SRA-2,594918104,MSFT,MICROSOFT CORP,80,141.22,02/11/2019,428.15,34252.00\n"),
                new StringReader(CASH + "SRA-1,CORE,100.00,11/27/2026\nSRA-2,CORE,fifty,11/27/2026\n"));
        result = new SummitRidgeFieldMap().map(export);
        new SummitRidgeLoader().load(conn, result);

        String before = ClientPortfolioPage.renderSummitRidge(export, result, "SRA-2");
        assertTrue(before.contains("Held out with the account"), before);
        assertFalse(before.contains("<td>Converts</td>"), before);
        assertTrue(before.contains("<p id=\"account-held-out\">Held out: this account does not convert (<code>"), before);
        assertTrue(before.contains("<tr class=\"held-out\"><td>CORE</td>"), "cash row marked held out: " + before);
        String converted = ClientPortfolioPage.renderSummitRidge(export, result, "SRA-1");
        assertFalse(converted.contains("account-held-out"), converted);
        assertFalse(converted.contains("<tr class=\"held-out\"><td>CORE</td>"), converted);
        String after = ClientPortfolioPage.renderAdviceWorks(conn, export, result, reconcile(), "SRA-2");
        assertTrue(after.contains("no profile in AdviceWorks"), after);
        assertTrue(after.contains("id=\"held-out\""), "held-out reasons still shown: " + after);
    }

    @Test
    void convertedLotsPriceTheAdviceWorksViewLikeTheReconciler() throws Exception {
        export = SummitRidgeExport.read(new StringReader(ACCOUNTS + "SRA-1,Ann Lee,INDIVIDUAL,SR07,03/14/2011,a@example.com,\"1 A St, Boulder, CO 80302\",ACTIVE\n"),
                new StringReader(HOLDINGS + "SRA-1,037833100,AAPL,APPLE INC,5,,05/03/2016,200.00,1000.00\n"
                        + "SRA-1,037833100,AAPL,APPLE INC,10,92.15,05/03/2016,231.40,2314.00\n"),
                new StringReader(CASH + "SRA-1,CORE,100.00,11/27/2026\n"));
        result = new SummitRidgeFieldMap().map(export);
        new SummitRidgeLoader().load(conn, result);
        ReconciliationReport report = reconcile();
        assertTrue(report.isReconciled(), report.toString());

        String after = ClientPortfolioPage.renderAdviceWorks(conn, export, result, report, "SRA-1");
        assertTrue(after.contains("$2,314.00"), after);
        assertFalse(after.contains("diff bad"), after);
    }

    @Test
    void eachLoadedLotIsPricedAtItsOwnSourceLot() throws Exception {
        export = SummitRidgeExport.read(new StringReader(ACCOUNTS + "SRA-1,Ann Lee,INDIVIDUAL,SR07,03/14/2011,a@example.com,\"1 A St, Boulder, CO 80302\",ACTIVE\n"),
                new StringReader(HOLDINGS + "SRA-1,037833100,AAPL,APPLE INC,10,92.15,05/03/2016,231.40,2314.00\n"
                        + "SRA-1,037833100,AAPL,APPLE INC,4,150.00,05/03/2019,231.45,925.80\n"),
                new StringReader(CASH + "SRA-1,CORE,100.00,11/27/2026\n"));
        result = new SummitRidgeFieldMap().map(export);
        new SummitRidgeLoader().load(conn, result);
        ReconciliationReport report = reconcile();
        assertTrue(report.isReconciled(), report.toString());

        String after = ClientPortfolioPage.renderAdviceWorks(conn, export, result, report, "SRA-1");
        assertTrue(after.contains("$925.80"), after);
        assertTrue(after.contains("$3,239.80"), after);
        assertTrue(after.contains("05/03/2016") && after.contains("05/03/2019"), after);
        assertFalse(after.contains("diff bad"), after);
    }

    @Test
    void numbersOverTheDigitLimitAreNotTotalled() throws Exception {
        export = SummitRidgeExport.read(new StringReader(ACCOUNTS + "SRA-1,Ann Lee,INDIVIDUAL,SR07,03/14/2011,a@example.com,\"1 A St, Boulder, CO 80302\",ACTIVE\n"),
                new StringReader(HOLDINGS + "SRA-1,037833100,AAPL,APPLE INC,10,92.15,05/03/2016,1e999999999,1e999999999\n"),
                new StringReader(CASH + "SRA-1,CORE,100.00,11/27/2026\n"));
        result = new SummitRidgeFieldMap().map(export);

        String before = ClientPortfolioPage.renderSummitRidge(export, result, "SRA-1");
        assertTrue(before.contains("Held out"), before);
        assertNull(Html.decimal("1e999999999"));
        assertNull(Html.decimal("1e2147483647"));
        assertEquals(new BigDecimal("4626.648425"), Html.decimal("4626.648425"));
    }

    private static final String ACCOUNTS = "account_number,registration_name,account_type,rep_code,open_date,email,mailing_address,status\n";
    private static final String HOLDINGS = "account_number,cusip,symbol,description,quantity,unit_cost,acquired_date,market_price,market_value\n";
    private static final String CASH = "account_number,cash_type,amount,as_of_date\n";

    private ReconciliationReport reconcile() throws SQLException {
        return new SummitRidgeReconciler().reconcile(conn, export, result);
    }

    private static void assertRow(String html, Measure measure, String source, String heldOut, String sourceConverted, String loaded, String difference) {
        Matcher row = Pattern.compile("<tr data-measure=\"" + measure.name() + "\">(.*?)</tr>").matcher(html);
        assertTrue(row.find(), measure + " row missing: " + html);
        String cells = row.group(1);
        assertEquals(source, cell(cells, "source"), measure + " source");
        assertEquals(heldOut, cell(cells, "held-out"), measure + " held out");
        assertEquals(sourceConverted, cell(cells, "source-converted"), measure + " source converted");
        assertEquals(loaded, cell(cells, "loaded"), measure + " loaded");
        assertEquals(difference, cell(cells, "difference"), measure + " difference");
    }

    private static String cell(String cells, String column) {
        Matcher m = Pattern.compile("data-col=\"" + column + "\">([^<]*)</td>").matcher(cells);
        assertTrue(m.find(), column + " cell missing: " + cells);
        return m.group(1);
    }
}
