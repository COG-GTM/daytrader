package com.ibm.websphere.samples.daytrader.impl.direct;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.math.BigDecimal;
import java.util.Collection;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.ibm.websphere.samples.daytrader.beans.MarketSummaryDataBean;
import com.ibm.websphere.samples.daytrader.entities.AccountDataBean;
import com.ibm.websphere.samples.daytrader.entities.AccountProfileDataBean;
import com.ibm.websphere.samples.daytrader.entities.HoldingDataBean;
import com.ibm.websphere.samples.daytrader.entities.OrderDataBean;
import com.ibm.websphere.samples.daytrader.util.FinancialUtils;
import com.ibm.websphere.samples.daytrader.util.TradeConfig;

// End-to-end trading session from README.md / docs/tradeFAQ.html: populate -> register -> login -> market summary -> quote -> buy -> portfolio -> sell -> order alerts -> profile update -> logout -> reset.
class TradingSessionFlowTest {

  private static final BigDecimal FEE = new BigDecimal("24.95");

  private final int maxUsers = TradeConfig.getMAX_USERS();
  private final int maxQuotes = TradeConfig.getMAX_QUOTES();

  @AfterEach
  void restoreConfig() {
    TradeConfig.setMAX_USERS(maxUsers);
    TradeConfig.setMAX_QUOTES(maxQuotes);
    TradeConfig.setPublishQuotePriceChange(true);
    TradeConfig.setMarketSummaryInterval(20);
  }

  private static BigDecimal cost(OrderDataBean order) {
    return order.getPrice().multiply(BigDecimal.valueOf(order.getQuantity()));
  }

  @Test
  void newUserTradesThroughAFullSession() throws Exception {
    TradeConfig.setMAX_QUOTES(5);
    TradeConfig.setMAX_USERS(2);
    TradeConfig.setPublishQuotePriceChange(false);
    TradeConfig.setUpdateQuotePrices(true);
    TradeConfig.setOrderProcessingMode(TradeConfig.SYNCH);
    TradeConfig.setMarketSummaryInterval(0);
    TradeHarness harness = TradeHarness.onFreshDatabase("e2e");
    TradeDirectDBUtils utils = harness.dbUtils();
    TradeDirect trade = harness.trade;
    utils.buildDB(new PrintWriter(new StringWriter()), null);

    // register + login
    String userID = "ru:e2e-trader";
    BigDecimal openBalance = new BigDecimal("50000.00");
    assertNotNull(trade.register(userID, "pw", "Eve Endtoend", "5 Flow St", "eve@example.com", "4000-0000-0000-0002", openBalance));
    assertEquals(1, trade.login(userID, "pw").getLoginCount());

    // market summary and quote lookup
    MarketSummaryDataBean summary = trade.getMarketSummary();
    assertFalse(summary.getTopGainers().isEmpty());
    assertTrue(summary.getTSIA().compareTo(BigDecimal.ZERO) > 0);
    assertNotNull(trade.getQuote("s:1"));

    // buy two positions
    OrderDataBean buy1 = trade.buy(userID, "s:1", 100, TradeConfig.SYNCH);
    OrderDataBean buy2 = trade.buy(userID, "s:2", 50, TradeConfig.SYNCH);
    BigDecimal expected = openBalance.subtract(cost(buy1)).subtract(FEE).subtract(cost(buy2)).subtract(FEE);
    assertEquals(0, expected.compareTo(trade.getAccountData(userID).getBalance()));

    // portfolio
    Collection<HoldingDataBean> holdings = trade.getHoldings(userID);
    assertEquals(2, holdings.size());
    assertEquals(0, cost(buy1).add(cost(buy2)).compareTo(FinancialUtils.computeHoldingsTotal(holdings)));
    HoldingDataBean s1 = holdings.stream().filter(h -> "s:1".equals(h.getQuoteID())).findFirst().get();

    // sell one position
    OrderDataBean sell = trade.sell(userID, s1.getHoldingID(), TradeConfig.SYNCH);
    assertEquals("closed", sell.getOrderStatus());
    expected = expected.add(cost(sell)).subtract(FEE);
    assertEquals(0, expected.compareTo(trade.getAccountData(userID).getBalance()));
    assertEquals(1, trade.getHoldings(userID).size());

    // completed-order alerts are delivered once
    assertEquals(3, trade.getClosedOrders(userID).size());
    assertTrue(trade.getClosedOrders(userID).isEmpty());
    assertEquals(3, trade.getOrders(userID).size());

    // profile update, logout
    trade.updateAccountProfile(new AccountProfileDataBean(userID, "pw2", "Eve Updated", "6 Flow St", "eve2@example.com", "4000-0000-0000-0010"));
    trade.logout(userID);
    assertNull(trade.login(userID, "pw"));
    AccountDataBean account = trade.login(userID, "pw2");
    assertEquals(2, account.getLoginCount());
    assertEquals(1, account.getLogoutCount());

    // reset removes the newly registered user and its trades
    Integer accountID = account.getAccountID();
    assertEquals(1, utils.resetTrade(false).getNewUserCount());
    assertNull(trade.getAccountData(userID));
    assertNull(trade.getAccountProfileData(userID));
    assertEquals(0, harness.countRows("select count(*) from accountprofileejb where userid = ?", userID));
    assertEquals(0, harness.countRows("select count(*) from orderejb where account_accountid = ?", accountID));
    assertEquals(0, harness.countRows("select count(*) from holdingejb where account_accountid = ?", accountID));
  }
}
