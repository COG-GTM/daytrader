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

import java.sql.SQLException;
import java.util.function.BooleanSupplier;

/** Classifies a failed sample load, kept out of the servlet so it can be tested without a container. */
public final class LoadFailure {

    private LoadFailure() {
    }

    /** A refusal, or a duplicate key because a concurrent load committed the sample first, is a conflict; anything else is a failure. */
    public static boolean isConflict(SQLException e, BooleanSupplier sampleLoaded) {
        return String.valueOf(e.getMessage()).startsWith("Refusing to load")
                || (String.valueOf(e.getSQLState()).startsWith("23") && sampleLoaded.getAsBoolean());
    }
}
