package com.workshop.loanservice.migration;

import com.workshop.loanservice.config.AppProperties;
import com.workshop.loanservice.controller.AdminMigrationController;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MigrationStartupAndAdminTest {

    private final MigrationService migrationService = mock(MigrationService.class);
    private final AppProperties properties = new AppProperties();

    private static MigrationResult result(boolean passed) {
        LocalDateTime now = LocalDateTime.of(2026, 1, 1, 9, 0);
        return new MigrationResult("run-1", now, now, List.of(), List.of(),
                new ReconciliationReport("run-1", passed, passed, 0, List.of()));
    }

    @Test
    void startupFailsWhenReconciliationFailsAndFailFastIsEnabled() {
        properties.getMigration().setFailOnReconciliationFailure(true);
        when(migrationService.migrate()).thenReturn(result(false));

        assertThatThrownBy(() -> new MigrationStartupRunner(migrationService, properties).afterSingletonsInstantiated())
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("run-1");
    }

    @Test
    void startupContinuesWhenReconciliationPassesOrFailFastIsDisabled() {
        when(migrationService.migrate()).thenReturn(result(true));
        properties.getMigration().setFailOnReconciliationFailure(true);
        assertThatCode(() -> new MigrationStartupRunner(migrationService, properties).afterSingletonsInstantiated())
                .doesNotThrowAnyException();

        when(migrationService.migrate()).thenReturn(result(false));
        properties.getMigration().setFailOnReconciliationFailure(false);
        assertThatCode(() -> new MigrationStartupRunner(migrationService, properties).afterSingletonsInstantiated())
                .doesNotThrowAnyException();
    }

    @Test
    void adminEndpointReturns422WhenReconciliationFails() {
        when(migrationService.migrate()).thenReturn(result(false));
        assertThat(new AdminMigrationController(migrationService).migrate().getStatusCode().value()).isEqualTo(422);
        when(migrationService.migrate()).thenReturn(result(true));
        assertThat(new AdminMigrationController(migrationService).migrate().getStatusCode().value()).isEqualTo(200);
    }
}
