package com.ibm.websphere.samples.daytrader.beans;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;

import javax.json.JsonObject;

import org.junit.jupiter.api.Test;

import com.ibm.websphere.samples.daytrader.entities.QuoteDataBean;

// Covers the market summary snapshot (TSIA gain %, gainers/losers, JSON/HTML views) in beans/MarketSummaryDataBean.java and run statistics in beans/RunStatsDataBean.java.
class MarketSummaryDataBeanTest {

  private static QuoteDataBean quote(String symbol, String price, double change) {
    BigDecimal p = new BigDecimal(price);
    return new QuoteDataBean(symbol, symbol, 0, p, p, p, p, change);
  }

  @Test
  void gainPercentComparesIndexToOpeningIndex() {
    MarketSummaryDataBean summary = new MarketSummaryDataBean(new BigDecimal("110.00"), new BigDecimal("100.00"), 50,
        Collections.emptyList(), Collections.emptyList());

    assertEquals(0, new BigDecimal("10").compareTo(summary.getGainPercent()));
    assertNotNull(summary.getSummaryDate());
  }

  @Test
  void jsonListsGainersLosersIndexAndVolume() {
    MarketSummaryDataBean summary = new MarketSummaryDataBean(new BigDecimal("101.50"), new BigDecimal("100.00"), 1234,
        Arrays.asList(quote("s:1", "12.00", 2.0), quote("s:2", "8.00", 1.0)), Arrays.asList(quote("s:3", "5.00", -3.0)));

    JsonObject json = summary.toJSON();

    assertEquals("s:1", json.getString("gainer1_stock"));
    assertEquals("$12.00", json.getString("gainer1_price"));
    assertEquals(2.0, json.getJsonNumber("gainer1_change").doubleValue());
    assertEquals("s:2", json.getString("gainer2_stock"));
    assertEquals("s:3", json.getString("loser1_stock"));
    assertEquals(-3.0, json.getJsonNumber("loser1_change").doubleValue());
    assertEquals(0, new BigDecimal("101.50").compareTo(json.getJsonNumber("tsia").bigDecimalValue()));
    assertEquals(1234.0, json.getJsonNumber("volume").doubleValue());
    assertTrue(json.containsKey("date"));
  }

  @Test
  void textViewsListMoversAndToleratesMissingLists() {
    MarketSummaryDataBean summary = new MarketSummaryDataBean(new BigDecimal("1.00"), new BigDecimal("1.00"), 0,
        Arrays.asList(quote("s:1", "1.00", 0.5)), Arrays.asList(quote("s:2", "1.00", -0.5)));
    assertTrue(summary.toString().contains("Current Top Gainers") && summary.toString().contains("s:2"));
    assertTrue(summary.toHTML().contains("Current Top Losers") && summary.toHTML().contains("s:1"));

    MarketSummaryDataBean empty = new MarketSummaryDataBean();
    empty.setTSIA(BigDecimal.ONE);
    empty.setOpenTSIA(BigDecimal.ONE);
    assertTrue(empty.toString().contains("TSIA"));
    assertTrue(empty.toHTML().contains("TSIA"));
  }

  @Test
  void randomInstanceHasFiveGainersAndFiveLosers() {
    MarketSummaryDataBean summary = MarketSummaryDataBean.getRandomInstance();
    assertEquals(5, summary.getTopGainers().size());
    assertEquals(5, summary.getTopLosers().size());
  }

  @Test
  void runStatsDescribeEveryCounter() {
    RunStatsDataBean stats = new RunStatsDataBean();
    stats.setTradeUserCount(3);
    stats.setNewUserCount(1);
    stats.setCancelledOrderCount(2);
    stats.setDeletedOrderCount(4);

    String text = stats.toString();
    assertTrue(text.contains("tradeUserCount: 3"), text);
    assertTrue(text.contains("newUserCount: 1"), text);
    assertTrue(text.contains("cancelledOrderCount: 2"), text);
    assertTrue(text.contains("deletedOrderCount: 4"), text);
  }
}
