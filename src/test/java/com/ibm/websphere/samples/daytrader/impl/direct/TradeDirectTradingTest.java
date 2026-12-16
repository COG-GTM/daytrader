package com.ibm.websphere.samples.daytrader.impl.direct;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.ibm.websphere.samples.daytrader.entities.AccountDataBean;
import com.ibm.websphere.samples.daytrader.entities.HoldingDataBean;
import com.ibm.websphere.samples.daytrader.entities.OrderDataBean;
import com.ibm.websphere.samples.daytrader.entities.QuoteDataBean;
import com.ibm.websphere.samples.daytrader.util.TradeConfig;

// Covers TradeServices quote, buy, sell, order and quote-update behavior as implemented by TradeDirect (impl/direct/TradeDirect.java, interfaces/TradeServices.java).
class TradeDirectTradingTest {

  private static final AtomicInteger IDS = new AtomicInteger(100);

  private static TradeHarness harness;
  private TradeDirect trade;

  @BeforeAll
  static void createDatabase() throws Exception {
    harness = TradeHarness.onFreshDatabase("trading");
  }

  @BeforeEach
  void setUp() {
    trade = harness.trade;
    TradeConfig.setPublishQuotePriceChange(false);
    TradeConfig.setUpdateQuotePrices(false);
  }

  @AfterEach
  void restoreConfig() {
    TradeConfig.setUpdateQuotePrices(true);
    TradeConfig.setPublishQuotePriceChange(true);
  }

  private static String newSymbol() {
    return "s:" + IDS.incrementAndGet();
  }

  private String newUser(String openBalance) throws Exception {
    String userID = "uid:t" + IDS.incrementAndGet();
    assertNotNull(trade.register(userID, "pw", "Test Trader", "1 Test St", userID + "@example.com", "0000-0000-0000-0000",
        new BigDecimal(openBalance)));
    return userID;
  }

  private static void assertMoney(String expected, BigDecimal actual) {
    assertEquals(0, new BigDecimal(expected).compareTo(actual), () -> "expected " + expected + " but was " + actual);
  }

  @Test
  void createQuoteStoresPriceAsOpenLowAndHighWithNoVolume() throws Exception {
    String symbol = newSymbol();
    QuoteDataBean created = trade.createQuote(symbol, "Created Co", new BigDecimal("12.345"));
    assertMoney("12.35", created.getPrice());

    QuoteDataBean read = trade.getQuote(symbol);
    assertEquals("Created Co", read.getCompanyName());
    assertMoney("12.35", read.getPrice());
    assertMoney("12.35", read.getOpen());
    assertMoney("12.35", read.getLow());
    assertMoney("12.35", read.getHigh());
    assertEquals(0.0, read.getVolume());
    assertEquals(0.0, read.getChange());
  }

  @Test
  void getQuoteForUnknownSymbolReturnsNull() throws Exception {
    assertNull(trade.getQuote("s:does-not-exist"));
  }

  @Test
  void synchronousBuyDebitsCostPlusFeeAndCreatesHolding() throws Exception {
    String symbol = newSymbol();
    trade.createQuote(symbol, "Buy Co", new BigDecimal("50.00"));
    String userID = newUser("10000.00");

    OrderDataBean order = trade.buy(userID, symbol, 10, TradeConfig.SYNCH);

    assertEquals("buy", order.getOrderType());
    assertEquals("closed", order.getOrderStatus());
    assertEquals(symbol, order.getSymbol());
    assertEquals(10.0, order.getQuantity());
    assertMoney("50.00", order.getPrice());
    assertMoney("24.95", order.getOrderFee());
    assertNotNull(order.getCompletionDate());

    // 10 * 50.00 + 24.95 fee
    assertMoney("9475.05", trade.getAccountData(userID).getBalance());

    Collection<HoldingDataBean> holdings = trade.getHoldings(userID);
    assertEquals(1, holdings.size());
    HoldingDataBean holding = holdings.iterator().next();
    assertEquals(symbol, holding.getQuoteID());
    assertEquals(10.0, holding.getQuantity());
    assertMoney("50.00", holding.getPurchasePrice());
    assertEquals(holding.getHoldingID(), trade.getHolding(holding.getHoldingID()).getHoldingID());
  }

