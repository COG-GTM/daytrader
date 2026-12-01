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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.time.ZonedDateTime;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.ibm.websphere.samples.daytrader.conversion.ConversionException.Code;
import com.ibm.websphere.samples.daytrader.conversion.ConversionResult.MappedAccount;
import com.ibm.websphere.samples.daytrader.conversion.ConversionResult.MappedHolding;
import com.ibm.websphere.samples.daytrader.entities.HoldingDataBean;

class SummitRidgeFieldMapTest {

    private static final String ACCOUNTS_HEADER = "account_number,registration_name,account_type,rep_code,open_date,email,mailing_address,status\n";
    private static final String HOLDINGS_HEADER = "account_number,cusip,symbol,description,quantity,unit_cost,acquired_date,market_price,market_value\n";
    private static final String CASH_HEADER = "account_number,cash_type,amount,as_of_date\n";
    private static final String ONE_ACCOUNT = ACCOUNTS_HEADER + "SRA-1,Test Client,INDIVIDUAL,SR01,01/02/2020,t@example.com,\"1 Main St, Denver, CO 80202\",ACTIVE\n";
    private static final String ONE_CASH = CASH_HEADER + "SRA-1,CORE,100.00,11/27/2026\n";

    private static SummitRidgeExport sample;
    private static ConversionResult result;

    @BeforeAll
    static void mapSample() throws IOException {
        sample = SummitRidgeExport.readSample();
        result = new SummitRidgeFieldMap().map(sample);
    }

    @Test
    void sampleExportHasSixAccountsEighteenHoldingsNineCashLines() {
        assertEquals(6, sample.getAccounts().size());
        assertEquals(18, sample.getHoldings().size());
        assertEquals(9, sample.getCash().size());
    }

    @Test
    void mapsEverySampleAccountToProfileAndAccount() {
        assertEquals(6, result.getAccounts().size());
        MappedAccount ellison = result.getAccount("SRA-100101");
        assertEquals("SRA-100101", ellison.getProfile().getUserID());
        assertEquals("SRA-100101", ellison.getAccount().getProfileID());
        assertEquals("Margaret Ellison", ellison.getProfile().getFullName());
        assertEquals("14 Larkspur Ln, Boulder, CO 80302", ellison.getProfile().getAddress());
        assertEquals("m.ellison@example.com", ellison.getProfile().getEmail());
        assertNull(ellison.getProfile().getPassword());
        assertNull(ellison.getProfile().getCreditCard());
        assertNull(ellison.getAccount().getAccountID());
        assertEquals(0, ellison.getAccount().getLoginCount());
        assertEquals(0, ellison.getAccount().getLogoutCount());
        assertNull(ellison.getAccount().getLastLogin());
        assertSame(ellison.getProfile(), ellison.getAccount().getProfile());
        assertSame(ellison.getAccount(), ellison.getProfile().getAccount());
    }

    @Test
    void openDateIsMidnightEasternOnTheExportedDay() {
        ZonedDateTime created = result.getAccount("SRA-100101").getAccount().getCreationDate().toInstant().atZone(SummitRidgeFieldMap.SOURCE_ZONE);
        assertEquals("2011-03-14T00:00-04:00[America/New_York]", created.toString());
    }

    @Test
    void cashLinesSumExactlyIntoBalanceAndOpenBalance() {
        assertMoney("52450.33", result.getAccount("SRA-100101").getAccount().getBalance());
        assertMoney("52450.33", result.getAccount("SRA-100101").getAccount().getOpenBalance());
        assertMoney("1749.60", result.getAccount("SRA-100215").getAccount().getBalance());
        assertMoney("245500.00", result.getAccount("SRA-100512").getAccount().getBalance());
    }

    @Test
    void totalCashMappedEqualsTotalCashExported() {
        BigDecimal exported = BigDecimal.ZERO;
        for (SummitRidgeExport.Row row : sample.getCash()) {
            exported = exported.add(new BigDecimal(row.get("amount")));
        }
        BigDecimal mapped = BigDecimal.ZERO;
        for (MappedAccount account : result.getAccounts()) {
            mapped = mapped.add(account.getAccount().getBalance());
        }
        assertMoney("310628.02", exported);
        assertEquals(0, exported.compareTo(mapped));
    }

