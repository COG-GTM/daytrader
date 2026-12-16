package com.ibm.websphere.samples.daytrader.web.servlet;

import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

import com.ibm.websphere.samples.daytrader.util.TradeConfig;

// Test support: snapshots TradeConfig's static runtime settings before each test and restores them after.
public class RestoreTradeConfig implements BeforeEachCallback, AfterEachCallback {

  private int runTimeMode, orderProcessingMode, webInterface, maxUsers, maxQuotes, marketSummaryInterval, primIterations, listFrequency;
  private boolean publishQuotePriceChange, longRun, displayOrderAlerts;

  @Override
  public void beforeEach(ExtensionContext context) {
    runTimeMode = TradeConfig.getRunTimeMode();
    orderProcessingMode = TradeConfig.getOrderProcessingMode();
    webInterface = TradeConfig.getWebInterface();
    maxUsers = TradeConfig.getMAX_USERS();
    maxQuotes = TradeConfig.getMAX_QUOTES();
    marketSummaryInterval = TradeConfig.getMarketSummaryInterval();
    primIterations = TradeConfig.getPrimIterations();
    listFrequency = TradeConfig.getListQuotePriceChangeFrequency();
    publishQuotePriceChange = TradeConfig.getPublishQuotePriceChange();
    longRun = TradeConfig.getLongRun();
    displayOrderAlerts = TradeConfig.getDisplayOrderAlerts();
  }

  @Override
  public void afterEach(ExtensionContext context) {
    TradeConfig.setRunTimeMode(runTimeMode);
    TradeConfig.setOrderProcessingMode(orderProcessingMode);
    TradeConfig.setWebInterface(webInterface);
    TradeConfig.setMAX_USERS(maxUsers);
    TradeConfig.setMAX_QUOTES(maxQuotes);
    TradeConfig.setMarketSummaryInterval(marketSummaryInterval);
    TradeConfig.setPrimIterations(primIterations);
    TradeConfig.setListQuotePriceChangeFrequency(listFrequency);
    TradeConfig.setPublishQuotePriceChange(publishQuotePriceChange);
    TradeConfig.setLongRun(longRun);
    TradeConfig.setDisplayOrderAlerts(displayOrderAlerts);
  }
}
