package com.workshop.loanservice.migration.utility;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.encoder.PatternLayoutEncoder;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.FileAppender;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;

/**
 * Sends the {@code MIGRATION_AUDIT} logger to its own append-only file (default {@code logs/migration-audit.log}).
 * A plain file appender: it never rotates or deletes anything. Removed with the migration package.
 */
public class MigrationAuditLogConfig {

    static final String APPENDER = "MIGRATION_AUDIT_FILE";

    private final Path file;
    private FileAppender<ILoggingEvent> appender;

    public MigrationAuditLogConfig(Path file) {
        this.file = file;
    }

    public void start() {
        LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
        Logger logger = context.getLogger(MigrationChangeLog.AUDIT_LOGGER);
        logger.detachAppender(APPENDER);
        PatternLayoutEncoder encoder = new PatternLayoutEncoder();
        encoder.setContext(context);
        encoder.setPattern("%d{ISO8601} %msg%n");
        encoder.start();
        appender = new FileAppender<>();
        appender.setContext(context);
        appender.setName(APPENDER);
        appender.setFile(file.toAbsolutePath().toString());
        appender.setAppend(true);
        appender.setEncoder(encoder);
        appender.start();
        logger.addAppender(appender);
    }

    public void stop() {
        if (appender != null) {
            ((LoggerContext) LoggerFactory.getILoggerFactory()).getLogger(MigrationChangeLog.AUDIT_LOGGER).detachAppender(appender);
            appender.stop();
        }
    }
}
