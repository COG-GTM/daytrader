package com.ibm.websphere.samples.daytrader.util;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

// Covers order fees, runtime configuration parsing, user/symbol generation and the scenario mix in util/TradeConfig.java (docs/tradeFAQ.html "run-time configuration").
class TradeConfigTest {

  private final int maxUsers = TradeConfig.getMAX_USERS();
  private final int maxQuotes = TradeConfig.getMAX_QUOTES();
  private final int orderMode = TradeConfig.getOrderProcessingMode();

  @AfterEach
  void restore() {
    TradeConfig.setMAX_USERS(maxUsers);
    TradeConfig.setMAX_QUOTES(maxQuotes);
    TradeConfig.setOrderProcessingMode(orderMode);
  }

  @Test
  void buyAndSellOrdersCarryTheFlatFeeOtherOrdersAreFree() {
    assertEquals(new BigDecimal("24.95"), TradeConfig.getOrderFee("buy"));
    assertEquals(new BigDecimal("24.95"), TradeConfig.getOrderFee("SELL"));
    assertEquals(0, BigDecimal.ZERO.compareTo(TradeConfig.getOrderFee("cash")));
  }

  @Test
  void orderProcessingModesMatchTheFaq() {
    assertArrayEquals(new String[] { "Sync", "Async", "Async_2-Phase" }, TradeConfig.getOrderProcessingModeNames());
  }

  @Test
  void configParamSetsOrderModeByNameIgnoringCase() {
    TradeConfig.setConfigParam(" orderProcessingMode ", " async ");
    assertEquals(TradeConfig.ASYNCH, TradeConfig.getOrderProcessingMode());

    TradeConfig.setConfigParam("orderProcessingMode", "no-such-mode");
    assertEquals(TradeConfig.ASYNCH, TradeConfig.getOrderProcessingMode());
  }

  @Test
  void configParamParsesLimitsAndKeepsCurrentValueOnBadInput() {
    TradeConfig.setConfigParam("maxUsers", "42");
    TradeConfig.setConfigParam("maxQuotes", "77");
    assertEquals(42, TradeConfig.getMAX_USERS());
    assertEquals(77, TradeConfig.getMAX_QUOTES());

    TradeConfig.setConfigParam("maxUsers", "lots");
    TradeConfig.setConfigParam("maxQuotes", null);
    TradeConfig.setConfigParam("  ", "5");
    TradeConfig.setConfigParam(null, "5");
    assertEquals(42, TradeConfig.getMAX_USERS());
    assertEquals(77, TradeConfig.getMAX_QUOTES());
  }

  @Test
  void sequentialUserIdsWrapAtMaxUsers() {
    TradeConfig.setMAX_USERS(3);
    String id = null;
    for (int i = 0; i < 10 && !"uid:0".equals(id); i++) {
      id = TradeConfig.nextUserID();
    }
    assertEquals("uid:0", id);
    assertEquals("uid:1", TradeConfig.nextUserID());
    assertEquals("uid:2", TradeConfig.nextUserID());
    assertEquals("uid:0", TradeConfig.nextUserID());
  }

  @Test
  void generatedIdentifiersFollowTheDocumentedNaming() {
    assertTrue(TradeConfig.rndUserID().matches("uid:\\d+"));
    String newUser = TradeConfig.rndNewUserID();
    assertTrue(newUser.startsWith(TradeConfig.newUserPrefix));
    assertNotEquals(newUser, TradeConfig.rndNewUserID());
    assertEquals("uid0", TradeConfig.rndEmail("uid:0").split("@")[0]);
  }

  @Test
  void randomSymbolsStayWithinTheConfiguredQuotes() {
    TradeConfig.setMAX_QUOTES(5);
    for (int i = 0; i < 200; i++) {
      int n = Integer.parseInt(TradeConfig.rndSymbol().substring(2));
      assertTrue(n >= 0 && n < 5, "symbol s:" + n);
    }
    for (String symbol : TradeConfig.rndSymbols().split(",")) {
      assertTrue(symbol.matches("s:[0-4]"), symbol);
    }
  }

  @Test
  void priceChangeFactorStaysWithinTenPercent() {
    for (int i = 0; i < 500; i++) {
      BigDecimal factor = TradeConfig.getRandomPriceChangeFactor();
      assertTrue(factor.compareTo(new BigDecimal("0.90")) >= 0 && factor.compareTo(new BigDecimal("1.10")) <= 0, factor.toString());
      assertEquals(2, factor.scale());
    }
  }

  @Test
  void randomPricesAndQuantitiesAreBetweenOneAndTwoHundred() {
    for (int i = 0; i < 500; i++) {
      float price = TradeConfig.rndPrice();
      float quantity = TradeConfig.rndQuantity();
      assertTrue(price >= 1 && price <= 200, "price " + price);
      assertTrue(quantity >= 1 && quantity <= 200, "quantity " + quantity);
    }
  }

  @Test
  void scenarioActionsFollowTheStandardMixWhichNeverPicksLogin() {
    String valid = "hqloraps bu".replace(" ", "");
    for (int i = 0; i < 1000; i++) {
      char action = TradeConfig.getScenarioAction(true);
      assertTrue(valid.indexOf(action) >= 0, "action " + action);
      assertNotEquals('l', action);
    }
  }
}
