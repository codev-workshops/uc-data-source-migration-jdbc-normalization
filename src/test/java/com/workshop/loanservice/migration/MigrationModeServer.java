package com.workshop.loanservice.migration;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.workshop.loanservice.migration.admin.AdminConnectorConfig;
import com.workshop.loanservice.migration.admin.AdminToken;
import com.workshop.loanservice.migration.parallelrun.MigrationLoanService;
import com.workshop.loanservice.migration.parallelrun.MigrationRoute;
import com.workshop.loanservice.migration.utility.MigrationRunner;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** Test helper for the shared {@code mode=migration} server: migrate once, call the admin port, watch discrepancy logs. */
public final class MigrationModeServer {

    public static final String PROPERTIES = "classpath:migration/migration-mode-test.properties";
    private static final HttpClient CLIENT = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();

    private final ApplicationContext context;

    public MigrationModeServer(ApplicationContext context) {
        this.context = context;
        JdbcTemplate modern = new JdbcTemplate(context.getBean("dataSource", javax.sql.DataSource.class));
        Integer borrowers = modern.queryForObject("SELECT COUNT(*) FROM borrowers", Integer.class);
        if (borrowers == null || borrowers == 0) {
            assertThat(context.getBean(MigrationRunner.class).migrate()).as("--migrate on the seed data").isZero();
        }
    }

    public int adminPort() {
        return context.getBean(AdminConnectorConfig.class).port();
    }

    public String token() {
        return context.getBean(AdminToken.class).value();
    }

    public HttpResponse<String> get(int port, String path) throws IOException, InterruptedException {
        return CLIENT.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    public HttpResponse<String> post(String path, String origin, Map<String, String> form)
            throws IOException, InterruptedException {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + adminPort() + path))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form.entrySet().stream()
                        .map(e -> e.getKey() + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                        .collect(Collectors.joining("&"))));
        if (origin != null) {
            request.header("Origin", origin);
        }
        return CLIENT.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    public String origin() {
        return "http://127.0.0.1:" + adminPort();
    }

    public void switchRoute(MigrationRoute route) throws IOException, InterruptedException {
        HttpResponse<String> response = post("/admin/loan-service/route", origin(),
                Map.of("route", route.name(), "token", token()));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        assertThat(response.body()).contains("\"route\":\"" + route + "\"");
    }

    /** Captures {@code MIGRATION_DISCREPANCY} until {@link #stop}. */
    public static ListAppender<ILoggingEvent> watchDiscrepancies() {
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        ((Logger) LoggerFactory.getLogger(MigrationLoanService.DISCREPANCY_LOGGER)).addAppender(appender);
        return appender;
    }

    public static List<String> stop(ListAppender<ILoggingEvent> appender, Level level) {
        ((Logger) LoggerFactory.getLogger(MigrationLoanService.DISCREPANCY_LOGGER)).detachAppender(appender);
        return appender.list.stream().filter(e -> e.getLevel() == level).map(ILoggingEvent::getFormattedMessage).toList();
    }
}
