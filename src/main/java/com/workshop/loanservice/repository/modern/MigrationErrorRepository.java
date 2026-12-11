package com.workshop.loanservice.repository.modern;

import com.workshop.loanservice.entity.modern.MigrationError;
import com.workshop.loanservice.entity.modern.MigrationErrorSeverity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface MigrationErrorRepository extends JpaRepository<MigrationError, Long> {

    List<MigrationError> findByRunIdOrderByIdAsc(String runId);

    long countByRunIdAndSeverity(String runId, MigrationErrorSeverity severity);
}
