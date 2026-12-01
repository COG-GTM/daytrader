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

import static com.ibm.websphere.samples.daytrader.conversion.Html.escape;
import static com.ibm.websphere.samples.daytrader.conversion.Html.money;
import static com.ibm.websphere.samples.daytrader.conversion.Html.number;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Calendar;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;

import com.ibm.websphere.samples.daytrader.conversion.ReconciliationReport.Break;
import com.ibm.websphere.samples.daytrader.conversion.SummitRidgeExport.Row;

/**
 * Before/after view of one client: the portfolio as the Summit Ridge export shows it, and the same client
 * as it now reads from the AdviceWorks tables. Links are relative to {@code /conversion/client/*}.
 *
 * <p>AdviceWorks values holdings from QUOTEEJB, which the conversion does not load, so the AdviceWorks
 * view prices each loaded lot at its Summit Ridge lot's market price, exactly as the reconciliation does.
 * Every amount is exact; nothing is rounded and no missing value is filled in.
 */
public final class ClientPortfolioPage {

    private ClientPortfolioPage() {
    }

    /** The Summit Ridge view of {@code accountNumber}, or null when the export has no such account. */
    public static String renderSummitRidge(SummitRidgeExport export, ConversionResult result, String accountNumber) {
        Row account = sourceAccount(export, accountNumber);
        if (account == null) {
            return null;
        }
        Map<String, ConversionException> heldOut = heldOutByLocation(result);
        boolean accountHeldOut = SummitRidgeLoader.accountsWithAccountLevelException(result.getExceptions()).contains(accountNumber);
        StringBuilder body = new StringBuilder();
        body.append("<header class=\"sra\"><div class=\"brand\">Summit Ridge Advisors</div><div>Client Holdings Statement</div></header>\n<main>\n");
        body.append(demoBanner()).append(nav(accountNumber, "summit-ridge"));
        body.append("<h1 id=\"client-name\">").append(escape(account.get("registration_name"))).append("</h1>\n");
        body.append("<table class=\"facts\"><tbody>\n").append(fact("Account number", account.get("account_number"))).append(fact("Account type", account.get("account_type")))
                .append(fact("Rep code", account.get("rep_code"))).append(fact("Opened", account.get("open_date"))).append(fact("Mailing address", account.get("mailing_address")))
                .append(fact("Email", account.get("email"))).append(fact("Status", account.get("status"))).append("</tbody></table>\n");
        if (accountHeldOut) {
            StringBuilder codes = new StringBuilder();
            for (ConversionException e : result.getExceptions()) {
                String location = e.getSourceLocation();
                if (accountNumber.equals(e.getAccountNumber())
                        && (location.startsWith(SummitRidgeExport.ACCOUNTS_FILE + ":") || location.startsWith(SummitRidgeExport.CASH_FILE + ":"))) {
                    codes.append(codes.length() == 0 ? "" : ", ").append("<code>").append(e.getCode()).append("</code> at ").append(escape(location));
                }
            }
            body.append("<p id=\"account-held-out\">Held out: this account does not convert (").append(codes)
                    .append("), so its holdings and cash stay out of AdviceWorks.</p>\n");
        }

        BigDecimal marketValue = BigDecimal.ZERO;
        body.append("<h2>Holdings</h2>\n<table id=\"holdings\">\n<thead><tr><th>CUSIP</th><th>Symbol</th><th>Description</th><th class=\"num\">Quantity</th>"
                + "<th class=\"num\">Unit cost</th><th class=\"num\">Cost basis</th><th>Acquired</th><th class=\"num\">Price</th>"
                + "<th class=\"num\">Market value</th><th>Conversion</th></tr></thead>\n<tbody>\n");
        for (Row row : export.getHoldings()) {
            if (!accountNumber.equals(row.get("account_number"))) {
                continue;
            }
            BigDecimal quantity = Html.decimal(row.get("quantity"));
            BigDecimal unitCost = Html.decimal(row.get("unit_cost"));
            BigDecimal value = Html.decimal(row.get("market_value"));
            marketValue = value == null ? marketValue : marketValue.add(value);
            ConversionException exception = heldOut.get(row.location());
            boolean rowHeldOut = exception != null || accountHeldOut;
            body.append("<tr").append(rowHeldOut ? " class=\"held-out\"" : "").append("><td>").append(escape(row.get("cusip"))).append("</td><td>")
                    .append(escape(row.get("symbol"))).append("</td><td>").append(escape(row.get("description"))).append("</td>").append(num(number(quantity)))
                    .append(num(money(unitCost))).append(num(money(quantity == null || unitCost == null ? null : quantity.multiply(unitCost)))).append("<td>")
                    .append(escape(row.get("acquired_date"))).append("</td>").append(num(money(Html.decimal(row.get("market_price"))))).append(num(money(value)))
                    .append("<td>").append(exception != null ? "Held out: <code>" + exception.getCode() + "</code>" : accountHeldOut ? "Held out with the account" : "Converts")
                    .append("</td></tr>\n");
        }
        body.append("</tbody>\n</table>\n");

        BigDecimal cash = BigDecimal.ZERO;
        body.append("<h2>Cash</h2>\n<table id=\"cash\">\n<thead><tr><th>Type</th><th>As of</th><th class=\"num\">Amount</th></tr></thead>\n<tbody>\n");
        for (Row row : export.getCash()) {
            if (!accountNumber.equals(row.get("account_number"))) {
                continue;
            }
            BigDecimal amount = Html.decimal(row.get("amount"));
            cash = amount == null ? cash : cash.add(amount);
            body.append("<tr").append(accountHeldOut ? " class=\"held-out\"" : "").append("><td>").append(escape(row.get("cash_type"))).append("</td><td>").append(escape(row.get("as_of_date"))).append("</td>")
                    .append(num(money(amount))).append("</tr>\n");
        }
        body.append("</tbody>\n</table>\n");
        body.append(totals(marketValue, cash)).append("</main>\n");
        return Html.page("Summit Ridge Advisors - " + accountNumber, "summit-ridge", SRA_CSS, body.toString());
    }

