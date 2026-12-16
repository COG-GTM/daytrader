package com.ibm.websphere.samples.daytrader.jaxrs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.annotation.Annotation;
import java.util.Arrays;
import java.util.Collections;

import javax.enterprise.inject.Instance;
import javax.ws.rs.ApplicationPath;
import javax.ws.rs.Path;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.ibm.websphere.samples.daytrader.entities.QuoteDataBean;
import com.ibm.websphere.samples.daytrader.interfaces.TradeServices;
import com.ibm.websphere.samples.daytrader.interfaces.RuntimeMode;
import com.ibm.websphere.samples.daytrader.util.TradeConfig;

// Covers QuoteResource and JAXRSApplication: /rest/quotes returns one quote per comma-separated symbol via GET path or POST form (quotes.html).
class QuoteResourceTest {

  private TradeServices trade;
  private QuoteResource resource;
  private Annotation selected;
  private final QuoteDataBean s1 = new QuoteDataBean("s:1");
  private final QuoteDataBean s2 = new QuoteDataBean("s:2");

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() throws Exception {
    trade = mock(TradeServices.class);
    Instance<TradeServices> services = mock(Instance.class);
    when(services.select(any(Annotation.class))).thenAnswer(i -> {
      selected = i.getArgument(0);
      return services;
    });
    when(services.get()).thenReturn(trade);
    when(trade.getQuote("s:1")).thenReturn(s1);
    when(trade.getQuote("s:2")).thenReturn(s2);
    resource = new QuoteResource(services);
  }

  @Test
  void usesTheTradeServicesForTheConfiguredRuntimeMode() {
    assertEquals(TradeConfig.getRunTimeModeNames()[TradeConfig.getRunTimeMode()], ((RuntimeMode) selected).value());
  }

  @Test
  void getReturnsQuotesInRequestedOrder() {
    assertEquals(Arrays.asList(s2, s1), resource.quotesGet("s:2,s:1"));
    assertEquals(Collections.singletonList(s1), resource.quotesGet("s:1"));
  }

  @Test
  void postFormReturnsSameQuotesAsGet() {
    assertEquals(resource.quotesGet("s:1,s:2"), resource.quotesPost("s:1,s:2"));
  }

  @Test
  void resourcesAreMountedUnderRest() {
    assertEquals("/rest", JAXRSApplication.class.getAnnotation(ApplicationPath.class).value());
    assertEquals("quotes", QuoteResource.class.getAnnotation(Path.class).value());
    assertEquals("broadcastevents", BroadcastResource.class.getAnnotation(Path.class).value());
  }
}
