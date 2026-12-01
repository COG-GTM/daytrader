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
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Result of {@link SummitRidgeReconciler#reconcile}: one line per measure (source, held out, source
 * converted, loaded, difference), the record-level breaks behind any difference, and the field-map
 * exceptions that were held out of the load and are reported here instead of counted as breaks.
 */
public final class ReconciliationReport {

    public enum Measure {
        ACCOUNTS("Accounts", false),
        POSITIONS("Positions", false),
        MARKET_VALUE("Market value", true),
        CASH("Cash", true);

        private final String label;
        private final boolean money;

        Measure(String label, boolean money) {
            this.label = label;
            this.money = money;
        }

        public String getLabel() {
            return label;
        }

        public boolean isMoney() {
            return money;
        }

        String format(BigDecimal value) {
            if (value == null) {
                return "n/a";
            }
            if (!money) {
                return value.toPlainString();
            }
            BigDecimal shown = value.stripTrailingZeros();
            if (shown.scale() < SummitRidgeFieldMap.MONEY_SCALE) {
                shown = shown.setScale(SummitRidgeFieldMap.MONEY_SCALE);
            }
            return (shown.signum() < 0 ? "-$" : "$") + shown.abs().toPlainString();
        }
    }

    /** Totals for one measure. Difference is loaded minus source converted; the target is zero. */
    public static final class Line {
        private final Measure measure;
        private final BigDecimal source;
        private final BigDecimal heldOut;
        private final BigDecimal loaded;

        Line(Measure measure, BigDecimal source, BigDecimal heldOut, BigDecimal loaded) {
            this.measure = measure;
            this.source = source;
            this.heldOut = heldOut;
            this.loaded = loaded;
        }

        public Measure getMeasure() {
            return measure;
        }

        /** Everything in the Summit Ridge export. */
        public BigDecimal getSource() {
            return source;
        }

        /** The part of the export held out of the load as field-map exceptions. */
        public BigDecimal getHeldOut() {
            return heldOut;
        }

        /** Source minus held out: what the load should contain. */
        public BigDecimal getSourceConverted() {
            return source.subtract(heldOut);
        }

        /** Read back from the AdviceWorks tables. */
        public BigDecimal getLoaded() {
            return loaded;
        }

        public BigDecimal getDifference() {
            return loaded.subtract(getSourceConverted());
        }

        public boolean isBalanced() {
            return getDifference().signum() == 0;
        }
    }

    /** One record that does not match between the converted source and the load. */
    public static final class Break {
        private final Measure measure;
        private final String accountNumber;
        private final String identifier;
        private final String detail;

        Break(Measure measure, String accountNumber, String identifier, String detail) {
            this.measure = measure;
            this.accountNumber = accountNumber;
            this.identifier = identifier;
            this.detail = detail;
        }

        public Measure getMeasure() {
            return measure;
        }

        public String getAccountNumber() {
            return accountNumber;
        }

        /** Symbol for a position break, empty for account and cash breaks. */
        public String getIdentifier() {
            return identifier;
        }

        public String getDetail() {
            return detail;
        }

        @Override
        public String toString() {
            return printable(measure + " " + accountNumber + (identifier.isEmpty() ? "" : " " + identifier) + ": " + detail);
        }
    }

    /** A field-map exception and the source amounts it kept out of the load (zero when it held out nothing). */
    public static final class HeldOut {
        private final ConversionException exception;
        private final Map<Measure, BigDecimal> amounts = new EnumMap<Measure, BigDecimal>(Measure.class);

        HeldOut(ConversionException exception) {
            this.exception = exception;
            for (Measure measure : Measure.values()) {
                amounts.put(measure, BigDecimal.ZERO);
            }
        }

        void add(Measure measure, BigDecimal amount) {
            if (amount != null) {
                amounts.put(measure, amounts.get(measure).add(amount));
            }
        }

        public ConversionException getException() {
            return exception;
        }

        public BigDecimal getAmount(Measure measure) {
            return amounts.get(measure);
        }
    }

    private final Map<Measure, Line> lines;
    private final List<Break> breaks;
    private final List<HeldOut> heldOut;