    /**
     * The AdviceWorks view of {@code accountNumber}, read from ACCOUNTPROFILEEJB, ACCOUNTEJB and HOLDINGEJB,
     * or null when the account is not in the Summit Ridge export (so other DayTrader accounts are never shown).
     */
    public static String renderAdviceWorks(Connection conn, SummitRidgeExport export, ConversionResult result, ReconciliationReport report, String accountNumber)
            throws SQLException {
        Row source = sourceAccount(export, accountNumber);
        String[] profile = readProfile(conn, accountNumber);
        if (source == null) {
            return null;
        }
        StringBuilder body = new StringBuilder();
        body.append("<header class=\"aw\"><div class=\"brand\">AdviceWorks</div><div>Client Portfolio</div></header>\n<main>\n");
        body.append(demoBanner()).append(nav(accountNumber, "adviceworks"));
        LotPrices prices = new LotPrices(export, result, accountNumber);
        PreparedStatement accountStmt = conn.prepareStatement("select accountid, creationdate, openbalance, balance, profile_userid from accountejb where profile_userid = ? order by accountid");
        PreparedStatement holdingStmt = conn.prepareStatement(
                "select holdingid, quote_symbol, quantity, purchaseprice, purchasedate from holdingejb where account_accountid = ? order by holdingid");
        BigDecimal cash = null;
        BigDecimal marketValue = BigDecimal.ZERO;
        int positions = 0;
        StringBuilder holdings = new StringBuilder();
        StringBuilder facts = new StringBuilder();
        boolean anyAccount = false;
        try {
            accountStmt.setString(1, accountNumber);
            ResultSet accounts = accountStmt.executeQuery();
            while (accounts.next()) {
                // Derby matches 'SRA-1 ' to 'SRA-1'; the reconciler only counts the exact ID, so the page does too.
                if (!accountNumber.equals(accounts.getString(5))) {
                    continue;
                }
                anyAccount = true;
                int accountId = accounts.getInt(1);
                BigDecimal balance = accounts.getBigDecimal(4);
                cash = balance == null ? cash : cash == null ? balance : cash.add(balance);
                facts.append(fact("Account ID", String.valueOf(accountId))).append(fact("Opened", date(accounts.getTimestamp(2, sourceZone()))))
                        .append(fact("Open balance", accounts.getBigDecimal(3) == null ? null : accounts.getBigDecimal(3).toPlainString()));
                holdingStmt.setInt(1, accountId);
                ResultSet rs = holdingStmt.executeQuery();
                while (rs.next()) {
                    positions++;
                    String symbol = rs.getString(2);
                    BigDecimal quantity = BigDecimal.valueOf(rs.getDouble(3));
                    BigDecimal purchasePrice = rs.getBigDecimal(4);
                    Timestamp purchased = rs.getTimestamp(5, sourceZone());
                    BigDecimal price = prices.price(symbol, quantity, purchasePrice,
                            purchased == null ? null : purchased.toInstant().atZone(SummitRidgeFieldMap.SOURCE_ZONE).toLocalDate().toString());
                    BigDecimal value = price == null ? null : quantity.multiply(price);
                    marketValue = value == null ? marketValue : marketValue.add(value);
                    holdings.append("<tr><td>").append(rs.getInt(1)).append("</td><td>").append(escape(date(purchased))).append("</td><td>")
                            .append(escape(symbol)).append("</td>").append(num(number(quantity))).append(num(money(purchasePrice)))
                            .append(num(money(purchasePrice == null ? null : quantity.multiply(purchasePrice)))).append(num(money(price))).append(num(money(value)))
                            .append("</tr>\n");
                }
                rs.close();
            }
            accounts.close();
        } finally {
            accountStmt.close();
            holdingStmt.close();
        }

        if (profile == null && !anyAccount) {
            body.append("<h1 id=\"client-name\">").append(escape(source.get("registration_name"))).append("</h1>\n")
                    .append("<p id=\"not-loaded\">This client has no profile in AdviceWorks.</p>\n").append(heldOutSection(result, accountNumber))
                    .append(breaksSection(report, accountNumber)).append("</main>\n");
            return Html.page("AdviceWorks - " + accountNumber, "adviceworks", AW_CSS, body.toString());
        }
        // An account loaded without its profile is still shown, so the page carries the same amounts the reconciler counts.
        body.append("<h1 id=\"client-name\">").append(escape(profile == null ? source.get("registration_name") : profile[0])).append("</h1>\n");
        if (profile == null) {
            body.append("<p id=\"not-loaded\">This client has no profile in AdviceWorks; its account rows are shown below.</p>\n");
        }
        body.append("<table class=\"facts\"><tbody>\n").append(fact("User ID", accountNumber)).append(facts)
                .append(fact("Address", profile == null ? null : profile[1])).append(fact("Email", profile == null ? null : profile[2])).append("</tbody></table>\n");
        body.append("<h2>Holdings</h2>\n<table id=\"holdings\">\n<thead><tr><th>Holding ID</th><th>Purchase date</th><th>Symbol</th><th class=\"num\">Quantity</th>"
                + "<th class=\"num\">Purchase price</th><th class=\"num\">Cost basis</th><th class=\"num\">Price*</th><th class=\"num\">Market value*</th></tr></thead>\n<tbody>\n")
                .append(holdings).append("</tbody>\n</table>\n");
        body.append("<p class=\"muted\">* Priced at the Summit Ridge export's market price: quotes are not part of the conversion.</p>\n");
        body.append("<h2>Cash</h2>\n<table id=\"cash\"><tbody><tr><td>Account balance</td>").append(num(money(cash))).append("</tr></tbody></table>\n");
        body.append(totals(marketValue, cash == null ? BigDecimal.ZERO : cash));

        body.append(heldOutSection(result, accountNumber));

        body.append(clientCheck(export, result, accountNumber, positions, marketValue, cash, report));
        body.append("</main>\n");
        return Html.page("AdviceWorks - " + accountNumber, "adviceworks", AW_CSS, body.toString());
    }

