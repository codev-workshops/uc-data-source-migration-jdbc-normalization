package com.workshop.loanservice.migration.admin;

import com.workshop.loanservice.migration.utility.MigrationAuditLogConfig;
import com.workshop.loanservice.migration.utility.MigrationChangeLog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** A4: every admin action and rejected attempt, to {@code MIGRATION_AUDIT} (file) and the last 50 in memory. */
public class AdminAudit {

    private static final Logger AUDIT = LoggerFactory.getLogger(MigrationChangeLog.AUDIT_LOGGER);
    private final Deque<String> recent = new ArrayDeque<>();
    private final MigrationAuditLogConfig ownFile;

    public AdminAudit(MigrationAuditLogConfig ownFile) {
        this.ownFile = ownFile;
    }

    public void close() {
        if (ownFile != null) {
            ownFile.stop();
        }
    }

    public synchronized void record(String action, Object before, Object after, String caller, String result) {
        String line = Instant.now() + " ADMIN action=" + action + " old=" + before + " new=" + after
                + " caller=" + caller + " result=" + result;
        AUDIT.info(line);
        recent.addFirst(line);
        while (recent.size() > 50) {
            recent.removeLast();
        }
    }

    public synchronized List<String> recent() {
        return new ArrayList<>(recent);
    }
}
