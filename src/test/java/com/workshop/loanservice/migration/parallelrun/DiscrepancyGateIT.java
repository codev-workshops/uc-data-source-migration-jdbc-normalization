package com.workshop.loanservice.migration.parallelrun;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.workshop.loanservice.migration.MigrationModeServer;
import com.workshop.loanservice.regression.ApiRegressionIT;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * DiscrepancyGate: the 20 golden cases through {@code mode=migration} on one route, on the shared server. Returning
 * legacy must be exact, returning modern may differ only by ID1/ID2, and no {@code MIGRATION_DISCREPANCY} ERROR is
 * allowed (R3).
 */
@TestPropertySource(locations = MigrationModeServer.PROPERTIES)
abstract class DiscrepancyGateIT extends ApiRegressionIT {

    @Autowired
    ApplicationContext context;
    private ListAppender<ILoggingEvent> discrepancies;

    abstract MigrationRoute route();

    abstract String stage();

    @BeforeAll
    void switchRoute() throws Exception {
        new MigrationModeServer(context).switchRoute(route());
        discrepancies = MigrationModeServer.watchDiscrepancies();
    }

    @AfterAll
    void noDiscrepancies() {
        assertThat(MigrationModeServer.stop(discrepancies, Level.ERROR)).as("MIGRATION_DISCREPANCY errors").isEmpty();
    }

    @Override
    protected String strictness() {
        return route().returns() == MigrationRoute.Side.LEGACY ? "exact" : "approved";
    }

    @Override
    protected String label() {
        return LABEL + "-03b-" + stage();
    }
}
