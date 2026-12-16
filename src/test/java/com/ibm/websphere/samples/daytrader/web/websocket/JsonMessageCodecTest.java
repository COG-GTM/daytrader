package com.ibm.websphere.samples.daytrader.web.websocket;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;

import javax.json.Json;
import javax.json.JsonObject;

import org.junit.jupiter.api.Test;

// Covers JsonEncoder / JsonDecoder / JsonMessage: the {"key": ..., "value": ...} WebSocket message format.
class JsonMessageCodecTest {

  @Test
  void encodesKeyAndValueAsJson() throws Exception {
    JsonMessage message = new JsonMessage();
    message.setKey("symbol");
    message.setValue("s:1");

    JsonObject json = Json.createReader(new StringReader(new JsonEncoder().encode(message))).readObject();

    assertEquals("symbol", json.getString("key"));
    assertEquals("s:1", json.getString("value"));
  }

  @Test
  void decodesKeyAndValueRegardlessOfFieldOrder() throws Exception {
    JsonMessage message = new JsonDecoder().decode("{\"value\":\"42\",\"key\":\"count\"}");
    assertEquals("count", message.getKey());
    assertEquals("42", message.getValue());
  }

  @Test
  void roundTripsThroughEncoderAndDecoder() throws Exception {
    JsonMessage original = new JsonMessage();
    original.setKey("greeting");
    original.setValue("hello, \"trader\"");

    JsonMessage decoded = new JsonDecoder().decode(new JsonEncoder().encode(original));

    assertEquals(original.getKey(), decoded.getKey());
    assertEquals(original.getValue(), decoded.getValue());
  }

  @Test
  void decoderOnlyAcceptsFramesThatAreJsonObjects() {
    JsonDecoder decoder = new JsonDecoder();
    decoder.init(null);
    assertTrue(decoder.willDecode("{\"key\":\"k\",\"value\":\"v\"}"));
    assertFalse(decoder.willDecode("not json"));
    decoder.destroy();
    JsonEncoder encoder = new JsonEncoder();
    encoder.init(null);
    encoder.destroy();
  }
}