    private static String heldOutSection(ConversionResult result, String accountNumber) {
        StringBuilder out = new StringBuilder();
        List<ConversionException> heldOut = new ArrayList<ConversionException>();
        for (ConversionException e : result.getExceptions()) {
            if (accountNumber.equals(e.getAccountNumber())) {
                heldOut.add(e);
            }
        }
        out.append("<h2>Not converted: with operations</h2>\n");
        if (heldOut.isEmpty()) {
            out.append("<p id=\"held-out\">Nothing held out for this client.</p>\n");
        } else {
            out.append("<p class=\"muted\">Held out of the load and filed for operations (<a href=\"").append(ScorecardPage.OPERATIONS_TICKET_URL)
                    .append("\">COG-1634</a>); not filled in.</p>\n<table id=\"held-out\">\n<thead><tr><th>Security</th><th>Exception</th><th>Detail</th></tr></thead>\n<tbody>\n");
            for (ConversionException e : heldOut) {
                out.append("<tr><td>").append(escape(e.getSymbol())).append("</td><td><code>").append(e.getCode()).append("</code></td><td>")
                        .append(escape(e.getDetail())).append("</td></tr>\n");
            }
            out.append("</tbody>\n</table>\n");
        }
        return out.toString();
    }

    /** This client's converted Summit Ridge totals against what AdviceWorks holds, plus any reconciliation breaks. */
    private static String clientCheck(SummitRidgeExport export, ConversionResult result, String accountNumber, int positions, BigDecimal marketValue, BigDecimal cash,
            ReconciliationReport report) {
        Map<String, ConversionException> heldOut = heldOutByLocation(result);
        boolean accountHeldOut = SummitRidgeLoader.accountsWithAccountLevelException(result.getExceptions()).contains(accountNumber);
        int sourcePositions = 0;
        BigDecimal sourceValue = BigDecimal.ZERO;
        BigDecimal sourceCash = BigDecimal.ZERO;
        for (Row row : export.getHoldings()) {
            if (accountNumber.equals(row.get("account_number")) && !accountHeldOut && !heldOut.containsKey(row.location())) {
                sourcePositions++;
                BigDecimal value = Html.decimal(row.get("market_value"));
                sourceValue = value == null ? sourceValue : sourceValue.add(value);
            }
        }
        for (Row row : export.getCash()) {
            if (accountNumber.equals(row.get("account_number")) && !accountHeldOut && !heldOut.containsKey(row.location())) {
                BigDecimal amount = Html.decimal(row.get("amount"));
                sourceCash = amount == null ? sourceCash : sourceCash.add(amount);
            }
        }
        BigDecimal loadedCash = cash == null ? BigDecimal.ZERO : cash;
        StringBuilder out = new StringBuilder("<h2>Client check</h2>\n<table id=\"client-check\">\n<thead><tr><th>Measure</th>"
                + "<th class=\"num\">Summit Ridge (converted)</th><th class=\"num\">AdviceWorks</th><th class=\"num\">Difference</th></tr></thead>\n<tbody>\n");
        out.append(checkRow(ReconciliationReport.Measure.POSITIONS, BigDecimal.valueOf(sourcePositions), BigDecimal.valueOf(positions)));
        out.append(checkRow(ReconciliationReport.Measure.MARKET_VALUE, sourceValue, marketValue));
        out.append(checkRow(ReconciliationReport.Measure.CASH, sourceCash, loadedCash));
        out.append("</tbody>\n</table>\n");
        out.append(breaksSection(report, accountNumber));
        return out.toString();
    }

