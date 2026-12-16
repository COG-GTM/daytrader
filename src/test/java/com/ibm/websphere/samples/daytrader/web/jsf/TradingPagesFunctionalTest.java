package com.ibm.websphere.samples.daytrader.web.jsf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.stream.Collectors;

import javax.faces.component.html.HtmlDataTable;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.ibm.websphere.samples.daytrader.entities.AccountDataBean;
import com.ibm.websphere.samples.daytrader.entities.HoldingDataBean;
import com.ibm.websphere.samples.daytrader.entities.OrderDataBean;
import com.ibm.websphere.samples.daytrader.entities.QuoteDataBean;
import com.ibm.websphere.samples.daytrader.testsupport.DayTraderTestRuntime;
import com.ibm.websphere.samples.daytrader.testsupport.FacesNavigation;
import com.ibm.websphere.samples.daytrader.testsupport.TestExternalContext;
import com.ibm.websphere.samples.daytrader.util.FinancialUtils;
import com.ibm.websphere.samples.daytrader.util.TradeConfig;

// Covers QuoteJSF, MarketSummaryJSF, PortfolioJSF, AccountDataJSF and OrderDataJSF (quote/marketSummary/portfolio/account/order.xhtml) against the Derby-backed TradeDirect.
class TradingPagesFunctionalTest {

  private static DayTraderTestRuntime app;
  private final TestExternalContext browser = new TestExternalContext();

  @BeforeAll
  static void boot() {
    app = DayTraderTestRuntime.get();
  }

