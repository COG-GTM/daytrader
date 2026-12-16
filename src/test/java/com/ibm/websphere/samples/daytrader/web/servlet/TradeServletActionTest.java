package com.ibm.websphere.samples.daytrader.web.servlet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.List;

import javax.servlet.ServletException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import com.ibm.websphere.samples.daytrader.entities.AccountDataBean;
import com.ibm.websphere.samples.daytrader.entities.AccountProfileDataBean;
import com.ibm.websphere.samples.daytrader.entities.HoldingDataBean;
import com.ibm.websphere.samples.daytrader.entities.OrderDataBean;
import com.ibm.websphere.samples.daytrader.entities.QuoteDataBean;
import com.ibm.websphere.samples.daytrader.interfaces.TradeServices;
import com.ibm.websphere.samples.daytrader.util.TradeConfig;

// Covers TradeServletAction: each do* action's page dispatch, request/session attributes and user-error vs 500 handling (per its Javadoc).
@ExtendWith(RestoreTradeConfig.class)
class TradeServletActionTest {

  private TradeServices trade;
  private TradeServletAction action;
  private FakeWeb web;

  @BeforeEach
  void setUp() throws Exception {
    TradeConfig.setWebInterface(TradeConfig.JSP);
    TradeConfig.setLongRun(true);
    trade = mock(TradeServices.class);
    action = new TradeServletAction(FakeWeb.services(trade));
    web = new FakeWeb();
  }

  private AccountDataBean account(int id) {
    return new AccountDataBean(id, 1, 0, new Date(), new Date(), new BigDecimal("1000"), new BigDecimal("1000"), "uid:0");
  }

  @Test
  void loginWithValidCredentialsStoresUserInSessionAndShowsHome() throws Exception {
    AccountDataBean account = account(1);
    when(trade.login("uid:0", "xxx")).thenReturn(account);
    when(trade.getAccountData("uid:0")).thenReturn(account);
    doReturn(Collections.emptyList()).when(trade).getHoldings("uid:0");

    action.doLogin(web.context, web.request, web.response, "uid:0", "xxx");

    assertEquals("uid:0", web.sessionAttributes.get("uidBean"));
    assertNotNull(web.sessionAttributes.get("sessionCreationDate"));
    assertEquals(Collections.singletonList("/tradehome.jsp"), web.dispatchedPaths());
    assertEquals("Ready to Trade", web.attributes.get("results"));
    assertSame(account, web.attributes.get("accountData"));
  }

  @Test
  void loginForUnknownAccountReturnsToWelcomeWithoutSession() throws Exception {
    action.doLogin(web.context, web.request, web.response, "nobody", "pw");

    assertNull(web.sessionAttributes.get("uidBean"));
    assertEquals(Collections.singletonList("/welcome.jsp"), web.dispatchedPaths());
    assertTrue(((String) web.attributes.get("results")).contains("Could not find account for + nobody"));
  }

  @Test
  void loginIllegalArgumentIsTreatedAsUserError() throws Exception {
    when(trade.login(anyString(), anyString())).thenThrow(new IllegalArgumentException("bad uid"));

    action.doLogin(web.context, web.request, web.response, "x", "y");

    assertEquals(Collections.singletonList("/welcome.jsp"), web.dispatchedPaths());
    assertEquals("illegal argument:bad uid", web.attributes.get("results"));
  }

  @Test
  void loginSystemFailureBecomesServletException() throws Exception {
    when(trade.login(anyString(), anyString())).thenThrow(new RuntimeException("db down"));

    assertThrows(ServletException.class, () -> action.doLogin(web.context, web.request, web.response, "uid:0", "xxx"));
    assertTrue(web.dispatches.isEmpty());
  }

  @Test
  void registerRejectsMismatchedOrEmptyPasswords() throws Exception {
    action.doRegister(web.context, web.request, web.response, "new", "a", "b", "Name", "1234", "1000", "e@x", "addr");
    action.doRegister(web.context, web.request, web.response, "new", "", "", "Name", "1234", "1000", "e@x", "addr");

    assertEquals(Arrays.asList("/register.jsp", "/register.jsp"), web.dispatchedPaths());
    assertEquals("Registration operation failed, your passwords did not match", web.dispatches.get(0).results);
    assertNull(web.sessionAttributes.get("uidBean"));
  }

  @Test
  void registerFailureFromServiceReturnsToRegisterPage() throws Exception {
    action.doRegister(web.context, web.request, web.response, "new", "pw", "pw", "Name", "1234", "1000", "e@x", "addr");

    assertEquals(Collections.singletonList("/register.jsp"), web.dispatchedPaths());
    assertEquals("Registration operation failed;", web.attributes.get("results"));
  }