    private static String breaksSection(ReconciliationReport report, String accountNumber) {
        StringBuilder out = new StringBuilder();
        List<Break> breaks = new ArrayList<Break>();
        for (Break b : report.getBreaks()) {
            if (accountNumber.equals(b.getAccountNumber())) {
                breaks.add(b);
            }
        }
        if (breaks.isEmpty()) {
            out.append("<p id=\"breaks\">No reconciliation breaks for this client.</p>\n");
        } else {
            out.append("<ul id=\"breaks\">\n");
            for (Break b : breaks) {
                out.append("<li>").append(escape(b.toString())).append("</li>\n");
            }
            out.append("</ul>\n");
        }
        return out.toString();
    }

    private static String checkRow(ReconciliationReport.Measure measure, BigDecimal source, BigDecimal loaded) {
        BigDecimal difference = loaded.subtract(source);
        return "<tr data-measure=\"" + measure.name() + "\"><td>" + measure.getLabel() + "</td>" + num(Html.measure(measure, source)) + num(Html.measure(measure, loaded))
                + "<td class=\"num diff " + (difference.signum() == 0 ? "ok" : "bad") + "\">" + Html.difference(measure, difference) + "</td></tr>\n";
    }

    /** True when a converted export account already has its exact profile row, i.e. a load of this result has committed. */
    public static boolean anyConvertedProfileLoaded(Connection conn, ConversionResult result) throws SQLException {
        Set<String> heldOut = SummitRidgeLoader.accountsWithAccountLevelException(result.getExceptions());
        for (ConversionResult.MappedAccount account : result.getAccounts()) {
            String id = account.getSourceAccountNumber();
            if (!heldOut.contains(id) && readProfile(conn, id) != null) {
                return true;
            }
        }
        return false;
    }