  @BeforeEach
  void logIn() {
    browser.getSession(true);
    browser.session.attributes.put("uidBean", "uid:6");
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
  void quotePageShowsTheDefaultSymbolsAndRemembersThemInTheSession() throws Exception {
    QuoteJSF page = app.jsfBean(QuoteJSF.class, browser);

    assertEquals("s:0,s:1,s:2,s:3,s:4", page.getSymbols());
    assertEquals("s:0,s:1,s:2,s:3,s:4", browser.session.attributes.get("symbols"));
    assertEquals(Arrays.asList("s:0", "s:1", "s:2", "s:3", "s:4"), Arrays.stream(page.getQuotes()).map(QuoteData::getSymbol).collect(Collectors.toList()));
    QuoteDataBean stored = app.trade.getQuote("s:2");
    QuoteData shown = page.getQuotes()[2];
    assertEquals(stored.getPrice(), shown.getPrice());
    assertEquals(stored.getOpen(), shown.getOpen());
    assertEquals(stored.getCompanyName(), shown.getCompanyName());
    assertEquals(stored.getHigh() + "-" + stored.getLow(), shown.getRange());
    assertEquals(FinancialUtils.computeGain(stored.getPrice(), stored.getOpen()), shown.getGain());
  }

  @Test
  void quotePageLooksUpRequestedSymbolsAndKeepsThemForTheNextRequest() {
    QuoteJSF page = app.jsfBean(QuoteJSF.class, browser);
    page.setSymbols("s:8, s:9");

    assertEquals("quotes", page.getQuotesBySymbols());

    assertEquals(Arrays.asList("s:8", "s:9"), Arrays.stream(page.getQuotes()).map(QuoteData::getSymbol).collect(Collectors.toList()));
    QuoteJSF nextRequest = app.jsfBean(QuoteJSF.class, browser);
    assertEquals("s:8, s:9", nextRequest.getSymbols());
    assertEquals(2, nextRequest.getQuotes().length);
  }

  @Test
  void buyingFromTheQuotePagePlacesTheOrderAndShowsItOnTheOrderPage() throws Exception {
    BigDecimal balanceBefore = app.trade.getAccountData("uid:6").getBalance();
    QuoteJSF page = app.jsfBean(QuoteJSF.class, browser);
    QuoteData row = page.getQuotes()[1];
    page.setDataTable(selectedRow(row));
    page.setQuantity(30);

    String outcome = page.buy();

    assertEquals("buy", outcome);
    assertEquals("/order.xhtml", FacesNavigation.RULES.get("/quote.xhtml|" + outcome));
    OrderDataJSF orderPage = app.jsfBean(OrderDataJSF.class, browser);
    OrderData order = orderPage.getOrderData();
    assertNotNull(order);
    assertEquals("buy", order.getOrderType());
    assertEquals("s:1", order.getSymbol());
    assertEquals(30, order.getQuantity());
    assertEquals("closed", order.getOrderStatus());
    BigDecimal cost = row.getPrice().multiply(new BigDecimal(30)).add(order.getOrderFee());
    assertEquals(0, balanceBefore.subtract(cost).compareTo(app.trade.getAccountData("uid:6").getBalance()));
  }

  @Test
  void marketSummaryPageShowsTopGainersAndLosers() throws Exception {
    MarketSummaryJSF page = app.jsfBean(MarketSummaryJSF.class, new TestExternalContext());

    assertEquals(5, page.getTopGainers().length);
    assertEquals(5, page.getTopLosers().length);
    for (int i = 0; i < 5; i++) {
      QuoteData gainer = page.getTopGainers()[i];
      QuoteData loser = page.getTopLosers()[i];
      assertEquals(gainer.getPrice().subtract(gainer.getOpen()).doubleValue(), gainer.getChange(), 0.001);
      assertEquals(loser.getPrice().subtract(loser.getOpen()).doubleValue(), loser.getChange(), 0.001);
    }
    assertTrue(page.getTSIA().signum() > 0);
    assertNotNull(page.getSummaryDate());
    assertEquals(2, page.getGainPercent().scale());
    assertTrue(page.getGainPercentHTML().contains(page.getGainPercent().toString()));
  }

  @Test
  void portfolioPageValuesEveryHoldingAtTheCurrentQuote() throws Exception {
    app.trade.buy("uid:6", "s:20", 12, TradeConfig.SYNCH);
    app.trade.buy("uid:6", "s:21", 7, TradeConfig.SYNCH);
    Collection<HoldingDataBean> holdings = app.trade.getHoldings("uid:6");

    PortfolioJSF page = app.jsfBean(PortfolioJSF.class, browser);

    assertEquals(holdings.size(), page.getNumberHoldings().intValue());
    BigDecimal basis = BigDecimal.ZERO;
    BigDecimal value = BigDecimal.ZERO;
    for (HoldingData holding : page.getHoldingDatas()) {
      BigDecimal price = app.trade.getQuote(holding.getQuoteID()).getPrice();
      BigDecimal quantity = new BigDecimal(holding.getQuantity());
      assertEquals(0, holding.getPurchasePrice().multiply(quantity).compareTo(holding.getBasis()));
      assertEquals(0, price.multiply(quantity).compareTo(holding.getMarketValue()));
      assertEquals(0, holding.getMarketValue().subtract(holding.getBasis()).compareTo(holding.getGain()));
      basis = basis.add(holding.getBasis());
      value = value.add(holding.getMarketValue());
    }
    assertEquals(0, basis.compareTo(page.getTotalBasis()));
    assertEquals(0, value.compareTo(page.getTotalValue()));
    assertEquals(0, value.subtract(basis).compareTo(page.getTotalGain()));
    assertEquals(0, FinancialUtils.computeGainPercent(value, basis).compareTo(page.getTotalGainPercent()));
  }

  @Test
  void sellingFromThePortfolioPageRemovesTheHoldingAndShowsTheSellOrder() throws Exception {
    List<Integer> seededHoldings = app.trade.getHoldings("uid:6").stream().map(HoldingDataBean::getHoldingID).collect(Collectors.toList());
    app.trade.buy("uid:6", "s:22", 5, TradeConfig.SYNCH);
    PortfolioJSF page = app.jsfBean(PortfolioJSF.class, browser);
    HoldingData row = page.getHoldingDatas().stream().filter(h -> !seededHoldings.contains(h.getHoldingID())).findFirst().get();
    page.setDataTable(selectedRow(row));

    String outcome = page.sell();

    assertEquals("sell", outcome);
    assertEquals("/order.xhtml", FacesNavigation.RULES.get("/portfolio.xhtml|" + outcome));
    assertTrue(page.getHoldingDatas().stream().noneMatch(h -> h.getHoldingID().equals(row.getHoldingID())));
    OrderData order = (OrderData) browser.session.attributes.get("orderData");
    assertEquals("sell", order.getOrderType());
    assertEquals("s:22", order.getSymbol());
    assertEquals(5, order.getQuantity());
    assertTrue(app.trade.getHoldings("uid:6").stream().noneMatch(h -> h.getHoldingID().equals(row.getHoldingID())));
  }

  @Test
  void accountPageSummarisesBalanceHoldingsOrdersAndCompletesClosedOrderAlerts() throws Exception {
    browser.session.attributes.put("uidBean", "uid:7");
    browser.session.attributes.put("sessionCreationDate", new java.util.Date());
    app.trade.getClosedOrders("uid:7");
    app.trade.buy("uid:7", "s:30", 3, TradeConfig.SYNCH);

    AccountDataJSF page = app.jsfBean(AccountDataJSF.class, browser);

    AccountDataBean account = app.trade.getAccountData("uid:7");
    Collection<HoldingDataBean> holdings = app.trade.getHoldings("uid:7");
    Collection<OrderDataBean> orders = app.trade.getOrders("uid:7");
    assertEquals("uid:7", page.getProfileID());
    assertEquals(account.getAccountID(), page.getAccountID());
    assertEquals(0, account.getBalance().compareTo(page.getBalance()));
    assertEquals(holdings.size(), page.getNumberHoldings().intValue());
    BigDecimal holdingsTotal = FinancialUtils.computeHoldingsTotal(holdings);
    assertEquals(0, holdingsTotal.compareTo(page.getHoldingsTotal()));
    assertEquals(0, account.getBalance().add(holdingsTotal).compareTo(page.getSumOfCashHoldings()));
    assertEquals(0, page.getSumOfCashHoldings().subtract(page.getOpenBalance()).compareTo(page.getGain()));
    assertEquals(orders.size(), page.getNumberOfOrders().intValue());
    assertEquals(orders.size(), page.getAllOrders().length);
    assertEquals(1, page.getClosedOrders().length, "only the order closed since the last visit is alerted");
    assertEquals("s:30", page.getClosedOrders()[0].getSymbol());
    assertTrue(app.trade.getClosedOrders("uid:7").isEmpty(), "alerted orders are marked completed");
    assertNotNull(page.getSessionCreationDate());
    assertNotNull(page.getCurrentTime());

    assertEquals(5, page.getNumberOfOrderRows().intValue());
    page.toggleShowAllRows();
    assertEquals(0, page.getNumberOfOrderRows().intValue());
  }

  @Test
  void orderHistoryListsEveryOrderWithItsTotal() throws Exception {
    String userID = "ru:orders" + System.nanoTime();
    app.trade.register(userID, "pw", "Test Trader", "1 Test Street", "trader@example.com", "0000", new BigDecimal("50000"));
    app.trade.buy(userID, "s:31", 4, TradeConfig.SYNCH);
    app.trade.buy(userID, "s:32", 2, TradeConfig.SYNCH);
    browser.session.attributes.put("uidBean", userID);
    OrderDataJSF page = app.jsfBean(OrderDataJSF.class, browser);

    page.getAllOrder();

    assertEquals(2, page.getAllOrders().length);
    for (OrderData order : page.getAllOrders()) {
      assertEquals("buy", order.getOrderType());
      assertEquals(0, order.getPrice().multiply(new BigDecimal(order.getQuantity())).compareTo(order.getTotal()));
    }
    assertTrue(Arrays.stream(page.getAllOrders()).anyMatch(o -> o.getSymbol().equals("s:31") && o.getQuantity() == 4));
    assertTrue(Arrays.stream(page.getAllOrders()).anyMatch(o -> o.getSymbol().equals("s:32") && o.getQuantity() == 2));
  }
}