    @Test
    void mapsCleanHoldingFieldByField() {
        MappedHolding apple = holding("SRA-100101", "AAPL");
        HoldingDataBean bean = apple.getHolding();
        assertEquals(150.0, bean.getQuantity());
        assertMoney("92.15", bean.getPurchasePrice());
        assertEquals("AAPL", bean.getQuoteID());
        assertSame(result.getAccount("SRA-100101").getAccount(), bean.getAccount());
        assertNull(bean.getHoldingID());
        assertEquals("2016-05-03T00:00-04:00[America/New_York]", bean.getPurchaseDate().toInstant().atZone(SummitRidgeFieldMap.SOURCE_ZONE).toString());
        assertEquals("037833100", apple.getCusip());
        assertMoney("231.40", apple.getSourceMarketPrice());
        assertMoney("34710.00", apple.getSourceMarketValue());
        assertEquals("holdings.csv:2", apple.getSourceLocation());
    }

    @Test
    void keepsFractionalShares() {
        assertEquals(210.5, holding("SRA-100101", "VTI").getHolding().getQuantity());
    }

    @Test
    void elevenHoldingsMapAndSevenAreExceptions() {
        int mapped = 0;
        for (MappedAccount account : result.getAccounts()) {
            mapped += account.getHoldings().size();
        }
        assertEquals(11, mapped);
        assertEquals(7, result.getExceptions().size());
        assertEquals(sample.getHoldings().size(), mapped + result.getExceptions().size());
    }

    @Test
    void holdingsWithNoPurchasePriceAreExceptionsNotGuessed() {
        List<ConversionException> missing = result.getExceptions(Code.MISSING_COST_BASIS);
        assertEquals(Arrays.asList("SRA-100215 VTI holdings.csv:8", "SRA-100340 BRK.B holdings.csv:11"), keys(missing));
        assertNoHolding("SRA-100215", "VTI");
        assertNoHolding("SRA-100340", "BRK.B");
    }

    @Test
    void unitCostWithSubCentPrecisionIsAnExceptionNotRounded() {
        assertEquals(Arrays.asList("SRA-100215 WMT holdings.csv:10"), keys(result.getExceptions(Code.COST_BASIS_PRECISION)));
        assertNoHolding("SRA-100215", "WMT");
    }

    @Test
    void securitiesWithNoTickerAreExceptions() {
        assertEquals(Arrays.asList("SRA-100512 912828YK0 holdings.csv:16", "SRA-100512 G9T00X100 holdings.csv:17"),
                keys(result.getExceptions(Code.MISSING_SYMBOL)));
    }

    @Test
    void zeroShareResidualIsAnException() {
        assertEquals(Arrays.asList("SRA-100477 TSLA holdings.csv:14"), keys(result.getExceptions(Code.INVALID_QUANTITY)));
        assertNoHolding("SRA-100477", "TSLA");
    }

    @Test
    void holdingForUnknownAccountIsAnException() {
        assertEquals(Arrays.asList("SRA-100999 XOM holdings.csv:19"), keys(result.getExceptions(Code.ORPHAN_RECORD)));
        assertNull(result.getAccount("SRA-100999"));
    }

    @Test
    void accountWithNoCashLineKeepsBalanceUnset() throws IOException {
        ConversionResult r = map(ONE_ACCOUNT, HOLDINGS_HEADER, CASH_HEADER);
        assertNull(r.getAccount("SRA-1").getAccount().getBalance());
        assertEquals(Arrays.asList("SRA-1  accounts.csv:2"), keys(r.getExceptions(Code.MISSING_CASH)));
    }

    @Test
    void cashForUnknownAccountIsAnException() throws IOException {
        ConversionResult r = map(ONE_ACCOUNT, HOLDINGS_HEADER, ONE_CASH + "SRA-2,CORE,5.00,11/27/2026\n");
        assertEquals(Arrays.asList("SRA-2 CORE cash.csv:3"), keys(r.getExceptions(Code.ORPHAN_RECORD)));
        assertMoney("100.00", r.getAccount("SRA-1").getAccount().getBalance());
    }

    @Test
    void cashWithFractionalCentsLeavesTheWholeBalanceUnset() throws IOException {
        ConversionResult r = map(ONE_ACCOUNT, HOLDINGS_HEADER, ONE_CASH + "SRA-1,MMF_SWEEP,0.005,11/27/2026\n");
        assertEquals(1, r.getExceptions(Code.INVALID_FIELD).size());
        assertNull(r.getAccount("SRA-1").getAccount().getBalance());
        assertNull(r.getAccount("SRA-1").getAccount().getOpenBalance());
        assertTrue(r.getExceptions(Code.MISSING_CASH).isEmpty());
    }

