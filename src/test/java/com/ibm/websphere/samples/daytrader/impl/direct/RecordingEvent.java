package com.ibm.websphere.samples.daytrader.impl.direct;

import java.lang.annotation.Annotation;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;

import javax.enterprise.event.Event;
import javax.enterprise.event.NotificationOptions;
import javax.enterprise.util.TypeLiteral;

// Test stand-in for a CDI Event: records sync and async payloads separately, since @ObservesAsync observers (websocket, SSE) only see fireAsync.
public class RecordingEvent<T> implements Event<T> {

  public final List<T> firedSync = new CopyOnWriteArrayList<>();
  public final List<T> firedAsync = new CopyOnWriteArrayList<>();

  @Override
  public void fire(T event) {
    firedSync.add(event);
  }

  @Override
  public <U extends T> CompletionStage<U> fireAsync(U event) {
    firedAsync.add(event);
    return CompletableFuture.completedFuture(event);
  }

  @Override
  public <U extends T> CompletionStage<U> fireAsync(U event, NotificationOptions options) {
    return fireAsync(event);
  }

  @Override
  public Event<T> select(Annotation... qualifiers) {
    return this;
  }

  @Override
  public <U extends T> Event<U> select(Class<U> subtype, Annotation... qualifiers) {
    throw new UnsupportedOperationException();
  }

  @Override
  public <U extends T> Event<U> select(TypeLiteral<U> subtype, Annotation... qualifiers) {
    throw new UnsupportedOperationException();
  }
}
