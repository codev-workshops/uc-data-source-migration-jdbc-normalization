package com.workshop.loanservice.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicReference;

/**
 * Runtime feature flag for the read data source. Starts from {@code loanservice.read-mode}
 * and can be changed while the app runs (see {@code ReadModeAdminController}).
 */
@Component
public class ReadModeHolder {

    private static final Logger log = LoggerFactory.getLogger(ReadModeHolder.class);

    private final AtomicReference<ReadMode> mode;

    public ReadModeHolder(@Value("${loanservice.read-mode:modern}") String initialMode) {
        this.mode = new AtomicReference<>(ReadMode.parse(initialMode));
        log.info("Read mode at startup: {}", this.mode.get());
    }

    public ReadMode get() {
        return mode.get();
    }

    /** Sets the mode and returns the previous one. */
    public ReadMode set(ReadMode newMode) {
        ReadMode previous = mode.getAndSet(newMode);
        if (previous != newMode) {
            log.info("Read mode changed: {} -> {}", previous, newMode);
        }
        return previous;
    }
}
