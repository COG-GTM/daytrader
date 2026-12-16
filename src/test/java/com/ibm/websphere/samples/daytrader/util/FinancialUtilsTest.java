package com.ibm.websphere.samples.daytrader.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Date;

import org.junit.jupiter.api.Test;

import com.ibm.websphere.samples.daytrader.entities.HoldingDataBean;

// Covers gain, gain-percent and holdings-total math plus the up/down HTML markers in util/FinancialUtils.java.
class FinancialUtilsTest {

  @Test
  void gainIsCurrentMinusOpenAtTwoDecimals() {
    assertEquals(new BigDecimal("25.50"), FinancialUtils.computeGain(new BigDecimal("125.50"), new BigDecimal("100.00")));
    assertEquals(new BigDecimal("-10.00"), FinancialUtils.computeGain(new BigDecimal("90"), new BigDecimal("100")));
  }

  @Test
  void gainPercentIsRelativeToOpenBalance() {
    assertEquals(0, new BigDecimal("25").compareTo(FinancialUtils.computeGainPercent(new BigDecimal("125.00"), new BigDecimal("100.00"))));
    assertEquals(0, new BigDecimal("-50").compareTo(FinancialUtils.computeGainPercent(new BigDecimal("50.00"), new BigDecimal("100.00"))));
  }

  @Test
  void gainPercentWithZeroOpenBalanceIsZero() {
    assertEquals(0, BigDecimal.ZERO.compareTo(FinancialUtils.computeGainPercent(new BigDecimal("10.00"), new BigDecimal("0.00"))));
  }

  @Test
  void holdingsTotalSumsQuantityTimesPurchasePrice() {
    HoldingDataBean a = new HoldingDataBean(1, 10, new BigDecimal("12.50"), new Date(), "s:1");
    HoldingDataBean b = new HoldingDataBean(2, 3, new BigDecimal("100.00"), new Date(), "s:2");

    assertEquals(new BigDecimal("425.00"), FinancialUtils.computeHoldingsTotal(Arrays.asList(a, b)));
  }

  @Test
  void holdingsTotalOfNoHoldingsIsZero() {
    assertEquals(0, BigDecimal.ZERO.compareTo(FinancialUtils.computeHoldingsTotal(null)));
    assertEquals(0, BigDecimal.ZERO.compareTo(FinancialUtils.computeHoldingsTotal(Arrays.asList())));
  }

  @Test
  void htmlMarkersShowRedDownArrowForLossesAndGreenUpArrowOtherwise() {
    String loss = FinancialUtils.printGainHTML(new BigDecimal("-1.234"));
    assertTrue(loss.contains("#ff0000") && loss.contains("arrowdown.gif") && loss.contains("-1.23"), loss);
    String gain = FinancialUtils.printGainHTML(new BigDecimal("2"));
    assertTrue(gain.contains("#009900") && gain.contains("arrowup.gif") && gain.contains("2.00"), gain);

    assertTrue(FinancialUtils.printChangeHTML(-0.5).contains("arrowdown.gif"));
    assertTrue(FinancialUtils.printChangeHTML(0.0).contains("arrowup.gif"));

    assertTrue(FinancialUtils.printGainPercentHTML(new BigDecimal("3.456")).contains("+3.46%"));
    assertTrue(FinancialUtils.printGainPercentHTML(new BigDecimal("-3")).contains("-3.00%"));
  }

  @Test
  void quoteLinkPointsAtQuotesAction() {
    assertEquals("<A href=\"app?action=quotes&symbols=s:7\">s:7</A>", FinancialUtils.printQuoteLink("s:7"));
  }
}
