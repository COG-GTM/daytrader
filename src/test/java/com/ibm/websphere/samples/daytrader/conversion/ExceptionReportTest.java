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
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.ibm.websphere.samples.daytrader.conversion.ConversionException.Code;

class ExceptionReportTest {

    private static ExceptionReport report;
    private static String markdown;

    @BeforeAll
    static void buildSampleReport() throws IOException {
        report = new ExceptionReport(new SummitRidgeFieldMap().map(SummitRidgeExport.readSample()));
        markdown = report.toMarkdown();
    }

    @Test
    void sampleReportHasSevenExceptionsByCategory() {
        Map<Code, Integer> expected = new LinkedHashMap<Code, Integer>();
        expected.put(Code.MISSING_COST_BASIS, 2);
        expected.put(Code.COST_BASIS_PRECISION, 1);
        expected.put(Code.MISSING_SYMBOL, 2);
        expected.put(Code.INVALID_QUANTITY, 1);
        expected.put(Code.ORPHAN_RECORD, 1);
        assertEquals(expected, report.countsByCode());
        assertEquals(7, report.getExceptions().size());
    }

    @Test
    void exceptionsAreGroupedByCodeInSourceOrder() {
        List<String> keys = new ArrayList<String>();
        for (ConversionException e : report.getExceptions()) {
            keys.add(e.getAccountNumber() + " " + e.getSymbol());
        }
        assertEquals(Arrays.asList("SRA-100215 VTI", "SRA-100340 BRK.B", "SRA-100215 WMT", "SRA-100512 912828YK0", "SRA-100512 G9T00X100",
                "SRA-100477 TSLA", "SRA-100999 XOM"), keys);
    }

    @Test
    void everyCodeSaysWhatOperationsMustSupply() {
        for (Code code : Code.values()) {
            assertNotNull(ExceptionReport.category(code), code.name());
            assertNotNull(ExceptionReport.operationsMustSupply(code), code.name());
        }
    }

    @Test
    void markdownListsEachExceptionWithWhatOperationsMustSupply() {
        assertTrue(markdown.startsWith("The Summit Ridge -> AdviceWorks field map raised 7 exceptions."));
        for (ConversionException e : report.getExceptions()) {
            String row = rowFor(e.getSourceLocation());
            assertTrue(row.contains("| " + e.getAccountNumber() + " |"), row);
            assertTrue(row.contains(ExceptionReport.category(e.getCode())), row);
            assertTrue(row.endsWith("| " + ExceptionReport.operationsMustSupply(e.getCode()).replace("_", "\\_") + " |"), row);
        }
        assertTrue(markdown.contains("| Missing purchase price (`MISSING_COST_BASIS`) | 2 |"));
        assertTrue(markdown.contains("| Orphan account (`ORPHAN_RECORD`) | 1 |"));
    }

    @Test
    void reportNeverProposesACostBasis() {
        assertTrue(rowFor("holdings.csv:8").contains("unit\\_cost is blank"));
        assertTrue(rowFor("holdings.csv:11").contains("unit\\_cost is blank"));
        assertFalse(rowFor("holdings.csv:8").contains("188.40"), "must not borrow VTI cost from another account");
        assertTrue(rowFor("holdings.csv:10").contains("unit\\_cost 61.4837 has more than 2 decimals"));
        assertFalse(markdown.contains("61.48 "), "must not show a rounded cost");
        assertTrue(ExceptionReport.operationsMustSupply(Code.COST_BASIS_PRECISION).contains("trailing zeros such as 61.4800 are fine"));
        assertFalse(ExceptionReport.operationsMustSupply(Code.COST_BASIS_PRECISION).contains("total cost"),
                "the field map reads only per-share unit_cost");
        assertTrue(ExceptionReport.operationsMustSupply(Code.INVALID_QUANTITY).contains("cannot be stored exactly"));
        assertTrue(ExceptionReport.operationsMustSupply(Code.INVALID_QUANTITY).contains("trailing zeros count"));
        assertTrue(ExceptionReport.operationsMustSupply(Code.INVALID_QUANTITY).contains("for an open short"));
    }

