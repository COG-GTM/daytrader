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

import com.ibm.websphere.samples.daytrader.conversion.ReconciliationReport.Break;
import com.ibm.websphere.samples.daytrader.conversion.ReconciliationReport.HeldOut;
import com.ibm.websphere.samples.daytrader.conversion.ReconciliationReport.Line;
import com.ibm.websphere.samples.daytrader.conversion.ReconciliationReport.Measure;
import com.ibm.websphere.samples.daytrader.conversion.SummitRidgeExport.Row;

/**
 * Reconciliation scorecard: per measure the Summit Ridge source, the part held out as exceptions, what
 * was loaded into AdviceWorks and the difference, followed by any breaks, the held-out exceptions (with
 * operations) and links to each converted client's before/after view. Links are relative to
 * {@code /conversion/scorecard}.
 */
public final class ScorecardPage {

    public static final String OPERATIONS_TICKET_URL = "https://linear.app/cog-gtm/issue/COG-1634";

    private ScorecardPage() {
    }

    public static String render(ReconciliationReport report, SummitRidgeExport export) {
        boolean nothingLoaded = report.getLine(Measure.ACCOUNTS).getLoaded().signum() == 0;
        StringBuilder body = new StringBuilder("<main>\n");
        body.append("<div class=\"demo\">Demo: fictional Summit Ridge Advisors data. AdviceWorks is played by DayTrader.</div>\n");
        body.append("<h1>Summit Ridge &rarr; AdviceWorks reconciliation scorecard</h1>\n");
        body.append("<p class=\"muted\">Source is the Summit Ridge export; loaded is read back from the AdviceWorks tables now. "
                + "Difference = loaded &minus; (source &minus; held out); the target is 0 on every measure.</p>\n");

        String status = report.isReconciled() ? "reconciled" : "not-reconciled";
        body.append("<p id=\"status\" class=\"status ").append(status).append("\">")
                .append(report.isReconciled() ? "RECONCILED" : "NOT RECONCILED").append(" &middot; ").append(report.getBreaks().size())
                .append(report.getBreaks().size() == 1 ? " break" : " breaks").append(" &middot; ").append(report.getHeldOut().size())
                .append(" exceptions held out</p>\n");
        if (nothingLoaded) {
            body.append("<form method=\"post\" action=\"load\" class=\"load\"><p>Nothing from the Summit Ridge export is loaded in AdviceWorks yet.</p>"
                    + "<button type=\"submit\">Load Summit Ridge export</button></form>\n");
        }

        body.append("<table id=\"scorecard\">\n<thead><tr><th>Measure</th><th class=\"num\">Source</th><th class=\"num\">Held out</th>"
                + "<th class=\"num\">Source converted</th><th class=\"num\">Loaded</th><th class=\"num\">Difference</th></tr></thead>\n<tbody>\n");
        for (Line line : report.getLines()) {
            Measure m = line.getMeasure();
            body.append("<tr data-measure=\"").append(m.name()).append("\"><td>").append(m.getLabel()).append("</td>")
                    .append(cell("source", Html.measure(m, line.getSource()))).append(cell("held-out", Html.measure(m, line.getHeldOut())))
                    .append(cell("source-converted", Html.measure(m, line.getSourceConverted()))).append(cell("loaded", Html.measure(m, line.getLoaded())))
                    .append("<td class=\"num diff ").append(line.isBalanced() ? "ok" : "bad").append("\" data-col=\"difference\">")
                    .append(Html.difference(m, line.getDifference())).append("</td></tr>\n");
        }
        body.append("</tbody>\n</table>\n");

        body.append("<h2>Breaks</h2>\n");
        if (report.getBreaks().isEmpty()) {
            body.append("<p id=\"breaks\">None: every converted account matches on cash, and every position on lots (quantity and purchase price), cost basis and market value. Purchase dates are not reconciled.</p>\n");
        } else {
            body.append("<table id=\"breaks\">\n<thead><tr><th>Measure</th><th>Account</th><th>Security</th><th>Detail</th></tr></thead>\n<tbody>\n");
            for (Break b : report.getBreaks()) {
                body.append("<tr><td>").append(b.getMeasure().getLabel()).append("</td><td>").append(escape(b.getAccountNumber())).append("</td><td>")
                        .append(escape(b.getIdentifier())).append("</td><td>").append(escape(b.getDetail())).append("</td></tr>\n");
            }
            body.append("</tbody>\n</table>\n");
        }

        body.append("<h2>Held out for operations</h2>\n<p class=\"muted\">Not loaded and not breaks: these need a decision from operations "
                + "(<a href=\"").append(OPERATIONS_TICKET_URL).append("\">COG-1634</a>). No cost basis is guessed or filled in.</p>\n");
        body.append("<table id=\"held-out\">\n<thead><tr><th>Account</th><th>Security</th><th>Exception</th><th>Detail</th>"
                + "<th class=\"num\">Positions</th><th class=\"num\">Market value</th><th class=\"num\">Cash</th><th>Source row</th></tr></thead>\n<tbody>\n");
        for (HeldOut h : report.getHeldOut()) {
            ConversionException e = h.getException();
            body.append("<tr><td>").append(escape(e.getAccountNumber())).append("</td><td>").append(escape(e.getSymbol())).append("</td><td><code>")
                    .append(e.getCode()).append("</code></td><td>").append(escape(e.getDetail())).append("</td>")
                    .append(cell(null, Html.number(h.getAmount(Measure.POSITIONS)))).append(cell(null, Html.money(h.getAmount(Measure.MARKET_VALUE))))
                    .append(cell(null, Html.money(h.getAmount(Measure.CASH)))).append("<td>").append(escape(e.getSourceLocation())).append("</td></tr>\n");
        }
        body.append("</tbody>\n</table>\n");

        body.append("<h2>Clients: before and after</h2>\n<table id=\"clients\">\n<thead><tr><th>Account</th><th>Registration</th>"
                + "<th>Summit Ridge view</th><th>AdviceWorks view</th></tr></thead>\n<tbody>\n");
        for (Row account : export.getAccounts()) {
            String number = account.get("account_number");
            String query = "?account=" + escape(urlEncode(number));
            body.append("<tr><td>").append(escape(number)).append("</td><td>").append(escape(account.get("registration_name")))
                    .append("</td><td><a href=\"client/summit-ridge").append(query).append("\">Before</a></td><td><a href=\"client/adviceworks").append(query)
                    .append("\">After</a></td></tr>\n");
        }
        body.append("</tbody>\n</table>\n</main>\n");
        return Html.page("Summit Ridge reconciliation scorecard", "scorecard", CSS, body.toString());
    }

    private static String cell(String column, String value) {
        return "<td class=\"num\"" + (column == null ? "" : " data-col=\"" + column + "\"") + ">" + value + "</td>";
    }

    static String urlEncode(String value) {
        try {
            return java.net.URLEncoder.encode(value, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static final String CSS = ".status{display:inline-block;padding:6px 12px;border-radius:4px;font-weight:700;color:#fff}\n"
            + ".status.reconciled{background:#1f7a3d}.status.not-reconciled{background:#b42318}\n"
            + "td.diff.ok{color:#1f7a3d;font-weight:700}td.diff.bad{color:#b42318;font-weight:700}\n"
            + "#scorecard td,#scorecard th{font-size:16px}\n"
            + ".load{background:#fff;border:1px solid #dde1e7;padding:12px;margin:12px 0}\n";
}
