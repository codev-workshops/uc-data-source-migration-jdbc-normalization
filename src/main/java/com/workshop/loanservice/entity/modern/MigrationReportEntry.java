package com.workshop.loanservice.entity.modern;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/** One reconciliation check result for a migration run. */
@Entity
@Table(name = "migration_report")
public class MigrationReportEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "run_id", nullable = false, length = 36)
    private String runId;

    @Column(name = "check_name", nullable = false, length = 50)
    private String checkName;

    @Column(name = "entity_name", nullable = false, length = 50)
    private String entityName;

    @Column(name = "legacy_value", length = 100)
    private String legacyValue;

    @Column(name = "modern_value", length = 100)
    private String modernValue;

    @Column(name = "passed", nullable = false)
    private boolean passed;

    @Column(name = "details", length = 1000)
    private String details;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getRunId() {
        return runId;
    }

    public void setRunId(String runId) {
        this.runId = runId;
    }

    public String getCheckName() {
        return checkName;
    }

    public void setCheckName(String checkName) {
        this.checkName = checkName;
    }

    public String getEntityName() {
        return entityName;
    }

    public void setEntityName(String entityName) {
        this.entityName = entityName;
    }

    public String getLegacyValue() {
        return legacyValue;
    }

    public void setLegacyValue(String legacyValue) {
        this.legacyValue = legacyValue;
    }

    public String getModernValue() {
        return modernValue;
    }

    public void setModernValue(String modernValue) {
        this.modernValue = modernValue;
    }

    public boolean isPassed() {
        return passed;
    }

    public void setPassed(boolean passed) {
        this.passed = passed;
    }

    public String getDetails() {
        return details;
    }

    public void setDetails(String details) {
        this.details = details;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
