package com.ibm.websphere.samples.daytrader.web.servlet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.PrintWriter;
import java.lang.reflect.Field;
import java.util.Collections;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import com.ibm.websphere.samples.daytrader.beans.RunStatsDataBean;
import com.ibm.websphere.samples.daytrader.impl.direct.TradeDirectDBUtils;
import com.ibm.websphere.samples.daytrader.util.TradeConfig;

// Covers TradeConfigServlet (/config): display, updateConfig validation, resetTrade and buildDB/buildDBTables (docs/tradeFAQ.html "configuration page").
@ExtendWith(RestoreTradeConfig.class)
class TradeConfigServletTest {

  private TradeDirectDBUtils dbUtils;
  private TradeConfigServlet servlet;
  private FakeWeb web;
  private InputStream ddlUsed;

  @BeforeEach
  void setUp() throws Exception {
    TradeConfig.setWebInterface(TradeConfig.JSP);
    dbUtils = mock(TradeDirectDBUtils.class);
    web = new FakeWeb();
    servlet = new TradeConfigServlet();
    Field field = TradeConfigServlet.class.getDeclaredField("dbUtils");
    field.setAccessible(true);
    field.set(servlet, dbUtils);
    servlet.init(web.config);
    doAnswer(i -> {
      ddlUsed = i.getArgument(1);
      ((PrintWriter) i.getArgument(0)).println("built");
      return null;
    }).when(dbUtils).buildDB(any(PrintWriter.class), any());
  }

  @Test
  void noActionDisplaysCurrentConfiguration() throws Exception {
    servlet.service(web.request, web.response);

    assertEquals(Collections.singletonList("/config.jsp"), web.dispatchedPaths());
    assertNotNull(web.attributes.get("tradeConfig"));
    assertEquals("<b><br>Current DayTrader Configuration:</br></b>", web.attributes.get("status"));
  }

  @Test
  void updateConfigAppliesValidValues() throws Exception {
    web.params.put("action", "updateConfig");
    web.params.put("OrderProcessingMode", "1");
    web.params.put("WebInterface", "1");
    web.params.put("MaxUsers", "123");
    web.params.put("MaxQuotes", "456");
    web.params.put("marketSummaryInterval", "7");
    web.params.put("primIterations", "3");
    web.params.put("ListQuotePriceChangeFrequency", "50");
    web.params.put("EnablePublishQuotePriceChange", "on");
    web.params.put("EnableLongRun", "on");
    web.params.put("DisplayOrderAlerts", "on");

    servlet.service(web.request, web.response);

    assertEquals(1, TradeConfig.getOrderProcessingMode());
    assertEquals(1, TradeConfig.getWebInterface());
    assertEquals(123, TradeConfig.getMAX_USERS());
    assertEquals(456, TradeConfig.getMAX_QUOTES());
    assertEquals(7, TradeConfig.getMarketSummaryInterval());
    assertEquals(3, TradeConfig.getPrimIterations());
    assertEquals(50, TradeConfig.getListQuotePriceChangeFrequency());
    assertTrue(TradeConfig.getPublishQuotePriceChange());
    assertTrue(TradeConfig.getLongRun());
    assertTrue(TradeConfig.getDisplayOrderAlerts());
    assertEquals("<B><BR>DayTrader Configuration Updated</BR></B>Current DayTrader Configuration:", web.attributes.get("status"));
    assertEquals(Collections.singletonList("/config.jsp"), web.dispatchedPaths());
  }

  @Test
  void updateConfigKeepsCurrentValuesForInvalidInput() throws Exception {
    TradeConfig.setOrderProcessingMode(0);
    TradeConfig.setWebInterface(0);
    TradeConfig.setMAX_USERS(200);
    TradeConfig.setMAX_QUOTES(400);
    TradeConfig.setMarketSummaryInterval(20);
    TradeConfig.setPrimIterations(1);
    TradeConfig.setListQuotePriceChangeFrequency(100);
    web.params.put("action", "updateConfig");
    web.params.put("OrderProcessingMode", "9");
    web.params.put("WebInterface", "abc");
    web.params.put("MaxUsers", "lots");
    web.params.put("MaxQuotes", "x");
    web.params.put("marketSummaryInterval", "y");
    web.params.put("primIterations", "z");
    web.params.put("ListQuotePriceChangeFrequency", "q");

    servlet.service(web.request, web.response);

    assertEquals(0, TradeConfig.getOrderProcessingMode());
    assertEquals(0, TradeConfig.getWebInterface());
    assertEquals(200, TradeConfig.getMAX_USERS());
    assertEquals(400, TradeConfig.getMAX_QUOTES());
    assertEquals(20, TradeConfig.getMarketSummaryInterval());
    assertEquals(1, TradeConfig.getPrimIterations());
    assertEquals(100, TradeConfig.getListQuotePriceChangeFrequency());
  }

