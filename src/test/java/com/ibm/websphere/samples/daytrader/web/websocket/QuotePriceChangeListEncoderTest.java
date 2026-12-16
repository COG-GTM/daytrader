package com.ibm.websphere.samples.daytrader.web.websocket;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.math.BigDecimal;
import java.util.concurrent.CopyOnWriteArrayList;

import javax.json.Json;
import javax.json.JsonObject;

import org.junit.jupiter.api.Test;

import com.ibm.websphere.samples.daytrader.entities.QuoteDataBean;

// Covers QuotePriceChangeListEncoder: the changeN_stock / changeN_price / changeN_change fields marketSummary.html renders.
class QuotePriceChangeListEncoderTest {

  private static CopyOnWriteArrayList<QuoteDataBean> changes(String... symbolPriceChange) {
    CopyOnWriteArrayList<QuoteDataBean> list = new CopyOnWriteArrayList<>();
    for (int i = 0; i < symbolPriceChange.length; i += 3) {
      String symbol = symbolPriceChange[i];
      list.add(new QuoteDataBean(symbol, symbol + " Inc", 1000, new BigDecimal(symbolPriceChange[i + 1]), new BigDecimal("10.00"),
          new BigDecimal("9.00"), new BigDecimal("12.00"), Double.parseDouble(symbolPriceChange[i + 2])));
    }
    return list;
  }

  @Test
  void numbersEachRecentChangeInListOrderStartingAtOne() throws Exception {
    CopyOnWriteArrayList<QuoteDataBean> list = changes("s:3", "11.50", "1.5", "s:1", "8.25", "-1.75");

    JsonObject json = Json.createReader(new StringReader(new QuotePriceChangeListEncoder().encode(list))).readObject();

    assertEquals(6, json.size());
    assertEquals("s:3", json.getString("change1_stock"));
    assertEquals("$11.50", json.getString("change1_price"));
    assertEquals(1.5, json.getJsonNumber("change1_change").doubleValue());
    assertEquals("s:1", json.getString("change2_stock"));
    assertEquals("$8.25", json.getString("change2_price"));
    assertEquals(-1.75, json.getJsonNumber("change2_change").doubleValue());
  }

  @Test
  void encodesAFullListOfFiveChanges() throws Exception {
    CopyOnWriteArrayList<QuoteDataBean> list = changes("s:0", "10.00", "0", "s:1", "10.01", "1", "s:2", "10.02", "2", "s:3", "10.03", "3", "s:4",
        "10.04", "4");

    JsonObject json = Json.createReader(new StringReader(new QuotePriceChangeListEncoder().encode(list))).readObject();

    assertEquals("s:4", json.getString("change5_stock"));
    assertFalse(json.containsKey("change6_stock"));
  }

  @Test
  void encodesAnEmptyListAsAnEmptyObject() throws Exception {
    QuotePriceChangeListEncoder encoder = new QuotePriceChangeListEncoder();
    encoder.init(null);
    assertTrue(Json.createReader(new StringReader(encoder.encode(new CopyOnWriteArrayList<>()))).readObject().isEmpty());
    encoder.destroy();
  }
}