    ReconciliationReport(Map<Measure, Line> lines, List<Break> breaks, List<HeldOut> heldOut) {
        this.lines = Collections.unmodifiableMap(new EnumMap<Measure, Line>(lines));
        this.breaks = Collections.unmodifiableList(new ArrayList<Break>(breaks));
        this.heldOut = Collections.unmodifiableList(new ArrayList<HeldOut>(heldOut));
    }

    public Line getLine(Measure measure) {
        return lines.get(measure);
    }

    public List<Line> getLines() {
        return new ArrayList<Line>(lines.values());
    }

    public List<Break> getBreaks() {
        return breaks;
    }

    public List<Break> getBreaks(Measure measure) {
        List<Break> matching = new ArrayList<Break>();
        for (Break b : breaks) {
            if (b.getMeasure() == measure) {
                matching.add(b);
            }
        }
        return matching;
    }

    public List<HeldOut> getHeldOut() {
        return heldOut;
    }

    /** True when every measure differs by zero and no record breaks (totals can net out; records cannot). */
    public boolean isReconciled() {
        for (Line line : lines.values()) {
            if (!line.isBalanced()) {
                return false;
            }
        }
        return breaks.isEmpty();
    }

    @Override
    public String toString() {
        StringBuilder text = new StringBuilder();
        text.append(isReconciled() ? "RECONCILED" : "NOT RECONCILED").append(": ").append(breaks.size()).append(" breaks, ")
                .append(heldOut.size()).append(" exceptions held out\n\n");
        text.append("| Measure | Source | Held out (exceptions) | Source converted | Loaded | Difference |\n");
        text.append("|---|---:|---:|---:|---:|---:|\n");
        for (Line line : lines.values()) {
            Measure m = line.getMeasure();
            text.append("| ").append(m.getLabel()).append(" | ").append(m.format(line.getSource())).append(" | ").append(m.format(line.getHeldOut()))
                    .append(" | ").append(m.format(line.getSourceConverted())).append(" | ").append(m.format(line.getLoaded())).append(" | ")
                    .append(m.format(line.getDifference())).append(" |\n");
        }
        if (!breaks.isEmpty()) {
            text.append("\nBreaks:\n");
            for (Break b : breaks) {
                text.append("  ").append(markdown(b.toString())).append('\n');
            }
        }
        text.append("\nExceptions held out (not breaks):\n\n");
        text.append("| Account | Security | Code | Accounts | Positions | Market value | Cash | Source | Reason |\n");
        text.append("|---|---|---|---:|---:|---:|---:|---|---|\n");
        for (HeldOut h : heldOut) {
            ConversionException e = h.getException();
            text.append("| ").append(cell(e.getAccountNumber())).append(" | ").append(cell(e.getSymbol())).append(" | ").append(e.getCode()).append(" | ")
                    .append(Measure.ACCOUNTS.format(h.getAmount(Measure.ACCOUNTS))).append(" | ")
                    .append(Measure.POSITIONS.format(h.getAmount(Measure.POSITIONS))).append(" | ")
                    .append(Measure.MARKET_VALUE.format(h.getAmount(Measure.MARKET_VALUE))).append(" | ")
                    .append(Measure.CASH.format(h.getAmount(Measure.CASH))).append(" | ").append(cell(e.getSourceLocation())).append(" | ")
                    .append(cell(e.getDetail())).append(" |\n");
        }
        return text.toString();
    }

    /** Export values can hold pipes or line breaks; escape them so each exception stays one Markdown row. */
    private static String cell(String value) {
        return value == null ? "" : markdown(value.replaceAll("[\r\n]+", " "));
    }

    /**
     * Escapes Markdown link, image and HTML syntax (and pipes) so exported or loaded text renders as text, and defangs
     * URLs and emails ("[:]//", "www[.]", "[@]") so autolinking viewers do not make them clickable.
     */
    private static String markdown(String value) {
        String defanged = value.replace("://", "[:]//").replace("@", "[@]").replaceAll("(?i)www\\.", "www[.]");
        return printable(defanged.replaceAll("([\\\\\\[\\]()<>`!|])", "\\\\$1"));
    }

    /** Loaded or exported values can hold terminal control characters; show them as '?' so they cannot rewrite the report. */
    private static String printable(String value) {
        return value.replaceAll("[\\p{Cc}\\p{Zl}\\p{Zp}\\u202A-\\u202E\\u2066-\\u2069]", "?");
    }
}
