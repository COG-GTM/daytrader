package com.ibm.websphere.samples.daytrader.web.servlet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Collections;
import java.util.List;

import javax.servlet.FilterChain;
import javax.servlet.FilterConfig;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import com.ibm.websphere.samples.daytrader.entities.OrderDataBean;
import com.ibm.websphere.samples.daytrader.interfaces.TradeServices;
import com.ibm.websphere.samples.daytrader.util.TradeConfig;

// Covers OrdersAlertFilter and PrimFilter: closed-order alerts on /app when displayOrderAlerts is on, and pass-through of the filter chain.
@ExtendWith(RestoreTradeConfig.class)
class OrdersAlertFilterTest {

  private TradeServices trade;
  private OrdersAlertFilter filter;
  private FakeWeb web;
  private boolean chainCalled;
  private final FilterChain chain = (req, resp) -> chainCalled = true;
  private final List<OrderDataBean> closed = Collections.singletonList(new OrderDataBean());

  @BeforeEach
  void setUp() throws Exception {
    trade = mock(TradeServices.class);
    filter = new OrdersAlertFilter(FakeWeb.services(trade));
    filter.init(mock(FilterConfig.class));
    web = new FakeWeb();
    TradeConfig.setDisplayOrderAlerts(true);
  }

  @Test
  void loginRequestGetsClosedOrdersForTheUidParameter() throws Exception {
    doReturn(closed).when(trade).getClosedOrders("uid:0");
    web.params.put("action", "login");
    web.params.put("uid", "uid:0");

    filter.doFilter(web.request, web.response, chain);

    assertEquals(closed, web.attributes.get("closedOrders"));
    assertTrue(chainCalled);
  }

  @Test
  void otherActionsUseTheSessionUser() throws Exception {
    doReturn(closed).when(trade).getClosedOrders("uid:3");
    web.params.put("action", "home");
    web.sessionAttributes.put("uidBean", "uid:3");

    filter.doFilter(web.request, web.response, chain);

    assertEquals(closed, web.attributes.get("closedOrders"));
  }

  @Test
  void noAlertWhenNoClosedOrders() throws Exception {
    doReturn(Collections.emptyList()).when(trade).getClosedOrders(anyString());
    web.params.put("action", "home");
    web.sessionAttributes.put("uidBean", "uid:3");

    filter.doFilter(web.request, web.response, chain);

    assertNull(web.attributes.get("closedOrders"));
    assertTrue(chainCalled);
  }

  @Test
  void alertsDisabledOrLogoutSkipLookup() throws Exception {
    when(trade.getClosedOrders(anyString())).thenThrow(new AssertionError("should not look up orders"));
    web.params.put("action", "logout");
    web.sessionAttributes.put("uidBean", "uid:3");
    filter.doFilter(web.request, web.response, chain);

    TradeConfig.setDisplayOrderAlerts(false);
    web.params.put("action", "home");
    filter.doFilter(web.request, web.response, chain);

    assertNull(web.attributes.get("closedOrders"));
    assertTrue(chainCalled);
  }

  @Test
  void lookupFailureDoesNotBlockTheRequest() throws Exception {
    when(trade.getClosedOrders(anyString())).thenThrow(new RuntimeException("db"));
    web.params.put("action", "home");
    web.sessionAttributes.put("uidBean", "uid:3");

    filter.doFilter(web.request, web.response, chain);

    assertTrue(chainCalled);
  }

  @Test
  void destroyedFiltersStopPassingRequests() throws Exception {
    filter.destroy();
    filter.doFilter(web.request, web.response, chain);
    assertFalse(chainCalled);

    PrimFilter prim = new PrimFilter();
    prim.doFilter(web.request, web.response, chain);
    assertFalse(chainCalled);
    prim.init(mock(FilterConfig.class));
    prim.doFilter(web.request, web.response, chain);
    assertTrue(chainCalled);
    prim.destroy();
  }
}
