package com.workshop.loanservice.repository;

import com.workshop.loanservice.entity.LegacyBorrower;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * @deprecated Legacy CDW source, kept for reference and as the input to
 *             {@link com.workshop.loanservice.migration.LegacyDataMigrationService}. Also read by
 *             {@link com.workshop.loanservice.service.LegacyLoanReadSource} in the LEGACY and SHADOW read modes.
 */
@Deprecated
@Repository
public interface LegacyBorrowerRepository extends JpaRepository<LegacyBorrower, String> {

    List<LegacyBorrower> findByStatusCode(String statusCode);

    List<LegacyBorrower> findByLastNameIgnoreCase(String lastName);
}
