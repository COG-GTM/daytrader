package com.ibm.websphere.samples.daytrader.web.jsf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

// Covers QuoteData, the quote row bean behind quote.xhtml and marketSummary.xhtml: change, range, gain, gain % and their HTML rendering.
class QuoteDataTest {

  @Test
  void marketSummaryRowComputesChangeFromOpenToCurrentPrice() {
    QuoteData up = new QuoteData(new BigDecimal("12.50"), new BigDecimal("10.00"), "s:1");
    QuoteData down = new QuoteData(new BigDecimal("8.75"), new BigDecimal("10.00"), "s:2");

    assertEquals(2.50, up.getChange());
    assertEquals(-1.25, down.getChange());
    assertEquals("s:1", up.getSymbol());
    assertEquals(new BigDecimal("12.50"), up.getPrice());
    assertEquals(new BigDecimal("10.00"), up.getOpen());
  }

  @Test
  void quoteRowComputesRangeGainAndGainPercent() {
    QuoteData quote = new QuoteData(new BigDecimal("20.00"), new BigDecimal("25.00"), "s:7", new BigDecimal("26.00"), new BigDecimal("19.50"),
        "S7 Incorporated", 1500.0, 5.0);

    assertEquals("26.00-19.50", quote.getRange());
    assertEquals(new BigDecimal("5.00"), quote.getGain());
    assertEquals(new BigDecimal("25.00"), quote.getGainPercent());
    assertEquals("S7 Incorporated", quote.getCompanyName());
    assertEquals(1500.0, quote.getVolume());
    assertEquals(new BigDecimal("26.00"), quote.getHigh());
    assertEquals(new BigDecimal("19.50"), quote.getLow());
  }

  @Test
  void rendersGainsGreenWithAnUpArrowAndLossesRedWithADownArrow() {
    QuoteData gain = new QuoteData(new BigDecimal("10.00"), new BigDecimal("11.00"), "s:1", new BigDecimal("11.00"), new BigDecimal("10.00"), "S1",
        1.0, 1.0);
    QuoteData loss = new QuoteData(new BigDecimal("10.00"), new BigDecimal("9.00"), "s:2", new BigDecimal("10.00"), new BigDecimal("9.00"), "S2", 1.0,
        -1.0);

    assertEquals("<FONT color=\"#009900\">1.00</FONT><IMG src=\"images/arrowup.gif\" width=\"10\" height=\"10\" border=\"0\"></IMG>",
        gain.getChangeHTML());
    assertEquals("<FONT color=\"#cc0000\">-1.00</FONT><IMG src=\"images/arrowdown.gif\" width=\"10\" height=\"10\" border=\"0\"></IMG>",
        loss.getChangeHTML());
    assertTrue(gain.getGainHTML().contains("#009900") && gain.getGainHTML().contains("1.00"));
    assertTrue(loss.getGainHTML().contains("#ff0000") && loss.getGainHTML().contains("-1.00"));
    assertEquals("(<B><FONT color=\"#009900\">+10.00%</FONT></B>)<IMG src=\"images/arrowup.gif\" width=\"10\" height=\"10\" border=\"0\"></IMG>",
        gain.getGainPercentHTML());
    assertTrue(loss.getGainPercentHTML().contains("-10.00%"));
  }

  @Test
  void gainPercentIsKeptAtTwoDecimalPlaces() {
    QuoteData quote = new QuoteData(new BigDecimal("1.00"), new BigDecimal("1.00"), "s:1");
    quote.setGainPercent(new BigDecimal("12.5"));
    assertEquals(new BigDecimal("12.50"), quote.getGainPercent());
  }
}
