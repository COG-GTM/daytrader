package com.ibm.websphere.samples.daytrader.impl.direct;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.ibm.websphere.samples.daytrader.beans.MarketSummaryDataBean;
import com.ibm.websphere.samples.daytrader.entities.QuoteDataBean;
import com.ibm.websphere.samples.daytrader.util.TradeConfig;

// Covers the documented market summary (TSIA, open TSIA, volume, top gainers/losers) from TradeServices.getMarketSummary, implemented in impl/direct/TradeDirect.java.
class TradeDirectMarketSummaryTest {

  private static final String[] FACTORS = { "0.90", "0.95", "1.00", "1.02", "1.05", "1.08", "1.10" };

  private static TradeHarness harness;

  @BeforeAll
  static void createMarket() throws Exception {
    harness = TradeHarness.onFreshDatabase("market");
    TradeConfig.setPublishQuotePriceChange(false);
    TradeConfig.setUpdateQuotePrices(true);
    try {
      for (int i = 0; i < FACTORS.length; i++) {
        String symbol = "s:" + i;
        harness.trade.createQuote(symbol, "S" + i + " Incorporated", new BigDecimal("100.00"));
        harness.trade.updateQuotePriceVolumeInt(symbol, new BigDecimal(FACTORS[i]), i + 1, false);
      }
    } finally {
      TradeConfig.setPublishQuotePriceChange(true);
    }
  }

  @AfterEach
  void restoreInterval() {
    TradeConfig.setMarketSummaryInterval(20);
  }

  private static List<Double> changes(java.util.Collection<QuoteDataBean> quotes) {
    return quotes.stream().map(QuoteDataBean::getChange).collect(Collectors.toList());
  }

  @Test
  void summaryReportsIndexVolumeAndRankedGainersAndLosers() throws Exception {
    int eventsBefore = harness.marketSummaryEvents.firedAsync.size();

    MarketSummaryDataBean summary = harness.trade.getMarketSummaryInternal();

    // prices after update: 90, 95, 100, 102, 105, 108, 110 -> average 101.43; all opened at 100.00
    assertEquals(101.43, summary.getTSIA().doubleValue(), 0.01);
    assertEquals(0, new BigDecimal("100.00").compareTo(summary.getOpenTSIA()));
    assertEquals(28.0, summary.getVolume());
    assertTrue(summary.getGainPercent().doubleValue() > 0);
    assertEquals(java.util.Arrays.asList(10.0, 8.0, 5.0, 2.0, 0.0), changes(summary.getTopGainers()));
    assertEquals(java.util.Arrays.asList(-10.0, -5.0, 0.0, 2.0, 5.0), changes(summary.getTopLosers()));
    assertEquals("s:6", summary.getTopGainers().iterator().next().getSymbol());
    assertEquals("s:0", summary.getTopLosers().iterator().next().getSymbol());
    assertTrue(harness.marketSummaryEvents.firedAsync.size() > eventsBefore);
  }

  @Test
  void zeroIntervalRecomputesOnEveryCall() throws Exception {
    TradeConfig.setMarketSummaryInterval(0);

    MarketSummaryDataBean first = harness.trade.getMarketSummary();
    MarketSummaryDataBean second = harness.trade.getMarketSummary();

    assertNotSame(first, second);
    assertEquals(28.0, second.getVolume());
  }

  @Test
  void negativeIntervalServesTheCachedSummary() throws Exception {
    TradeConfig.setMarketSummaryInterval(-1);

    MarketSummaryDataBean cached = harness.trade.getMarketSummary();

    assertNotNull(cached);
    assertSame(cached, harness.trade.getMarketSummary());
  }

  @Test
  void emptyMarketHasZeroIndexAndNoMovers() throws Exception {
    MarketSummaryDataBean summary = TradeHarness.onFreshDatabase("empty-market").trade.getMarketSummaryInternal();

    assertEquals(0, BigDecimal.ZERO.compareTo(summary.getTSIA()));
    assertEquals(0, BigDecimal.ZERO.compareTo(summary.getGainPercent()));
    assertEquals(0.0, summary.getVolume());
    assertTrue(summary.getTopGainers().isEmpty());
    assertTrue(summary.getTopLosers().isEmpty());
  }
}