  @Test
  void registerSuccessCreatesAccountWithOpeningBalanceAndLogsIn() throws Exception {
    AccountDataBean account = account(42);
    when(trade.register("new", "pw", "Name", "addr", "e@x", "1234", new BigDecimal("1000.50"))).thenReturn(account);
    when(trade.login("new", "pw")).thenReturn(account);
    when(trade.getAccountData("new")).thenReturn(account);

    action.doRegister(web.context, web.request, web.response, "new", "pw", "pw", "Name", "1234", "1000.50", "e@x", "addr");

    assertEquals("new", web.sessionAttributes.get("uidBean"));
    assertEquals(Collections.singletonList("/tradehome.jsp"), web.dispatchedPaths());
  }

  @Test
  void quotesTrimsEachRequestedSymbol() throws Exception {
    QuoteDataBean s1 = new QuoteDataBean("s:1");
    QuoteDataBean s2 = new QuoteDataBean("s:2");
    when(trade.getQuote("s:1")).thenReturn(s1);
    when(trade.getQuote("s:2")).thenReturn(s2);

    action.doQuotes(web.context, web.request, web.response, "uid:0", "s:1, s:2 ");

    assertEquals(Arrays.asList(s1, s2), web.attributes.get("quoteDataBeans"));
    assertEquals(Collections.singletonList("/quote.jsp"), web.dispatchedPaths());
  }

  @Test
  void quotesFailureBecomesServletException() throws Exception {
    when(trade.getQuote("s:1")).thenThrow(new RuntimeException("boom"));

    assertThrows(ServletException.class, () -> action.doQuotes(web.context, web.request, web.response, "uid:0", "s:1"));
  }

  @Test
  void buyShowsTheCreatedOrder() throws Exception {
    OrderDataBean order = new OrderDataBean();
    when(trade.buy("uid:0", "s:1", 2.5, TradeConfig.getOrderProcessingMode())).thenReturn(order);

    action.doBuy(web.context, web.request, web.response, "uid:0", "s:1", "2.5");

    assertSame(order, web.attributes.get("orderData"));
    assertEquals(Collections.singletonList("/order.jsp"), web.dispatchedPaths());
  }

  @Test
  void buyIllegalArgumentGoesBackToHomeWithMessage() throws Exception {
    when(trade.buy("uid:0", "bad", 1.0, TradeConfig.getOrderProcessingMode())).thenThrow(new IllegalArgumentException("no such symbol"));

    action.doBuy(web.context, web.request, web.response, "uid:0", "bad", "1");

    assertEquals("/tradehome.jsp", web.dispatches.get(0).path);
    assertTrue(((String) web.dispatches.get(0).results).startsWith("illegal argument:"));
  }

  @Test
  void buySystemFailureBecomesServletException() throws Exception {
    when(trade.buy("uid:0", "s:1", 1.0, TradeConfig.getOrderProcessingMode())).thenThrow(new RuntimeException("db"));

    assertThrows(ServletException.class, () -> action.doBuy(web.context, web.request, web.response, "uid:0", "s:1", "1"));
  }

  @Test
  void sellShowsTheCreatedOrder() throws Exception {
    OrderDataBean order = new OrderDataBean();
    when(trade.sell("uid:0", 7, TradeConfig.getOrderProcessingMode())).thenReturn(order);

    action.doSell(web.context, web.request, web.response, "uid:0", 7);

    assertSame(order, web.attributes.get("orderData"));
    assertEquals(Collections.singletonList("/order.jsp"), web.dispatchedPaths());
  }

  @Test
  void sellIllegalArgumentStillShowsOrderPageWithoutOrder() throws Exception {
    when(trade.sell("uid:0", 7, TradeConfig.getOrderProcessingMode())).thenThrow(new IllegalArgumentException("gone"));

    action.doSell(web.context, web.request, web.response, "uid:0", 7);

    assertNull(web.attributes.get("orderData"));
    assertEquals(Collections.singletonList("/order.jsp"), web.dispatchedPaths());
  }

  @Test
  void portfolioLoadsQuoteForEveryHolding() throws Exception {
    HoldingDataBean h1 = new HoldingDataBean(1, 10, new BigDecimal("5"), new Date(), "s:1");
    HoldingDataBean h2 = new HoldingDataBean(2, 20, new BigDecimal("6"), new Date(), "s:2");
    QuoteDataBean q1 = new QuoteDataBean("s:1");
    QuoteDataBean q2 = new QuoteDataBean("s:2");
    doReturn(Arrays.asList(h1, h2)).when(trade).getHoldings("uid:0");
    when(trade.getQuote("s:1")).thenReturn(q1);
    when(trade.getQuote("s:2")).thenReturn(q2);

    action.doPortfolio(web.context, web.request, web.response, "uid:0", "Portfolio");

    assertEquals(Arrays.asList(q1, q2), web.attributes.get("quoteDataBeans"));
    assertEquals(Arrays.asList(h1, h2), web.attributes.get("holdingDataBeans"));
    assertEquals("Portfolio", web.attributes.get("results"));
    assertEquals(Collections.singletonList("/portfolio.jsp"), web.dispatchedPaths());
  }