    @Test
    void unitCostWithTrailingZerosIsNotAPrecisionException() throws IOException {
        ConversionResult r = map(ONE_ACCOUNT, HOLDINGS_HEADER + "SRA-1,X,abc,ABC CORP,10,12.5000,01/02/2020,13.00,130.00\n", ONE_CASH);
        assertTrue(r.getExceptions().isEmpty());
        HoldingDataBean bean = r.getAccount("SRA-1").getHoldings().get(0).getHolding();
        assertEquals("ABC", bean.getQuoteID());
        assertEquals(0, new BigDecimal("12.50").compareTo(bean.getPurchasePrice()));
    }

    @Test
    void badDatesAndQuantitiesAreExceptions() throws IOException {
        ConversionResult r = map(ACCOUNTS_HEADER + "SRA-1,A,INDIVIDUAL,SR01,2020-01-02,,1 Main St,ACTIVE\n"
                + "SRA-2,B,INDIVIDUAL,SR01,01/02/2020,,1 Main St,ACTIVE\n",
                HOLDINGS_HEADER + "SRA-2,X,ABC,ABC,ten,1.00,01/02/2020,,\n" + "SRA-2,X,DEF,DEF,-5,1.00,01/02/2020,,\n"
                        + "SRA-2,X,GHI,GHI,5,1.00,13/45/2020,,\n",
                CASH_HEADER + "SRA-2,CORE,1.00,11/27/2026\n");
        assertNull(r.getAccount("SRA-1"));
        assertEquals(2, r.getExceptions(Code.INVALID_FIELD).size());
        assertEquals(2, r.getExceptions(Code.INVALID_QUANTITY).size());
        assertTrue(r.getAccount("SRA-2").getHoldings().isEmpty());
        assertNull(r.getAccount("SRA-2").getProfile().getEmail());
    }

    @Test
    void duplicateAccountNumberIsAnException() throws IOException {
        ConversionResult r = map(ONE_ACCOUNT + "SRA-1,Other Client,INDIVIDUAL,SR01,01/02/2021,,1 Main St,ACTIVE\n", HOLDINGS_HEADER, ONE_CASH);
        assertEquals(1, r.getAccounts().size());
        assertEquals("Test Client", r.getAccount("SRA-1").getProfile().getFullName());
        assertEquals(Arrays.asList("SRA-1  accounts.csv:3"), keys(r.getExceptions(Code.DUPLICATE_ACCOUNT)));
    }

    @Test
    void csvParserHandlesQuotesAndRejectsRaggedRows() throws IOException {
        assertEquals(Arrays.asList("a", "b, c", "say \"hi\"", ""), SummitRidgeExport.parseLine("a,\"b, c\",\"say \"\"hi\"\"\","));
        assertThrows(IOException.class, () -> SummitRidgeExport.readCsv("x.csv", new StringReader("a,b\n1,2,3\n")));
        assertThrows(IOException.class, () -> SummitRidgeExport.readCsv("x.csv", new StringReader("")));
    }

    @Test
    void byteOrderMarkIsNotPartOfTheFirstColumn() throws IOException {
        ConversionResult r = map("\uFEFF" + ONE_ACCOUNT, HOLDINGS_HEADER, ONE_CASH);
        assertNotNull(r.getAccount("SRA-1"));
        assertTrue(r.getExceptions().isEmpty());
    }

    @Test
    void quotedFieldMaySpanLines() throws IOException {
        ConversionResult r = map(ACCOUNTS_HEADER + "SRA-1,Test Client,INDIVIDUAL,SR01,01/02/2020,t@example.com,\"1 Main St\nDenver, CO 80202\",ACTIVE\n"
                + "SRA-2,Other Client,INDIVIDUAL,SR01,01/02/2020,,1 Main St,ACTIVE\n", HOLDINGS_HEADER,
                ONE_CASH + "SRA-2,CORE,1.00,11/27/2026\n");
        assertEquals("1 Main St\nDenver, CO 80202", r.getAccount("SRA-1").getProfile().getAddress());
        assertNotNull(r.getAccount("SRA-2"));
        assertThrows(IOException.class, () -> SummitRidgeExport.readCsv("x.csv", new StringReader("a,b\n1,\"2\n")));
    }