    /** True when {@code accountNumber} is in the Summit Ridge export, so callers can 404 other IDs before any database work. */
    public static boolean isExportAccount(SummitRidgeExport export, String accountNumber) {
        return sourceAccount(export, accountNumber) != null;
    }

    private static Row sourceAccount(SummitRidgeExport export, String accountNumber) {
        if (accountNumber == null) {
            return null;
        }
        for (Row row : export.getAccounts()) {
            if (accountNumber.equals(row.get("account_number"))) {
                return row;
            }
        }
        return null;
    }

    private static String[] readProfile(Connection conn, String accountNumber) throws SQLException {
        if (accountNumber == null) {
            return null;
        }
        PreparedStatement stmt = conn.prepareStatement("select fullname, address, email, userid from accountprofileejb where userid = ?");
        try {
            stmt.setString(1, accountNumber);
            ResultSet rs = stmt.executeQuery();
            try {
                while (rs.next()) {
                    if (accountNumber.equals(rs.getString(4))) {
                        return new String[] { rs.getString(1), rs.getString(2), rs.getString(3) };
                    }
                }
                return null;
            } finally {
                rs.close();
            }
        } finally {
            stmt.close();
        }
    }

    /**
     * Source market prices per lot (quantity @ unit cost on acquired date), as the reconciler values loaded lots: each loaded lot takes the price of a
     * distinct source lot it matches, from converted lots (held-out lots only for a symbol nothing converted into); an unmatched lot
     * takes the symbol's price when all its lots share one, otherwise it has no price.
     */
    private static final class LotPrices {
        private final Map<String, Map<String, List<BigDecimal>>> converted = new LinkedHashMap<String, Map<String, List<BigDecimal>>>();
        private final Map<String, Map<String, List<BigDecimal>>> heldOut = new LinkedHashMap<String, Map<String, List<BigDecimal>>>();
        private final Map<String, Map<String, List<BigDecimal>>> unused = new LinkedHashMap<String, Map<String, List<BigDecimal>>>();

        LotPrices(SummitRidgeExport export, ConversionResult result, String accountNumber) {
            Map<String, ConversionException> byLocation = heldOutByLocation(result);
            boolean accountHeldOut = SummitRidgeLoader.accountsWithAccountLevelException(result.getExceptions()).contains(accountNumber);
            for (Row row : export.getHoldings()) {
                if (!accountNumber.equals(row.get("account_number"))) {
                    continue;
                }
                boolean rowConverted = !accountHeldOut && !byLocation.containsKey(row.location());
                String symbol = row.get("symbol").toUpperCase(Locale.ROOT);
                Map<String, List<BigDecimal>> byLot = (rowConverted ? converted : heldOut).get(symbol);
                if (byLot == null) {
                    byLot = new LinkedHashMap<String, List<BigDecimal>>();
                    (rowConverted ? converted : heldOut).put(symbol, byLot);
                }
                String lot = lot(Html.decimal(row.get("quantity")), Html.decimal(row.get("unit_cost")), sourceDate(row.get("acquired_date")));
                if (!byLot.containsKey(lot)) {
                    byLot.put(lot, new ArrayList<BigDecimal>());
                }
                byLot.get(lot).add(Html.decimal(row.get("market_price")));
            }
        }

        BigDecimal price(String symbol, BigDecimal quantity, BigDecimal unitCost, String acquired) {
            Map<String, List<BigDecimal>> source = converted.containsKey(symbol) ? converted.get(symbol) : heldOut.get(symbol);
            if (source == null) {
                return null;
            }
            Map<String, List<BigDecimal>> remaining = unused.get(symbol);
            if (remaining == null) {
                remaining = new LinkedHashMap<String, List<BigDecimal>>();
                for (Map.Entry<String, List<BigDecimal>> e : source.entrySet()) {
                    remaining.put(e.getKey(), new ArrayList<BigDecimal>(e.getValue()));
                }
                unused.put(symbol, remaining);
            }
            List<BigDecimal> matches = remaining.get(lot(quantity, unitCost, acquired));
            if (matches != null && !matches.isEmpty()) {
                return matches.remove(0);
            }
            BigDecimal shared = null;
            for (List<BigDecimal> prices : source.values()) {
                for (BigDecimal price : prices) {
                    if (price == null || (shared != null && shared.compareTo(price) != 0)) {
                        return null;
                    }
                    shared = price;
                }
            }
            return shared;
        }

