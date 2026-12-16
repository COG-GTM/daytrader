package com.ibm.websphere.samples.daytrader.impl.direct;

import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.UUID;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

import javax.enterprise.concurrent.ManagedExecutorService;
import javax.sql.DataSource;
import javax.transaction.UserTransaction;

import org.apache.derby.jdbc.EmbeddedDataSource;

import com.ibm.websphere.samples.daytrader.util.RecentQuotePriceChangeList;

// Wires the real TradeDirect JDBC implementation to an in-memory Derby database built from dbscripts/derby/Table.ddl.
public final class TradeHarness {

  public static final String DERBY_DDL = "src/main/webapp/dbscripts/derby/Table.ddl";

  public final DataSource dataSource;
  public final TradeDirect trade;
  public final RecentQuotePriceChangeList recentQuotes = new RecentQuotePriceChangeList();
  public final RecordingEvent<String> marketSummaryEvents = new RecordingEvent<>();
  public final RecordingEvent<String> quotePriceChangeEvents = new RecordingEvent<>();

  private TradeHarness(DataSource dataSource) throws Exception {
    this.dataSource = dataSource;
    inject(recentQuotes, "quotePriceChangeEvent", quotePriceChangeEvents);
    trade = newTradeDirect();
  }

  /** A harness on a new, empty Derby database (no tables). */
  public static TradeHarness onEmptyDatabase(String name) throws Exception {
    Field keyMap = KeySequenceDirect.class.getDeclaredField("keyMap");
    keyMap.setAccessible(true);
    ((java.util.Map<?, ?>) keyMap.get(null)).clear();
    EmbeddedDataSource ds = new EmbeddedDataSource();
    ds.setDatabaseName("memory:" + name + "-" + UUID.randomUUID());
    ds.setCreateDatabase("create");
    return new TradeHarness(ds);
  }

  /** A harness on a new Derby database whose tables were created by TradeDirectDBUtils.buildDB from the shipped DDL. */
  public static TradeHarness onFreshDatabase(String name) throws Exception {
    TradeHarness harness = onEmptyDatabase(name);
    StringWriter out = new StringWriter();
    try (InputStream ddl = Files.newInputStream(Paths.get(DERBY_DDL))) {
      harness.dbUtils().buildDB(new PrintWriter(out), ddl);
    }
    if (!out.toString().contains("DayTrader tables successfully created")) {
      throw new IllegalStateException("Schema creation failed: " + out);
    }
    return harness;
  }

  public TradeDirect newTradeDirect() throws Exception {
    TradeDirect td = new TradeDirect();
    inject(td, "datasource", dataSource);
    td.recentQuotePriceChangeList = recentQuotes;
    td.mkSummaryUpdateEvent = marketSummaryEvents;
    return td;
  }

  public TradeDirectDBUtils dbUtils() throws Exception {
    TradeDirectDBUtils utils = new TradeDirectDBUtils();
    inject(utils, "datasource", dataSource);
    inject(utils, "ts", trade);
    return utils;
  }

  public final AutoCommitUserTransaction asyncTransaction = new AutoCommitUserTransaction();

  /** Routes asynchronous order completion through the real AsyncOrderSubmitter/AsyncOrder onto the given executor. */
  public void enableAsyncOrders(TradeDirect target, ExecutorService executor) throws Exception {
    AsyncOrder asyncOrder = new AsyncOrder();
    asyncOrder.tradeService = newTradeDirect();
    asyncOrder.ut = asyncTransaction;
    AsyncOrderSubmitter submitter = new AsyncOrderSubmitter();
    inject(submitter, "mes", new ManagedExecutor(executor));
    inject(submitter, "asyncOrder", asyncOrder);
    target.asyncOrderSubmitter = submitter;
  }

  /** Runs a single-parameter COUNT(*) query directly against the database, bypassing TradeDirect. */
  public int countRows(String sql, Object param) throws Exception {
    try (java.sql.Connection conn = dataSource.getConnection(); java.sql.PreparedStatement stmt = conn.prepareStatement(sql)) {
      stmt.setObject(1, param);
      try (java.sql.ResultSet rs = stmt.executeQuery()) {
        rs.next();
        return rs.getInt(1);
      }
    }
  }

  public static void inject(Object target, String fieldName, Object value) throws Exception {
    Field field = target.getClass().getDeclaredField(fieldName);
    field.setAccessible(true);
    field.set(target, value);
  }

  static final class ManagedExecutor extends AbstractExecutorService implements ManagedExecutorService {
    private final ExecutorService delegate;

    ManagedExecutor(ExecutorService delegate) {
      this.delegate = delegate;
    }

    @Override
    public void shutdown() {
      delegate.shutdown();
    }

    @Override
    public java.util.List<Runnable> shutdownNow() {
      return delegate.shutdownNow();
    }

    @Override
    public boolean isShutdown() {
      return delegate.isShutdown();
    }

    @Override
    public boolean isTerminated() {
      return delegate.isTerminated();
    }

    @Override
    public boolean awaitTermination(long timeout, TimeUnit unit) throws InterruptedException {
      return delegate.awaitTermination(timeout, unit);
    }

    @Override
    public void execute(Runnable command) {
      delegate.execute(command);
    }
  }

  /** Global transaction stand-in: TradeDirect runs in auto-commit mode when it is told it is inside a global transaction. */
  static final class AutoCommitUserTransaction implements UserTransaction {
    private boolean active;
    public final java.util.concurrent.atomic.AtomicInteger commits = new java.util.concurrent.atomic.AtomicInteger();
    public final java.util.concurrent.atomic.AtomicInteger rollbacks = new java.util.concurrent.atomic.AtomicInteger();

    @Override
    public void begin() {
      active = true;
    }

    @Override
    public void commit() {
      if (!active) {
        throw new IllegalStateException("commit without begin");
      }
      active = false;
      commits.incrementAndGet();
    }

    @Override
    public void rollback() {
      active = false;
      rollbacks.incrementAndGet();
    }

    @Override
    public void setRollbackOnly() {
    }

    @Override
    public int getStatus() {
      return javax.transaction.Status.STATUS_NO_TRANSACTION;
    }

    @Override
    public void setTransactionTimeout(int seconds) {
    }
  }
}
