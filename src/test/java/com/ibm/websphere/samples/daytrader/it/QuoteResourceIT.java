package com.ibm.websphere.samples.daytrader.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.util.Collections;

import javax.json.Json;
import javax.json.JsonArray;
import javax.json.JsonObject;

import org.junit.jupiter.api.Test;

// Covers the JAX-RS API on a running server: GET /rest/quotes/{symbols}, form POST /rest/quotes (quotes.html) and the SSE /rest/broadcastevents stream.
class QuoteResourceIT {

  private final Http http = new Http();

  @Test
  void getReturnsJsonQuoteForEachSymbolInOrder() throws Exception {
    Http.Response response = http.get("/rest/quotes/s:1,s:0");

    assertEquals(200, response.status);
    assertTrue(response.contentType.startsWith("application/json"), response.contentType);
    JsonArray quotes = Json.createReader(new StringReader(response.body)).readArray();
    assertEquals(2, quotes.size());
    assertEquals("s:1", quotes.getJsonObject(0).getString("symbol"));
    assertEquals("s:0", quotes.getJsonObject(1).getString("symbol"));
    JsonObject quote = quotes.getJsonObject(1);
    assertEquals("S0 Incorporated", quote.getString("companyName"));
    assertTrue(quote.getJsonNumber("price").doubleValue() > 0);
  }

  @Test
  void formPostReturnsTheSameQuotesAsGet() throws Exception {
    Http.Response post = http.postForm("/rest/quotes", Collections.singletonMap("symbols", "s:2,s:3"));
    Http.Response get = http.get("/rest/quotes/s:2,s:3");

    assertEquals(200, post.status);
    JsonArray posted = Json.createReader(new StringReader(post.body)).readArray();
    assertEquals(2, posted.size());
    assertEquals("s:2", posted.getJsonObject(0).getString("symbol"));
    assertEquals(Json.createReader(new StringReader(get.body)).readArray().getJsonObject(1).getString("companyName"), posted.getJsonObject(1).getString("companyName"));
  }

  @Test
  void broadcastEventsStreamsWelcomeOrRecentPriceChanges() throws Exception {
    HttpURLConnection connection = http.open("/rest/broadcastevents", "GET");
    connection.setRequestProperty("Accept", "text/event-stream");
    connection.setReadTimeout(15_000);
    try {
      assertEquals(200, connection.getResponseCode());
      assertTrue(connection.getContentType().startsWith("text/event-stream"), connection.getContentType());
      BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8));
      String line;
      while ((line = reader.readLine()) != null && !line.startsWith("data:")) {
        // skip SSE fields before the first data line
      }
      String data = line.substring("data:".length()).trim();
      assertTrue(data.equals("welcome!") || Json.createReader(new StringReader(data)).readArray().getJsonObject(0).containsKey("symbol"), data);
    } finally {
      connection.disconnect();
    }
  }
}
