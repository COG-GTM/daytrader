package com.ibm.websphere.samples.daytrader.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Iterator;
import java.util.ListIterator;

import org.junit.jupiter.api.Test;

// Covers the inclusive key range handed out by util/KeyBlock.java (used by KeySequenceDirect for primary keys).
class KeyBlockTest {

  @Test
  void sizeIsInclusiveRange() {
    assertEquals(5, new KeyBlock(10, 14).size());
    assertEquals(1, new KeyBlock(3, 3).size());
  }

  @Test
  void iteratorHandsOutEachKeyOnceThenFails() {
    KeyBlock block = new KeyBlock(10, 12);
    Iterator<Object> it = block.iterator();
    assertEquals(10, it.next());
    assertEquals(11, it.next());
    assertEquals(12, it.next());
    assertFalse(it.hasNext());
    assertThrows(RuntimeException.class, it::next);
  }

  @Test
  void positionIsSharedAcrossIterators() {
    KeyBlock block = new KeyBlock(0, 9);
    assertEquals(0, block.iterator().next());
    assertEquals(1, block.iterator().next());
  }

  @Test
  void listIteratorSupportsPreviousButNotMutation() {
    ListIterator<Object> it = new KeyBlock(5, 7).listIterator(0);
    assertFalse(it.hasPrevious());
    assertEquals(5, it.next());
    assertEquals(1, it.nextIndex());
    assertTrue(it.hasPrevious());
    assertEquals(5, it.previous());
    assertThrows(UnsupportedOperationException.class, it::previousIndex);
    assertThrows(UnsupportedOperationException.class, () -> it.add(1));
    assertThrows(UnsupportedOperationException.class, it::remove);
  }
}
