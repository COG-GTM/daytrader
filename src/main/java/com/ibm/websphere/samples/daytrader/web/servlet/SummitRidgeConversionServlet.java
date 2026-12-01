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
package com.ibm.websphere.samples.daytrader.web.servlet;

import java.io.IOException;
import java.io.PrintWriter;
import java.sql.Connection;
import java.sql.SQLException;

import javax.annotation.Resource;
import javax.servlet.ServletException;
import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.sql.DataSource;

import com.ibm.websphere.samples.daytrader.conversion.ClientPortfolioPage;
import com.ibm.websphere.samples.daytrader.conversion.ConversionResult;
import com.ibm.websphere.samples.daytrader.conversion.ConversionErrorPage;
import com.ibm.websphere.samples.daytrader.conversion.LoadFailure;
import com.ibm.websphere.samples.daytrader.conversion.ReconciliationReport;
import com.ibm.websphere.samples.daytrader.conversion.ScorecardPage;
import com.ibm.websphere.samples.daytrader.conversion.SummitRidgeExport;
import com.ibm.websphere.samples.daytrader.conversion.SummitRidgeFieldMap;
import com.ibm.websphere.samples.daytrader.conversion.SummitRidgeLoader;
import com.ibm.websphere.samples.daytrader.conversion.SummitRidgeReconciler;
import com.ibm.websphere.samples.daytrader.util.Log;

/**
 * Summit Ridge conversion pages (demo): the reconciliation scorecard at /conversion/scorecard, each
 * client's before (/conversion/client/summit-ridge) and after (/conversion/client/adviceworks) view, and
 * POST /conversion/load, which loads the bundled sample export once (the loader refuses a second load).
 */
@WebServlet(name = "SummitRidgeConversionServlet", urlPatterns = { "/conversion/*" })
public class SummitRidgeConversionServlet extends HttpServlet {

    private static final long serialVersionUID = 1L;

    @Resource(lookup = "jdbc/TradeDataSource")
    //@Resource(lookup = "java:/jdbc/TradeDataSource")
    private DataSource dataSource;

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws ServletException, IOException {
        String path = req.getPathInfo() == null ? "/" : req.getPathInfo();
        if ("/".equals(path)) {
            resp.sendRedirect(req.getContextPath() + "/conversion/scorecard");
            return;
        }
        SummitRidgeExport export = SummitRidgeExport.readSample();
        ConversionResult result = new SummitRidgeFieldMap().map(export);
        String account = req.getParameter("account");
        String html;
        try {
            if ("/client/adviceworks".equals(path) && !ClientPortfolioPage.isExportAccount(export, account)) {
                html = null;
            } else if ("/client/summit-ridge".equals(path)) {
                html = ClientPortfolioPage.renderSummitRidge(export, result, account);
            } else if ("/scorecard".equals(path) || "/client/adviceworks".equals(path)) {
                Connection conn = dataSource.getConnection();
                try {
                    ReconciliationReport report = new SummitRidgeReconciler().reconcile(conn, export, result);
                    html = "/scorecard".equals(path) ? ScorecardPage.render(report, export)
                            : ClientPortfolioPage.renderAdviceWorks(conn, export, result, report, account);
                } finally {
                    conn.close();
                }
            } else {
                html = null;
            }
        } catch (SQLException e) {
            Log.error("SummitRidgeConversionServlet: Summit Ridge conversion page failed", e);
            fail(req, resp, HttpServletResponse.SC_INTERNAL_SERVER_ERROR, "The conversion page could not be read. See the server log.");
            return;
        }
        if (html == null) {
            resp.sendError(HttpServletResponse.SC_NOT_FOUND);
            return;
        }
        write(resp, html);
    }

    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse resp) throws ServletException, IOException {
        if (!"/load".equals(req.getPathInfo())) {
            resp.sendError(HttpServletResponse.SC_NOT_FOUND);
            return;
        }
        ConversionResult result = new SummitRidgeFieldMap().map(SummitRidgeExport.readSample());
        try {
            Connection conn = dataSource.getConnection();
            try {
                new SummitRidgeLoader().load(conn, result);
            } finally {
                conn.close();
            }
        } catch (SQLException e) {
            if (LoadFailure.isConflict(e, () -> sampleLoaded(result))) {
                // One line, so repeat requests cannot flood the log with stack traces.
                Log.log("SummitRidgeConversionServlet: Summit Ridge sample load refused: " + e.getMessage());
                fail(req, resp, HttpServletResponse.SC_CONFLICT, "The Summit Ridge sample was not loaded; it may already be loaded. See the server log.");
            } else {
                Log.error("SummitRidgeConversionServlet: Summit Ridge sample load failed", e);
                fail(req, resp, HttpServletResponse.SC_INTERNAL_SERVER_ERROR, "The Summit Ridge sample load failed. See the server log.");
            }
            return;
        }
        resp.sendRedirect(req.getContextPath() + "/conversion/scorecard");
    }

    private boolean sampleLoaded(ConversionResult result) {
        try {
            Connection conn = dataSource.getConnection();
            try {
                return ClientPortfolioPage.anyConvertedProfileLoaded(conn, result);
            } finally {
                conn.close();
            }
        } catch (SQLException e) {
            return false;
        }
    }

    /** Written here rather than with sendError, which would hand a 500 to error.jsp without the exception it reads. */
    private static void fail(HttpServletRequest req, HttpServletResponse resp, int status, String message) throws IOException {
        resp.setStatus(status);
        write(resp, ConversionErrorPage.render("Summit Ridge conversion error", message, req.getContextPath() + "/conversion/scorecard"));
    }

    private static void write(HttpServletResponse resp, String html) throws IOException {
        resp.setContentType("text/html");
        resp.setCharacterEncoding("UTF-8");
        PrintWriter out = resp.getWriter();
        out.write(html);
        out.flush();
    }
}
