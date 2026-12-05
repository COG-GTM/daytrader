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
| Order queue | `jms/TradeBrokerQueue` | Liberty embedded messaging engine (`wasJmsServer-1.0`) |
| Quote topic | `jms/TradeStreamerTopic` | Same messaging engine |

`server.xml_db2` swaps Derby for DB2 (see [README_LOAD_TEST.md](../../README_LOAD_TEST.md)); `Dockerfile` and
`Dockerfile-db2` package the same WAR on the `open-liberty:full` image. `server.env` sets `MAX_USERS=500` and
`MAX_QUOTES=1000`, which override the values in `daytrader.properties`.

## Web tier

All under `src/main/java/com/ibm/websphere/samples/daytrader/web` and `src/main/webapp`.

| Entry point | Path | What it does |
|---|---|---|
| `TradeAppServlet` + `OrdersAlertFilter` | `/app?action=...` | JSP user interface: login, home, portfolio, quotes, buy, sell, account. `TradeServletAction` runs each action and forwards to a JSP. The filter shows closed-order alerts. |
| JSF (`*.faces`) + `JSFLoginFilter` | `/index.faces`, `/portfolio.faces`, ... | The same user interface in JSF (Mojarra), backed by the `web/jsf/*JSF` beans |
| `TradeScenarioServlet` | `/scenario` | Picks a random user action per request; used for load generation |
| `TradeConfigServlet` | `/config` | Runtime settings, database (re)create and (re)populate, statistics reset |
| JAX-RS (`jaxrs` package) | `/rest/quotes/{symbols}`, `/rest/broadcastevents` | JSON quotes and recent quote price changes |
| `MarketSummaryWebSocket` | `/marketsummary` | Pushes the market summary and quote price changes to the browser |
| Primitives (`web/prims`, `Ping*` pages) | `/servlet/Ping*`, `/drive/*`, ... | Single-feature micro benchmarks (servlet, JSP, JSF, CDI, EJB, JAX-RS, WebSocket, HTTP/2) |

[`jmeter_files`](../../jmeter_files/README.txt) holds JMeter plans that drive the JSP or JSF interface, with
or without the WebSocket.

## Business tier

Every web entry point calls the `TradeServices` interface. The implementation is chosen per request with a
CDI `@RuntimeMode` qualifier, from the runtime mode set on `/config` (`TradeConfig`):

| Runtime mode | Implementation | Data access |
|---|---|---|
| Full EJB3 (default) | `impl/ejb3/TradeSLSBBean` (stateless EJB) | JPA entities in `entities/` (persistence unit `daytrader`) |
| Direct (JDBC) | `impl/direct/TradeDirect` (CDI bean) | Hand-written JDBC |
| Session to Direct | `impl/session2direct/DirectSLSBBean` (stateless EJB) | Delegates to `TradeDirect` inside an EJB transaction |

Orders are completed according to the order processing mode:

- **Sync** (default): in the same request.
- **Async**: handed to a managed executor (`AsyncScheduledOrderSubmitter` / `AsyncOrderSubmitter`).
- **Async_2-Phase**: sent to `jms/TradeBrokerQueue`; `mdb/DTBroker3MDB` completes the order.

Every completed order moves the quote price. When publishing is on, the new price goes to
`jms/TradeStreamerTopic` (read by `mdb/DTStreamer3MDB`, which only keeps timing statistics) and into
`RecentQuotePriceChangeList`. That list and `MarketSummarySingleton` fire CDI async events
(`QuotePriceChange`, `MarketSummaryUpdate`) that `MarketSummaryWebSocket` forwards to connected clients.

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
        |  SummitRidgeExport.read(...) / readSample()   RFC 4180 parsing, values kept as text
        v
SummitRidgeFieldMap.map(export)                          typing and validation
        |
        +--> ConversionResult      MappedAccount (AccountDataBean + AccountProfileDataBean)
        |                          MappedHolding (HoldingDataBean + CUSIP and market values)
        +--> ConversionException   code, account, security, file:line, detail
```

- Money stays an exact `BigDecimal`. Any record that would need a guessed, defaulted or rounded value becomes a
  `ConversionException` and is left out of the result.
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
