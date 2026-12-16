package com.ibm.websphere.samples.daytrader.testsupport;

import java.lang.annotation.Annotation;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

import javax.enterprise.event.Event;
import javax.enterprise.event.NotificationOptions;
import javax.enterprise.util.TypeLiteral;

/** CDI 2.0 Event that delivers fireAsync() notifications to the registered @ObservesAsync observer on the executor from NotificationOptions. */
public class DirectEvent implements Event<String> {

  public final CopyOnWriteArrayList<String> fired = new CopyOnWriteArrayList<>();
  private final Consumer<String> observer;

  public DirectEvent(Consumer<String> observer) {
    this.observer = observer;
  }

  @Override
  public void fire(String event) {
    fired.add(event);
    observer.accept(event);
  }

  @Override
  public <U extends String> CompletionStage<U> fireAsync(U event) {
    return fireAsync(event, NotificationOptions.ofExecutor(Runnable::run));
  }

  @Override
  public <U extends String> CompletionStage<U> fireAsync(U event, NotificationOptions options) {
    fired.add(event);
    Executor executor = options.getExecutor();
    return CompletableFuture.supplyAsync(() -> {
      observer.accept(event);
      return event;
    }, executor);
  }

  @Override
  public Event<String> select(Annotation... qualifiers) {
    return this;
  }

  @Override
  public <U extends String> Event<U> select(Class<U> subtype, Annotation... qualifiers) {
    throw new UnsupportedOperationException();
  }

  @Override
  public <U extends String> Event<U> select(TypeLiteral<U> subtype, Annotation... qualifiers) {
    throw new UnsupportedOperationException();
  }
}
