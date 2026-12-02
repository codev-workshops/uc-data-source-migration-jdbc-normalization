package com.workshop.loanservice.migration.admin;

import com.workshop.loanservice.migration.utility.CheckResult;
import com.workshop.loanservice.migration.utility.LegacyCodeMapper;
import com.workshop.loanservice.migration.utility.LegacySnapshot;
import com.workshop.loanservice.migration.utility.LegacyToModernMigrationService;
import com.workshop.loanservice.migration.utility.LegacyValueParser;
import com.workshop.loanservice.migration.utility.MigrationChangeLog;
import com.workshop.loanservice.migration.utility.MigrationReconciliation;
import com.workshop.loanservice.migration.utility.MigrationRun;
import com.workshop.loanservice.migration.utility.PaymentIdAssigner;
import com.workshop.loanservice.migration.utility.DataQualityRules;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The admin page's integrity checks: the migration's own I1-I11 and DQ1 ({@link MigrationReconciliation}), on
 * demand, in a read-only transaction that is always rolled back. I8 compares LEGACY with its state at server start.
 */
public class IntegrityCheckRunner {

    static final int QUERY_TIMEOUT_SECONDS = 30;
    static final int MAX_IDS = 20;

    private final LegacyToModernMigrationService service;
    private final MigrationReconciliation reconciliation;
    private final TransactionTemplate readOnly;
    private final Map<String, Object> legacyAtStart;
    private final AtomicBoolean running = new AtomicBoolean();
    private volatile Map<String, Object> last;

    public IntegrityCheckRunner(DataSource legacyDataSource, DataSource modernDataSource) {
        JdbcTemplate legacyJdbc = new JdbcTemplate(legacyDataSource);
        JdbcTemplate modernJdbc = new JdbcTemplate(modernDataSource);
        legacyJdbc.setQueryTimeout(QUERY_TIMEOUT_SECONDS);
        modernJdbc.setQueryTimeout(QUERY_TIMEOUT_SECONDS);
        this.service = new LegacyToModernMigrationService(legacyJdbc, modernJdbc, new LegacyValueParser(),
                new LegacyCodeMapper(), new PaymentIdAssigner(), new MigrationChangeLog());
        this.reconciliation = new MigrationReconciliation(legacyJdbc, modernJdbc, service, new DataQualityRules());
        this.readOnly = new TransactionTemplate(new DataSourceTransactionManager(modernDataSource));
        this.readOnly.setReadOnly(true);
        this.legacyAtStart = LegacySnapshot.take(legacyJdbc);
    }

    /** @return the result, or {@code null} when a run is already in progress */
    public Map<String, Object> run() {
        if (!running.compareAndSet(false, true)) {
            return null;
        }
        Instant start = Instant.now();
        try {
            List<CheckResult> checks = new ArrayList<>();
            readOnly.executeWithoutResult(status -> {
                status.setRollbackOnly();
                MigrationRun run = new MigrationRun();
                service.readLegacy(run);
                service.migrate(run);
                checks.addAll(reconciliation.beforeCommit(run, legacyAtStart));
                checks.add(reconciliation.identities());
            });
            List<Map<String, Object>> rows = new ArrayList<>();
            for (CheckResult c : checks) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("id", c.id());
                row.put("description", c.description());
                row.put("passed", c.passed());
                row.put("failures", c.failures().size());
                row.put("examples", c.failures().stream().limit(MAX_IDS).toList());
                rows.add(row);
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("ranAt", start.toString());
            result.put("durationMs", Duration.between(start, Instant.now()).toMillis());
            result.put("passed", checks.stream().allMatch(CheckResult::passed));
            result.put("checks", rows);
            last = result;
            return result;
        } finally {
            running.set(false);
        }
    }

    public Map<String, Object> last() {
        return last;
    }
}