    @Test
    void recordsOfRejectedAccountsAndOversizedMoneyGetTheirOwnGuidance() {
        ConversionException notConverted = new ConversionException(Code.ACCOUNT_NOT_CONVERTED, "SRA-2", "cash.csv:3", "",
                "cash line for an account that was rejected; see its accounts.csv exception");
        ConversionException oversized = new ConversionException(Code.INVALID_FIELD, "SRA-3", "cash.csv:4", "",
                "amount 123456789012345.00 exceeds DECIMAL(14,2)");
        String md = new ExceptionReport(Arrays.asList(oversized, notConverted)).toMarkdown();
        assertTrue(md.indexOf("`cash.csv:3`") < md.indexOf("`cash.csv:4`"), "ACCOUNT_NOT_CONVERTED groups before INVALID_FIELD");
        assertTrue(md.contains("| Account not converted (`ACCOUNT_NOT_CONVERTED`) | 1 |"), md);
        assertTrue(md.contains("| Account | Security or cash type |"), md);
        assertTrue(ExceptionReport.operationsMustSupply(Code.ACCOUNT_NOT_CONVERTED).contains("not validated"));
        assertTrue(ExceptionReport.operationsMustSupply(Code.ACCOUNT_NOT_CONVERTED).contains("change it on this record too"));
        assertTrue(ExceptionReport.operationsMustSupply(Code.ACCOUNT_NOT_CONVERTED).contains("attaches to whichever account has the old number"));
        assertTrue(md.contains("First resolve its account's accounts.csv exception"), md);
        assertTrue(md.contains("will not be truncated"), md);
        assertTrue(ExceptionReport.operationsMustSupply(Code.DUPLICATE_ACCOUNT).contains("corrected export that keeps only that record"));
        assertTrue(ExceptionReport.operationsMustSupply(Code.MISSING_SYMBOL).contains("if the CUSIP is blank too"));
        String invalidField = ExceptionReport.operationsMustSupply(Code.INVALID_FIELD);
        assertTrue(invalidField.contains("name or address") && invalidField.contains("valid email")
                && invalidField.contains("positive per-share unit cost from the custodian")
                && invalidField.contains("open date or lot acquired date that is not in the future")
                && invalidField.contains("at most 250 characters")
                && invalidField.contains("whole cash balance unset")
                && invalidField.contains("which record is authoritative") && invalidField.contains("confirmation that it is unavailable so it can be left blank") && invalidField.contains("corrected export that keeps only that record") && invalidField.contains("needs no corrected value") && invalidField.contains("confirms a rejected amount as is") && invalidField.contains("different accounts that share a mis-keyed number")
                && ExceptionReport.operationsMustSupply(Code.DUPLICATE_ACCOUNT).contains("give each its correct account number") && invalidField.contains("at most 32 digits before and 32 after the decimal point"), invalidField);
        assertFalse(md.contains("99999999999999.99"), "must not cap an oversized amount");
    }

    @Test
    void cellsEscapePipesAndShowNewlines() {
        ConversionException e = new ConversionException(Code.INVALID_FIELD, "SRA-1", "holdings.csv:2", "", "bad | value\nhere");
        String md = new ExceptionReport(Collections.singletonList(e)).toMarkdown();
        assertTrue(md.contains("| SRA-1 | - | `holdings.csv:2` | bad \\| value\u240Ahere |"), md);
        assertTrue(md.contains("raised 1 exception."));
    }

    @Test
    void sourceTextCannotRenderAsMarkdown() {
        ConversionException e = new ConversionException(Code.MISSING_SYMBOL, "_SRA-2_", "holdings.csv:3", "*X*",
                "no ticker for CUSIP 1 ([verify here](http://evil.example) <b>now</b> ~~x~~ `y` \\)");
        String md = new ExceptionReport(Collections.singletonList(e)).toMarkdown();
        assertTrue(md.contains("| \\_SRA-2\\_ | \\*X\\* | `holdings.csv:3` |"), md);
        assertTrue(md.contains("(\\[verify here\\](`http://evil.example)` \\<b\\>now\\</b\\> \\~\\~x\\~\\~ \\`y\\` \\\\)"), md);
    }

