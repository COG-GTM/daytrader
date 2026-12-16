package com.ibm.websphere.samples.daytrader.entities;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.Date;

import org.junit.jupiter.api.Test;

// Covers order type/status semantics (buy/sell, open/processing, completed/alertcompleted/cancelled), cancel, symbol and identity in entities/OrderDataBean.java.
class OrderDataBeanTest {

  private static OrderDataBean order(String type, String status) {
    return new OrderDataBean(1, type, status, new Date(), null, 10, new BigDecimal("5.00"), new BigDecimal("24.95"), "s:1");
  }

  @Test
  void orderTypeIsCaseInsensitive() {
    assertTrue(order("BUY", "open").isBuy());
    assertFalse(order("buy", "open").isSell());
    assertTrue(order("Sell", "open").isSell());
    assertFalse(order("sell", "open").isBuy());
  }

  @Test
  void openAndProcessingOrdersAreOpen() {
    assertTrue(order("buy", "open").isOpen());
    assertTrue(order("buy", "PROCESSING").isOpen());
    assertFalse(order("buy", "closed").isOpen());
    assertFalse(order("buy", "completed").isOpen());
  }

  @Test
  void completedAlertCompletedAndCancelledOrdersAreCompleted() {
    assertTrue(order("buy", "completed").isCompleted());
    assertTrue(order("buy", "alertcompleted").isCompleted());
    assertTrue(order("buy", "cancelled").isCompleted());
    assertFalse(order("buy", "open").isCompleted());
  }

  @Test
  void cancelMarksOrderCancelled() {
    OrderDataBean order = order("buy", "open");
    assertFalse(order.isCancelled());

    order.cancel();

    assertTrue(order.isCancelled());
    assertEquals("cancelled", order.getOrderStatus());
  }

  @Test
  void symbolComesFromQuoteWhenAttached() {
    OrderDataBean order = order("buy", "open");
    assertEquals("s:1", order.getSymbol());
    order.setQuote(new QuoteDataBean("s:9"));
    assertEquals("s:9", order.getSymbol());
  }

  @Test
  void ordersAreEqualByOrderId() {
    OrderDataBean a = order("buy", "open");
    OrderDataBean b = order("sell", "closed");
    assertEquals(a, b);
    assertEquals(a.hashCode(), b.hashCode());
    b.setOrderID(2);
    assertNotEquals(a, b);
    assertNotEquals(a, "order");
  }

  @Test
  void descriptionsIncludeKeyFields() {
    OrderDataBean order = order("buy", "open");
    assertTrue(order.toString().contains("orderType: buy"), order.toString());
    assertTrue(order.toHTML().contains("s:1"), order.toHTML());
  }
}
