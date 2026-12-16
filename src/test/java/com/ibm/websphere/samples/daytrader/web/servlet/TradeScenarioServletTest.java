package com.ibm.websphere.samples.daytrader.web.servlet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.Date;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.ibm.websphere.samples.daytrader.entities.HoldingDataBean;
import com.ibm.websphere.samples.daytrader.util.TradeConfig;

// Covers TradeScenarioServlet (/scenario): emulated-user operations dispatch to /app actions (docs/tradeFAQ.html "What is the TradeScenario servlet?").
class TradeScenarioServletTest {

  private TradeScenarioServlet servlet;
  private FakeWeb web;

  @BeforeEach
  void setUp() throws Exception {
    web = new FakeWeb();
    servlet = new TradeScenarioServlet();
    servlet.init(web.config);
  }

  @Test
  void nullActionAnswersHello() throws Exception {
    web.params.put("action", "n");

    servlet.doGet(web.request, web.response);

    assertTrue(web.streamBody.toString().contains("<BODY>Hello</BODY>"));
    assertTrue(web.dispatches.isEmpty());
  }

  @Test
  void userWithoutSessionIsLoggedInFirst() throws Exception {
    int before = TradeConfig.getScenarioCount();
    web.params.put("action", "q");

    servlet.doPost(web.request, web.response);

    List<String> paths = web.dispatchedPaths();
    assertEquals(1, paths.size());
    assertTrue(paths.get(0).matches("/app\\?action=login&inScenario=true&uid=uid:\\d+&passwd=xxx"), paths.get(0));
    assertTrue(TradeConfig.getScenarioCount() > before);
  }

  @ParameterizedTest
  @CsvSource({ "q,/app?action=quotes&symbols=s:", "a,/app?action=account", "h,/app?action=home", "o,/app?action=logout",
      "p,/app?action=portfolio" })
  void loggedInUserActionsDispatchToTradeApp(String action, String expectedPrefix) throws Exception {
    web.sessionAttributes.put("uidBean", "uid:1");
    web.params.put("action", action);

    servlet.doGet(web.request, web.response);

    assertTrue(web.dispatchedPaths().get(0).startsWith(expectedPrefix), web.dispatchedPaths().toString());
  }

  @Test
  void updateViewsAccountThenUpdatesProfile() throws Exception {
    web.sessionAttributes.put("uidBean", "uid:1");
    web.params.put("action", "u");

    servlet.doGet(web.request, web.response);

    List<String> paths = web.dispatchedPaths();
    assertEquals("/app?action=account", paths.get(0));
    assertTrue(paths.get(1).startsWith("/app?action=update_profile&fullname=rnd"));
    assertTrue(paths.get(1).contains("&password=xxx&cpassword=xxx"));
  }

  @Test
  void registerLogsOutWithSessionRecreationThenRegistersNewUser() throws Exception {
    web.sessionAttributes.put("uidBean", "uid:1");
    web.params.put("action", "r");

    servlet.doGet(web.request, web.response);

    List<String> paths = web.dispatchedPaths();
    assertEquals(Boolean.TRUE, web.attributes.get("TSS-RecreateSessionInLogout"));
    assertEquals("/app?action=logout", paths.get(0));
    assertTrue(paths.get(1).startsWith("/app?action=register&Full Name="));
    assertTrue(paths.get(1).contains("&user id=" + TradeConfig.newUserPrefix));
  }

  @Test
  void sellSellsFirstHoldingFromPortfolio() throws Exception {
    web.sessionAttributes.put("uidBean", "uid:1");
    web.params.put("action", "s");
    HoldingDataBean holding = new HoldingDataBean(55, 1, BigDecimal.ONE, new Date(), "s:1");
    web.onDispatch = path -> web.attributes.put("holdingDataBeans", Collections.singletonList(holding));

    servlet.doGet(web.request, web.response);

    assertEquals("/app?action=portfolioNoEdge", web.dispatchedPaths().get(0));
    assertEquals("/app?action=sell&holdingID=55", web.dispatchedPaths().get(1));
  }

  @Test
  void sellWithEmptyPortfolioBuysInstead() throws Exception {
    web.sessionAttributes.put("uidBean", TradeConfig.newUserPrefix + "9");
    web.params.put("action", "s");
    web.onDispatch = path -> web.attributes.put("holdingDataBeans", Collections.emptyList());

    servlet.doGet(web.request, web.response);

    List<String> paths = web.dispatchedPaths();
    assertEquals(3, paths.size());
    assertTrue(paths.get(1).startsWith("/app?action=quotes&symbols=s:"));
    assertTrue(paths.get(2).startsWith("/app?action=buy&quantity="));
  }
}
