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

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.ibm.websphere.samples.daytrader.conversion.ConversionException.Code;

/**
 * Operations hand-off for the exceptions {@link SummitRidgeFieldMap} refused to convert: one line per exception
 * with what operations must supply before the record can load. It only describes the gap; it never proposes a
 * value, so nothing in it can be read as a guessed cost basis, symbol or quantity.
 */
public final class ExceptionReport {

    private static final Map<Code, String> CATEGORY = new EnumMap<Code, String>(Code.class);
    private static final Map<Code, String> OPERATIONS_MUST_SUPPLY = new EnumMap<Code, String>(Code.class);

    /** Characters that would otherwise render source text as emphasis, links, HTML or table syntax. */
    /** Symbols visible() writes; a literal one in the source is shown as a code point so it cannot pass for what it marks. */
    private static final String MARKERS = "\u240D\u240A\u2423\u27E6\u27E7";

    private static final String MARKDOWN_ACTIVE = "\\`*_[]<>~|&";

    /** Text that GFM autolinks even when escaped (URLs, and any word containing @); shown as a code span so it is never clickable. */
    /** Renderers such as cmark-gfm stop matching code-span fences past 80 backticks. */
    private static final int MAX_FENCE_RUN = 16;

    private static final Pattern AUTOLINK = Pattern.compile("(?i)(?:https?://|ftp://|www\\.)\\S+|(?<!\\S)\\S*@\\S*");

    static {
        define(Code.MISSING_COST_BASIS, "Missing purchase price",
                "Per-share purchase price (unit cost) for the lot from the prior custodian's cost-basis records.");
        define(Code.COST_BASIS_PRECISION, "Sub-cent cost",
                "The custodian-confirmed per-share purchase price for the lot with no nonzero digits past the cent (trailing zeros such as 61.4800 are fine; the converter reads only unit_cost and will not round it), or a decision on how to carry the lot if its true cost has sub-cent precision.");
        define(Code.MISSING_SYMBOL, "No ticker",
                "The AdviceWorks symbol to carry this security under (identified by the CUSIP and description in the issue; if the CUSIP is blank too, a custodian identifier for it first), or a decision to hold it outside AdviceWorks.");
        define(Code.INVALID_QUANTITY, "Zero or invalid shares",
                "Custodian-confirmed share quantity written with at most 32 digits before and 32 after the decimal point (trailing zeros count), or confirmation the position is closed and should not convert; for an open short, a decision on how to carry it outside AdviceWorks (the converter loads only positive quantities); if the confirmed quantity cannot be stored exactly, a decision on how to carry the position (the converter will not round it).");
        define(Code.ORPHAN_RECORD, "Orphan account",
                "The account record for this account number, the correct account number if it was mis-keyed, or confirmation the account is closed and the record should be dropped.");
        define(Code.ACCOUNT_NOT_CONVERTED, "Account not converted",
                "First resolve its account's accounts.csv exception. This record was not validated while its account was rejected, so after the fix confirm it should load under the corrected account (if the account number changed, change it on this record too; otherwise the record does not follow the account and becomes an orphan, or attaches to whichever account has the old number) and supply whatever any exception it then raises asks for.");
        define(Code.MISSING_CASH, "Missing cash",
                "The account's cash balance as of the export date (a zero balance only if confirmed).");
        define(Code.INVALID_FIELD, "Invalid field",
                "The source-confirmed value for the field named in the issue (e.g. the client's name or address, a text value of at most 250 characters, a valid email, a positive per-share unit cost from the custodian, a numeric price or value with at most 32 digits before and 32 after the decimal point, a real date, an account open date or lot acquired date that is not in the future, a whole-cent amount), or for an optional field (email, market price or market value) confirmation that it is unavailable so it can be left blank; for an amount that exceeds DECIMAL(14,2) (a unit cost, a cash line, or an account's summed cash balance), confirmation of the true amount and a decision on how to hold it outside a single AdviceWorks value, since it will not be truncated; if the custodian confirms a rejected amount as is (a unit cost of zero or less, a cash line with fractional cents), a decision on how to carry it outside AdviceWorks, since it will not load as is. A rejected cash line leaves its account's whole cash balance unset, including its valid lines, until it is corrected. For an account record, if accounts.csv has another record with the same account number, also say which record is authoritative and supply a corrected export that keeps only that record (the converter keeps the first valid one); a record dropped this way needs no corrected value. If the records are different accounts that share a mis-keyed number, instead give each its correct account number and change its cash.csv and holdings.csv rows to match.");
        define(Code.DUPLICATE_ACCOUNT, "Duplicate account",
                "Which accounts.csv record is authoritative for this account number, and a corrected export that keeps only that record (the converter keeps the first valid one). If the records are different accounts that share a mis-keyed number, instead give each its correct account number and change its cash.csv and holdings.csv rows to match.");
    }