  @Test
  void uncheckedCheckboxesTurnFeaturesOff() throws Exception {
    TradeConfig.setPublishQuotePriceChange(true);
    TradeConfig.setLongRun(true);
    TradeConfig.setDisplayOrderAlerts(true);
    web.params.put("action", "updateConfig");

    servlet.service(web.request, web.response);

    assertFalse(TradeConfig.getPublishQuotePriceChange());
    assertFalse(TradeConfig.getLongRun());
    assertFalse(TradeConfig.getDisplayOrderAlerts());
  }

  @Test
  void resetTradeShowsRunStatistics() throws Exception {
    RunStatsDataBean stats = new RunStatsDataBean();
    when(dbUtils.resetTrade(false)).thenReturn(stats);
    web.params.put("action", "resetTrade");

    servlet.service(web.request, web.response);

    assertEquals(stats, web.attributes.get("runStatsData"));
    assertEquals("Trade Reset completed successfully", web.attributes.get("status"));
    assertEquals(Collections.singletonList("/runStats.jsp"), web.dispatchedPaths());
  }

  @Test
  void resetTradeFailureReturns500() throws Exception {
    when(dbUtils.resetTrade(false)).thenThrow(new RuntimeException("db down"));
    web.params.put("action", "resetTrade");

    servlet.service(web.request, web.response);

    assertEquals(500, web.errorStatus);
    assertTrue(web.errorMessage.contains("action=resetTrade"));
    assertTrue(web.dispatches.isEmpty());
  }

  @Test
  void buildDBReportsUsersCreated() throws Exception {
    TradeConfig.setMAX_USERS(15);
    web.params.put("action", "buildDB");

    servlet.service(web.request, web.response);

    assertTrue(web.writerBody.toString().contains("built"));
    assertEquals("DayTrader Database Built - 15users createdCurrent DayTrader Configuration:", web.attributes.get("status"));
  }

  @Test
  void buildDBTablesPicksDerbyDdl() throws Exception {
    InputStream derbyDdl = new ByteArrayInputStream(new byte[0]);
    when(dbUtils.checkDBProductName()).thenReturn("Apache Derby");
    when(web.context.getResourceAsStream("/dbscripts/derby/Table.ddl")).thenReturn(derbyDdl);
    web.params.put("action", "buildDBTables");

    servlet.service(web.request, web.response);

    String out = web.writerBody.toString();
    assertTrue(out.contains("Database Product detected: Apache Derby"));
    assertTrue(out.contains("<I>/dbscripts/derby/Table.ddl</I>"));
    assertEquals(derbyDdl, ddlUsed);
    assertEquals(Collections.singletonList("/config.jsp"), web.dispatchedPaths());
  }

  @Test
  void buildDBTablesMapsDb2AndOracleAndWarnsForOthers() throws Exception {
    web.params.put("action", "buildDBTables");
    when(dbUtils.checkDBProductName()).thenReturn("DB2/LINUXX8664", "Oracle", "MySQL");

    servlet.service(web.request, web.response);
    servlet.service(web.request, web.response);
    servlet.service(web.request, web.response);

    String out = web.writerBody.toString();
    assertTrue(out.contains("<I>/dbscripts/db2/Table.ddl</I>"));
    assertTrue(out.contains("<I>/dbscripts/oracle/Table.ddl</I>"));
    assertTrue(out.contains("<I>/dbscripts/other/Table.ddl</I>"));
    assertTrue(out.contains("This Database is unsupported/untested use at your own risk"));
  }

  @Test
  void buildDBTablesStopsWhenProductNameUnavailable() throws Exception {
    when(dbUtils.checkDBProductName()).thenThrow(new RuntimeException("no ds"));
    web.params.put("action", "buildDBTables");

    servlet.service(web.request, web.response);

    assertTrue(web.writerBody.toString().contains("Unable to check DB Product name"));
    assertTrue(web.dispatches.isEmpty());
  }
}
