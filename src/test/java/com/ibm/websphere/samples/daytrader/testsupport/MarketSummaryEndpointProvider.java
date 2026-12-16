package com.ibm.websphere.samples.daytrader.testsupport;

import org.glassfish.tyrus.core.ComponentProvider;

import com.ibm.websphere.samples.daytrader.web.websocket.MarketSummaryWebSocket;

/** Tyrus component provider that creates MarketSummaryWebSocket endpoints with their CDI/resource dependencies, as Liberty's CDI integration does. */
public class MarketSummaryEndpointProvider extends ComponentProvider {

  @Override
  public boolean isApplicable(Class<?> c) {
    return c == MarketSummaryWebSocket.class;
  }

  @Override
  public <T> Object create(Class<T> c) {
    return DayTraderTestRuntime.get().newMarketSummaryWebSocket();
  }

  @Override
  public boolean destroy(Object o) {
    return o instanceof MarketSummaryWebSocket;
  }
}
