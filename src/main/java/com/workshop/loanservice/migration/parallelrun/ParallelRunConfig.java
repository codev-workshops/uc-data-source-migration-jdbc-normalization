package com.workshop.loanservice.migration.parallelrun;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.workshop.loanservice.legacy.service.LegacyLoanServiceAdapter;
import com.workshop.loanservice.legacy.service.LoanService;
import com.workshop.loanservice.repository.BorrowerRepository;
import com.workshop.loanservice.repository.LoanAccountRepository;
import com.workshop.loanservice.repository.PaymentRepository;
import com.workshop.loanservice.service.LoanOperations;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The {@code mode=migration} beans. {@code LoanServiceSelectionConfig} picks up {@code migrationLoanOperations}. */
@Configuration
@ConditionalOnProperty(name = "app.loan-service.mode", havingValue = "migration")
public class ParallelRunConfig {

    @Bean
    public MigrationRouteHolder migrationRouteHolder(@Value("${app.loan-service.migration.route}") MigrationRoute route) {
        return new MigrationRouteHolder(route);
    }

    @Bean(destroyMethod = "log")
    public ParallelRunMetrics parallelRunMetrics() {
        return new ParallelRunMetrics();
    }

    @Bean
    public ParallelRunComparator parallelRunComparator(ObjectMapper objectMapper) {
        return new ParallelRunComparator(objectMapper);
    }

    @Bean
    public LoanOperations migrationLoanOperations(LoanService legacyLoanService, BorrowerRepository borrowers,
                                                  LoanAccountRepository loans, PaymentRepository payments,
                                                  MigrationRouteHolder routes, ParallelRunComparator comparator,
                                                  ParallelRunMetrics metrics,
                                                  @Value("${app.loan-service.migration.discrepancy-check.enabled:true}") boolean check) {
        return new MigrationLoanService(new LegacyLoanServiceAdapter(legacyLoanService),
                new com.workshop.loanservice.service.LoanService(borrowers, loans, payments), routes, comparator, metrics, check);
    }
}
