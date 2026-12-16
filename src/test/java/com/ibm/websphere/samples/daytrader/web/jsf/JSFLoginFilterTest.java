package com.ibm.websphere.samples.daytrader.web.jsf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.ArrayList;
import java.util.List;

import javax.servlet.FilterChain;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.ibm.websphere.samples.daytrader.testsupport.ServletDoubles;

// Covers JSFLoginFilter (*.faces): pages behind login redirect anonymous users to welcome.faces; public pages and logged-in users pass through.
class JSFLoginFilterTest {

  private final JSFLoginFilter filter = new JSFLoginFilter();
  private final ServletDoubles.Session session = new ServletDoubles.Session();
  private final ServletDoubles.Response response = new ServletDoubles.Response();
  private final List<String> passedThrough = new ArrayList<>();
  private final FilterChain chain = (req, resp) -> passedThrough.add(((javax.servlet.http.HttpServletRequest) req).getServletPath());

  @BeforeEach
  void init() throws Exception {
    filter.init(ServletDoubles.filterConfig("JSFLoginFilter"));
  }

  @AfterEach
  void destroy() {
    filter.destroy();
  }

  @ParameterizedTest
  @ValueSource(strings = { "/tradehome.faces", "/account.faces", "/portfolio.faces", "/quote.faces", "/order.faces", "/marketSummary.faces" })
  void redirectsAnonymousUsersAwayFromTradingPages(String page) throws Exception {
    filter.doFilter(new ServletDoubles.Request(session, page).proxy, response.proxy, chain);

    assertEquals(Arrays.asList("welcome.faces"), response.redirects);
    assertTrue(passedThrough.isEmpty());
  }

  @ParameterizedTest
  @ValueSource(strings = { "/welcome.faces", "/register.faces", "/config.faces", "/index.faces" })
  void letsAnonymousUsersReachPublicPages(String page) throws Exception {
    filter.doFilter(new ServletDoubles.Request(session, page).proxy, response.proxy, chain);

    assertEquals(Arrays.asList(page), passedThrough);
    assertTrue(response.redirects.isEmpty());
  }

  @Test
  void letsLoggedInUsersReachTradingPages() throws Exception {
    session.attributes.put("uidBean", "uid:0");

    filter.doFilter(new ServletDoubles.Request(session, "/portfolio.faces").proxy, response.proxy, chain);

    assertEquals(Arrays.asList("/portfolio.faces"), passedThrough);
    assertTrue(response.redirects.isEmpty());
  }
}
