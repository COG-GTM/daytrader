package com.ibm.websphere.samples.daytrader.web.jsf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.net.URI;
import java.util.Arrays;
import java.util.List;

import javax.faces.component.html.HtmlDataTable;
import javax.json.JsonObject;

import org.glassfish.tyrus.server.Server;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.ibm.websphere.samples.daytrader.testsupport.DayTraderTestRuntime;
import com.ibm.websphere.samples.daytrader.testsupport.FacesNavigation;
import com.ibm.websphere.samples.daytrader.testsupport.ServletDoubles;
import com.ibm.websphere.samples.daytrader.testsupport.TestExternalContext;
import com.ibm.websphere.samples.daytrader.testsupport.WebSocketTestClient;
import com.ibm.websphere.samples.daytrader.web.websocket.MarketSummaryWebSocket;

// End-to-end: register -> log in -> watch the market summary WebSocket -> quote -> buy -> order page -> live quote-change push -> portfolio -> sell -> account -> log out -> login filter.
class DayTraderTradingFlowE2ETest {

  private static DayTraderTestRuntime app;
  private static Server server;

  @BeforeAll
  static void start() throws Exception {
    app = DayTraderTestRuntime.get();
    server = new Server("localhost", 0, "/daytrader", null, MarketSummaryWebSocket.class);
    server.start();
  }

  @AfterAll
  static void stop() {
    server.stop();
  }

  private static HtmlDataTable selectedRow(Object row) {
    return new HtmlDataTable() {
      @Override
      public Object getRowData() {
        return row;
      }
    };
  }

  @Test
  void newTraderBuysAndSellsAStockWhileWatchingTheLiveMarketSummary() throws Exception {
    TestExternalContext browser = new TestExternalContext();
    String userID = "ru:e2e" + System.nanoTime();

    // register.xhtml: sign up, which also logs the trader in
    TradeAppJSF tradeApp = app.jsfBean(TradeAppJSF.class, browser);
    tradeApp.setUserID(userID);
    tradeApp.setPassword("pw-e2e");
    tradeApp.setCpassword("pw-e2e");
    tradeApp.setFullname("E2E Trader");
    tradeApp.setAddress("1 Test Street");
    tradeApp.setEmail("e2e@example.com");
    tradeApp.setCcn("0000-0000-0000-0000");
    tradeApp.setMoney("10000");
    String outcome = tradeApp.register();
    assertEquals("/tradehome.xhtml", FacesNavigation.RULES.get("/register.xhtml|" + outcome));
    assertEquals(userID, browser.session.attributes.get("uidBean"));

    BigDecimal boughtAt;
    app.clearPendingQuotePush();
    // marketSummary.xhtml opens the WebSocket and asks for the summary
    try (WebSocketTestClient marketWatch = WebSocketTestClient.connect(
        URI.create("ws://localhost:" + server.getPort() + "/daytrader/marketsummary"))) {
      marketWatch.session.getBasicRemote().sendText("{\"action\": \"updateMarketSummary\"}");
      marketWatch.awaitMessage(m -> m.containsKey("tsia"));

      // quote.xhtml: look up a stock and buy 25 shares
      QuoteJSF quotePage = app.jsfBean(QuoteJSF.class, browser);
      quotePage.setSymbols("s:40");
      assertEquals("quotes", quotePage.getQuotesBySymbols());
      QuoteData quote = quotePage.getQuotes()[0];
      boughtAt = quote.getPrice();
      quotePage.setDataTable(selectedRow(quote));
      quotePage.setQuantity(25);
      outcome = quotePage.buy();
      assertEquals("/order.xhtml", FacesNavigation.RULES.get("/quote.xhtml|" + outcome));

      // order.xhtml shows the completed buy
      OrderData buyOrder = app.jsfBean(OrderDataJSF.class, browser).getOrderData();
      assertEquals("buy", buyOrder.getOrderType());
      assertEquals("s:40", buyOrder.getSymbol());
      assertEquals(25, buyOrder.getQuantity());
      assertEquals("closed", buyOrder.getOrderStatus());

      // the trade moved the price of s:40, which is pushed to the market summary page
      String newPrice = "$" + app.trade.getQuote("s:40").getPrice();
      JsonObject pushed = marketWatch.awaitMessage(m -> m.containsKey("change1_stock") && m.getString("change1_stock").equals("s:40"));
      assertEquals(newPrice, pushed.getString("change1_price"));
    }

    // portfolio.xhtml shows the new holding bought at the quoted price
    PortfolioJSF portfolio = app.jsfBean(PortfolioJSF.class, browser);
    assertEquals(1, portfolio.getNumberHoldings().intValue());
    HoldingData holding = portfolio.getHoldingDatas().get(0);
    assertEquals("s:40", holding.getQuoteID());
    assertEquals(25, holding.getQuantity());
    assertEquals(0, boughtAt.compareTo(holding.getPurchasePrice()));

    // sell it from the portfolio
    portfolio.setDataTable(selectedRow(holding));
    outcome = portfolio.sell();
    assertEquals("/order.xhtml", FacesNavigation.RULES.get("/portfolio.xhtml|" + outcome));
    assertTrue(portfolio.getHoldingDatas().isEmpty());
    OrderData sellOrder = app.jsfBean(OrderDataJSF.class, browser).getOrderData();
    assertEquals("sell", sellOrder.getOrderType());

    // account.xhtml: both orders alerted and listed, cash reflects buy and sell
    AccountDataJSF account = app.jsfBean(AccountDataJSF.class, browser);
    assertEquals(0, account.getNumberHoldings().intValue());
    assertEquals(2, account.getNumberOfOrders().intValue());
    assertEquals(2, account.getClosedOrders().length);
    assertEquals(Arrays.asList("buy", "sell"),
        Arrays.stream(account.getAllOrders()).map(OrderData::getOrderType).sorted().collect(java.util.stream.Collectors.toList()));
    BigDecimal expectedBalance = new BigDecimal("10000");
    for (OrderData order : account.getAllOrders()) {
      BigDecimal amount = order.getPrice().multiply(new BigDecimal(order.getQuantity()));
      expectedBalance = order.getOrderType().equals("buy") ? expectedBalance.subtract(amount.add(order.getOrderFee()))
          : expectedBalance.add(amount.subtract(order.getOrderFee()));
    }
    assertEquals(0, expectedBalance.compareTo(account.getBalance()));
    assertEquals(0, expectedBalance.subtract(new BigDecimal("10000")).compareTo(account.getGain()));

    // log out, after which the trading pages are behind the login filter again
    outcome = tradeApp.logout();
    assertEquals("/welcome.xhtml", FacesNavigation.RULES.get("/account.xhtml|" + outcome));
    assertNull(browser.getSession(false));
    JSFLoginFilter filter = new JSFLoginFilter();
    filter.init(ServletDoubles.filterConfig("JSFLoginFilter"));
    ServletDoubles.Response response = new ServletDoubles.Response();
    filter.doFilter(new ServletDoubles.Request(new ServletDoubles.Session(), "/portfolio.faces").proxy, response.proxy,
        (req, resp) -> { throw new AssertionError("anonymous request reached the portfolio page"); });
    assertEquals(Arrays.asList("welcome.faces"), response.redirects);
  }
}
