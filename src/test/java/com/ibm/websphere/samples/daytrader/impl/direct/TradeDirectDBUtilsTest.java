package com.ibm.websphere.samples.daytrader.impl.direct;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.ibm.websphere.samples.daytrader.beans.RunStatsDataBean;
import com.ibm.websphere.samples.daytrader.util.TradeConfig;

// Covers database build/populate/reset (TradeDirectDBUtils), table recreation (TradeDirect.recreateDBTables) and key allocation (KeySequenceDirect) against dbscripts/derby/Table.ddl and docs/tradeFAQ.html "ResetDayTrader".
class TradeDirectDBUtilsTest {

  private final int maxUsers = TradeConfig.getMAX_USERS();
  private final int maxQuotes = TradeConfig.getMAX_QUOTES();

  @AfterEach
  void restoreConfig() {
    TradeConfig.setMAX_USERS(maxUsers);
    TradeConfig.setMAX_QUOTES(maxQuotes);
    TradeConfig.setUpdateQuotePrices(true);
    TradeConfig.setPublishQuotePriceChange(true);
  }

  private static Object[] parseShippedDdl(TradeDirectDBUtils utils) throws Exception {
    try (InputStream ddl = Files.newInputStream(Paths.get(TradeHarness.DERBY_DDL))) {
      return utils.parseDDLToBuffer(ddl);
    }
  }

  @Test
  void parseDdlSplitsStatementsAndDropsCommentsAndSemicolons() throws Exception {
    Object[] statements = parseShippedDdl(TradeHarness.onEmptyDatabase("parse").dbUtils());

    // 6 drops, 6 creates, 6 primary keys, 3 key-generator rows, 5 indexes
    assertEquals(26, statements.length);
    assertEquals("DROP TABLE HOLDINGEJB", ((String) statements[0]).trim());
    for (Object statement : statements) {
      String sql = (String) statement;
      assertFalse(sql.contains(";"), sql);
      assertFalse(sql.trim().startsWith("#"), sql);
    }
  }

  @Test
  void buildDbWithEmptyDdlReportsEmptyBuffer() throws Exception {
    StringWriter out = new StringWriter();
    TradeHarness.onEmptyDatabase("empty-ddl").dbUtils().buildDB(new PrintWriter(out), new ByteArrayInputStream(new byte[0]));

    assertTrue(out.toString().contains("Parsing DDL file returned empty buffer"));
  }

  @Test
  void buildDbCreatesTheSchemaOnADerbyDatabase() throws Exception {
    TradeHarness harness = TradeHarness.onFreshDatabase("schema");

    assertEquals("Apache Derby", harness.dbUtils().checkDBProductName());
    assertNotNull(harness.trade.createQuote("s:1", "S1 Incorporated", new BigDecimal("10.00")));
    assertNotNull(harness.trade.getQuote("s:1"));
  }

  @Test
  void recreateDbTablesBuildsSchemaOnEmptyDatabase() throws Exception {
    TradeHarness harness = TradeHarness.onEmptyDatabase("recreate");
    StringWriter out = new StringWriter();

    assertTrue(harness.trade.recreateDBTables(parseShippedDdl(harness.dbUtils()), new PrintWriter(out)));

    assertFalse(out.toString().contains("SQL Exception"), out.toString());
    assertNotNull(harness.trade.createQuote("s:2", "S2 Incorporated", new BigDecimal("20.00")));
  }

  @Test
  void populateCreatesQuotesAndUsersThenResetRemovesNewUsers() throws Exception {
    TradeHarness harness = TradeHarness.onFreshDatabase("populate");
    TradeConfig.setMAX_QUOTES(10);
    TradeConfig.setMAX_USERS(3);
    TradeConfig.setUpdateQuotePrices(false);
    TradeConfig.setPublishQuotePriceChange(false);
    TradeConfig.setOrderProcessingMode(TradeConfig.SYNCH);
    TradeDirectDBUtils utils = harness.dbUtils();
    TradeDirect trade = harness.trade;

    utils.buildDB(new PrintWriter(new StringWriter()), null);

    for (int i = 0; i < 10; i++) {
      assertEquals("S" + i + " Incorporated", trade.getQuote("s:" + i).getCompanyName());
    }
    assertNull(trade.getQuote("s:10"));
    int holdings = 0;
    for (int i = 0; i < 3; i++) {
      assertNotNull(trade.login("uid:" + i, "xxx"));
      int userHoldings = trade.getHoldings("uid:" + i).size();
      assertTrue(userHoldings <= TradeConfig.getMAX_HOLDINGS());
      holdings += userHoldings;
    }
    assertEquals(0, new BigDecimal("1000000").compareTo(trade.getAccountData("uid:0").getOpenBalance()));

    trade.register("ru:reset-me", "pw", "Temp User", "4 Temp Ave", "temp@example.com", "9999", new BigDecimal("100"));
    trade.logout("uid:1");

    RunStatsDataBean stats = utils.resetTrade(false);

    assertEquals(1, stats.getNewUserCount());
    assertEquals(3, stats.getTradeUserCount());
    assertEquals(10, stats.getTradeStockCount());
    assertEquals(3, stats.getSumLoginCount());
    assertEquals(1, stats.getSumLogoutCount());
    assertEquals(holdings, stats.getHoldingCount());
    assertEquals(holdings, stats.getBuyOrderCount());
    assertEquals(0, stats.getSellOrderCount());
    assertTrue(stats.toString().contains("tradeUserCount: 3"));
    assertNull(trade.getAccountData("ru:reset-me"));
    assertEquals(0, harness.countRows("select count(*) from accountprofileejb where userid = ?", "ru:reset-me"));
    assertEquals(0, trade.getAccountData("uid:1").getLoginCount());
    assertEquals(0, trade.getAccountData("uid:1").getLogoutCount());

    utils.resetTrade(true);
    assertNull(trade.getQuote("s:0"));
    assertNull(trade.getAccountData("uid:0"));
  }

  @Test
  void keySequenceHandsOutSequentialIdsFromAReservedBlock() throws Exception {
    TradeHarness harness = TradeHarness.onFreshDatabase("keys");
    String keyName = "test-" + UUID.randomUUID();

    try (Connection conn = harness.dataSource.getConnection()) {
      conn.setAutoCommit(false);
      Integer first = KeySequenceDirect.getNextID(conn, keyName, false, false);
      Integer second = KeySequenceDirect.getNextID(conn, keyName, false, false);
      assertEquals(Integer.valueOf(0), first);
      assertEquals(Integer.valueOf(1), second);

      try (PreparedStatement stmt = conn.prepareStatement("select keyval from keygenejb where keyname = ?")) {
        stmt.setString(1, keyName);
        try (ResultSet rs = stmt.executeQuery()) {
          assertTrue(rs.next());
          assertEquals(TradeConfig.KEYBLOCKSIZE, rs.getInt(1));
        }
      }
      conn.commit();
    }
  }
}