  @Test
  void synchronousSellCreditsProceedsLessFeeAndRemovesHolding() throws Exception {
    String symbol = newSymbol();
    trade.createQuote(symbol, "Sell Co", new BigDecimal("50.00"));
    String userID = newUser("10000.00");
    trade.buy(userID, symbol, 10, TradeConfig.SYNCH);
    Integer holdingID = trade.getHoldings(userID).iterator().next().getHoldingID();

    OrderDataBean order = trade.sell(userID, holdingID, TradeConfig.SYNCH);

    assertEquals("sell", order.getOrderType());
    assertEquals("closed", order.getOrderStatus());
    assertEquals(10.0, order.getQuantity());
    // 9475.05 after the buy, + 10 * 50.00 - 24.95 fee
    assertMoney("9950.10", trade.getAccountData(userID).getBalance());
    assertTrue(trade.getHoldings(userID).isEmpty());
    assertNull(trade.getHolding(holdingID));
  }

  @Test
  void sellOfUnknownHoldingIsCancelledAndLeavesBalanceUntouched() throws Exception {
    String userID = newUser("500.00");

    OrderDataBean order = trade.sell(userID, Integer.valueOf(987654), TradeConfig.SYNCH);

    assertEquals("cancelled", order.getOrderStatus());
    assertMoney("500.00", trade.getAccountData(userID).getBalance());
  }

  @Test
  void closedOrdersAreReportedOnceThenMarkedCompleted() throws Exception {
    String symbol = newSymbol();
    trade.createQuote(symbol, "Alert Co", new BigDecimal("5.00"));
    String userID = newUser("1000.00");
    trade.buy(userID, symbol, 2, TradeConfig.SYNCH);
    trade.buy(userID, symbol, 3, TradeConfig.SYNCH);

    Collection<OrderDataBean> closed = trade.getClosedOrders(userID);
    assertEquals(2, closed.size());
    closed.forEach(o -> assertEquals("completed", o.getOrderStatus()));

    assertTrue(trade.getClosedOrders(userID).isEmpty());
    Collection<OrderDataBean> all = trade.getOrders(userID);
    assertEquals(2, all.size());
    all.forEach(o -> assertTrue(o.isCompleted()));
  }

  @Test
  void completingAnAlreadyCompletedOrderDoesNotCreateAnotherHolding() throws Exception {
    String symbol = newSymbol();
    trade.createQuote(symbol, "Twice Co", new BigDecimal("8.00"));
    String userID = newUser("1000.00");
    OrderDataBean order = trade.buy(userID, symbol, 1, TradeConfig.SYNCH);
    trade.getClosedOrders(userID); // closed -> completed

    assertNull(trade.completeOrder(order.getOrderID(), false));
    assertEquals(1, trade.getHoldings(userID).size());
  }

  @Test
  void createOrderOpensOrderWithFeeAndCancelOrderCancelsIt() throws Exception {
    String symbol = newSymbol();
    trade.createQuote(symbol, "Cancel Co", new BigDecimal("40.00"));
    String userID = newUser("1000.00");
    AccountDataBean account = trade.getAccountData(userID);

    OrderDataBean order = trade.createOrder(account, trade.getQuote(symbol), null, "buy", 3);
    assertEquals("open", order.getOrderStatus());
    assertTrue(order.isOpen());
    assertMoney("24.95", order.getOrderFee());

    trade.cancelOrder(order.getOrderID(), false);

    OrderDataBean stored = trade.getOrders(userID).iterator().next();
    assertEquals(order.getOrderID(), stored.getOrderID());
    assertTrue(stored.isCancelled());
  }

  @Test
  void getOrdersReturnsAtMostFiveOrders() throws Exception {
    String symbol = newSymbol();
    trade.createQuote(symbol, "Many Co", new BigDecimal("1.00"));
    String userID = newUser("1000.00");
    for (int i = 0; i < 6; i++) {
      trade.buy(userID, symbol, 1, TradeConfig.SYNCH);
    }
    assertEquals(5, trade.getOrders(userID).size());
    assertEquals(6, trade.getHoldings(userID).size());
  }

  @Test
  void buyUpdatesQuoteVolumeAndPriceWithinTenPercentAndPublishesPriceChange() throws Exception {
    TradeConfig.setUpdateQuotePrices(true);
    String symbol = newSymbol();
    trade.createQuote(symbol, "Mover Co", new BigDecimal("20.00"));
    String userID = newUser("1000.00");
    int eventsBefore = harness.quotePriceChangeEvents.firedAsync.size();

    trade.buy(userID, symbol, 5, TradeConfig.SYNCH);

    QuoteDataBean quote = trade.getQuote(symbol);
    assertEquals(5.0, quote.getVolume());
    assertTrue(quote.getPrice().compareTo(new BigDecimal("18.00")) >= 0 && quote.getPrice().compareTo(new BigDecimal("22.00")) <= 0,
        "price " + quote.getPrice());
    assertMoney("20.00", quote.getOpen());
    assertEquals(quote.getPrice().subtract(quote.getOpen()).doubleValue(), quote.getChange(), 0.001);
    assertEquals(symbol, harness.recentQuotes.recentList().get(0).getSymbol());
    assertTrue(harness.quotePriceChangeEvents.firedAsync.size() > eventsBefore);
  }

