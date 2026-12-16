package com.ibm.websphere.samples.daytrader.testsupport;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Arrays;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import javax.annotation.PostConstruct;
import javax.enterprise.concurrent.ManagedExecutorService;
import javax.enterprise.concurrent.ManagedScheduledExecutorService;
import javax.enterprise.inject.Instance;

import org.apache.derby.jdbc.EmbeddedDataSource;

import com.ibm.websphere.samples.daytrader.impl.direct.TradeDirect;
import com.ibm.websphere.samples.daytrader.impl.direct.TradeDirectDBUtils;
import com.ibm.websphere.samples.daytrader.util.RecentQuotePriceChangeList;
import com.ibm.websphere.samples.daytrader.util.TradeConfig;
import com.ibm.websphere.samples.daytrader.web.jsf.TradeConfigJSF;
import com.ibm.websphere.samples.daytrader.web.websocket.MarketSummaryWebSocket;

/**
 * One DayTrader application per test JVM, wired the way server.xml and the CDI annotations wire it on Liberty:
 * an embedded Derby "jdbc/TradeDataSource" (in memory), Direct (JDBC) runtime mode, synchronous order processing,
 * managed executors, and the @QuotePriceChange / @MarketSummaryUpdate async events delivered to
 * MarketSummaryWebSocket's observers. The database is created and populated through the configuration page's
 * TradeConfigJSF actions (buildDatabaseTables, then populateDatabase), exactly as an administrator does.
 */
public final class DayTraderTestRuntime {

  public static final int USERS = 10;
  public static final int QUOTES = 50;

  private static DayTraderTestRuntime instance;

  public final EmbeddedDataSource dataSource = new EmbeddedDataSource();
  public final TestManagedExecutor executor = new TestManagedExecutor();
  public final TestManagedScheduledExecutor scheduledExecutor = new TestManagedScheduledExecutor();
  public final TradeDirect trade = new TradeDirect();
  public final TradeServicesInstance services = new TradeServicesInstance(trade);
  public final RecentQuotePriceChangeList recentQuotes = new RecentQuotePriceChangeList();
  public final TradeDirectDBUtils dbUtils = new TradeDirectDBUtils();
  public final DirectEvent quotePriceChangeEvent = new DirectEvent(MarketSummaryWebSocket::quotePriceChangeNotification);
  public final DirectEvent marketSummaryUpdateEvent = new DirectEvent(event -> newMarketSummaryWebSocket().onMarketSummarytUpdate(event));

  public final String configureResult;
  public final String buildTablesOutcome;
  public final String buildTablesResult;
  public final String populateOutcome;
  public final String populateResult;

  public static synchronized DayTraderTestRuntime get() {
    if (instance == null) {
      instance = new DayTraderTestRuntime();
    }
    return instance;
  }

  private DayTraderTestRuntime() {
    System.setProperty("derby.stream.error.file", "target/derby.log");
    dataSource.setDatabaseName("memory:daytrader-tests");
    dataSource.setCreateDatabase("create");

    inject(recentQuotes, "mes", executor);
    inject(recentQuotes, "quotePriceChangeEvent", quotePriceChangeEvent);
    inject(trade, "datasource", dataSource);
    inject(trade, "mes", executor);
    inject(trade, "recentQuotePriceChangeList", recentQuotes);
    inject(trade, "mkSummaryUpdateEvent", marketSummaryUpdateEvent);
    inject(dbUtils, "datasource", dataSource);
    inject(dbUtils, "ts", trade);

    TradeConfig.setRunTimeMode(TradeConfig.DIRECT);
    TradeConfig.setOrderProcessingMode(TradeConfig.SYNCH);

    TradeConfigJSF config = tradeConfigBean(new TestExternalContext());
    config.setMaxUsers(USERS);
    config.setmaxQuotes(QUOTES);
    config.setListQuotePriceChangeFrequency(100);
    config.setPublishQuotePriceChange(false); // no JMS TradeStreamerTopic in the test JVM
    config.setLongRun(false);
    config.setDisplayOrderAlerts(true);
    config.updateConfig();
    configureResult = config.getResult();

    TradeConfigJSF buildTables = tradeConfigBean(new TestExternalContext());
    buildTablesOutcome = buildTables.buildDatabaseTables();
    buildTablesResult = buildTables.getResult();

    TradeConfigJSF populate = tradeConfigBean(new TestExternalContext());
    populateOutcome = populate.populateDatabase();
    populateResult = populate.getResult();

    // Compute the market summary once and cache it for an hour, so WebSocket replies to "updateMarketSummary" are never
    // confused with the broadcast a recompute sends; tests that need a broadcast call getMarketSummaryInternal().
    TradeConfig.setMarketSummaryInterval(3600);
    try {
      Field next = TradeDirect.class.getDeclaredField("nextMarketSummary");
      next.setAccessible(true);
      next.setLong(null, 0L);
      trade.getMarketSummary();
      marketSummaryUpdateEvent.awaitDelivered();
    } catch (Exception e) {
      throw new IllegalStateException("could not compute the initial market summary", e);
    }
  }

