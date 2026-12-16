package com.ibm.websphere.samples.daytrader.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

// End to end through /app on a running server: register -> home -> quote -> buy -> price change on /rest/broadcastevents -> portfolio -> sell -> update profile -> logout -> guarded.
class TradingFlowE2EIT {

  @Test
  void newTraderRegistersTradesUpdatesProfileAndLogsOut() throws Exception {
    Http trader = new Http();
    String userId = "e2e" + System.currentTimeMillis();

    Map<String, String> registration = new LinkedHashMap<>();
    registration.put("action", "register");
    registration.put("Full Name", "E2E Trader");
    registration.put("snail mail", "1 Test Street");
    registration.put("email", userId + "@example.com");
    registration.put("user id", userId);
    registration.put("passwd", "pw1");
    registration.put("confirm passwd", "pw1");
    registration.put("money", "10000");
    registration.put("Credit Card Number", "0000-0000-0000-0000");
    Http.Response home = trader.postForm("/app", registration);
    assertEquals(200, home.status);
    assertTrue(home.body.contains("&nbsp;" + userId + ","), "registration logs the new user in");
    assertTrue(home.body.contains(userId));

    Http.Response quote = trader.get("/app?action=quotes&symbols=s:5");
    assertEquals(200, quote.status);
    assertTrue(quote.body.contains("S5 Incorporated"));

    Http.Response buy = trader.get("/app?action=buy&symbol=s:5&quantity=10");
    assertEquals(200, buy.status);
    assertTrue(buy.body.contains("to <B>buy"), "order page confirms the buy");

    HttpURLConnection events = trader.open("/rest/broadcastevents", "GET");
    events.setRequestProperty("Accept", "text/event-stream");
    events.setReadTimeout(15_000);
    try {
      assertEquals(200, events.getResponseCode(), "SSE serves recent price changes (QuoteResourceIT subscribes first, see pom runOrder)");
      BufferedReader reader = new BufferedReader(new InputStreamReader(events.getInputStream(), StandardCharsets.UTF_8));
      String line;
      while ((line = reader.readLine()) != null && !line.startsWith("data:")) {
        // skip SSE fields before the first data line
      }
      assertTrue(line.contains("\"symbol\":\"s:5\""), "Recent Price Changes (quotes.html) include the traded symbol: " + line);
    } finally {
      events.disconnect();
    }

    Http.Response portfolio = trader.get("/app?action=portfolio");
    Matcher sellLink = Pattern.compile("action=sell&holdingID=(\\d+)").matcher(portfolio.body);
    assertTrue(sellLink.find(), "portfolio lists the new holding with a sell link");

    Http.Response sell = trader.get("/app?action=sell&holdingID=" + sellLink.group(1));
    assertEquals(200, sell.status);
    assertTrue(sell.body.contains("to <B>sell"), "order page confirms the sell");
    assertTrue(trader.get("/app?action=portfolio").body.contains("of Holdings: </B>0</TD>"), "portfolio is empty after the sell");

    Map<String, String> profile = new LinkedHashMap<>();
    profile.put("action", "update_profile");
    profile.put("password", "pw2");
    profile.put("cpassword", "pw2");
    profile.put("fullname", "Renamed Trader");
    profile.put("address", "2 Test Street");
    profile.put("creditcard", "1111-1111-1111-1111");
    profile.put("email", userId + "@example.org");
    Http.Response account = trader.postForm("/app", profile);
    assertTrue(account.body.contains("Account profile update successful"));
    assertTrue(trader.get("/app?action=account").body.contains("value=\"Renamed Trader\""));

    assertEquals(200, trader.get("/app?action=logout").status);
    assertTrue(trader.get("/app?action=home").body.contains("User Not Logged in"));

    Http relogin = new Http();
    Map<String, String> login = new LinkedHashMap<>();
    login.put("action", "login");
    login.put("uid", userId);
    login.put("passwd", "pw2");
    assertTrue(relogin.postForm("/app", login).body.contains("&nbsp;" + userId + ","), "the updated password is the one that works");
  }
}
