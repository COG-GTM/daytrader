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

/**
 * The page the conversion servlet writes itself for a failed request, so its 500s never reach the app's error.jsp,
 * which expects a thrown exception.
 */
public final class ConversionErrorPage {

    private ConversionErrorPage() {
    }

    public static String render(String title, String message, String scorecardHref) {
        return Html.page(title, "conversion-error", "",
                "<main>\n<h1>" + Html.escape(title) + "</h1>\n<p>" + Html.escape(message) + "</p>\n"
                        + "<p><a href=\"" + Html.escape(scorecardHref) + "\">Back to the scorecard</a></p>\n</main>\n");
    }
}