  /**
   * Waits for pending @QuotePriceChange notifications and clears MarketSummaryWebSocket's "push on next tick" flag, so
   * earlier trades (e.g. the seed data) cannot trigger a push that races with, and swallows, the next test trade's push.
   */
  public void clearPendingQuotePush() throws Exception {
    quotePriceChangeEvent.awaitDelivered();
    Field pendingPush = MarketSummaryWebSocket.class.getDeclaredField("sendRecentQuotePriceChangeList");
    pendingPush.setAccessible(true);
    pendingPush.setBoolean(null, false);
  }

  /** Field injection as the container performs it for @Inject / @Resource members. */
  public static void inject(Object target, String fieldName, Object value) {
    for (Class<?> c = target.getClass(); c != null; c = c.getSuperclass()) {
      try {
        Field field = c.getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(target, value);
        return;
      } catch (NoSuchFieldException e) {
        // keep looking in the superclass
      } catch (IllegalAccessException e) {
        throw new IllegalStateException(e);
      }
    }
    throw new IllegalArgumentException(target.getClass() + " has no field " + fieldName);
  }

  /** Creates a JSF backing bean the way CDI does: constructor injection of @Any Instance&lt;TradeServices&gt;, the ExternalContext field, then @PostConstruct. */
  public <T> T jsfBean(Class<T> type, TestExternalContext context) {
    try {
      T bean = type.getConstructor(Instance.class).newInstance(services);
      if (Arrays.stream(type.getDeclaredFields()).anyMatch(f -> f.getName().equals("context"))) {
        inject(bean, "context", context);
      }
      for (Method method : type.getDeclaredMethods()) {
        if (method.isAnnotationPresent(PostConstruct.class)) {
          method.invoke(bean);
        }
      }
      return bean;
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    }
  }

  public TradeConfigJSF tradeConfigBean(TestExternalContext context) {
    TradeConfigJSF bean = new TradeConfigJSF();
    inject(bean, "context", context);
    inject(bean, "dbUtils", dbUtils);
    return bean;
  }

  public MarketSummaryWebSocket newMarketSummaryWebSocket() {
    MarketSummaryWebSocket endpoint = new MarketSummaryWebSocket(services);
    inject(endpoint, "recentQuotePriceChangeList", recentQuotes);
    inject(endpoint, "managedScheduledExecutorService", scheduledExecutor);
    return endpoint;
  }

  /** Runs a single-value SQL query against the DayTrader database. */
  public Object queryValue(String sql) throws Exception {
    try (Connection conn = dataSource.getConnection(); Statement stmt = conn.createStatement(); ResultSet rs = stmt.executeQuery(sql)) {
      return rs.next() ? rs.getObject(1) : null;
    }
  }

  private static final ThreadFactory DAEMON_THREADS = r -> {
    Thread t = new Thread(r, "daytrader-test-managed");
    t.setDaemon(true);
    return t;
  };

  /** Stand-in for Liberty's default ManagedExecutorService (concurrent-1.0). */
  public static final class TestManagedExecutor extends ThreadPoolExecutor implements ManagedExecutorService {
    public TestManagedExecutor() {
      super(4, 4, 60, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), DAEMON_THREADS);
    }
  }

  /** Stand-in for Liberty's default ManagedScheduledExecutorService (concurrent-1.0). */
  public static final class TestManagedScheduledExecutor extends ScheduledThreadPoolExecutor implements ManagedScheduledExecutorService {
    public TestManagedScheduledExecutor() {
      super(2, DAEMON_THREADS);
    }

    @Override
    public java.util.concurrent.ScheduledFuture<?> schedule(Runnable command, javax.enterprise.concurrent.Trigger trigger) {
      throw new UnsupportedOperationException("Trigger scheduling is not used by DayTrader");
    }

    @Override
    public <V> java.util.concurrent.ScheduledFuture<V> schedule(java.util.concurrent.Callable<V> callable, javax.enterprise.concurrent.Trigger trigger) {
      throw new UnsupportedOperationException("Trigger scheduling is not used by DayTrader");
    }
  }
}
