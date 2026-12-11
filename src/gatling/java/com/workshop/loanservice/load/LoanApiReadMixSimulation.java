package com.workshop.loanservice.load;

import io.gatling.javaapi.core.ChainBuilder;
import io.gatling.javaapi.core.Choice;
import io.gatling.javaapi.core.ScenarioBuilder;
import io.gatling.javaapi.core.Simulation;
import io.gatling.javaapi.http.HttpProtocolBuilder;

import java.time.Duration;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Stream;

import static io.gatling.javaapi.core.CoreDsl.constantUsersPerSec;
import static io.gatling.javaapi.core.CoreDsl.exec;
import static io.gatling.javaapi.core.CoreDsl.feed;
import static io.gatling.javaapi.core.CoreDsl.global;
import static io.gatling.javaapi.core.CoreDsl.jsonPath;
import static io.gatling.javaapi.core.CoreDsl.rampUsersPerSec;
import static io.gatling.javaapi.core.CoreDsl.randomSwitch;
import static io.gatling.javaapi.core.CoreDsl.scenario;
import static io.gatling.javaapi.http.HttpDsl.http;
import static io.gatling.javaapi.http.HttpDsl.status;

/**
 * Realistic read mix against the loan API: 40% list loans, 25% loan detail, 20% borrower detail,
 * 15% payment history. Assertions encode the approved targets: p95 < 200 ms, p99 < 500 ms,
 * throughput >= 100 req/s, error rate < 0.1%.
 *
 * System properties: load.baseUrl (default http://localhost:8080), load.rps (default 150),
 * load.durationSeconds (default 120), load.rampSeconds (default 15).
 */
public class LoanApiReadMixSimulation extends Simulation {

    private static final String BASE_URL = System.getProperty("load.baseUrl", "http://localhost:8080");
    private static final double RPS = Double.parseDouble(System.getProperty("load.rps", "150"));
    private static final long DURATION = Long.getLong("load.durationSeconds", 120);
    private static final long RAMP = Long.getLong("load.rampSeconds", 15);

    private static final List<String> LOAN_IDS = List.of(
            "LN-2019-00142", "LN-2020-00398", "LN-2021-00567", "LN-2018-00089", "LN-2017-00034");
    private static final List<String> BORROWER_IDS = List.of("B-10001", "B-10002", "B-10003", "B-10004", "B-10005");

    private static final Iterator<Map<String, Object>> IDS = Stream.generate(() -> {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        return Map.<String, Object>of(
                "loanId", LOAN_IDS.get(random.nextInt(LOAN_IDS.size())),
                "borrowerId", BORROWER_IDS.get(random.nextInt(BORROWER_IDS.size())));
    }).iterator();

    private static final ChainBuilder LIST_LOANS = exec(http("list loans").get("/api/loans")
            .check(status().is(200), jsonPath("$[0].loanAccountNumber").exists()));
    private static final ChainBuilder LOAN_DETAIL = exec(http("loan detail").get("/api/loans/#{loanId}")
            .check(status().is(200), jsonPath("$.loanAccountNumber").isEL("#{loanId}")));
    private static final ChainBuilder BORROWER_DETAIL = exec(http("borrower detail").get("/api/borrowers/#{borrowerId}")
            .check(status().is(200), jsonPath("$.id").isEL("#{borrowerId}")));
    private static final ChainBuilder PAYMENT_HISTORY = exec(http("payment history").get("/api/loans/#{loanId}/payments")
            .check(status().is(200)));

    private final HttpProtocolBuilder protocol = http.baseUrl(BASE_URL)
            .acceptHeader("application/json")
            .shareConnections();

    private final ScenarioBuilder readMix = scenario("loan API read mix").exec(feed(IDS), randomSwitch().on(
            Choice.withWeight(40.0, LIST_LOANS),
            Choice.withWeight(25.0, LOAN_DETAIL),
            Choice.withWeight(20.0, BORROWER_DETAIL),
            Choice.withWeight(15.0, PAYMENT_HISTORY)));

    {
        setUp(readMix.injectOpen(
                rampUsersPerSec(1).to(RPS).during(Duration.ofSeconds(RAMP)),
                constantUsersPerSec(RPS).during(Duration.ofSeconds(DURATION))))
                .protocols(protocol)
                .assertions(
                        global().responseTime().percentile(95.0).lt(200),
                        global().responseTime().percentile(99.0).lt(500),
                        global().requestsPerSec().gte(100.0),
                        global().failedRequests().percent().lt(0.1));
    }
}
