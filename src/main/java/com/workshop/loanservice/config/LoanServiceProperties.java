package com.workshop.loanservice.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param mode              which {@code LoanOperations} implementation serves the API
 * @param failOnEmptyModern {@code mode=modern} refuses to start while MODERN holds no data (run {@code --migrate} first)
 */
@ConfigurationProperties(prefix = "app.loan-service")
public record LoanServiceProperties(@DefaultValue("legacy") LoanServiceMode mode,
                                    @DefaultValue("true") boolean failOnEmptyModern) {
}
