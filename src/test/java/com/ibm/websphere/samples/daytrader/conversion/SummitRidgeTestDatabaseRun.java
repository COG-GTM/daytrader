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

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

/**
 * Loads the Summit Ridge sample export into a fresh on-disk Derby test database and prints the counts.
 *
 * <pre>mvn test-compile exec:java -Dexec.classpathScope=test \
 *   -Dexec.mainClass=com.ibm.websphere.samples.daytrader.conversion.SummitRidgeTestDatabaseRun</pre>
 *
 * The database is left at target/summit-ridge-testdb (or the path given as the first argument; a path containing
 * {@code ;}, control characters, line separators or bidi overrides is rejected, see {@link TestDatabase#checkPath}).
 */
public final class SummitRidgeTestDatabaseRun {

    public static void main(String[] args) throws Exception {
        Path directory = Paths.get(args.length > 0 ? args[0] : "target/summit-ridge-testdb");
        if (Files.exists(directory)) {
            throw new IllegalStateException(directory + " already exists; remove it to start from an empty test database");
        }
        ConversionResult result = new SummitRidgeFieldMap().map(SummitRidgeExport.readSample());
        LoadReport report;
        Connection conn = TestDatabase.onDisk(directory);
        try {
            report = new SummitRidgeLoader().load(conn, result);
        } finally {
            conn.close();
            shutdown();
        }
        System.out.println("Summit Ridge -> AdviceWorks test database: " + directory.toAbsolutePath());
        System.out.print(report);
    }

    private static void shutdown() {
        try {
            DriverManager.getConnection("jdbc:derby:;shutdown=true").close();
        } catch (SQLException expected) {
            // Derby reports a clean shutdown as SQLState XJ015.
        }
    }
}
