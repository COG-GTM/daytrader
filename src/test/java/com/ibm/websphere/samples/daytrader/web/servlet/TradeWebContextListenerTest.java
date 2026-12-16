package com.ibm.websphere.samples.daytrader.web.servlet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.FileInputStream;
import java.io.InputStream;
import java.util.Properties;

import javax.servlet.ServletContext;
import javax.servlet.ServletContextEvent;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import com.ibm.websphere.samples.daytrader.util.TradeConfig;

// Covers TradeWebContextListener: TradeConfig is loaded from src/main/webapp/properties/daytrader.properties at startup, environment variables taking precedence.
@ExtendWith(RestoreTradeConfig.class)
class TradeWebContextListenerTest {

  private static final String PROPERTIES = "src/main/webapp/properties/daytrader.properties";

  private ServletContextEvent eventServing(InputStream stream) {
    ServletContext context = mock(ServletContext.class);
    when(context.getResourceAsStream("/properties/daytrader.properties")).thenReturn(stream);
    return new ServletContextEvent(context);
  }

  @Test
  void startupAppliesDaytraderProperties() throws Exception {
    Properties expected = new Properties();
    try (InputStream in = new FileInputStream(PROPERTIES)) {
      expected.load(in);
    }
    String[][] envOverrides = {
        {"RUNTIME_MODE", "runtimeMode"}, {"ORDER_PROCESSING_MODE", "orderProcessingMode"},
        {"MAX_USERS", "maxUsers"}, {"MAX_QUOTES", "maxQuotes"}, {"PUBLISH_QUOTES", "publishQuotePriceChange"},
        {"DISPLAY_ORDER_ALERTS", "displayOrderAlerts"}, {"WEB_INTERFACE", "webInterface"},
        {"LIST_QUOTE_PRICE_CHANGE_FREQUENCY", "listQuotePriceChangeFrequency"}};
    for (String[] override : envOverrides) {
      if (System.getenv(override[0]) != null) {
        expected.setProperty(override[1], System.getenv(override[0]));
      }
    }
    TradeConfig.setMAX_USERS(1);
    TradeConfig.setMAX_QUOTES(1);
    TradeConfig.setMarketSummaryInterval(1);
    TradeConfig.setPrimIterations(99);
    TradeConfig.setLongRun(!Boolean.parseBoolean(expected.getProperty("longRun")));

    try (InputStream in = new FileInputStream(PROPERTIES)) {
      new TradeWebContextListener().contextInitialized(eventServing(in));
    }

    assertEquals(Integer.parseInt(expected.getProperty("runtimeMode")), TradeConfig.getRunTimeMode());
    assertEquals(Integer.parseInt(expected.getProperty("orderProcessingMode")), TradeConfig.getOrderProcessingMode());
    assertEquals(Integer.parseInt(expected.getProperty("maxUsers")), TradeConfig.getMAX_USERS());
    assertEquals(Integer.parseInt(expected.getProperty("maxQuotes")), TradeConfig.getMAX_QUOTES());
    assertEquals(Integer.parseInt(expected.getProperty("webInterface")), TradeConfig.getWebInterface());
    assertEquals(Integer.parseInt(expected.getProperty("listQuotePriceChangeFrequency")), TradeConfig.getListQuotePriceChangeFrequency());
    assertEquals(Integer.parseInt(expected.getProperty("marketSummaryInterval")), TradeConfig.getMarketSummaryInterval());
    assertEquals(Integer.parseInt(expected.getProperty("primIterations")), TradeConfig.getPrimIterations());
    assertEquals(Boolean.parseBoolean(expected.getProperty("publishQuotePriceChange")), TradeConfig.getPublishQuotePriceChange());
    assertEquals(Boolean.parseBoolean(expected.getProperty("displayOrderAlerts")), TradeConfig.getDisplayOrderAlerts());
    assertEquals(Boolean.parseBoolean(expected.getProperty("longRun")), TradeConfig.getLongRun());
  }

  @Test
  void missingPropertiesFileKeepsCurrentSettings() {
    TradeConfig.setMAX_USERS(321);
    TradeConfig.setLongRun(false);

    TradeWebContextListener listener = new TradeWebContextListener();
    listener.contextInitialized(eventServing(null));
    listener.contextDestroyed(eventServing(null));

    assertEquals(321, TradeConfig.getMAX_USERS());
    assertFalse(TradeConfig.getLongRun());
    assertTrue(TradeConfig.getMAX_USERS() > 0);
  }
}
