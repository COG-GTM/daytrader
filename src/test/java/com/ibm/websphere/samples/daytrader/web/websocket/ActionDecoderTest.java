package com.ibm.websphere.samples.daytrader.web.websocket;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

// Covers ActionDecoder / ActionMessage: decoding the {"action": ...} client messages sent by marketSummary.html.
class ActionDecoderTest {

  private final ActionDecoder decoder = new ActionDecoder();

  @Test
  void decodesTheActionsTheMarketSummaryPageSends() throws Exception {
    assertEquals("updateMarketSummary", decoder.decode("{\"action\":\"updateMarketSummary\"}").getDecodedAction());
    assertEquals("updateRecentQuotePriceChange", decoder.decode("{\"action\":\"updateRecentQuotePriceChange\"}").getDecodedAction());
  }

  @Test
  void picksTheActionValueOutOfMessagesWithOtherFields() throws Exception {
    ActionMessage message = decoder.decode("{\"client\":\"browser\",\"action\":\"updateMarketSummary\",\"seq\":3}");
    assertEquals("updateMarketSummary", message.getDecodedAction());
  }

  @Test
  void leavesActionUnsetWhenTheMessageHasNoActionKey() throws Exception {
    assertNull(decoder.decode("{\"key\":\"updateMarketSummary\"}").getDecodedAction());
  }

  @Test
  void leavesActionUnsetForMalformedJsonInsteadOfFailingTheSession() throws Exception {
    assertNull(decoder.decode("not json").getDecodedAction());
  }

  @Test
  void acceptsEveryTextFrame() {
    assertTrue(decoder.willDecode("anything"));
    decoder.init(null);
    decoder.destroy();
  }
}