    private static void define(Code code, String category, String operationsMustSupply) {
        CATEGORY.put(code, category);
        OPERATIONS_MUST_SUPPLY.put(code, operationsMustSupply);
    }

    private static final List<String> FILE_ORDER = java.util.Arrays.asList("accounts.csv", "cash.csv", "holdings.csv");

    private static final Comparator<ConversionException> BY_SOURCE = new Comparator<ConversionException>() {
        @Override
        public int compare(ConversionException a, ConversionException b) {
            int byFile = Integer.compare(fileRank(a.getSourceLocation()), fileRank(b.getSourceLocation()));
            return byFile != 0 ? byFile : Integer.compare(lineNumber(a.getSourceLocation()), lineNumber(b.getSourceLocation()));
        }
    };

    private static int fileRank(String location) {
        int colon = location == null ? -1 : location.lastIndexOf(':');
        int rank = colon < 0 ? -1 : FILE_ORDER.indexOf(location.substring(0, colon));
        return rank < 0 ? FILE_ORDER.size() : rank;
    }

    private static int lineNumber(String location) {
        int colon = location == null ? -1 : location.lastIndexOf(':');
        try {
            return colon < 0 ? Integer.MAX_VALUE : Integer.parseInt(location.substring(colon + 1));
        } catch (NumberFormatException e) {
            return Integer.MAX_VALUE;
        }
    }

    private final List<ConversionException> exceptions;

    public ExceptionReport(ConversionResult result) {
        this(result.getExceptions());
    }

    public ExceptionReport(List<ConversionException> exceptions) {
        List<ConversionException> ordered = new ArrayList<ConversionException>();
        for (Code code : Code.values()) {
            List<ConversionException> group = new ArrayList<ConversionException>();
            for (ConversionException exception : exceptions) {
                if (exception.getCode() == code) {
                    group.add(exception);
                }
            }
            Collections.sort(group, BY_SOURCE);
            ordered.addAll(group);
        }
        this.exceptions = Collections.unmodifiableList(ordered);
    }

    /** Exceptions grouped by code in {@link Code} order, source order within a code. */
    public List<ConversionException> getExceptions() {
        return exceptions;
    }

    public Map<Code, Integer> countsByCode() {
        Map<Code, Integer> counts = new EnumMap<Code, Integer>(Code.class);
        for (ConversionException exception : exceptions) {
            Integer count = counts.get(exception.getCode());
            counts.put(exception.getCode(), count == null ? 1 : count + 1);
        }
        return counts;
    }

    public static String category(Code code) {
        return CATEGORY.get(code);
    }

    public static String operationsMustSupply(Code code) {
        return OPERATIONS_MUST_SUPPLY.get(code);
    }

    /** Markdown body for the operations ticket. */
    public String toMarkdown() {
        StringBuilder md = new StringBuilder();
        md.append("The Summit Ridge -> AdviceWorks field map raised ").append(exceptions.size())
                .append(exceptions.size() == 1 ? " exception" : " exceptions")
                .append(". None of them has been filled in, defaulted or rounded; the record or value each one names stays out of the load until operations supplies the item below.\n\n");
        if (exceptions.isEmpty()) {
            return md.toString();
        }

        md.append("| Exception | Count |\n|---|---|\n");
        for (Map.Entry<Code, Integer> entry : countsByCode().entrySet()) {
            md.append("| ").append(category(entry.getKey())).append(" (`").append(entry.getKey()).append("`) | ")
                    .append(entry.getValue()).append(" |\n");
        }

        md.append("\n| # | Exception | Account | Security or cash type | Source | Issue | Operations must supply |\n|---|---|---|---|---|---|---|\n");
        int n = 1;
        for (ConversionException exception : exceptions) {
            md.append("| ").append(n++)
                    .append(" | ").append(cell(category(exception.getCode())))
                    .append(" | ").append(cell(exception.getAccountNumber(), true))
                    .append(" | ").append(cell(exception.getSymbol(), true))
                    .append(" | ").append(code(exception.getSourceLocation()))
                    .append(" | ").append(cell(exception.getDetail()))
                    .append(" | ").append(cell(operationsMustSupply(exception.getCode())))
                    .append(" |\n");
        }
        return md.toString();
    }