    @Test
    void impossibleCalendarDateIsAnException() throws IOException {
        ConversionResult r = map(ONE_ACCOUNT, HOLDINGS_HEADER + "SRA-1,X,ABC,ABC,5,1.00,02/29/2023,,\n", ONE_CASH);
        assertEquals(Arrays.asList("SRA-1 ABC holdings.csv:2"), keys(r.getExceptions(Code.INVALID_FIELD)));
        assertTrue(r.getAccount("SRA-1").getHoldings().isEmpty());
    }

    @Test
    void quantityTooLargeForDoubleIsAnException() throws IOException {
        ConversionResult r = map(ONE_ACCOUNT, HOLDINGS_HEADER + "SRA-1,X,ABC,ABC,1e400,1.00,01/02/2020,,\n", ONE_CASH);
        assertEquals(Arrays.asList("SRA-1 ABC holdings.csv:2"), keys(r.getExceptions(Code.INVALID_QUANTITY)));
    }

    @Test
    void moneyBeyondDecimal14_2IsAnException() throws IOException {
        ConversionResult r = map(ONE_ACCOUNT, HOLDINGS_HEADER + "SRA-1,X,ABC,ABC,5,1000000000000.00,01/02/2020,,\n"
                + "SRA-1,X,DEF,DEF,5,999999999999.99,01/02/2020,,\n", ONE_CASH);
        assertEquals(Arrays.asList("SRA-1 ABC holdings.csv:2"), keys(r.getExceptions(Code.INVALID_FIELD)));
        assertEquals(1, r.getAccount("SRA-1").getHoldings().size());

        ConversionResult cash = map(ONE_ACCOUNT, HOLDINGS_HEADER, CASH_HEADER + "SRA-1,CORE,999999999999.99,11/27/2026\n"
                + "SRA-1,MMF_SWEEP,0.01,11/27/2026\n");
        assertEquals(Arrays.asList("SRA-1  accounts.csv:2"), keys(cash.getExceptions(Code.INVALID_FIELD)));
        assertNull(cash.getAccount("SRA-1").getAccount().getBalance());
    }

    @Test
    void recordsOfARejectedAccountAreNotOrphans() throws IOException {
        ConversionResult r = map(ACCOUNTS_HEADER + "SRA-1,A,INDIVIDUAL,SR01,2020-01-02,,1 Main St,ACTIVE\n",
                HOLDINGS_HEADER + "SRA-1,X,ABC,ABC,5,1.00,01/02/2020,,\n", CASH_HEADER + "SRA-1,CORE,1.00,11/27/2026\n");
        assertTrue(r.getExceptions(Code.ORPHAN_RECORD).isEmpty());
        assertEquals(Arrays.asList("SRA-1 CORE cash.csv:2", "SRA-1 ABC holdings.csv:2"), keys(r.getExceptions(Code.ACCOUNT_NOT_CONVERTED)));
    }

    @Test
    void strayQuoteFailsInsteadOfJoiningRows() {
        String stray = ACCOUNTS_HEADER + "SRA-1,A,INDIVIDUAL,SR01,01/02/2020,,1 Main St,ACTIVE\"\n" + "SRA-2,B,INDIVIDUAL,SR01,01/02/2020,,1 Main St,ACTIVE\"\n";
        assertThrows(IOException.class, () -> SummitRidgeExport.readCsv("accounts.csv", new StringReader(stray)));
        assertThrows(IOException.class, () -> SummitRidgeExport.readCsv("x.csv", new StringReader("a,b\n\"1\"x,2\n")));
    }

    @Test
    void quotedCrlfIsKeptExactly() throws IOException {
        List<SummitRidgeExport.Row> rows = SummitRidgeExport.readCsv("x.csv", new StringReader("a,b\r\n\"1 Main St\r\nDenver\",2\r\n3,4\r\n"));
        assertEquals("1 Main St\r\nDenver", rows.get(0).get("a"));
        assertEquals(2, rows.get(0).getLine());
        assertEquals(4, rows.get(1).getLine());
    }

    @Test
    void lineNumbersCountCarriageReturnsInsideQuotes() throws IOException {
        List<SummitRidgeExport.Row> rows = SummitRidgeExport.readCsv("x.csv", new StringReader("a,b\r\"1\r2\",3\r4,5\r"));
        assertEquals("1\r2", rows.get(0).get("a"));
        assertEquals(4, rows.get(1).getLine());
    }

