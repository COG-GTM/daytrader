# DayTrader architecture

This repository is a fork of [OpenLiberty/sample.daytrader8](https://github.com/OpenLiberty/sample.daytrader8).
On top of upstream it adds one thing: the `conversion` package, step 1 of the (fictional) Summit Ridge
book-of-business conversion. Everything else is the upstream DayTrader 8 benchmark.

![DayTrader architecture](daytrader-architecture.png)

The diagram source is [`daytrader-architecture.dot`](daytrader-architecture.dot) (Graphviz). After editing it,
re-render both images from the repository root:

```bash
dot -Tsvg docs/architecture/daytrader-architecture.dot -o docs/architecture/daytrader-architecture.svg
dot -Tpng -Gdpi=110 docs/architecture/daytrader-architecture.dot -o docs/architecture/daytrader-architecture.png
```

## Deployment

`mvn package` builds one WAR, `target/io.openliberty.sample.daytrader8.war`. The `liberty-maven-plugin`
runs it on Open Liberty with `src/main/liberty/config/server.xml` at context root `/daytrader`
(HTTP 9080, HTTPS 9443). That server config provides everything the app looks up by JNDI:

| Resource | JNDI name | Provided by |
|---|---|---|
| Database | `jdbc/TradeDataSource` | Embedded Derby on the prebuilt database copied from `resources/data/tradedb` to `target/liberty/wlp/usr/shared/resources/data/tradedb` |
| Order queue and its connection factory | `jms/TradeBrokerQueue`, `jms/TradeBrokerQCF` | Liberty embedded messaging engine (`wasJmsServer-1.0`) |
| Quote topic and its connection factory | `jms/TradeStreamerTopic`, `jms/TradeStreamerTCF` | Same messaging engine |

`server.xml_db2` swaps Derby for DB2 (see [README_LOAD_TEST.md](../../README_LOAD_TEST.md)); `Dockerfile` and
`Dockerfile-db2` package the same WAR on the `open-liberty:full` image. For `liberty:run`, `server.env` sets
`MAX_USERS=500` and `MAX_QUOTES=1000`, which override `maxUsers` / `maxQuotes` in `daytrader.properties`.
Neither image copies `server.env`: the Derby image sets `MAX_USERS=1000` and `MAX_QUOTES=500` itself, and the DB2
image uses the `daytrader.properties` values unless you pass the variables in.

## Web tier

All under `src/main/java/com/ibm/websphere/samples/daytrader/web` and `src/main/webapp`.

| Entry point | Path | What it does |
|---|---|---|
| `TradeAppServlet` + `OrdersAlertFilter` | `/app?action=...` | JSP user interface: login, home, portfolio, quotes, buy, sell, account. `TradeServletAction` runs each action and forwards to a JSP. The filter shows closed-order alerts. |
| JSF (`*.faces`) + `JSFLoginFilter` | `/index.faces`, `/portfolio.faces`, ... | The same user interface in JSF (MyFaces, from the Liberty `jsf-2.3` feature), backed by the `web/jsf/*JSF` beans |
| `TradeScenarioServlet` | `/scenario` | Load generation: logs in a random user when the session has none, then runs the `action` parameter if given, else a random trade action |
| `TradeConfigServlet` | `/config` | Shows the runtime mode (read only), edits the other settings, database (re)create and (re)populate, statistics reset (which also deletes `ru:` registered users with their orders and holdings, cancelled orders and orphaned rows) |
| JAX-RS (`jaxrs` package) | `/rest/quotes/{symbols}`, `/rest/broadcastevents` | JSON quotes; a server-sent event stream of recent quote price changes (first event is the plain text `welcome!` when there are none yet) |
| `MarketSummaryWebSocket` | `/marketsummary` | Pushes the market summary and quote price changes to the browser |
| Primitives (`web/prims`, `Ping*` pages) | `/servlet/Ping*`, `/drive/*`, ... | Single-feature micro benchmarks (servlet, JSP, JSF, CDI, EJB, JAX-RS, WebSocket, HTTP/2) |

[`jmeter_files`](../../jmeter_files/README.txt) holds JMeter plans that drive the JSP or JSF interface, with
or without the WebSocket.

## Business tier

The trading entry points (JSP, JSF, `/scenario`, `/rest/quotes`) call the `TradeServices` interface;
`/rest/broadcastevents` reads `RecentQuotePriceChangeList` directly, and the WebSocket reads that list for quotes but
fetches the market summary through `TradeServices.getMarketSummary()`. The implementation is chosen with a CDI
`@RuntimeMode` qualifier from the runtime mode in `TradeConfig`. That mode is set once at startup by
`TradeWebContextListener`, from the `RUNTIME_MODE` environment variable or `runtimeMode` in
`daytrader.properties`; `/config` only displays it. `TradeServletAction` is session scoped, so the JSP interface
picks its implementation once per HTTP session.

| Runtime mode | Implementation | Data access |
|---|---|---|
| Full EJB3 (default) | `impl/ejb3/TradeSLSBBean` (stateless EJB) | JPA entities in `entities/` (persistence unit `daytrader`) |
| Direct (JDBC) | `impl/direct/TradeDirect` (CDI bean) | Hand-written JDBC |
| Session to Direct | `impl/session2direct/DirectSLSBBean` (stateless EJB) | Delegates to `TradeDirect` inside an EJB transaction |

Orders are completed according to the order processing mode:

- **Sync** (default): in the same request.
- **Async**: handed to a managed executor. `TradeSLSBBean` and `TradeDirect` use `AsyncScheduledOrderSubmitter` /
  `AsyncOrderSubmitter`; in Session to Direct mode `DirectSLSBBean` submits through its own
  `AsyncScheduledOrderSubmitter` and `TradeDirect` skips its executor.
- **Async_2-Phase**: sent to `jms/TradeBrokerQueue`; `mdb/DTBroker3MDB` selects the `TradeServices`
  implementation for the runtime mode and calls its `completeOrder`.

Every completed order updates the quote price by a random factor (which can be 1.00). When `publishQuotePriceChange` is on, the new price is also sent to
`jms/TradeStreamerTopic` (read by `mdb/DTStreamer3MDB`, which only keeps timing statistics). Whether or not that is
on, the quote is offered to `RecentQuotePriceChangeList`, which stores it and fires an event only when its symbol
number is within `listQuotePriceChangeFrequency` percent of `MAX_QUOTES`; other quotes never appear in the SSE or
WebSocket snapshots. That list and `MarketSummarySingleton` fire CDI async events
(`QuotePriceChange`, `MarketSummaryUpdate`) that `MarketSummaryWebSocket` forwards to connected clients.
In Full EJB3 mode `MarketSummarySingleton` refreshes and pushes the market summary every 20 seconds. In the
other modes that timer does nothing; instead `TradeDirect` fires `MarketSummaryUpdate` whenever it recalculates
the summary (for example when a client asks for one).

## Data tier

Six tables, created by `src/main/webapp/dbscripts/<derby|db2|oracle>/Table.ddl`: `ACCOUNTEJB`,
`ACCOUNTPROFILEEJB`, `HOLDINGEJB`, `ORDEREJB`, `QUOTEEJB` and `KEYGENEJB` (key generation). The prebuilt Derby
database already holds users `uid:0` and up (password `xxx`) and quotes `s:0` and up.

## Conversion step

Package `com.ibm.websphere.samples.daytrader.conversion`, added by this fork. It maps a Summit Ridge Advisors
CSV export onto DayTrader's account, profile and holding entities. In this demo DayTrader stands in for the
target system "AdviceWorks", and the sample export is fictional.

```
accounts.csv, holdings.csv, cash.csv
        |  SummitRidgeExport.read(...) / readSample()   RFC 4180 parsing, fields trimmed, kept as text
        v
SummitRidgeFieldMap.map(export)                          typing and validation
        |
        v
ConversionResult
        getAccounts()      MappedAccount (AccountDataBean + AccountProfileDataBean)
          getHoldings()    MappedHolding (HoldingDataBean + CUSIP and market values), per account
        getExceptions()    ConversionException: code, account, security, file:line, detail
```

- A file that cannot be parsed (missing or empty file, wrong column count, malformed quoting) makes
  `read` / `readSample` throw `IOException` naming the file (and the line, for row and quoting errors); no `ConversionResult` is produced.
- Money stays an exact `BigDecimal`. A value that would need guessing, a default or rounding becomes a
  `ConversionException`. A bad account or holding row is left out of the result; a missing, invalid or
  too-large cash total keeps the account but leaves its balance unset.
- Generated keys (`ACCOUNTID`, `HOLDINGID`) are left unset for a loader to assign.
- The full field-by-field map and the exception codes are in
  [`docs/conversion/summit-ridge-field-map.md`](../conversion/summit-ridge-field-map.md).

How it fits the running app:

- The classes and the sample CSVs are packaged in the WAR (`WEB-INF/classes`), but no servlet, EJB or page
  calls them. They only depend on the entity classes, not on a container, so they run in plain Java.
- On `main` nothing writes the mapped records to the database. A loader that would do so is proposed in an open
  pull request, so the diagram shows that edge dashed.
- The only runnable entry point today is the test suite: `SummitRidgeFieldMapTest` (`mvn test`) reads the
  sample export and checks the mapped output and every exception. On the sample it maps 6 accounts and 11
  holdings and reports 7 holding exceptions.