    @Test
    void characterReferencesRenderLiterally() {
        ConversionException e = new ConversionException(Code.ORPHAN_RECORD, "SRA-&#49;00101", "holdings.csv:9", "", "R&amp;D");
        String md = new ExceptionReport(Collections.singletonList(e)).toMarkdown();
        assertTrue(md.contains("| SRA-\\&#49;00101 |") && md.contains("R\\&amp;D"), md);
    }

    @Test
    void longWordsRenderInLinearTime() {
        StringBuilder word = new StringBuilder();
        for (int i = 0; i < 200000; i++) {
            word.append('a');
        }
        ConversionException e = new ConversionException(Code.MISSING_SYMBOL, "SRA-4", "holdings.csv:5", "", word.toString());
        String md = assertTimeoutPreemptively(Duration.ofSeconds(2),
                () -> new ExceptionReport(Collections.singletonList(e)).toMarkdown());
        assertTrue(md.contains(word));
    }

    @Test
    void bidiControlsAreShownNotApplied() {
        ConversionException e = new ConversionException(Code.ORPHAN_RECORD, "SRA-\u202E101", "cash.csv:2", "", "no account");
        String md = new ExceptionReport(Collections.singletonList(e)).toMarkdown();
        assertTrue(md.contains("| SRA-\u27E6U+202E\u27E7101 |") && md.indexOf('\u202E') < 0, md);
        ConversionException spans = new ConversionException(Code.INVALID_FIELD, "SRA-1", "accounts.csv:\u20682", "",
                "email 'a\u202E@b.com' see https://x.\u2067com");
        String spanMd = new ExceptionReport(Collections.singletonList(spans)).toMarkdown();
        assertTrue(spanMd.contains("\u27E6U+202E\u27E7") && spanMd.contains("\u27E6U+2067\u27E7") && spanMd.contains("\u27E6U+2068\u27E7")
                && spanMd.indexOf('\u202E') < 0 && spanMd.indexOf('\u2067') < 0 && spanMd.indexOf('\u2068') < 0, spanMd);
    }

    @Test
    void exceptionsWithinACodeFollowSourceFileAndLine() {
        List<ConversionException> rows = Arrays.asList(
                new ConversionException(Code.INVALID_FIELD, "SRA-5", "holdings.csv:3", "VTI", "price"),
                new ConversionException(Code.INVALID_FIELD, "SRA-5", "accounts.csv:5", "", "name"),
                new ConversionException(Code.INVALID_FIELD, "SRA-10", "accounts.csv:10", "", "email"),
                new ConversionException(Code.INVALID_FIELD, "SRA-2", "accounts.csv:2", "", "cash total"));
        List<ConversionException> ordered = new ExceptionReport(rows).getExceptions();
        assertEquals(Arrays.asList("accounts.csv:2", "accounts.csv:5", "accounts.csv:10", "holdings.csv:3"),
                Arrays.asList(ordered.get(0).getSourceLocation(), ordered.get(1).getSourceLocation(),
                        ordered.get(2).getSourceLocation(), ordered.get(3).getSourceLocation()));
    }

    @Test
    void literalDashIsDistinctFromBlank() {
        List<ConversionException> rows = Arrays.asList(
                new ConversionException(Code.ORPHAN_RECORD, "-", "cash.csv:2", "-", "no account"),
                new ConversionException(Code.ORPHAN_RECORD, "", "cash.csv:3", "", "no account"));
        String md = new ExceptionReport(rows).toMarkdown();
        assertTrue(md.contains("| \u27E6U+002D\u27E7 | \u27E6U+002D\u27E7 | `cash.csv:2` |")
                && md.contains("| - | - | `cash.csv:3` |"), md);
    }

    @Test
    void sourceLocationKeepsBackticks() {
        List<ConversionException> rows = Arrays.asList(
                new ConversionException(Code.ORPHAN_RECORD, "SRA-1", "a`b.csv:2", "", "no account"),
                new ConversionException(Code.ORPHAN_RECORD, "SRA-1", "a'b.csv:2", "", "no account"));
        String md = new ExceptionReport(rows).toMarkdown();
        assertTrue(md.contains("| ``a`b.csv:2`` |") && md.contains("| `a'b.csv:2` |"), md);
    }

