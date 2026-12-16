package com.ibm.websphere.samples.daytrader.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

// Covers the servlets on a running server: /app session guard, /config display and /scenario user emulation (docs/tradeFAQ.html).
class WebServletsIT {

  @Test
  void appWithoutActionShowsLoginForm() throws Exception {
    Http.Response response = new Http().get("/app");

    assertEquals(200, response.status);
    assertTrue(response.body.contains("name=\"uid\""));
    assertTrue(response.body.contains("name=\"passwd\""));
  }

  @Test
  void protectedActionWithoutLoginShowsMessage() throws Exception {
    Http.Response response = new Http().get("/app?action=portfolio");

    assertEquals(200, response.status);
    assertTrue(response.body.contains("User Not Logged in"));
  }

  @Test
  void configPageShowsCurrentConfiguration() throws Exception {
    Http.Response response = new Http().get("/config");

    assertEquals(200, response.status);
    assertTrue(response.body.contains("Current DayTrader Configuration"));
  }

  @Test
  void scenarioNullActionSaysHello() throws Exception {
    Http.Response response = new Http().get("/scenario?action=n");

    assertEquals(200, response.status);
    assertTrue(response.body.contains("Hello"));
  }

  @Test
  void scenarioLogsInANewVisitorThenServesQuotes() throws Exception {
    Http visitor = new Http();

    Http.Response login = visitor.get("/scenario?action=q");
    Http.Response quotes = visitor.get("/scenario?action=q");

    assertEquals(200, login.status);
    assertTrue(visitor.sessionCookie != null);
    assertTrue(login.body.contains("&nbsp;uid:"), "scenario login should land on the trade home page");
    assertEquals(200, quotes.status);
    assertTrue(quotes.body.contains("Incorporated"), "quote page should list quotes");
  }
}