    private static String cell(String value) {
        return cell(value, false);
    }

    private static String cell(String value, boolean identifier) {
        if (value == null || value.isEmpty()) {
            return "-";
        }
        StringBuilder escaped = new StringBuilder();
        value = visible(value, identifier);
        Matcher link = AUTOLINK.matcher(value);
        int start = 0;
        while (link.find()) {
            escape(value.substring(start, link.start()), escaped);
            escaped.append(literalCodeSpan(link.group()));
            start = link.end();
        }
        escape(value.substring(start), escaped);
        return escaped.toString();
    }

    private static void escape(String text, StringBuilder out) {
        for (char c : text.toCharArray()) {
            if (MARKDOWN_ACTIVE.indexOf(c) >= 0) {
                out.append('\\');
            }
            out.append(c);
        }
    }

    private static String literalCodeSpan(String token) {
        int longestRun = 0;
        int run = 0;
        for (char c : token.toCharArray()) {
            run = c == '`' ? run + 1 : 0;
            longestRun = Math.max(longestRun, run);
        }
        if (longestRun > MAX_FENCE_RUN) {
            token = token.replace("`", "\u27E6U+0060\u27E7");
            longestRun = 0;
        }
        StringBuilder fence = new StringBuilder();
        for (int i = 0; i <= longestRun; i++) {
            fence.append('`');
        }
        String pad = token.startsWith("`") || token.endsWith("`") ? " " : "";
        return fence + pad + token.replace("|", "\\|") + pad + fence;
    }

    /** Shows line breaks, spaces a renderer would collapse, and invisible characters (and, in identifiers, right-to-left ones), so distinct identifiers look distinct. */
    private static String visible(String value, boolean identifier) {
        if (value.equals("-")) {
            return "\u27E6U+002D\u27E7";
        }
        StringBuilder out = new StringBuilder(value.length());
        int i = 0;
        while (i < value.length()) {
            int cp = value.codePointAt(i);
            int next = i + Character.charCount(cp);
            if (cp == '\r') {
                out.append('\u240D');
            } else if (cp == '\n') {
                out.append('\u240A');
            } else if (cp == ' ') {
                boolean collapsible = i == 0 || next == value.length()
                        || value.charAt(i - 1) == ' ' || value.charAt(next) == ' ';
                out.append(collapsible ? '\u2423' : ' ');
            } else if (isInvisible(cp) || (identifier && isRightToLeft(cp)) || MARKERS.indexOf(cp) >= 0) {
                out.append(String.format("\u27E6U+%04X\u27E7", cp));
            } else {
                out.appendCodePoint(cp);
            }
            i = next;
        }
        return out.toString();
    }

    /** Right-to-left characters reorder neighbouring digits, so "A\u05D012" and "A12\u05D0" would display alike. */
    private static boolean isRightToLeft(int cp) {
        byte direction = Character.getDirectionality(cp);
        return direction == Character.DIRECTIONALITY_RIGHT_TO_LEFT
                || direction == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC
                || direction == Character.DIRECTIONALITY_ARABIC_NUMBER;
    }

    private static boolean isInvisible(int cp) {
        if (cp == 0x034F || cp == 0x115F || cp == 0x1160 || cp == 0x17B4 || cp == 0x17B5 || cp == 0x3164 || cp == 0xFFA0
                || (cp >= 0x180B && cp <= 0x180F) || (cp >= 0xFE00 && cp <= 0xFE0F) || (cp >= 0xE0100 && cp <= 0xE01EF)
                || cp == 0x2065 || (cp >= 0xFFF0 && cp <= 0xFFF8) || (cp >= 0xE0000 && cp <= 0xE0FFF)) {
            return true;
        }
        switch (Character.getType(cp)) {
            case Character.FORMAT:
            case Character.CONTROL:
            case Character.SPACE_SEPARATOR:
            case Character.LINE_SEPARATOR:
            case Character.PARAGRAPH_SEPARATOR:
                return true;
            default:
                return false;
        }
    }

    private static String code(String value) {
        if (value == null || value.isEmpty()) {
            return "-";
        }
        return literalCodeSpan(visible(value, true));
    }

    /** Prints the operations report for the bundled sample export. */
    public static void main(String[] args) throws IOException {
        System.out.print(new ExceptionReport(new SummitRidgeFieldMap().map(SummitRidgeExport.readSample())).toMarkdown());
    }
}
