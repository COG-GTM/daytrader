package com.ibm.websphere.samples.daytrader.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.ibm.websphere.samples.daytrader.entities.QuoteDataBean;
import com.ibm.websphere.samples.daytrader.impl.direct.RecordingEvent;
import com.ibm.websphere.samples.daytrader.impl.direct.TradeHarness;

// Covers the five most recent quote price changes and the change-frequency filter in util/RecentQuotePriceChangeList.java (feeds the market-summary websocket).
class RecentQuotePriceChangeListTest {

  private final int maxQuotes = TradeConfig.getMAX_QUOTES();
  private final int frequency = TradeConfig.getListQuotePriceChangeFrequency();
  private RecentQuotePriceChangeList list;
  private RecordingEvent<String> events;

  @BeforeEach
  void setUp() throws Exception {
    list = new RecentQuotePriceChangeList();
    events = new RecordingEvent<>();
    TradeHarness.inject(list, "quotePriceChangeEvent", events);
  }

  @AfterEach
  void restore() {
    TradeConfig.setMAX_QUOTES(maxQuotes);
    TradeConfig.setListQuotePriceChangeFrequency(frequency);
  }

  private static QuoteDataBean quote(String symbol) {
    return new QuoteDataBean(symbol, symbol, 0, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, 0);
  }

  @Test
  void keepsTheFiveMostRecentChangesNewestFirst() {
    assertTrue(list.isEmpty());
    for (int i = 0; i < 7; i++) {
      list.add(quote("s:" + i));
    }

    assertEquals(5, list.recentList().size());
    assertEquals("s:6", list.recentList().get(0).getSymbol());
    assertEquals("s:2", list.recentList().get(4).getSymbol());
    assertEquals(7, events.firedAsync.size());
    assertTrue(events.firedAsync.get(6).contains("s:6"));
  }

  @Test
  void onlySymbolsWithinTheChangeFrequencyAreTracked() {
    TradeConfig.setMAX_QUOTES(100);
    TradeConfig.setListQuotePriceChangeFrequency(10);

    list.add(quote("s:50"));
    assertTrue(list.isEmpty());
    assertTrue(events.firedAsync.isEmpty());

    list.add(quote("s:5"));
    assertFalse(list.isEmpty());
    assertEquals(1, events.firedAsync.size());
  }
}