        private static String lot(BigDecimal quantity, BigDecimal unitCost, String acquired) {
            return plain(quantity) + " @ " + plain(unitCost) + " on " + (acquired == null ? "?" : acquired);
        }

        /** acquired_date as yyyy-MM-dd, or null when it is not a valid MM/dd/yyyy date. */
        private static String sourceDate(String value) {
            try {
                return LocalDate.parse(value, SummitRidgeFieldMap.SOURCE_DATE).toString();
            } catch (DateTimeParseException e) {
                return null;
            }
        }

        private static String plain(BigDecimal value) {
            return value == null ? "?" : value.stripTrailingZeros().toPlainString();
        }
    }

    private static Map<String, ConversionException> heldOutByLocation(ConversionResult result) {
        Map<String, ConversionException> heldOut = new LinkedHashMap<String, ConversionException>();
        for (ConversionException e : result.getExceptions()) {
            heldOut.put(e.getSourceLocation(), e);
        }
        return heldOut;
    }

    /** The loader writes source dates as Eastern wall-clock time, so they are read back the same way. */
    private static Calendar sourceZone() {
        return Calendar.getInstance(TimeZone.getTimeZone(SummitRidgeFieldMap.SOURCE_ZONE));
    }

    private static String date(java.util.Date value) {
        if (value == null) {
            return null;
        }
        SimpleDateFormat format = new SimpleDateFormat("MM/dd/yyyy", Locale.US);
        format.setTimeZone(TimeZone.getTimeZone(SummitRidgeFieldMap.SOURCE_ZONE));
        return format.format(value);
    }

    private static String totals(BigDecimal marketValue, BigDecimal cash) {
        return "<table id=\"totals\" class=\"totals\"><tbody><tr><td>Holdings market value</td>" + num(money(marketValue)) + "</tr><tr><td>Cash</td>" + num(money(cash))
                + "</tr><tr class=\"total\"><td>Total account value</td>" + num(money(marketValue.add(cash))) + "</tr></tbody></table>\n";
    }

    private static String fact(String label, String value) {
        return "<tr><th>" + label + "</th><td>" + (value == null || value.isEmpty() ? "&mdash;" : escape(value)) + "</td></tr>\n";
    }

    private static String num(String value) {
        return "<td class=\"num\">" + value + "</td>";
    }

    private static String demoBanner() {
        return "<div class=\"demo\">Demo: fictional Summit Ridge Advisors data. AdviceWorks is played by DayTrader.</div>\n";
    }

    private static String nav(String accountNumber, String current) {
        String query = "?account=" + escape(ScorecardPage.urlEncode(accountNumber));
        return "<nav><a href=\"../scorecard\">Scorecard</a>" + ("summit-ridge".equals(current) ? "<strong>Before: Summit Ridge</strong>"
                : "<a href=\"summit-ridge" + query + "\">Before: Summit Ridge</a>") + " &rarr; "
                + ("adviceworks".equals(current) ? "<strong>After: AdviceWorks</strong>" : "<a href=\"adviceworks" + query + "\">After: AdviceWorks</a>") + "</nav>\n";
    }

    private static final String SHARED_CSS = "header{display:flex;justify-content:space-between;align-items:center;padding:14px 24px;color:#fff}\n"
            + "header .brand{font-size:22px;font-weight:700}\n"
            + "table.facts{width:auto}table.facts th{background:none;width:160px}\n"
            + ".totals{width:420px;margin-left:auto}.totals tr.total td{font-weight:700;border-top:2px solid #1d2433}\n"
            + "nav{margin-bottom:16px}nav strong{margin-right:16px}\n"
            + "td.diff.ok{color:#1f7a3d;font-weight:700}td.diff.bad{color:#b42318;font-weight:700}\n";

    private static final String SRA_CSS = SHARED_CSS + "body.summit-ridge{font-family:Georgia,'Times New Roman',serif;background:#f3f1ea}\n"
            + "header.sra{background:#1e3a2f}\n"
            + "tr.held-out td{background:#fdecea}\n";

    private static final String AW_CSS = SHARED_CSS + "header.aw{background:#c93333}\n";
}
