package com.ibm.websphere.samples.daytrader.web.websocket;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import javax.json.JsonObject;

import org.glassfish.tyrus.server.Server;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.ibm.websphere.samples.daytrader.testsupport.DayTraderTestRuntime;
import com.ibm.websphere.samples.daytrader.testsupport.WebSocketTestClient;
import com.ibm.websphere.samples.daytrader.util.TradeConfig;

// Covers MarketSummaryWebSocket over the real WebSocket protocol at ws://host/daytrader/marketsummary: action requests, scheduled quote-change pushes and market summary broadcasts.
class MarketSummaryWebSocketFunctionalTest {

  private static DayTraderTestRuntime app;
  private static Server server;
  private static URI endpoint;
  private final List<WebSocketTestClient> clients = new ArrayList<>();

  @BeforeAll
  static void startServer() throws Exception {
    app = DayTraderTestRuntime.get();
    server = new Server("localhost", 0, "/daytrader", null, MarketSummaryWebSocket.class);
    server.start();
    endpoint = URI.create("ws://localhost:" + server.getPort() + "/daytrader/marketsummary");
  }

  @AfterAll
  static void stopServer() {
    server.stop();
  }

  @AfterEach
  void closeClients() throws Exception {
    for (WebSocketTestClient client : clients) {
      client.close();
    }
  }

  private WebSocketTestClient connect() throws Exception {
    WebSocketTestClient client = WebSocketTestClient.connect(endpoint);
    clients.add(client);
    return client;
  }

  @Test
  void answersUpdateMarketSummaryWithTheMarketSummaryJson() throws Exception {
    WebSocketTestClient client = connect();

    client.session.getBasicRemote().sendText("{\"action\": \"updateMarketSummary\"}");
    JsonObject summary = client.awaitMessage(m -> m.containsKey("tsia"));

    assertTrue(summary.containsKey("volume"));
    assertTrue(summary.containsKey("date"));
    for (int i = 1; i <= 5; i++) {
      assertTrue(summary.getString("gainer" + i + "_stock").startsWith("s:"), "gainer" + i);
      assertTrue(summary.getString("gainer" + i + "_price").startsWith("$"), "gainer" + i);
      assertTrue(summary.getString("loser" + i + "_stock").startsWith("s:"), "loser" + i);
      assertTrue(summary.getString("loser" + i + "_price").startsWith("$"), "loser" + i);
    }
    assertFalse(summary.containsKey("gainer6_stock"));
    BigDecimal tsia = summary.getJsonNumber("tsia").bigDecimalValue();
    assertTrue(tsia.signum() > 0, "TSIA is the average quote price");
  }

  @Test
  void answersUpdateRecentQuotePriceChangeWithTheLatestTradesNewestFirst() throws Exception {
    app.trade.buy("uid:1", "s:11", 10, TradeConfig.SYNCH);
    String earlierPrice = "$" + app.trade.getQuote("s:11").getPrice();
    app.trade.buy("uid:1", "s:12", 10, TradeConfig.SYNCH);
    String latestPrice = "$" + app.trade.getQuote("s:12").getPrice();
    app.quotePriceChangeEvent.awaitDelivered();
    Field pendingPush = MarketSummaryWebSocket.class.getDeclaredField("sendRecentQuotePriceChangeList");
    pendingPush.setAccessible(true);
    pendingPush.setBoolean(null, false); // so the only way to get the list is the reply to our request
    WebSocketTestClient client = connect();

    client.session.getBasicRemote().sendText("{\"action\": \"updateRecentQuotePriceChange\"}");
    JsonObject changes = client.awaitMessage(m -> m.containsKey("change1_stock") && m.getString("change1_stock").equals("s:12"));

    assertEquals(latestPrice, changes.getString("change1_price"));
    assertEquals("s:11", changes.getString("change2_stock"));
    assertEquals(earlierPrice, changes.getString("change2_price"));
    assertTrue(changes.containsKey("change5_stock"));
    assertFalse(changes.containsKey("change6_stock"), "the list holds at most five changes");
  }

  @Test
  void pushesQuotePriceChangesToEveryConnectedClientWithoutBeingAsked() throws Exception {
    WebSocketTestClient first = connect();
    WebSocketTestClient second = connect();

    app.trade.buy("uid:1", "s:13", 10, TradeConfig.SYNCH);
    String price = "$" + app.trade.getQuote("s:13").getPrice();

    for (WebSocketTestClient client : Arrays.asList(first, second)) {
      JsonObject pushed = client.awaitMessage(m -> m.containsKey("change1_stock") && m.getString("change1_stock").equals("s:13"));
      assertEquals(price, pushed.getString("change1_price"));
    }
  }

  @Test
  void broadcastsTheMarketSummaryWhenANewSummaryIsComputed() throws Exception {
    WebSocketTestClient first = connect();
    WebSocketTestClient second = connect();

    app.trade.getMarketSummaryInternal(); // fires @MarketSummaryUpdate

    first.awaitMessage(m -> m.containsKey("tsia"));
    second.awaitMessage(m -> m.containsKey("tsia"));
  }

  @Test
  void restartsQuotePushesForANewClientAfterAllClientsDisconnected() throws Exception {
    Field schedulerField = MarketSummaryWebSocket.class.getDeclaredField("scheduler");
    schedulerField.setAccessible(true);
    WebSocketTestClient before = connect();
    ScheduledFuture<?> firstScheduler = (ScheduledFuture<?>) schedulerField.get(null);
    before.close();
    clients.remove(before);
    long deadline = System.currentTimeMillis() + 5_000;
    while (!firstScheduler.isCancelled() && System.currentTimeMillis() < deadline) {
      Thread.sleep(10);
    }
    assertTrue(firstScheduler.isCancelled(), "closing the last session stops the push scheduler");

    WebSocketTestClient after = connect();
    assertNotSame(firstScheduler, schedulerField.get(null), "the first new session starts a new scheduler");
    app.trade.buy("uid:1", "s:14", 10, TradeConfig.SYNCH);

    after.awaitMessage(m -> m.containsKey("change1_stock") && m.getString("change1_stock").equals("s:14"));
  }

  @Test
  void ignoresUnknownActionsAndKeepsServingTheSession() throws Exception {
    WebSocketTestClient client = connect();

    client.session.getBasicRemote().sendText("{\"action\": \"deleteEverything\"}");
    JsonObject unexpected = client.messages.poll(500, TimeUnit.MILLISECONDS);
    assertTrue(unexpected == null || !unexpected.containsKey("tsia"), "unknown actions get no market summary");
    client.session.getBasicRemote().sendText("{\"action\": \"updateMarketSummary\"}");

    client.awaitMessage(m -> m.containsKey("tsia"));
  }
}