    @Test
    void blankNameOrAddressAndBadEmailRejectTheAccount() throws IOException {
        ConversionResult r = map(ACCOUNTS_HEADER + "SRA-1,,INDIVIDUAL,SR01,01/02/2020,,1 Main St,ACTIVE\n"
                + "SRA-2,B,INDIVIDUAL,SR01,01/02/2020,b@example.com,,ACTIVE\n"
                + "SRA-3,C,INDIVIDUAL,SR01,01/02/2020,c.example.com,1 Main St,ACTIVE\n"
                + "SRA-4,D,INDIVIDUAL,SR01,01/02/2020,d@example,1 Main St,ACTIVE\n"
                + "SRA-5,E,INDIVIDUAL,SR01,01/02/2020,e@mail.example.com,1 Main St,ACTIVE\n", HOLDINGS_HEADER,
                CASH_HEADER + "SRA-1,CORE,1.00,11/27/2026\n" + "SRA-5,CORE,1.00,11/27/2026\n");
        assertEquals(Arrays.asList("SRA-1  accounts.csv:2", "SRA-2  accounts.csv:3", "SRA-3  accounts.csv:4", "SRA-4  accounts.csv:5"),
                keys(r.getExceptions(Code.INVALID_FIELD)));
        assertEquals(1, r.getAccounts().size());
        assertNotNull(r.getAccount("SRA-5"));
        assertEquals(Arrays.asList("SRA-1 CORE cash.csv:2"), keys(r.getExceptions(Code.ACCOUNT_NOT_CONVERTED)));
    }

    @Test
    void nonPositiveUnitCostIsAnException() throws IOException {
        ConversionResult r = map(ONE_ACCOUNT, HOLDINGS_HEADER + "SRA-1,X,ABC,ABC,5,0.00,01/02/2020,,\n"
                + "SRA-1,X,DEF,DEF,5,-1.00,01/02/2020,,\n", ONE_CASH);
        assertEquals(Arrays.asList("SRA-1 ABC holdings.csv:2", "SRA-1 DEF holdings.csv:3"), keys(r.getExceptions(Code.INVALID_FIELD)));
        assertTrue(r.getAccount("SRA-1").getHoldings().isEmpty());
    }

    @Test
    void futureOpenDateIsAnException() throws IOException {
        Clock clock = Clock.fixed(ZonedDateTime.of(2026, 12, 1, 9, 0, 0, 0, SummitRidgeFieldMap.SOURCE_ZONE).toInstant(), SummitRidgeFieldMap.SOURCE_ZONE);
        SummitRidgeExport export = SummitRidgeExport.read(new StringReader(ACCOUNTS_HEADER
                + "SRA-1,A,INDIVIDUAL,SR01,12/01/2026,,1 Main St,ACTIVE\n" + "SRA-2,B,INDIVIDUAL,SR01,12/02/2026,,1 Main St,ACTIVE\n"),
                new StringReader(HOLDINGS_HEADER), new StringReader(CASH_HEADER + "SRA-1,CORE,1.00,11/27/2026\n"));
        ConversionResult r = new SummitRidgeFieldMap(clock).map(export);
        assertNotNull(r.getAccount("SRA-1"));
        assertNull(r.getAccount("SRA-2"));
        assertEquals(Arrays.asList("SRA-2  accounts.csv:3"), keys(r.getExceptions(Code.INVALID_FIELD)));
    }

    @Test
    void futureAcquiredDateIsAnException() throws IOException {
        SummitRidgeExport export = SummitRidgeExport.read(new StringReader(ONE_ACCOUNT),
                new StringReader(HOLDINGS_HEADER + "SRA-1,X,ABC,ABC,5,1.00,12/01/2026,,\n" + "SRA-1,X,DEF,DEF,5,1.00,12/02/2026,,\n"),
                new StringReader(ONE_CASH));
        ConversionResult r = new SummitRidgeFieldMap(Clock.fixed(ZonedDateTime.of(2026, 12, 1, 9, 0, 0, 0, SummitRidgeFieldMap.SOURCE_ZONE).toInstant(), SummitRidgeFieldMap.SOURCE_ZONE)).map(export);
        assertEquals(Arrays.asList("SRA-1 DEF holdings.csv:3"), keys(r.getExceptions(Code.INVALID_FIELD)));
        assertEquals(1, r.getAccount("SRA-1").getHoldings().size());
    }

