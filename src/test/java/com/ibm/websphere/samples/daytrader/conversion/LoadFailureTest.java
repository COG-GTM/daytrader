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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.sql.SQLException;

import org.junit.jupiter.api.Test;

class LoadFailureTest {

    @Test
    void loadRefusalIsAConflict() {
        assertTrue(LoadFailure.isConflict(
                new SQLException("Refusing to load: account numbers already in ACCOUNTPROFILEEJB [SRA-100101]"), () -> fail("not consulted")));
    }

    @Test
    void duplicateKeyIsAConflictOnlyWhenTheSampleIsLoaded() {
        SQLException duplicate = new SQLException("duplicate key", "23505");
        assertTrue(LoadFailure.isConflict(duplicate, () -> true));
        assertFalse(LoadFailure.isConflict(duplicate, () -> false));
    }

    @Test
    void otherDatabaseFailuresAreNotConflicts() {
        assertFalse(LoadFailure.isConflict(new SQLException("Table/View 'KEYGENEJB' does not exist.", "42X05"), () -> fail("not consulted")));
        assertFalse(LoadFailure.isConflict(new SQLException(), () -> fail("not consulted")));
    }
}
