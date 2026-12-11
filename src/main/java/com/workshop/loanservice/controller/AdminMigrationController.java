package com.workshop.loanservice.controller;

import com.workshop.loanservice.migration.MigrationResult;
import com.workshop.loanservice.migration.MigrationService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Operator endpoint, only registered when {@code app.migration.admin-endpoint-enabled=true}. */
@RestController
@RequestMapping("/api/admin")
@ConditionalOnProperty(prefix = "app.migration", name = "admin-endpoint-enabled", havingValue = "true")
public class AdminMigrationController {

    private final MigrationService migrationService;

    public AdminMigrationController(MigrationService migrationService) {
        this.migrationService = migrationService;
    }

    /** 200 when reconciliation passes, 422 with the full report when it does not, 409 if a run is in progress. */
    @PostMapping("/migrate")
    public ResponseEntity<MigrationResult> migrate() {
        MigrationResult result = migrationService.migrate();
        return ResponseEntity.status(result.reconciliation().passed() ? 200 : 422).body(result);
    }
}
