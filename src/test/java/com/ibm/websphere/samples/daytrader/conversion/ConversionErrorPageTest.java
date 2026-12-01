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

import org.junit.jupiter.api.Test;

class ConversionErrorPageTest {

    @Test
    void rendersTheMessageEscapedWithALinkBackToTheScorecard() {
        String html = ConversionErrorPage.render("Summit Ridge conversion error", "Load failed <see log>", "/daytrader/conversion/scorecard");
        assertTrue(html.startsWith("<!DOCTYPE html>"));
        assertTrue(html.contains("<p>Load failed &lt;see log&gt;</p>"));
        assertTrue(html.contains("<a href=\"/daytrader/conversion/scorecard\">Back to the scorecard</a>"));
        assertFalse(html.contains("<see log>"));
    }
}
