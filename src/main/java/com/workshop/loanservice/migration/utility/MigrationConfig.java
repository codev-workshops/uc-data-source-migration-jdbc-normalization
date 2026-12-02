package com.workshop.loanservice.migration.utility;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;

/** The {@code --migrate} utility's beans. Only created with {@code app.migration.enabled=true}; never in the server. */
@Configuration
@ConditionalOnProperty(name = "app.migration.enabled", havingValue = "true")
public class MigrationConfig {

    private final JdbcTemplate legacyJdbc;
    private final JdbcTemplate modernJdbc;
    private final DataSource modernDataSource;

    public MigrationConfig(@Qualifier("legacyDataSource") DataSource legacyDataSource,
                           @Qualifier("dataSource") DataSource modernDataSource) {
        this.legacyJdbc = new JdbcTemplate(legacyDataSource);
        this.modernJdbc = new JdbcTemplate(modernDataSource);
        this.modernDataSource = modernDataSource;
    }

    @Bean
    public MigrationSettings migrationSettings(Environment environment) {
        MigrationSettings settings = new MigrationSettings();
        Binder binder = Binder.get(environment);
        binder.bind("app.migration", Bindable.ofInstance(settings));
        binder.bind("app.backup", Bindable.ofInstance(settings.getBackup()));
        return settings;
    }

    @Bean(initMethod = "start", destroyMethod = "stop")
    public MigrationAuditLogConfig migrationAuditLog(MigrationSettings settings) {
        return new MigrationAuditLogConfig(settings.getAuditLog());
    }

    @Bean
    public MigrationChangeLog migrationChangeLog() {
        return new MigrationChangeLog();
    }

    @Bean
    public LegacyToModernMigrationService legacyToModernMigrationService(MigrationChangeLog changeLog) {
        return new LegacyToModernMigrationService(legacyJdbc, modernJdbc, new LegacyValueParser(), new LegacyCodeMapper(),
                new PaymentIdAssigner(), changeLog);
    }

    @Bean
    public MigrationReconciliation migrationReconciliation(LegacyToModernMigrationService service) {
        return new MigrationReconciliation(legacyJdbc, modernJdbc, service, new DataQualityRules());
    }

    @Bean
    public DatabaseBackupService databaseBackupService() {
        return new DatabaseBackupService(legacyJdbc, modernJdbc);
    }

    @Bean
    public MigrationRunner migrationRunner(MigrationSettings settings, LegacyToModernMigrationService service,
                                           MigrationReconciliation reconciliation, DatabaseBackupService backups,
                                           MigrationChangeLog changeLog, MigrationAuditLogConfig auditLog) {
        return new MigrationRunner(settings, service, reconciliation, backups, changeLog, new MigrationReport(),
                modernJdbc, legacyJdbc, new TransactionTemplate(new DataSourceTransactionManager(modernDataSource)));
    }
}
