package com.workshop.loanservice.repository.modern;

import com.workshop.loanservice.entity.modern.MigrationReportEntry;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface MigrationReportRepository extends JpaRepository<MigrationReportEntry, Long> {

    List<MigrationReportEntry> findByRunIdOrderByIdAsc(String runId);
}