  @Test
  void emptyPortfolioSaysSo() throws Exception {
    doReturn(Collections.emptyList()).when(trade).getHoldings("uid:0");

    action.doPortfolio(web.context, web.request, web.response, "uid:0", "Portfolio");

    assertTrue(((String) web.attributes.get("results")).endsWith("Your portfolio is empty."));
  }

  @Test
  void accountPageShowsAccountProfileAndSkipsOrdersInLongRunMode() throws Exception {
    AccountDataBean account = account(3);
    AccountProfileDataBean profile = new AccountProfileDataBean("uid:0", "xxx", "Full", "Addr", "e@x", "cc");
    when(trade.getAccountData("uid:0")).thenReturn(account);
    when(trade.getAccountProfileData("uid:0")).thenReturn(profile);

    action.doAccount(web.context, web.request, web.response, "uid:0", "");

    assertSame(account, web.attributes.get("accountData"));
    assertSame(profile, web.attributes.get("accountProfileData"));
    assertTrue(((Collection<?>) web.attributes.get("orderDataBeans")).isEmpty());
    assertEquals(Collections.singletonList("/account.jsp"), web.dispatchedPaths());
  }

  @Test
  void accountPageListsOrdersWhenNotInLongRunMode() throws Exception {
    TradeConfig.setLongRun(false);
    List<OrderDataBean> orders = Collections.singletonList(new OrderDataBean());
    doReturn(orders).when(trade).getOrders("uid:0");

    action.doAccount(web.context, web.request, web.response, "uid:0", "");

    assertEquals(orders, web.attributes.get("orderDataBeans"));
  }

  @Test
  void accountForUnknownUserGoesHomeWithMessage() throws Exception {
    when(trade.getAccountData("ghost")).thenThrow(new IllegalArgumentException("ghost"));

    action.doAccount(web.context, web.request, web.response, "ghost", "");

    assertEquals(Collections.singletonList("/tradehome.jsp"), web.dispatchedPaths());
    assertEquals("could not find account for userID = ghost", web.attributes.get("results"));
  }

  @Test
  void accountUpdateRejectsMismatchedPasswords() throws Exception {
    action.doAccountUpdate(web.context, web.request, web.response, "uid:0", "a", "b", "Full", "Addr", "cc", "e@x");

    assertEquals("Update profile error: passwords do not match", web.attributes.get("results"));
    assertEquals(Collections.singletonList("/account.jsp"), web.dispatchedPaths());
  }

  @Test
  void accountUpdateRejectsMissingFields() throws Exception {
    action.doAccountUpdate(web.context, web.request, web.response, "uid:0", "pw", "pw", "", "Addr", "cc", "e@x");

    assertEquals("Update profile error: please fill in all profile information fields", web.attributes.get("results"));
  }

  @Test
  void accountUpdateSavesProfile() throws Exception {
    when(trade.updateAccountProfile(org.mockito.ArgumentMatchers.any())).thenAnswer(i -> i.getArgument(0));

    action.doAccountUpdate(web.context, web.request, web.response, "uid:0", "pw", "pw", "Full", "Addr", "cc", "e@x");

    assertEquals("Account profile update successful", web.attributes.get("results"));
    assertEquals(Collections.singletonList("/account.jsp"), web.dispatchedPaths());
  }

  @Test
  void logoutInvalidatesSessionAndShowsWelcome() throws Exception {
    web.sessionAttributes.put("uidBean", "uid:0");

    action.doLogout(web.context, web.request, web.response, "uid:0");

    assertTrue(web.sessionInvalidated);
    assertFalse(web.sessionRecreatedAfterInvalidate);
    assertEquals(Collections.singletonList("/welcome.jsp"), web.dispatchedPaths());
  }

  @Test
  void logoutFromScenarioRecreatesSession() throws Exception {
    web.attributes.put("TSS-RecreateSessionInLogout", Boolean.TRUE);

    action.doLogout(web.context, web.request, web.response, "uid:0");

    assertTrue(web.sessionRecreatedAfterInvalidate);
  }

  @Test
  void logoutSystemFailureBecomesServletException() throws Exception {
    org.mockito.Mockito.doThrow(new RuntimeException("db")).when(trade).logout("uid:0");

    assertThrows(ServletException.class, () -> action.doLogout(web.context, web.request, web.response, "uid:0"));
    assertFalse(web.sessionInvalidated);
  }

  @Test
  void welcomeAndMarketSummaryUseTheConfiguredWebInterface() throws Exception {
    TradeConfig.setWebInterface(TradeConfig.JSP_Images);

    action.doWelcome(web.context, web.request, web.response, "hi");
    action.doMarketSummary(web.context, web.request, web.response, "uid:0");

    assertEquals(Arrays.asList("/welcomeImg.jsp", "/marketSummary.jsp"), web.dispatchedPaths());
  }
}
