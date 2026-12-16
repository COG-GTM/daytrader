package com.ibm.websphere.samples.daytrader.testsupport;

import java.io.StringReader;
import java.net.URI;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

import javax.json.Json;
import javax.json.JsonObject;
import javax.websocket.ClientEndpointConfig;
import javax.websocket.CloseReason;
import javax.websocket.ContainerProvider;
import javax.websocket.Endpoint;
import javax.websocket.EndpointConfig;
import javax.websocket.MessageHandler;
import javax.websocket.Session;

/** A browser-like WebSocket client for /marketsummary: sends the JSON action messages marketSummary.html sends and collects the JSON frames it receives. */
public class WebSocketTestClient extends Endpoint implements AutoCloseable {

  public static final long TIMEOUT_SECONDS = 15;

  private final BlockingQueue<JsonObject> messages = new LinkedBlockingQueue<>();
  private final CountDownLatch closed = new CountDownLatch(1);
  public Session session;

  public static WebSocketTestClient connect(URI uri) throws Exception {
    WebSocketTestClient client = new WebSocketTestClient();
    client.session = ContainerProvider.getWebSocketContainer().connectToServer(client, ClientEndpointConfig.Builder.create().build(), uri);
    return client;
  }

  @Override
  public void onOpen(Session session, EndpointConfig config) {
    session.addMessageHandler(new MessageHandler.Whole<String>() {
      @Override
      public void onMessage(String text) {
        messages.add(Json.createReader(new StringReader(text)).readObject());
      }
    });
  }

  @Override
  public void onClose(Session session, CloseReason closeReason) {
    closed.countDown();
  }


  /** Waits for the next frame matching the predicate, skipping others; fails after TIMEOUT_SECONDS. */
  public JsonObject awaitMessage(Predicate<JsonObject> matcher) throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
    while (System.nanoTime() < deadline) {
      JsonObject message = messages.poll(deadline - System.nanoTime(), TimeUnit.NANOSECONDS);
      if (message != null && matcher.test(message)) {
        return message;
      }
    }
    throw new AssertionError("no matching WebSocket message within " + TIMEOUT_SECONDS + "s");
  }





  @Override
  public void close() throws Exception {
    if (session.isOpen()) {
      session.close();
    }
    if (!closed.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
      throw new AssertionError("WebSocket close handshake did not complete");
    }
  }
}
