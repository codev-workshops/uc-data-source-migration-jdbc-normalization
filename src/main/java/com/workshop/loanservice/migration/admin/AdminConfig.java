package com.workshop.loanservice.migration.admin;

import com.workshop.loanservice.migration.utility.MigrationAuditLogConfig;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

import javax.sql.DataSource;
import java.nio.file.Path;

/** A1: the admin port, page and route switch exist only with {@code mode=migration} and the runtime switch on. */
@Configuration
@ConditionalOnExpression("'${app.loan-service.mode:legacy}' == 'migration' and ${app.loan-service.runtime-switch.enabled:false}")
public class AdminConfig {

    @Bean
    public AdminConnectorConfig adminConnector(@Value("${app.admin.address}") String address,
                                               @Value("${app.admin.port}") int port) {
        return new AdminConnectorConfig(address, port);
    }

    @Bean
    public AdminToken adminToken() {
        return new AdminToken();
    }

    /** Uses the {@code --migrate} audit file appender when present, else opens the same file itself. */
    @Bean(destroyMethod = "close")
    public AdminAudit adminAudit(ObjectProvider<MigrationAuditLogConfig> migrationAuditLog,
                                 @Value("${app.migration.audit-log}") Path file) {
        MigrationAuditLogConfig own = null;
        if (migrationAuditLog.getIfAvailable() == null) {
            own = new MigrationAuditLogConfig(file);
            own.start();
        }
        return new AdminAudit(own);
    }

    @Bean
    public FilterRegistrationBean<AdminPortFilter> adminPortFilter(AdminConnectorConfig connector, AdminToken token,
                                                                   AdminAudit audit) {
        FilterRegistrationBean<AdminPortFilter> registration =
                new FilterRegistrationBean<>(new AdminPortFilter(connector, token, audit));
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }

    @Bean
    public IntegrityCheckRunner integrityCheckRunner(@Qualifier("legacyDataSource") DataSource legacy,
                                                     @Qualifier("dataSource") DataSource modern) {
        return new IntegrityCheckRunner(legacy, modern);
    }
}
