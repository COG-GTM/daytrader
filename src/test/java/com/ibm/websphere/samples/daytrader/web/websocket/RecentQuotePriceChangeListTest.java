package com.ibm.websphere.samples.daytrader.web.websocket;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.HashSet;
import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.ibm.websphere.samples.daytrader.entities.QuoteDataBean;
import com.ibm.websphere.samples.daytrader.testsupport.DayTraderTestRuntime;
import com.ibm.websphere.samples.daytrader.testsupport.DirectEvent;
import com.ibm.websphere.samples.daytrader.util.RecentQuotePriceChangeList;
import com.ibm.websphere.samples.daytrader.util.TradeConfig;

// Covers RecentQuotePriceChangeList, the feed behind the market summary WebSocket: newest-first list of 5, "% of trades on Websocket" filter (config.xhtml), @QuotePriceChange event.
class RecentQuotePriceChangeListTest {

  private final LinkedBlockingQueue<String> notifications = new LinkedBlockingQueue<>();
  private final RecentQuotePriceChangeList list = new RecentQuotePriceChangeList();
  private int savedMaxQuotes;
  private int savedFrequency;

  @BeforeEach
  void wire() {
    savedMaxQuotes = TradeConfig.getMAX_QUOTES();
    savedFrequency = TradeConfig.getListQuotePriceChangeFrequency();
    DayTraderTestRuntime.inject(list, "mes", new DayTraderTestRuntime.TestManagedExecutor());
    DayTraderTestRuntime.inject(list, "quotePriceChangeEvent", new DirectEvent(notifications::add));
  }

  @AfterEach
  void restoreConfig() {
    TradeConfig.setMAX_QUOTES(savedMaxQuotes);
    TradeConfig.setListQuotePriceChangeFrequency(savedFrequency);
  }

  private void addQuotes(String... symbols) {
    for (String symbol : symbols) {
      list.add(new QuoteDataBean(symbol, symbol, 0, new BigDecimal("10.00"), new BigDecimal("10.00"), new BigDecimal("10.00"),
          new BigDecimal("10.00"), 0));
    }
  }

  @Test
  void keepsTheFiveMostRecentChangesNewestFirst() {
    TradeConfig.setMAX_QUOTES(100);
    TradeConfig.setListQuotePriceChangeFrequency(100);
    assertTrue(list.isEmpty());

    addQuotes("s:1", "s:2", "s:3", "s:4", "s:5", "s:6", "s:7");

    assertEquals(Arrays.asList("s:7", "s:6", "s:5", "s:4", "s:3"), list.recentList().stream().map(QuoteDataBean::getSymbol).collect(Collectors.toList()));
  }

  @Test
  void onlyStreamsTheConfiguredPercentageOfSymbols() throws Exception {
    TradeConfig.setMAX_QUOTES(100);
    TradeConfig.setListQuotePriceChangeFrequency(10); // symbols s:0 .. s:9 are streamed

    addQuotes("s:9", "s:10", "s:57");

    assertEquals(Arrays.asList("s:9"), list.recentList().stream().map(QuoteDataBean::getSymbol).collect(Collectors.toList()));
    assertEquals("quotePriceChange for symbol: s:9", notifications.poll(5, TimeUnit.SECONDS));
    assertNull(notifications.poll(200, TimeUnit.MILLISECONDS));
  }

  @Test
  void firesOneQuotePriceChangeEventPerStreamedQuote() throws Exception {
    TradeConfig.setMAX_QUOTES(100);
    TradeConfig.setListQuotePriceChangeFrequency(100);

    addQuotes("s:1", "s:2");

    List<String> delivered = Arrays.asList(notifications.poll(5, TimeUnit.SECONDS), notifications.poll(5, TimeUnit.SECONDS));
    assertEquals(new HashSet<>(Arrays.asList("quotePriceChange for symbol: s:1", "quotePriceChange for symbol: s:2")), new HashSet<>(delivered),
        "async events may arrive in either order");
    assertNull(notifications.poll(200, TimeUnit.MILLISECONDS));
  }
}
