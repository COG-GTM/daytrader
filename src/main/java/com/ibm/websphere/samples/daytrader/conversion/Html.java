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
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

/** Escaping and exact number formatting shared by the conversion pages. Nothing here rounds. */
final class Html {

    private Html() {
    }

    static String escape(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
            case '<':
                out.append("&lt;");
                break;
            case '>':
                out.append("&gt;");
                break;
            case '&':
                out.append("&amp;");
                break;
            case '"':
                out.append("&quot;");
                break;
            case '\'':
                out.append("&#39;");
                break;
            default:
                out.append(c);
            }
        }
        return out.toString();
    }

    /** Exact dollar amount with thousands separators and at least 2 decimals; null shows as an em dash. */
    static String money(BigDecimal value) {
        if (value == null) {
            return "&mdash;";
        }
        BigDecimal shown = value.stripTrailingZeros();
        if (shown.scale() < SummitRidgeFieldMap.MONEY_SCALE) {
            shown = shown.setScale(SummitRidgeFieldMap.MONEY_SCALE);
        }
        return (shown.signum() < 0 ? "-$" : "$") + grouped(shown.abs(), shown.scale());
    }

    /** Exact count or quantity with thousands separators; null shows as an em dash. */
    static String number(BigDecimal value) {
        if (value == null) {
            return "&mdash;";
        }
        BigDecimal shown = value.stripTrailingZeros();
        if (shown.scale() < 0) {
            shown = shown.setScale(0);
        }
        return (shown.signum() < 0 ? "-" : "") + grouped(shown.abs(), shown.scale());
    }

    static String measure(ReconciliationReport.Measure measure, BigDecimal value) {
        return measure.isMoney() ? money(value) : number(value);
    }

    /** Signed difference: "+" for more loaded than expected, so a break is never mistaken for a match. */
    static String difference(ReconciliationReport.Measure measure, BigDecimal value) {
        String shown = measure(measure, value);
        return value != null && value.signum() > 0 ? "+" + shown : shown;
    }

    private static String grouped(BigDecimal nonNegative, int scale) {
        DecimalFormat format = new DecimalFormat("#,##0", DecimalFormatSymbols.getInstance(Locale.US));
        format.setMinimumFractionDigits(scale);
        format.setMaximumFractionDigits(scale);
        return format.format(nonNegative);
    }

    private static final int DECIMAL_DIGITS_MAX = 32;

    static BigDecimal decimal(String value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        try {
            BigDecimal parsed = new BigDecimal(value);
            // Same digit limit as the field map and reconciler: larger numbers are exceptions, never totalled.
            return parsed.scale() > DECIMAL_DIGITS_MAX || parsed.precision() - parsed.scale() > DECIMAL_DIGITS_MAX ? null : parsed;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static String page(String title, String bodyClass, String css, String body) {
        return "<!DOCTYPE html>\n<html lang=\"en\">\n<head>\n<meta charset=\"UTF-8\">\n<title>" + escape(title) + "</title>\n<style>\n" + BASE_CSS + css
                + "</style>\n</head>\n<body class=\"" + bodyClass + "\">\n" + body + "</body>\n</html>\n";
    }

    private static final String BASE_CSS = "body{font-family:Helvetica,Arial,sans-serif;margin:0;color:#1d2433;background:#f5f6f8}\n"
            + "main{max-width:1100px;margin:0 auto;padding:24px}\n"
            + "table{border-collapse:collapse;width:100%;background:#fff;margin:8px 0 24px}\n"
            + "th,td{padding:8px 10px;border-bottom:1px solid #dde1e7;text-align:left;font-size:14px}\n"
            + "th{background:#eef0f4;font-weight:600}\n"
            + "td.num,th.num{text-align:right;font-variant-numeric:tabular-nums;white-space:nowrap}\n"
            + "h1{font-size:24px;margin:0 0 4px}h2{font-size:18px;margin:24px 0 8px}\n"
            + ".muted{color:#5b6475;font-size:13px}\n"
            + ".demo{background:#fff4ce;border:1px solid #e8d48a;padding:6px 10px;font-size:13px;margin-bottom:16px}\n"
            + "nav a{margin-right:16px}\n";
}
