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
        StringBuilder text = new StringBuilder();
        char[] buffer = new char[8192];
        int n;
        while ((n = reader.read(buffer)) != -1) {
            text.append(buffer, 0, n);
        }
        if (text.length() > 0 && text.charAt(0) == '\uFEFF') {
            text.deleteCharAt(0);
        }
        List<Record> records = parseRecords(file, text);
        if (records.isEmpty()) {
            throw new IOException(file + " is empty");
        }
        List<String> header = records.get(0).values;
        List<Row> rows = new ArrayList<Row>();
        for (Record record : records.subList(1, records.size())) {
            if (record.values.size() != header.size()) {
                throw new IOException(file + " line " + record.line + ": expected " + header.size() + " columns, found " + record.values.size());
            }
            Map<String, String> fields = new HashMap<String, String>();
            for (int i = 0; i < header.size(); i++) {
                fields.put(header.get(i).trim(), record.values.get(i).trim());
            }
            rows.add(new Row(file, record.line, fields));
        }
        return rows;
    }

    static List<String> parseLine(String line) throws IOException {
        List<Record> records = parseRecords("line", line);
        return records.isEmpty() ? new ArrayList<String>() : records.get(0).values;
    }

    /**
     * RFC 4180 parsing: a quote may only open a field, and quoted fields keep embedded line breaks
     * exactly. A stray quote fails the file instead of silently joining rows. Blank lines are skipped.
     */
    private static List<Record> parseRecords(String file, CharSequence text) throws IOException {
        List<Record> records = new ArrayList<Record>();
        int pos = 0;
        int line = 1;
        int length = text.length();
        while (pos < length) {
            int recordLine = line;
            List<String> values = new ArrayList<String>();
            StringBuilder current = new StringBuilder();
            boolean quoted = false;
            boolean closed = false;
            boolean endOfRecord = false;
            while (pos < length && !endOfRecord) {
                char ch = text.charAt(pos++);
                if (quoted) {
                    if (ch == '"' && pos < length && text.charAt(pos) == '"') {
                        current.append('"');
                        pos++;
                    } else if (ch == '"') {
                        quoted = false;
                        closed = true;
                    } else {
                        if (ch == '\n' || (ch == '\r' && (pos >= length || text.charAt(pos) != '\n'))) {
                            line++;
                        }
                        current.append(ch);
                    }
                } else if (ch == ',') {
                    values.add(current.toString());
                    current.setLength(0);
                    closed = false;
                } else if (ch == '\r' || ch == '\n') {
                    if (ch == '\r' && pos < length && text.charAt(pos) == '\n') {
                        pos++;
                    }
                    line++;
                    endOfRecord = true;
                } else if (closed && !Character.isWhitespace(ch)) {
                    throw new IOException(file + " line " + recordLine + ": unexpected '" + ch + "' after a closing quote");
                } else if (ch == '"') {
                    if (closed || current.toString().trim().length() > 0) {
                        throw new IOException(file + " line " + recordLine + ": unescaped quote inside a field");
                    }
                    current.setLength(0);
                    quoted = true;
                } else if (!closed) {
                    current.append(ch);
                }
            }
            if (quoted) {
                throw new IOException(file + " line " + recordLine + ": unterminated quoted field");
            }
            values.add(current.toString());
            if (values.size() == 1 && values.get(0).trim().isEmpty()) {
                continue;
            }
            records.add(new Record(recordLine, values));
        }
        return records;
    }

    private static final class Record {
        private final int line;
        private final List<String> values;

        private Record(int line, List<String> values) {
            this.line = line;
            this.values = values;
        }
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
