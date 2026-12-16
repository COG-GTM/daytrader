package com.ibm.websphere.samples.daytrader.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

// Covers message-delivery timing statistics in util/MDBStats.java and util/TimerStat.java.
class TimerStatAndMDBStatsTest {

  @AfterEach
  void reset() {
    MDBStats.getInstance().reset();
  }

  @Test
  void timerStatReportsSecondsAndAverage() {
    TimerStat stat = new TimerStat();
    stat.setCount(4);
    stat.setTotalTime(2000);
    stat.setMin(100);
    stat.setMax(1500);

    assertEquals(0.5, stat.getAvgSecs());
    assertEquals(0.1, stat.getMinSecs());
    assertEquals(1.5, stat.getMaxSecs());
  }

  @Test
  void addTimingTracksCountTotalMinAndMaxPerType() {
    MDBStats stats = MDBStats.getInstance();
    stats.addTiming("TradeBroker", 1000, 1300);
    stats.addTiming("TradeBroker", 2000, 2100);
    TimerStat broker = stats.addTiming("TradeBroker", 3000, 3500);

    assertEquals(3, broker.getCount());
    assertEquals(900, broker.getTotalTime());
    assertEquals(100, broker.getMin());
    assertEquals(500, broker.getMax());
    assertEquals(0.3, broker.getAvgSecs(), 1e-9);
    assertEquals(1, stats.addTiming("Streamer", 0, 40).getCount());
  }

  @Test
  void resetClearsAllTimingsAndInstanceIsShared() {
    MDBStats stats = MDBStats.getInstance();
    stats.addTiming("TradeBroker", 0, 10);
    stats.reset();

    assertSame(stats, MDBStats.getInstance());
    assertNull(stats.get("TradeBroker"));
  }
}
