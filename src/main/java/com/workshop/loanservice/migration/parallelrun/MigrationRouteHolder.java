package com.workshop.loanservice.migration.parallelrun;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.atomic.AtomicReference;

/** The live route. Starts from {@code app.loan-service.migration.route}; never persisted. */
public class MigrationRouteHolder {

    private static final Logger log = LoggerFactory.getLogger(MigrationRouteHolder.class);
    private final AtomicReference<MigrationRoute> route;

    public MigrationRouteHolder(MigrationRoute initial) {
        this.route = new AtomicReference<>(initial);
        log.info("Migration route at startup: {}", initial);
    }

    public MigrationRoute get() {
        return route.get();
    }

    /** @return the previous route */
    public MigrationRoute set(MigrationRoute next) {
        MigrationRoute previous = route.getAndSet(next);
        log.info("Migration route changed: {} -> {}", previous, next);
        return previous;
    }
}