    @Test
    void rightToLeftLettersCannotReorderAccountDigits() {
        String md = new ExceptionReport(Arrays.asList(
                new ConversionException(Code.ORPHAN_RECORD, "SRA-\u05D012", "cash.csv:2", "", "no account"),
                new ConversionException(Code.ORPHAN_RECORD, "SRA-12\u05D0", "cash.csv:3", "", "no account"),
                new ConversionException(Code.ORPHAN_RECORD, "SRA-\u0661\u0662", "cash.csv:4", "", "no account"),
                new ConversionException(Code.MISSING_SYMBOL, "SRA-\u062812", "holdings.csv:5", "G9T00X100",
                        "no ticker for CUSIP G9T00X100 (\u0635\u0646\u062F\u0648\u0642 \u05E7\u05E8\u05DF)"))).toMarkdown();
        assertTrue(md.contains("| SRA-\u27E6U+05D0\u27E712 |") && md.contains("| SRA-12\u27E6U+05D0\u27E7 |")
                && md.contains("| SRA-\u27E6U+0661\u27E7\u27E6U+0662\u27E7 |")
                && md.contains("| SRA-\u27E6U+0628\u27E712 |"), md);
        assertTrue(md.contains("(\u0635\u0646\u062F\u0648\u0642 \u05E7\u05E8\u05DF)"), "descriptions stay readable");
    }

    @Test
    void longBacktickRunsCannotBreakOutOfACodeSpan() {
        StringBuilder ticks = new StringBuilder();
        for (int i = 0; i < 80; i++) {
            ticks.append('`');
        }
        String md = new ExceptionReport(Arrays.asList(new ConversionException(Code.MISSING_SYMBOL, "SRA-1",
                "holdings.csv:2", "X", "see " + ticks + "@evil.example"))).toMarkdown();
        assertTrue(md.contains("\u27E6U+0060\u27E7@evil.example") && !md.contains("`````````````````"), md);
    }

    @Test
    void lookalikeAccountNumbersRenderDistinctly() {
        List<ConversionException> rows = Arrays.asList(
                new ConversionException(Code.ORPHAN_RECORD, "SRA 1", "cash.csv:2", "", "no account"),
                new ConversionException(Code.ORPHAN_RECORD, "SRA  1", "cash.csv:3", "", "no account"),
                new ConversionException(Code.ORPHAN_RECORD, "SRA\u200B1", "cash.csv:4", "", "no account"),
                new ConversionException(Code.ORPHAN_RECORD, "SRA\u00A01", "cash.csv:5", "", "no account"),
                new ConversionException(Code.ORPHAN_RECORD, " SRA1", "cash.csv:6", "", "no account"));
        String md = new ExceptionReport(rows).toMarkdown();
        assertTrue(md.contains("| SRA 1 |") && md.contains("| SRA\u2423\u24231 |")
                && md.contains("| SRA\u27E6U+200B\u27E71 |") && md.contains("| SRA\u27E6U+00A0\u27E71 |")
                && md.contains("| \u2423SRA1 |"), md);
        assertTrue(md.indexOf('\u200B') < 0 && md.indexOf('\u00A0') < 0, md);
        List<ConversionException> forged = Arrays.asList(
                new ConversionException(Code.ORPHAN_RECORD, "SRA\u200B1", "cash.csv:2", "", "no account"),
                new ConversionException(Code.ORPHAN_RECORD, "SRA\u27E6U+200B\u27E71", "cash.csv:3", "", "no account"),
                new ConversionException(Code.ORPHAN_RECORD, "SRA\u24231", "cash.csv:4", "", "no account"),
                new ConversionException(Code.ORPHAN_RECORD, "SRA\u034F1", "cash.csv:5", "", "no account"),
                new ConversionException(Code.ORPHAN_RECORD, "SRA\u20651", "cash.csv:6", "", "no account"),
                new ConversionException(Code.ORPHAN_RECORD, "SRA\uD83E\uDEE01", "cash.csv:7", "", "no account"));
        String forgedMd = new ExceptionReport(forged).toMarkdown();
        assertTrue(forgedMd.contains("| SRA\u27E6U+27E6\u27E7U+200B\u27E6U+27E7\u27E71 |")
                && forgedMd.contains("| SRA\u27E6U+2423\u27E71 |") && forgedMd.contains("| SRA\u27E6U+034F\u27E71 |") && forgedMd.contains("| SRA\u27E6U+2065\u27E71 |") && forgedMd.contains("| SRA\uD83E\uDEE01 |"), forgedMd);
    }

