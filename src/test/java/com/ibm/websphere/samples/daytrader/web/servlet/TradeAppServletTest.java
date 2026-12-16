package com.ibm.websphere.samples.daytrader.web.servlet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.ibm.websphere.samples.daytrader.entities.AccountDataBean;
import com.ibm.websphere.samples.daytrader.entities.AccountProfileDataBean;
import com.ibm.websphere.samples.daytrader.entities.OrderDataBean;
import com.ibm.websphere.samples.daytrader.entities.QuoteDataBean;
import com.ibm.websphere.samples.daytrader.interfaces.TradeServices;
import com.ibm.websphere.samples.daytrader.util.TradeConfig;

// Covers TradeAppServlet (/app): the action parameter routes to the right page, and logged-out users only reach welcome/login/register.
@ExtendWith(RestoreTradeConfig.class)
class TradeAppServletTest {

  private TradeServices trade;
  private TradeAppServlet servlet;
  private FakeWeb web;

  @BeforeEach
  void setUp() throws Exception {
    TradeConfig.setWebInterface(TradeConfig.JSP);
    TradeConfig.setLongRun(true);
    trade = mock(TradeServices.class);
    web = new FakeWeb();
    servlet = new TradeAppServlet();
    servlet.tsAction = new TradeServletAction(FakeWeb.services(trade));
    servlet.init(web.config);

    AccountDataBean account = new AccountDataBean(1, 1, 0, new Date(), new Date(), new BigDecimal("10"), new BigDecimal("10"), "uid:0");
    when(trade.login("uid:0", "xxx")).thenReturn(account);
    when(trade.getAccountData("uid:0")).thenReturn(account);
    when(trade.getAccountProfileData("uid:0")).thenReturn(new AccountProfileDataBean("uid:0", "xxx", "F", "A", "E", "C"));
    doReturn(Collections.emptyList()).when(trade).getHoldings("uid:0");
    when(trade.getQuote("s:1")).thenReturn(new QuoteDataBean("s:1"));
    when(trade.buy("uid:0", "s:1", 3.0, TradeConfig.getOrderProcessingMode())).thenReturn(new OrderDataBean());
    when(trade.sell("uid:0", 9, TradeConfig.getOrderProcessingMode())).thenReturn(new OrderDataBean());
  }

  @Test
  void noActionShowsWelcomePage() throws Exception {
    servlet.doGet(web.request, web.response);

    assertEquals(Collections.singletonList("/welcome.jsp"), web.dispatchedPaths());
  }

  @Test
  void loginActionLogsInWithUidAndPasswd() throws Exception {
    web.params.put("action", "login");
    web.params.put("uid", "uid:0");
    web.params.put("passwd", "xxx");

    servlet.doPost(web.request, web.response);

    assertEquals("uid:0", web.sessionAttributes.get("uidBean"));
    assertEquals(Collections.singletonList("/tradehome.jsp"), web.dispatchedPaths());
  }

  @Test
  void registerActionReadsTheRegistrationFormFields() throws Exception {
    web.params.put("action", "register");
    web.params.put("user id", "new");
    web.params.put("passwd", "a");
    web.params.put("confirm passwd", "b");

    servlet.doPost(web.request, web.response);

    assertEquals(Collections.singletonList("/register.jsp"), web.dispatchedPaths());
    assertEquals("Registration operation failed, your passwords did not match", web.attributes.get("results"));
  }

  @Test
  void protectedActionWithoutSessionGoesToWelcome() throws Exception {
    web.params.put("action", "portfolio");

    servlet.doGet(web.request, web.response);

    assertEquals(Collections.singletonList("/welcome.jsp"), web.dispatchedPaths());
    assertEquals("User Not Logged in", web.attributes.get("results"));
  }

  @ParameterizedTest
  @CsvSource({ "quotes,/quote.jsp", "buy,/order.jsp", "sell,/order.jsp", "portfolio,/portfolio.jsp", "portfolioNoEdge,/portfolio.jsp",
      "logout,/welcome.jsp", "home,/tradehome.jsp", "account,/account.jsp", "update_profile,/account.jsp", "mksummary,/marketSummary.jsp" })
  void loggedInActionsRouteToTheirPage(String action, String page) throws Exception {
    web.sessionAttributes.put("uidBean", "uid:0");
    web.params.put("action", action);
    web.params.put("symbols", "s:1");
    web.params.put("symbol", "s:1");
    web.params.put("quantity", "3");
    web.params.put("holdingID", "9");

    servlet.doGet(web.request, web.response);

    assertEquals(Collections.singletonList(page), web.dispatchedPaths());
  }

  @Test
  void unknownActionShowsWelcomeWithError() throws Exception {
    web.sessionAttributes.put("uidBean", "uid:0");
    web.params.put("action", "bogus");

    servlet.doGet(web.request, web.response);

    assertEquals(Collections.singletonList("/welcome.jsp"), web.dispatchedPaths());
    assertEquals("TradeAppServlet: Invalid Actionbogus", web.attributes.get("results"));
  }

  @Test
  void initParametersOverrideTradeConfig() throws Exception {
    when(web.config.getInitParameterNames()).thenReturn(Collections.enumeration(Arrays.asList("maxUsers", "WebInterface")));
    when(web.config.getInitParameter("maxUsers")).thenReturn("77");
    when(web.config.getInitParameter("WebInterface")).thenReturn("JSP-Images");

    new TradeAppServlet().init(web.config);

    assertEquals(77, TradeConfig.getMAX_USERS());
    assertEquals(TradeConfig.JSP_Images, TradeConfig.getWebInterface());
  }
}
