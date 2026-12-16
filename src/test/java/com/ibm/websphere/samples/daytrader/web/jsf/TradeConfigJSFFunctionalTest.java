package com.ibm.websphere.samples.daytrader.web.jsf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.ibm.websphere.samples.daytrader.beans.RunStatsDataBean;
import com.ibm.websphere.samples.daytrader.testsupport.DayTraderTestRuntime;
import com.ibm.websphere.samples.daytrader.testsupport.FacesNavigation;
import com.ibm.websphere.samples.daytrader.testsupport.TestExternalContext;
import com.ibm.websphere.samples.daytrader.util.TradeConfig;

// Covers TradeConfigJSF ("tradeconfig" on config.xhtml / configure.xhtml): updating the runtime configuration, (re)creating and populating the database, and resetting DayTrader.
class TradeConfigJSFFunctionalTest {

  private static DayTraderTestRuntime app;

  @BeforeAll
  static void boot() {
    app = DayTraderTestRuntime.get();
  }

  @Test
  void createsTablesWithTheDerbyDdlAndPopulatesTheConfiguredUsersAndQuotes() throws Exception {
    assertEquals("DayTrader Configuration Updated", app.configureResult);
    assertEquals("database", app.buildTablesOutcome);
    assertEquals("/configure.xhtml", FacesNavigation.RULES.get("/configure.xhtml|" + "database"));
    assertTrue(app.buildTablesResult.contains("Database Product detected: Apache Derby"), app.buildTablesResult);
    assertTrue(app.buildTablesResult.contains("/dbscripts/derby/Table.ddl"), app.buildTablesResult);
    assertEquals("database", app.populateOutcome);
    assertTrue(app.populateResult.contains(DayTraderTestRuntime.USERS + " users created, " + DayTraderTestRuntime.QUOTES + " quotes created"),
        app.populateResult);

    assertEquals(DayTraderTestRuntime.USERS, ((Number) app.queryValue("select count(*) from accountejb where profile_userid like 'uid:%'")).intValue());
    assertEquals(DayTraderTestRuntime.QUOTES, ((Number) app.queryValue("select count(*) from quoteejb")).intValue());
    assertEquals(0, new BigDecimal("1000000").compareTo((BigDecimal) app.queryValue("select openbalance from accountejb where profile_userid='uid:0'")),
        "uid:0 starts with a cool million");
  }

  @Test
  void updateConfigAppliesTheSelectedModesAndSettings() {
    int primIterations = TradeConfig.getPrimIterations();
    try {
      TradeConfigJSF form = app.tradeConfigBean(new TestExternalContext());
      assertEquals("Sync", form.getOrderProcessingMode());
      form.setOrderProcessingMode("Async");
      form.setWebInterface("JSP-Images");
      form.setPrimIterations(3);

      form.updateConfig();

      assertEquals("DayTrader Configuration Updated", form.getResult());
      assertEquals(TradeConfig.ASYNCH, TradeConfig.getOrderProcessingMode());
      assertEquals(TradeConfig.JSP_Images, TradeConfig.getWebInterface());
      assertEquals(3, TradeConfig.getPrimIterations());
      assertEquals(DayTraderTestRuntime.USERS, TradeConfig.getMAX_USERS(), "unchanged fields keep their current value");
    } finally {
      TradeConfig.setOrderProcessingMode(TradeConfig.SYNCH);
      TradeConfig.setWebInterface(TradeConfig.JSP);
      TradeConfig.setPrimIterations(primIterations);
    }
  }

  @Test
  void updateConfigKeepsTheCurrentModeWhenTheSelectionIsUnknown() {
    TradeConfigJSF form = app.tradeConfigBean(new TestExternalContext());
    form.setOrderProcessingMode("Teleport");
    form.setWebInterface("Telnet");

    form.updateConfig();

    assertEquals(TradeConfig.SYNCH, TradeConfig.getOrderProcessingMode());
    assertEquals(TradeConfig.JSP, TradeConfig.getWebInterface());
  }

  @Test
  void resetTradeRemovesNewlyRegisteredUsersAndReportsRunStatistics() throws Exception {
    app.trade.register("ru:reset" + System.nanoTime(), "pw", "Test Trader", "1 Test Street", "trader@example.com", "0000", new BigDecimal("100"));
    TestExternalContext browser = new TestExternalContext();
    TradeConfigJSF form = app.tradeConfigBean(browser);

    String outcome = form.resetTrade();

    assertEquals("stats", outcome);
    assertEquals("/configure.xhtml", FacesNavigation.RULES.get("/configure.xhtml|" + outcome));
    assertEquals("Trade Reset completed successfully", form.getResult());
    RunStatsDataBean stats = (RunStatsDataBean) browser.session.attributes.get("runStatsData");
    assertTrue(stats.getNewUserCount() >= 1);
    assertEquals(DayTraderTestRuntime.USERS, stats.getTradeUserCount());
    assertEquals(0, ((Number) app.queryValue("select count(*) from accountprofileejb where userid like 'ru:%'")).intValue());
    assertTrue(browser.session.attributes.get("tradeConfig") instanceof TradeConfig);
  }
}
