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
 * Reconciles the Summit Ridge sample export against the on-disk Derby test database and prints the result.
 *
 * <pre>mvn test-compile exec:java -Dexec.classpathScope=test \
 *   -Dexec.mainClass=com.ibm.websphere.samples.daytrader.conversion.SummitRidgeReconciliationRun</pre>
 *
 * Reconciles the database {@link SummitRidgeTestDatabaseRun} left at target/summit-ridge-testdb (or the
 * path given as the first argument). If the default path does not exist yet, loads the sample export into an
 * in-memory database instead, leaving the path free for {@link SummitRidgeTestDatabaseRun}; a path given as an
 * argument must exist.
 * The database is treated as holding only this conversion, so any other account, profile or orphan holding is a
 * break; pass {@code --shared} (before or after the path) to check only the export's accounts instead.
 * Exits with status 1 when the reconciliation does not balance.
 */
public final class SummitRidgeReconciliationRun {

    public static void main(String[] args) throws Exception {
        boolean shared = false;
        String path = null;
        for (String arg : args) {
            if ("--shared".equals(arg)) {
                shared = true;
            } else if (path == null) {
                TestDatabase.checkPath(arg);
                path = arg;
            } else {
                throw new IllegalArgumentException("usage: SummitRidgeReconciliationRun [--shared] [database path]");
            }
        }
        boolean explicit = path != null;
        Path directory = Paths.get(explicit ? path : "target/summit-ridge-testdb");
        SummitRidgeExport export = SummitRidgeExport.readSample();
        ConversionResult result = new SummitRidgeFieldMap().map(export);
        ReconciliationReport report;
        if (!Files.exists(directory) && !Files.notExists(directory)) {
            throw new IllegalStateException("Cannot check whether " + TestDatabase.printable(directory.toString()) + " exists");
        }
        boolean loadedNow = Files.notExists(directory);
        if (loadedNow && explicit) {
            throw new IllegalStateException(directory + " does not exist; nothing to reconcile");
        }
        Connection conn = loadedNow ? TestDatabase.inMemory("summit-ridge-reconciliation") : TestDatabase.open(directory);
        try {
            if (loadedNow) {
                new SummitRidgeLoader().load(conn, result);
            }
            report = new SummitRidgeReconciler().reconcile(conn, export, result, !shared);
        } finally {
            conn.close();
            shutdown();
        }
        System.out.println("Summit Ridge -> AdviceWorks reconciliation: "
                + (loadedNow ? "in-memory database loaded now (no " + directory + ")" : directory.toAbsolutePath().toString()));
        System.out.print(report);
        if (!report.isReconciled()) {
            System.exit(1);
        }
    }

    private static void shutdown() {
        try {
            DriverManager.getConnection("jdbc:derby:;shutdown=true").close();
        } catch (SQLException expected) {
            // Derby reports a clean shutdown as SQLState XJ015.
        }
    }
}
