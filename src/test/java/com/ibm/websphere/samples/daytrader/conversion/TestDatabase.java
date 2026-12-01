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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Embedded Derby database created from the application's own schema (dbscripts/derby/Table.ddl). */
final class TestDatabase {

    static final Path DERBY_DDL = Paths.get("src/main/webapp/dbscripts/derby/Table.ddl");

    private TestDatabase() {
    }

    static Connection inMemory(String name) throws SQLException, IOException {
        Connection conn = DriverManager.getConnection("jdbc:derby:memory:" + name + ";create=true");
        createSchema(conn);
        return conn;
    }

    static Connection onDisk(Path directory) throws SQLException, IOException {
        Connection conn = DriverManager.getConnection(url(directory) + ";create=true");
        createSchema(conn);
        return conn;
    }

    /** Connects to an existing on-disk database without touching its schema or data. */
    static Connection open(Path directory) throws SQLException {
        return DriverManager.getConnection(url(directory));
    }

    private static final Pattern CONTROL = Pattern.compile("[\\p{Cc}\\p{Zl}\\p{Zp}\\u202A-\\u202E\\u2066-\\u2069]");

    /** Control characters in a path are shown as '?' so a path cannot rewrite console output. */
    static String printable(String path) {
        return CONTROL.matcher(path).replaceAll("?");
    }

    /** Derby reads ';' in a URL as the start of attributes (e.g. restoreFrom), so a path must not contain one; nor control characters, which would print as console output. */
    static String url(Path directory) {
        String path = directory.toAbsolutePath().toString();
        checkPath(path);
        return "jdbc:derby:" + path;
    }

    /** Checked on the raw string too, before Paths.get, whose own error would echo the path unescaped. */
    static void checkPath(String path) {
        if (path.indexOf(';') >= 0 || CONTROL.matcher(path).find()) {
            throw new IllegalArgumentException("Database path must not contain ';' or control characters: " + printable(path));
        }
    }

    static void drop(String name) {
        try {
            DriverManager.getConnection("jdbc:derby:memory:" + name + ";drop=true").close();
        } catch (SQLException expected) {
            // Derby reports a successful drop as SQLState 08006.
        }
    }

    /** Runs Table.ddl; its leading DROP TABLE statements fail harmlessly on a new database. */
    static void createSchema(Connection conn) throws SQLException, IOException {
        Statement stmt = conn.createStatement();
        try {
            for (String sql : statements(DERBY_DDL)) {
                try {
                    stmt.execute(sql);
                } catch (SQLException e) {
                    if (!sql.toUpperCase().startsWith("DROP TABLE")) {
                        throw e;
                    }
                }
            }
        } finally {
            stmt.close();
        }
    }

    static List<String> statements(Path ddl) throws IOException {
        StringBuilder script = new StringBuilder();
        for (String line : Files.readAllLines(ddl, StandardCharsets.UTF_8)) {
            if (!line.trim().startsWith("#")) {
                script.append(line).append('\n');
            }
        }
        List<String> statements = new ArrayList<String>();
        for (String sql : script.toString().split(";")) {
            if (!sql.trim().isEmpty()) {
                statements.add(sql.trim());
            }
        }
        return statements;
    }
}
