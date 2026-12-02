package com.workshop.loanservice.config;

import com.workshop.loanservice.legacy.service.LegacyLoanServiceAdapter;
import com.workshop.loanservice.legacy.service.LoanService;
import com.workshop.loanservice.repository.BorrowerRepository;
import com.workshop.loanservice.repository.LoanAccountRepository;
import com.workshop.loanservice.repository.PaymentRepository;
import com.workshop.loanservice.service.LoanOperations;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/**
 * Chooses the {@link LoanOperations} implementation once, at startup, from {@code app.loan-service.mode}.
 */
@Configuration
@EnableConfigurationProperties(LoanServiceProperties.class)
public class LoanServiceSelectionConfig {

    private static final Logger log = LoggerFactory.getLogger(LoanServiceSelectionConfig.class);

    @Bean
    @Primary
    public LoanOperations loanOperations(LoanServiceProperties properties, LoanService legacyLoanService,
                                         BorrowerRepository borrowers, LoanAccountRepository loanAccounts,
                                         PaymentRepository payments,
                                         @Qualifier("migrationLoanOperations") ObjectProvider<LoanOperations> migration) {
        log.info("Loan service mode: {}", properties.mode());
        return switch (properties.mode()) {
            case LEGACY -> new LegacyLoanServiceAdapter(legacyLoanService);
            case MIGRATION -> {
                LoanOperations parallelRun = migration.getIfAvailable();
                if (parallelRun == null) {
                    throw new IllegalStateException("app.loan-service.mode=migration requires the migration package");
                }
                yield parallelRun;
            }
            case MODERN -> {
                if (properties.failOnEmptyModern() && borrowers.count() == 0) {
                    throw new IllegalStateException("app.loan-service.mode=modern but the MODERN schema has no data."
                            + " Run 'java -jar loan-service.jar --migrate' first, or start with mode=legacy.");
                }
                yield new com.workshop.loanservice.service.LoanService(borrowers, loanAccounts, payments);
            }
        };
    }
}