    @Test
    void bareLinksAndEmailsAreNeverClickable() {
        ConversionException e = new ConversionException(Code.MISSING_SYMBOL, "SRA-4", "holdings.csv:5", "",
                "no ticker for CUSIP 2 (see www.evil.example or https://evil.example/a|b or ops@evil.example or a@x.com+b@evil.example or http://x/`y`)");
        String md = new ExceptionReport(Collections.singletonList(e)).toMarkdown();
        assertTrue(md.contains("see `www.evil.example` or `https://evil.example/a\\|b` or `ops@evil.example` or `a@x.com+b@evil.example` or ``http://x/`y`)``"), md);
    }

    @Test
    void emptyReportSaysNothingWasHeldBack() {
        String md = new ExceptionReport(Collections.<ConversionException>emptyList()).toMarkdown();
        assertTrue(md.startsWith("The Summit Ridge -> AdviceWorks field map raised 0 exceptions."));
        assertFalse(md.contains("|"));
    }

    @Test
    void committedReportMatchesGeneratedReport() throws IOException {
        String committed = new String(Files.readAllBytes(Paths.get("docs/conversion/summit-ridge-exceptions.md")), StandardCharsets.UTF_8).replace("\r\n", "\n");
        assertTrue(committed.endsWith(markdown), "regenerate docs/conversion/summit-ridge-exceptions.md with ExceptionReport.main");
        String preamble = committed.substring(0, committed.length() - markdown.length());
        assertTrue(preamble.startsWith("# Summit Ridge conversion exceptions for operations\n")
                && preamble.contains("Regenerate with:")
                && preamble.contains("com.ibm.websphere.samples.daytrader.conversion.ExceptionReport"),
                "the report must keep its title and regeneration instructions");
        assertTrue(preamble.endsWith("\n\n<!-- generated report below -->\n"),
                "the regeneration command keeps everything through the generated-report marker");
        assertFalse(preamble.contains("field map raised") || preamble.contains("\n|"),
                "only the title and regeneration instructions may precede the generated report");
        assertFalse(hasOpenFence(preamble), "every code fence before the generated report must be closed");
        assertTrue(hasOpenFence("```bash\nmvn test\n```bash\n"), "a labeled fence does not close a block");
        assertTrue(hasOpenFence("````\nmvn test\n```\n"), "a shorter fence does not close a block");
        assertTrue(hasOpenFence("~~~\nmvn test\n```\n") && hasOpenFence("   ```\nmvn test\n"),
                "tilde and indented fences open blocks too");
        assertFalse(hasOpenFence("~~~ bash\nmvn test\n  ~~~~\n"), "a longer, indented closer of the same kind closes a block");
    }

    /** CommonMark fenced code blocks: up to 3 spaces of indent, 3+ backticks or tildes, closed by a bare run of the same at least as long. */
    private static boolean hasOpenFence(String text) {
        char openChar = 0;
        int openLength = 0;
        for (String line : text.split("\n", -1)) {
            int indent = 0;
            while (indent < line.length() && indent < 4 && line.charAt(indent) == ' ') {
                indent++;
            }
            if (indent > 3 || indent == line.length()) {
                continue;
            }
            char c = line.charAt(indent);
            int run = indent;
            while (run < line.length() && line.charAt(run) == c) {
                run++;
            }
            int length = run - indent;
            String rest = line.substring(run);
            if ((c != '`' && c != '~') || length < 3) {
                continue;
            }
            if (openLength == 0 && !(c == '`' && rest.indexOf('`') >= 0)) {
                openChar = c;
                openLength = length;
            } else if (openLength > 0 && c == openChar && length >= openLength && rest.trim().isEmpty()) {
                openLength = 0;
            }
        }
        return openLength > 0;
    }

    private static String rowFor(String sourceLocation) {
        for (String line : markdown.split("\n")) {
            if (line.contains("`" + sourceLocation + "`")) {
                return line;
            }
        }
        throw new AssertionError("no row for " + sourceLocation);
    }
}
