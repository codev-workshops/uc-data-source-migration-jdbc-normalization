package com.workshop.loanservice.config;

import com.workshop.loanservice.legacy.service.LegacyLoanServiceAdapter;
import com.workshop.loanservice.legacy.service.LoanService;
import com.workshop.loanservice.service.LoanOperations;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
    public LoanOperations loanOperations(LoanServiceProperties properties, LoanService legacyLoanService) {
        log.info("Loan service mode: {}", properties.mode());
        return switch (properties.mode()) {
            case LEGACY -> new LegacyLoanServiceAdapter(legacyLoanService);
        };
    }
}
