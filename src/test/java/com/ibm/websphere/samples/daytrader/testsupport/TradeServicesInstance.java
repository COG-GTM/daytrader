package com.ibm.websphere.samples.daytrader.testsupport;

import java.lang.annotation.Annotation;
import java.util.Collections;
import java.util.Iterator;
import java.util.concurrent.CopyOnWriteArrayList;

import javax.enterprise.inject.Instance;
import javax.enterprise.util.TypeLiteral;

import com.ibm.websphere.samples.daytrader.interfaces.TradeServices;
import com.ibm.websphere.samples.daytrader.util.TradeRunTimeModeLiteral;

/** The @Any Instance&lt;TradeServices&gt; the web beans receive; resolves every runtime-mode qualifier to the Derby-backed TradeDirect and records which qualifiers were requested. */
public class TradeServicesInstance implements Instance<TradeServices> {

  public final CopyOnWriteArrayList<String> requestedModes = new CopyOnWriteArrayList<>();
  private final TradeServices service;

  public TradeServicesInstance(TradeServices service) {
    this.service = service;
  }

  @Override
  public Instance<TradeServices> select(Annotation... qualifiers) {
    for (Annotation qualifier : qualifiers) {
      if (qualifier instanceof TradeRunTimeModeLiteral) {
        requestedModes.add(((TradeRunTimeModeLiteral) qualifier).value());
      }
    }
    return this;
  }

  @Override
  public TradeServices get() {
    return service;
  }

  @Override
  public Iterator<TradeServices> iterator() {
    return Collections.singletonList(service).iterator();
  }

  @Override
  public <U extends TradeServices> Instance<U> select(Class<U> subtype, Annotation... qualifiers) {
    throw new UnsupportedOperationException();
  }

  @Override
  public <U extends TradeServices> Instance<U> select(TypeLiteral<U> subtype, Annotation... qualifiers) {
    throw new UnsupportedOperationException();
  }

  @Override
  public boolean isUnsatisfied() {
    return false;
  }

  @Override
  public boolean isAmbiguous() {
    return false;
  }

  @Override
  public void destroy(TradeServices instance) {
  }
}
