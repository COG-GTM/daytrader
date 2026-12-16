package com.ibm.websphere.samples.daytrader.web.jsf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.Date;

import org.junit.jupiter.api.Test;

// Covers HoldingData and OrderData, the portfolio.xhtml / order.xhtml / account.xhtml row beans: order totals and holding gain rendering.
class HoldingAndOrderDataTest {

  @Test
  void orderWithPriceHasTotalOfPriceTimesQuantity() {
    Date opened = new Date(1_000);
    Date completed = new Date(2_000);
    OrderData order = new OrderData(7, "closed", opened, completed, new BigDecimal("24.95"), "buy", 40, "s:3", new BigDecimal("12.25"));

    assertEquals(0, new BigDecimal("490.00").compareTo(order.getTotal()));
    assertEquals(Integer.valueOf(7), order.getOrderID());
    assertEquals("closed", order.getOrderStatus());
    assertEquals(opened, order.getOpenDate());
    assertEquals(completed, order.getCompletionDate());
    assertEquals(new BigDecimal("24.95"), order.getOrderFee());
    assertEquals("buy", order.getOrderType());
    assertEquals(40, order.getQuantity());
    assertEquals("s:3", order.getSymbol());
  }

  @Test
  void orderWithoutPriceHasNoTotalUntilOneIsSet() {
    OrderData order = new OrderData(8, "open", new Date(), null, new BigDecimal("24.95"), "sell", 10, "s:4");
    assertNull(order.getPrice());
    assertNull(order.getTotal());

    order.setPrice(new BigDecimal("3.00"));
    order.setTotal(order.getPrice().multiply(new BigDecimal(order.getQuantity())));
    assertEquals(0, new BigDecimal("30").compareTo(order.getTotal()));
  }

  @Test
  void holdingRendersItsGainForThePortfolioPage() {
    HoldingData holding = new HoldingData();
    holding.setHoldingID(3);
    holding.setQuoteID("s:9");
    holding.setQuantity(100);
    holding.setPurchasePrice(new BigDecimal("10.00"));
    holding.setPrice(new BigDecimal("9.50"));
    holding.setBasis(new BigDecimal("1000.00"));
    holding.setMarketValue(new BigDecimal("950.00"));
    holding.setGain(new BigDecimal("-50.00"));
    Date purchased = new Date();
    holding.setPurchaseDate(purchased);

    assertTrue(holding.getGainHTML().startsWith("<FONT color=\"#ff0000\">-50.00</FONT>"));
    assertTrue(holding.getGainHTML().contains("arrowdown.gif"));
    assertEquals(Integer.valueOf(3), holding.getHoldingID());
    assertEquals("s:9", holding.getQuoteID());
    assertEquals(100, holding.getQuantity());
    assertEquals(new BigDecimal("10.00"), holding.getPurchasePrice());
    assertEquals(new BigDecimal("9.50"), holding.getPrice());
    assertEquals(new BigDecimal("1000.00"), holding.getBasis());
    assertEquals(new BigDecimal("950.00"), holding.getMarketValue());
    assertEquals(purchased, holding.getPurchaseDate());
  }
}