  @Test
  void quoteUpdateAppliesChangeFactorAndAccumulatesVolume() throws Exception {
    TradeConfig.setUpdateQuotePrices(true);
    String symbol = newSymbol();
    trade.createQuote(symbol, "Factor Co", new BigDecimal("100.00"));

    trade.updateQuotePriceVolumeInt(symbol, new BigDecimal("1.10"), 7, false);
    QuoteDataBean quote = trade.updateQuotePriceVolumeInt(symbol, new BigDecimal("1.00"), 3, false);

    assertMoney("110.00", quote.getPrice());
    assertEquals(10.0, quote.getChange(), 0.001);
    assertEquals(10.0, quote.getVolume());
    assertMoney("110.00", trade.getQuote(symbol).getPrice());
  }

  @Test
  void pennyStockRecoversToSixDollars() throws Exception {
    TradeConfig.setUpdateQuotePrices(true);
    String symbol = newSymbol();
    trade.createQuote(symbol, "Penny Co", new BigDecimal("0.01"));

    QuoteDataBean quote = trade.updateQuotePriceVolumeInt(symbol, new BigDecimal("0.90"), 1, false);

    assertMoney("6.00", quote.getPrice());
  }

  @Test
  void stockAboveMaximumPriceSplitsInHalf() throws Exception {
    TradeConfig.setUpdateQuotePrices(true);
    String symbol = newSymbol();
    trade.createQuote(symbol, "Split Co", new BigDecimal("401.00"));

    QuoteDataBean quote = trade.updateQuotePriceVolumeInt(symbol, new BigDecimal("1.10"), 1, false);

    assertMoney("200.50", quote.getPrice());
  }

  @Test
  void quoteUpdatesAreSkippedWhenDisabled() throws Exception {
    String symbol = newSymbol();
    trade.createQuote(symbol, "Frozen Co", new BigDecimal("30.00"));

    QuoteDataBean result = trade.updateQuotePriceVolume(symbol, new BigDecimal("1.10"), 100);

    assertNull(result.getSymbol());
    QuoteDataBean stored = trade.getQuote(symbol);
    assertMoney("30.00", stored.getPrice());
    assertEquals(0.0, stored.getVolume());
  }

  @Test
  void quoteUpdateForUnknownSymbolFails() {
    TradeConfig.setUpdateQuotePrices(true);
    assertThrows(Exception.class, () -> trade.updateQuotePriceVolumeInt("s:999999", new BigDecimal("1.05"), 1, false));
  }

  @Test
  void asynchronousBuyIsCompletedByTheAsyncOrderSubmitter() throws Exception {
    String symbol = newSymbol();
    trade.createQuote(symbol, "Async Co", new BigDecimal("25.00"));
    String userID = newUser("1000.00");
    ExecutorService executor = Executors.newSingleThreadExecutor();
    TradeDirect asyncTrade = harness.newTradeDirect();
    try {
      harness.enableAsyncOrders(asyncTrade, executor);

      OrderDataBean order = asyncTrade.buy(userID, symbol, 4, TradeConfig.ASYNCH);
      assertEquals("buy", order.getOrderType());

      executor.shutdown();
      assertTrue(executor.awaitTermination(30, TimeUnit.SECONDS));
    } finally {
      executor.shutdownNow();
    }
    assertEquals(1, harness.asyncTransaction.commits.get());
    assertEquals(0, harness.asyncTransaction.rollbacks.get());

    List<HoldingDataBean> holdings = new ArrayList<>(trade.getHoldings(userID));
    assertEquals(1, holdings.size());
    assertEquals(4.0, holdings.get(0).getQuantity());
    assertEquals("closed", trade.getOrders(userID).iterator().next().getOrderStatus());
    // 4 * 25.00 + 24.95 fee
    assertMoney("875.05", trade.getAccountData(userID).getBalance());
  }

  @Test
  void unsupportedOperationsAreRejected() {
    assertThrows(UnsupportedOperationException.class, () -> trade.orderCompleted("uid:0", 1));
    assertThrows(UnsupportedOperationException.class, () -> trade.pingTwoPhase("s:0"));
    assertThrows(UnsupportedOperationException.class, () -> trade.investmentReturn(1.0, 2.0));
    assertEquals(TradeConfig.DIRECT, trade.getImpl());
  }
}
