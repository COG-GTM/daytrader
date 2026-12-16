package com.ibm.websphere.samples.daytrader.testsupport;

import java.lang.annotation.Annotation;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import javax.enterprise.event.Event;
import javax.enterprise.event.NotificationOptions;
import javax.enterprise.util.TypeLiteral;

/** CDI 2.0 Event that delivers fireAsync() notifications to the registered @ObservesAsync observer on the executor from NotificationOptions. */
public class DirectEvent implements Event<String> {

  public final CopyOnWriteArrayList<String> fired = new CopyOnWriteArrayList<>();
  private final Consumer<String> observer;
  private final AtomicInteger undelivered = new AtomicInteger();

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
    undelivered.incrementAndGet();
    Executor executor = options.getExecutor();
    return CompletableFuture.supplyAsync(() -> {
      try {
        observer.accept(event);
      } finally {
        undelivered.decrementAndGet();
      }
      return event;
    }, executor);
  }

  /** Waits until every fireAsync() notification so far has reached the observer. */
  public void awaitDelivered() throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
    while (undelivered.get() > 0) {
      if (System.nanoTime() > deadline) {
        throw new AssertionError(undelivered.get() + " async events not delivered within 10s");
      }
      Thread.sleep(10);
    }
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
