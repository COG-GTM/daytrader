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

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The Summit Ridge Advisors book-of-business export: three CSV files (accounts, holdings, cash)
 * keyed by account_number. Values are kept exactly as exported; typing and validation happen in
 * {@link SummitRidgeFieldMap}.
 */
public final class SummitRidgeExport {

    public static final String ACCOUNTS_FILE = "accounts.csv";
    public static final String HOLDINGS_FILE = "holdings.csv";
    public static final String CASH_FILE = "cash.csv";
    public static final String SAMPLE_RESOURCE_DIR = "/conversion/summit-ridge/";

    private final List<Row> accounts;
    private final List<Row> holdings;
    private final List<Row> cash;

    public SummitRidgeExport(List<Row> accounts, List<Row> holdings, List<Row> cash) {
        this.accounts = Collections.unmodifiableList(new ArrayList<Row>(accounts));
        this.holdings = Collections.unmodifiableList(new ArrayList<Row>(holdings));
        this.cash = Collections.unmodifiableList(new ArrayList<Row>(cash));
    }

    public static SummitRidgeExport read(Reader accounts, Reader holdings, Reader cash) throws IOException {
        return new SummitRidgeExport(readCsv(ACCOUNTS_FILE, accounts), readCsv(HOLDINGS_FILE, holdings), readCsv(CASH_FILE, cash));
    }

    /** Reads the fictional sample export bundled under {@value #SAMPLE_RESOURCE_DIR}. */
    public static SummitRidgeExport readSample() throws IOException {
        try (Reader a = resource(ACCOUNTS_FILE); Reader h = resource(HOLDINGS_FILE); Reader c = resource(CASH_FILE)) {
            return read(a, h, c);
        }
    }

    private static Reader resource(String file) throws IOException {
        InputStream in = SummitRidgeExport.class.getResourceAsStream(SAMPLE_RESOURCE_DIR + file);
        if (in == null) {
            throw new IOException("Missing sample export file " + SAMPLE_RESOURCE_DIR + file);
        }
        return new InputStreamReader(in, StandardCharsets.UTF_8);
    }

    public List<Row> getAccounts() {
        return accounts;
    }

    public List<Row> getHoldings() {
        return holdings;
    }

    public List<Row> getCash() {
        return cash;
    }

    static List<Row> readCsv(String file, Reader reader) throws IOException {
        BufferedReader in = new BufferedReader(reader);
        String headerLine = in.readLine();
        if (headerLine == null) {
            throw new IOException(file + " is empty");
        }
        if (headerLine.startsWith("\uFEFF")) {
            headerLine = headerLine.substring(1);
        }
        List<String> header = parseLine(headerLine);
        List<Row> rows = new ArrayList<Row>();
        String line;
        int lineNumber = 1;
        while ((line = in.readLine()) != null) {
            lineNumber++;
            if (line.trim().isEmpty()) {
                continue;
            }
            int recordLine = lineNumber;
            StringBuilder record = new StringBuilder(line);
            while (hasOpenQuote(record)) {
                String next = in.readLine();
                if (next == null) {
                    throw new IOException(file + " line " + recordLine + ": unterminated quoted field");
                }
                lineNumber++;
                record.append('\n').append(next);
            }
            List<String> values = parseLine(record.toString());
            if (values.size() != header.size()) {
                throw new IOException(file + " line " + recordLine + ": expected " + header.size() + " columns, found " + values.size());
            }
            Map<String, String> fields = new HashMap<String, String>();
            for (int i = 0; i < header.size(); i++) {
                fields.put(header.get(i).trim(), values.get(i).trim());
            }
            rows.add(new Row(file, recordLine, fields));
        }
        return rows;
    }

    private static boolean hasOpenQuote(CharSequence record) {
        int quotes = 0;
        for (int i = 0; i < record.length(); i++) {
            if (record.charAt(i) == '"') {
                quotes++;
            }
        }
        return quotes % 2 != 0;
    }

    static List<String> parseLine(String line) {
        List<String> values = new ArrayList<String>();
        StringBuilder current = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (quoted) {
                if (ch == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    current.append('"');
                    i++;
                } else if (ch == '"') {
                    quoted = false;
                } else {
                    current.append(ch);
                }
            } else if (ch == '"') {
                quoted = true;
            } else if (ch == ',') {
                values.add(current.toString());
                current.setLength(0);
            } else {
                current.append(ch);
            }
        }
        values.add(current.toString());
        return values;
    }

    /** One exported CSV row, with its file and line number for exception reporting. */
    public static final class Row {
        private final String file;
        private final int line;
        private final Map<String, String> fields;

        public Row(String file, int line, Map<String, String> fields) {
            this.file = file;
            this.line = line;
            this.fields = Collections.unmodifiableMap(new HashMap<String, String>(fields));
        }

        /** The trimmed value, or "" when the column is blank or absent. */
        public String get(String column) {
            String value = fields.get(column);
            return value == null ? "" : value;
        }

        public String getFile() {
            return file;
        }

        public int getLine() {
            return line;
        }

        public String location() {
            return file + ":" + line;
        }
    }
}
