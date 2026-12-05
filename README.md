# Java EE8: DayTrader8 Sample

This sample contains the DayTrader 8 benchmark, which is an application built around the paradigm of an online stock trading system. The application allows users to login, view their portfolio, lookup stock quotes, and buy or sell stock shares. With the aid of a Web-based load driver such as Apache JMeter, the real-world workload provided by DayTrader can be used to measure and compare the performance of Java Platform, Enterprise Edition (Java EE) application servers offered by a variety of vendors. In addition to the full workload, the application also contains a set of primitives used for functional and performance testing of various Java EE components and common design patterns.

DayTrader is an end-to-end benchmark and performance sample application. It provides a real world Java EE workload. DayTrader's new design spans Java EE 8.

This fork adds a data conversion step: the `conversion` package maps a (fictional) Summit Ridge Advisors CSV export onto DayTrader's account, profile and holding entities. See [Conversion](#conversion) below.

## Architecture

[docs/architecture/README.md](docs/architecture/README.md) describes the web, business, messaging and data tiers and the conversion step, with an editable diagram ([source](docs/architecture/daytrader-architecture.dot)):

![DayTrader architecture](docs/architecture/daytrader-architecture.png)

## Build and run

You need a JDK (8 or later) and Maven. The application targets Java EE 8 and runs on Open Liberty; the `liberty-maven-plugin` downloads the Liberty runtime for you. A prebuilt Derby database is provided in `resources/data`.

Clone this repository:
```
git clone https://github.com/COG-GTM/daytrader.git
cd daytrader
```

From inside the `daytrader` directory, build and start the application in Open Liberty with the following command:
```
mvn clean package liberty:run
```

The server will listen on port 9080 by default.  You can change the port (for example, to port 9081) by adding `-DtestServerHttpPort=9081` to the end of the Maven command.

Once the server is started, you should be able to access the application at:
http://localhost:9080/daytrader

The prebuilt database has users `uid:0`, `uid:1`, ... with password `xxx`.

To load test DayTrader against DB2 with JMeter, see [README_LOAD_TEST.md](README_LOAD_TEST.md).

## Tests

```
mvn test
```

runs the JUnit 5 tests (`src/test/java`), which currently cover the conversion step. `mvn package` runs them too.

## Conversion

The `com.ibm.websphere.samples.daytrader.conversion` package reads the sample export in `src/main/resources/conversion/summit-ridge/` and maps it with `SummitRidgeFieldMap`; records it cannot map exactly become conversion exceptions. The running application does not call it, and nothing on `main` loads the mapped records into the database yet. The field map and exception codes are in [docs/conversion/summit-ridge-field-map.md](docs/conversion/summit-ridge-field-map.md).

## Notice

© Copyright IBM Corporation 2019.

## License

```text
Licensed under the Apache License, Version 2.0 (the "License");
you may not use this file except in compliance with the License.
You may obtain a copy of the License at

    http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.
```
