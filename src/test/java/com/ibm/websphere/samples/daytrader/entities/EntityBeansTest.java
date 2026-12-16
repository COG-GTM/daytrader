package com.ibm.websphere.samples.daytrader.entities;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.Date;

import org.junit.jupiter.api.Test;

// Covers identity (equals/hashCode by primary key), relationships and descriptions of the account, profile, holding and quote entities in entities/*.java (schema: dbscripts/derby/Table.ddl).
class EntityBeansTest {

  @Test
  void accountsAreEqualByAccountId() {
    AccountDataBean a = new AccountDataBean(7, 1, 0, new Date(), new Date(), new BigDecimal("10.00"), new BigDecimal("10.00"), "uid:7");
    AccountDataBean b = new AccountDataBean(7, 9, 9, null, null, BigDecimal.ZERO, BigDecimal.ZERO, "uid:other");
    assertEquals(a, b);
    assertEquals(a.hashCode(), b.hashCode());
    b.setAccountID(8);
    assertNotEquals(a, b);
    assertNotEquals(new AccountDataBean(), a);
    assertTrue(a.toString().contains("uid:7") && a.toHTML().contains("uid:7"));
  }

  @Test
  void profilesAreEqualByUserId() {
    AccountProfileDataBean a = new AccountProfileDataBean("uid:1", "pw", "A", "addr", "a@example.com", "cc");
    AccountProfileDataBean b = new AccountProfileDataBean("uid:1", "other", "B", "addr2", "b@example.com", "cc2");
    assertEquals(a, b);
    assertEquals(a.hashCode(), b.hashCode());
    assertNotEquals(a, new AccountProfileDataBean("uid:2", "pw", "A", "addr", "a@example.com", "cc"));
    assertTrue(a.toString().contains("uid:1") && a.toHTML().contains("uid:1"));
  }

  @Test
  void holdingQuoteIdComesFromAttachedQuote() {
    HoldingDataBean holding = new HoldingDataBean(1, 5, new BigDecimal("2.00"), new Date(), "s:1");
    assertEquals("s:1", holding.getQuoteID());

    holding.setQuote(new QuoteDataBean("s:2"));
    assertEquals("s:2", holding.getQuoteID());

    AccountDataBean account = new AccountDataBean();
    HoldingDataBean owned = new HoldingDataBean(3, new BigDecimal("4.00"), new Date(), account, new QuoteDataBean("s:3"));
    assertEquals("s:3", owned.getQuoteID());
    assertEquals(account, owned.getAccount());
  }

  @Test
  void holdingsAreEqualByHoldingId() {
    HoldingDataBean a = new HoldingDataBean(1, 5, new BigDecimal("2.00"), new Date(), "s:1");
    HoldingDataBean b = new HoldingDataBean(1, 9, new BigDecimal("3.00"), new Date(), "s:9");
    assertEquals(a, b);
    assertEquals(a.hashCode(), b.hashCode());
    assertNotEquals(a, new HoldingDataBean(2, 5, new BigDecimal("2.00"), new Date(), "s:1"));
    assertTrue(a.toString().contains("s:1") && a.toHTML().contains("s:1"));
  }

  @Test
  void quotesAreEqualBySymbolAndZeroQuoteHasOnlyASymbol() {
    QuoteDataBean zero = new QuoteDataBean("s:4");
    assertEquals("s:4", zero.getSymbol());
    assertNull(zero.getPrice());
    assertEquals(0.0, zero.getVolume());

    QuoteDataBean full = new QuoteDataBean("s:4", "S4", 10, BigDecimal.TEN, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.TEN, 9.0);
    assertEquals(zero, full);
    assertEquals(zero.hashCode(), full.hashCode());
    assertEquals(BigDecimal.ONE, full.getOpen());
    assertEquals(9.0, full.getChange());
    assertNotEquals(full, new QuoteDataBean("s:5"));
    assertTrue(full.toString().contains("S4") && full.toHTML().contains("S4"));
  }

  @Test
  void randomInstancesUseTradeNamingConventions() {
    assertTrue(QuoteDataBean.getRandomInstance().getSymbol().matches("s:\\d+"));
    assertTrue(HoldingDataBean.getRandomInstance().getQuoteID().matches("s:\\d+"));
    assertTrue(AccountProfileDataBean.getRandomInstance().getUserID().matches("uid:\\d+"));
    assertTrue(AccountDataBean.getRandomInstance().getProfileID().matches("uid:\\d+"));
    OrderDataBean order = OrderDataBean.getRandomInstance();
    assertTrue(order.getSymbol().matches("s:\\d+"));
  }
}