    @Test
    void textLongerThanItsColumnIsAnException() throws IOException {
        String longText = new String(new char[251]).replace('\0', 'x');
        ConversionResult r = map(ONE_ACCOUNT + "SRA-2," + longText + ",INDIVIDUAL,SR01,01/02/2020,,1 Main St,ACTIVE\n",
                HOLDINGS_HEADER + "SRA-1,CUSIP1," + longText + ",X,5,1.00,01/02/2020,,\n", ONE_CASH);
        assertEquals(Arrays.asList("SRA-2  accounts.csv:3", "SRA-1 CUSIP1 holdings.csv:2"), keys(r.getExceptions(Code.INVALID_FIELD)));
        assertNull(r.getAccount("SRA-2"));
        assertTrue(r.getAccount("SRA-1").getHoldings().isEmpty());
    }

    @Test
    void malformedMarketValueIsAnException() throws IOException {
        ConversionResult r = map(ONE_ACCOUNT, HOLDINGS_HEADER + "SRA-1,X,ABC,ABC,5,1.00,01/02/2020,n/a,\n"
                + "SRA-1,X,DEF,DEF,5,1.00,01/02/2020,,\n" + "SRA-1,X,GHI,GHI,5,1.00,01/02/2020,1.00,n/a\n", ONE_CASH);
        assertEquals(Arrays.asList("SRA-1 ABC holdings.csv:2", "SRA-1 GHI holdings.csv:4"), keys(r.getExceptions(Code.INVALID_FIELD)));
        assertEquals(1, r.getAccount("SRA-1").getHoldings().size());
        assertNull(r.getAccount("SRA-1").getHoldings().get(0).getSourceMarketPrice());
    }

    @Test
    void extremeExponentsAreExceptions() throws IOException {
        ConversionResult r = map(ONE_ACCOUNT, HOLDINGS_HEADER + "SRA-1,X,ABC,ABC,5,1E999999999,01/02/2020,,\n"
                + "SRA-1,X,JKL,JKL,5,1e2147483647,01/02/2020,,\n"
                + "SRA-1,X,DEF,DEF,1E-999999999,1.00,01/02/2020,,\n",
                CASH_HEADER + "SRA-1,CORE,100.00,11/27/2026\n" + "SRA-1,MMF_SWEEP,0E-999999999,11/27/2026\n");
        assertEquals(Arrays.asList("SRA-1 MMF_SWEEP cash.csv:3", "SRA-1 ABC holdings.csv:2", "SRA-1 JKL holdings.csv:3"),
                keys(r.getExceptions(Code.INVALID_FIELD)));
        assertEquals(Arrays.asList("SRA-1 DEF holdings.csv:4"), keys(r.getExceptions(Code.INVALID_QUANTITY)));
        assertNull(r.getAccount("SRA-1").getAccount().getBalance());
    }

    @Test
    void oversizedEmailIsRejectedWithoutRegexMatching() throws IOException {
        String email = "a@" + new String(new char[100000]).replace("\0", "b.") + "c";
        ConversionResult r = map(ONE_ACCOUNT + "SRA-2,B,INDIVIDUAL,SR01,01/02/2020," + email + ",1 Main St,ACTIVE\n", HOLDINGS_HEADER, ONE_CASH);
        assertEquals(Arrays.asList("SRA-2  accounts.csv:3"), keys(r.getExceptions(Code.INVALID_FIELD)));
    }

    private static ConversionResult map(String accounts, String holdings, String cash) throws IOException {
        return new SummitRidgeFieldMap().map(SummitRidgeExport.read(new StringReader(accounts), new StringReader(holdings), new StringReader(cash)));
    }

    private static MappedHolding holding(String accountNumber, String symbol) {
        for (MappedHolding holding : result.getAccount(accountNumber).getHoldings()) {
            if (holding.getHolding().getQuoteID().equals(symbol)) {
                return holding;
            }
        }
        throw new AssertionError("no " + symbol + " holding in " + accountNumber);
    }

    private static void assertNoHolding(String accountNumber, String symbol) {
        MappedAccount account = result.getAccount(accountNumber);
        assertNotNull(account);
        for (MappedHolding holding : account.getHoldings()) {
            assertTrue(!holding.getHolding().getQuoteID().equals(symbol), symbol + " should not be mapped for " + accountNumber);
        }
    }

    private static List<String> keys(List<ConversionException> exceptions) {
        List<String> keys = new ArrayList<String>();
        for (ConversionException e : exceptions) {
            keys.add(e.getAccountNumber() + " " + e.getSymbol() + " " + e.getSourceLocation());
        }
        return keys;
    }

    private static void assertMoney(String expected, BigDecimal actual) {
        assertNotNull(actual);
        assertEquals(0, new BigDecimal(expected).compareTo(actual), "expected " + expected + " but was " + actual);
    }
}
